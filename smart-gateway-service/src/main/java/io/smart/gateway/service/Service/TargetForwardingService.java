package io.smart.gateway.service.Service;

import io.smart.gateway.service.Dto.GatewayRoute;
import io.smart.gateway.service.Exception.GatewayPolicyException;
import io.smart.gateway.service.Model.CompiledRoute;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class TargetForwardingService {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final int DEFAULT_RESPONSE_TIMEOUT_MS = 3000;

    private final HttpClient httpClient;
    private final ConcurrentHashMap<Integer, RestClient> clientsByTimeout =
            new ConcurrentHashMap<Integer, RestClient>();

    public TargetForwardingService() {
        this.httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    public ResponseEntity<byte[]> forward(CompiledRoute compiledRoute,
                                          HttpServletRequest request,
                                          HttpHeaders requestHeaders) {
        GatewayRoute route = compiledRoute.getGatewayRoute();
        URI targetUri = buildTargetUri(compiledRoute, request);
        HttpMethod method = HttpMethod.valueOf(request.getMethod());
        byte[] body = readBody(request);
        RestClient restClient = clientForTimeout(route.getResponseTimeoutMs());

        try {
            RestClient.RequestBodySpec requestSpec = restClient.method(method)
                    .uri(targetUri)
                    .headers(headers -> headers.addAll(requestHeaders));

            if(body.length > 0) {
                requestSpec.body(body);
            }

            return requestSpec.exchange((outgoingRequest, upstreamResponse) -> {
                HttpHeaders responseHeaders = new HttpHeaders();
                responseHeaders.putAll(upstreamResponse.getHeaders());
                byte[] responseBody = upstreamResponse.getBody() == null
                        ? new byte[0]
                        : upstreamResponse.getBody().readAllBytes();

                return ResponseEntity.status(upstreamResponse.getStatusCode())
                        .headers(responseHeaders)
                        .body(responseBody);
            });
        }
        catch(RestClientException exception) {
            if(isTimeout(exception)) {
                throw new GatewayPolicyException(HttpStatus.GATEWAY_TIMEOUT,
                        "Target service timed out", "TARGET_TIMEOUT");
            }
            throw new GatewayPolicyException(HttpStatus.BAD_GATEWAY,
                    "Target service is unreachable", "TARGET_ERROR");
        }
    }

    URI buildTargetUri(CompiledRoute compiledRoute, HttpServletRequest request) {
        GatewayRoute route = compiledRoute.getGatewayRoute();
        String baseUrl = trimTrailingSlashes(route.getTargetBaseUrl());
        String targetPrefix = normalizePrefix(route.getTargetPathPrefix());
        String requestPath = request.getRequestURI();
        String sourcePrefix = compiledRoute.getSourcePathPrefix();

        String suffix = "";
        if(sourcePrefix != null && !sourcePrefix.isEmpty() && requestPath.startsWith(sourcePrefix)) {
            suffix = requestPath.substring(sourcePrefix.length());
        }

        String path;
        if("/".equals(targetPrefix)) {
            path = suffix.isEmpty() ? "/" : (suffix.startsWith("/") ? suffix : "/" + suffix);
        }
        else if(suffix.isEmpty()) {
            path = targetPrefix;
        }
        else {
            path = targetPrefix + (suffix.startsWith("/") ? suffix : "/" + suffix);
        }

        StringBuilder target = new StringBuilder(baseUrl).append(path);
        String queryString = request.getQueryString();
        if(queryString != null && !queryString.isEmpty()) {
            target.append('?').append(queryString);
        }

        return URI.create(target.toString());
    }

    private RestClient clientForTimeout(Integer timeoutMs) {
        int effectiveTimeout = (timeoutMs == null || timeoutMs <= 0)
                ? DEFAULT_RESPONSE_TIMEOUT_MS
                : timeoutMs;

        return clientsByTimeout.computeIfAbsent(effectiveTimeout, timeout -> {
            JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
            requestFactory.setReadTimeout(Duration.ofMillis(timeout));
            return RestClient.builder()
                    .requestFactory(requestFactory)
                    .build();
        });
    }

    private byte[] readBody(HttpServletRequest request) {
        try {
            return request.getInputStream().readAllBytes();
        }
        catch(IOException exception) {
            throw new GatewayPolicyException(HttpStatus.BAD_REQUEST,
                    "Could not read request body", "BAD_REQUEST");
        }
    }

    private boolean isTimeout(Throwable throwable) {
        Throwable current = throwable;
        while(current != null) {
            if(current instanceof HttpTimeoutException || current instanceof SocketTimeoutException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private String trimTrailingSlashes(String value) {
        String result = value == null ? "" : value.trim();
        while(result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    private String normalizePrefix(String value) {
        String result = value == null ? "/" : value.trim();
        if(result.isEmpty()) {
            return "/";
        }
        if(!result.startsWith("/")) {
            result = "/" + result;
        }
        while(result.length() > 1 && result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }
}
