package io.smart.gateway.service.Service;

import io.smart.gateway.service.Dto.GatewayRoute;
import io.smart.gateway.service.Dto.responseDto.GatewayErrorResponse;
import io.smart.gateway.service.Event.GatewayTrafficEvent;
import io.smart.gateway.service.Event.GatewayTrafficKafkaPublisher;
import io.smart.gateway.service.Exception.GatewayPolicyException;
import io.smart.gateway.service.Model.CompiledRoute;
import io.smart.gateway.service.Model.IdempotencyRecord;
import io.smart.gateway.service.Model.IdempotencyResult;
import io.smart.gateway.service.Model.RateLimitResult;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

@Service
public class GatewayService {

    private static final Logger log = LoggerFactory.getLogger(GatewayService.class);

    private final RouteRegistry routeRegistry;
    private final ObjectMapper objectMapper;
    private final RateLimitService rateLimitService;
    private final IdempotencyService idempotencyService;
    private final HeaderRuleService headerRuleService;
    private final TargetForwardingService targetForwardingService;
    private final GatewayTrafficKafkaPublisher trafficKafkaPublisher;

    public GatewayService(RouteRegistry routeRegistry, ObjectMapper objectMapper,
            RateLimitService rateLimitService,
            IdempotencyService idempotencyService,
            HeaderRuleService headerRuleService,
            TargetForwardingService targetForwardingService,
            GatewayTrafficKafkaPublisher trafficKafkaPublisher) {
        this.routeRegistry = routeRegistry;
        this.objectMapper = objectMapper;
        this.rateLimitService = rateLimitService;
        this.idempotencyService = idempotencyService;
        this.headerRuleService = headerRuleService;
        this.targetForwardingService = targetForwardingService;
        this.trafficKafkaPublisher = trafficKafkaPublisher;
    }

    public ResponseEntity<byte[]> handle(HttpServletRequest request) {
        long startedAt = System.nanoTime();

        Long organizationId = null;
        String routeId = null;
        String outcome = "TARGET_ERROR";
        int statusCode = HttpStatus.INTERNAL_SERVER_ERROR.value();
        boolean rateLimited = false;
        boolean idempotencyReplayed = false;
        HttpHeaders policyHeaders = new HttpHeaders();

        String correlationId = correlationId(request);

        try {
            Optional<CompiledRoute> matchedRoute = routeRegistry.find(request.getRequestURI());

            if (!matchedRoute.isPresent()) {
                outcome = "ROUTE_NOT_FOUND";
                statusCode = HttpStatus.NOT_FOUND.value();

                return error(HttpStatus.NOT_FOUND, "No active route matches this request",
                        correlationId, null);
            }

            CompiledRoute compiledRoute = matchedRoute.get();
            GatewayRoute route = compiledRoute.getGatewayRoute();
            organizationId = route.getOrganizationId();
            routeId = route.getRouteId();

            if (!route.getAllowedMethods().contains(request.getMethod())) {
                outcome = "METHOD_NOT_ALLOWED";
                statusCode = HttpStatus.METHOD_NOT_ALLOWED.value();

                HttpHeaders headers = new HttpHeaders();
                headers.set(HttpHeaders.ALLOW, String.join(", ", route.getAllowedMethods()));

                return error(HttpStatus.METHOD_NOT_ALLOWED, "HTTP method is not allowed for this route",
                        correlationId, headers);
            }

            String resolvedClientIp = clientIp(request);
            RateLimitResult rateLimit = rateLimitService.check(route, resolvedClientIp);

            log.info("RateLimit route={} clientIp={} cfIp={} trueIp={} xff={} remote={} allowed={} rem={} limit={}",
                    routeId,
                    resolvedClientIp,
                    request.getHeader("CF-Connecting-IP"),
                    request.getHeader("True-Client-IP"),
                    request.getHeader("X-Forwarded-For"),
                    request.getRemoteAddr(),
                    rateLimit.isAllowed(),
                    rateLimit.getRemaining(),
                    rateLimit.getLimit());

            policyHeaders = rateLimitHeaders(rateLimit);

            if (!rateLimit.isAllowed()) {
                rateLimited = true;
                outcome = "RATE_LIMITED";
                statusCode = HttpStatus.TOO_MANY_REQUESTS.value();

                policyHeaders.set(HttpHeaders.RETRY_AFTER,
                        String.valueOf(rateLimit.getRetryAfterSeconds()));

                return error(HttpStatus.TOO_MANY_REQUESTS, "Rate limit exceeded",
                        correlationId, policyHeaders);
            }

            IdempotencyResult idempotency = IdempotencyResult.skipped();

            if (route.isIdempotencyEnabled() && "POST".equals(request.getMethod())) {
                String idempotencyKey = request.getHeader("Idempotency-Key");
                if (idempotencyKey == null || idempotencyKey.trim().isEmpty()) {
                    outcome = "MISSING_IDEMPOTENCY_KEY";
                    statusCode = HttpStatus.BAD_REQUEST.value();

                    return error(HttpStatus.BAD_REQUEST,
                            "Idempotency-Key header is required for this route",
                            correlationId, policyHeaders);
                }

                idempotency = idempotencyService.claim(route, idempotencyKey);

                if (idempotency.getStatus() == IdempotencyResult.Status.IN_PROGRESS) {
                    outcome = "IDEMPOTENCY_CONFLICT";
                    statusCode = HttpStatus.CONFLICT.value();

                    return error(HttpStatus.CONFLICT,
                            "A request with this Idempotency-Key is already in progress",
                            correlationId, policyHeaders);
                }

                if (idempotency.getStatus() == IdempotencyResult.Status.REPLAY) {
                    IdempotencyRecord record = idempotency.getCachedResponse();
                    idempotencyReplayed = true;
                    outcome = "IDEMPOTENCY_REPLAY";
                    statusCode = record.getStatus();

                    return replayResponse(record, correlationId, policyHeaders);
                }
            }

            HttpHeaders requestHeaders = headerRuleService.buildRequestHeaders(request, route, correlationId);
            boolean idempotencyAcquired = idempotency.getStatus() == IdempotencyResult.Status.ACQUIRED;

            try {
                ResponseEntity<byte[]> upstreamResponse = targetForwardingService.forward(compiledRoute, request,
                        requestHeaders);

                HttpHeaders responseHeaders = headerRuleService.buildResponseHeaders(
                        upstreamResponse.getHeaders(), route, correlationId, policyHeaders);
                byte[] responseBody = upstreamResponse.getBody() == null ? new byte[0] : upstreamResponse.getBody();
                statusCode = upstreamResponse.getStatusCode().value();
                outcome = upstreamResponse.getStatusCode().isError() ? "TARGET_ERROR" : "SUCCESS";

                if (idempotencyAcquired) {
                    if (upstreamResponse.getStatusCode().is5xxServerError()) {
                        idempotencyService.release(idempotency.getRedisKey());
                    } else {
                        idempotencyService.storeResponse(
                                idempotency.getRedisKey(), statusCode, responseHeaders, responseBody);
                    }
                }

                log.info("Proxied route={} status={} bodyLen={} upstreamHeaders={} responseHeaders={}",
                        routeId,
                        statusCode,
                        responseBody.length,
                        upstreamResponse.getHeaders().headerNames(),
                        responseHeaders.headerNames());

                return ResponseEntity.status(upstreamResponse.getStatusCode())
                        .headers(responseHeaders)
                        .body(responseBody);
            } catch (GatewayPolicyException exception) {
                if (idempotencyAcquired) {
                    idempotencyService.release(idempotency.getRedisKey());
                }
                outcome = exception.getOutcome();
                statusCode = exception.getStatus().value();

                return error(exception.getStatus(), exception.getMessage(), correlationId, policyHeaders);
            } catch (RuntimeException exception) {
                if (idempotencyAcquired) {
                    idempotencyService.release(idempotency.getRedisKey());
                }
                outcome = "TARGET_ERROR";
                statusCode = HttpStatus.BAD_GATEWAY.value();

                return error(HttpStatus.BAD_GATEWAY, "Failed to forward request to target service",
                        correlationId, policyHeaders);
            }
        } catch (GatewayPolicyException exception) {
            outcome = exception.getOutcome();
            statusCode = exception.getStatus().value();
            throw exception;
        } finally {
            long durationMs = (System.nanoTime() - startedAt) / 1_000_000;
            trafficKafkaPublisher.publish(new GatewayTrafficEvent(
                    UUID.randomUUID().toString(),
                    correlationId,
                    organizationId,
                    routeId,
                    request.getMethod(),
                    request.getRequestURI(),
                    statusCode,
                    outcome,
                    rateLimited,
                    idempotencyReplayed,
                    durationMs,
                    LocalDateTime.now()));
        }
    }

    private String clientIp(HttpServletRequest request) {
        String cfIp = request.getHeader("CF-Connecting-IP");
        if(cfIp != null && !cfIp.trim().isEmpty()) {
            return cfIp.trim();
        }
        String trueClientIp = request.getHeader("True-Client-IP");
        if(trueClientIp != null && !trueClientIp.trim().isEmpty()) {
            return trueClientIp.trim();
        }
        String forwardedFor = request.getHeader("X-Forwarded-For");
        if(forwardedFor != null && !forwardedFor.trim().isEmpty()) {
            String firstIp = forwardedFor.split(",")[0].trim();
            if(!firstIp.isEmpty()) {
                return firstIp;
            }
        }
        return request.getRemoteAddr() == null ? "unknown" : request.getRemoteAddr();
    }

    private String correlationId(HttpServletRequest request) {
        Object attribute = request.getAttribute("X-Correlation-ID");
        if(attribute instanceof String) {
            return (String) attribute;
        }

        String correlationId = request.getHeader("X-Correlation-ID");

        if (correlationId == null || correlationId.trim().isEmpty()) {
            return UUID.randomUUID().toString();
        }
        return correlationId;
    }

    private HttpHeaders rateLimitHeaders(RateLimitResult result) {
        HttpHeaders headers = new HttpHeaders();
        if (result.getLimit() > 0) {
            headers.set("X-RateLimit-Limit", String.valueOf(result.getLimit()));
            headers.set("X-RateLimit-Remaining", String.valueOf(result.getRemaining()));
        }
        return headers;
    }

    private ResponseEntity<byte[]> replayResponse(IdempotencyRecord record,
            String correlationId,
            HttpHeaders policyHeaders) {
        HttpHeaders headers = new HttpHeaders();

        if (record.getHeaders() != null) {
            record.getHeaders().forEach((name, values) -> {
                if (name != null && values != null) {
                    headers.addAll(name, values);
                }
            });
        }

        headers.remove(HttpHeaders.CONTENT_LENGTH);
        headers.remove(HttpHeaders.TRANSFER_ENCODING);
        headers.set("X-Idempotency-Replayed", "true");
        headers.set("X-Correlation-ID", correlationId);
        policyHeaders.forEach((name, values) -> headers.put(name, values));

        byte[] body = record.getBodyBase64() == null || record.getBodyBase64().isEmpty()
                ? new byte[0]
                : Base64.getDecoder().decode(record.getBodyBase64());

        return ResponseEntity.status(record.getStatus()).headers(headers).body(body);
    }

    private ResponseEntity<byte[]> error(HttpStatus status,
            String message,
            String correlationId,
            HttpHeaders additionalHeaders) {

        GatewayErrorResponse response = new GatewayErrorResponse(status.value(), message,
                correlationId, LocalDateTime.now());

        HttpHeaders headers = additionalHeaders == null ? new HttpHeaders() : additionalHeaders;

        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Correlation-ID", correlationId);

        return ResponseEntity.status(status).headers(headers)
                .body(objectMapper.writeValueAsString(response).getBytes(StandardCharsets.UTF_8));
    }
}