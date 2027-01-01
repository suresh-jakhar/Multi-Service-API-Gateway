package io.smart.gateway.service.Service;

import io.smart.gateway.service.Dto.GatewayRoute;
import io.smart.gateway.service.Exception.GatewayPolicyException;
import io.smart.gateway.service.Model.IdempotencyRecord;
import io.smart.gateway.service.Model.IdempotencyResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class IdempotencyService {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyService.class);

    private static final String IN_PROGRESS_MARKER = "IN_PROGRESS";
    private static final Duration LOCK_TTL = Duration.ofSeconds(30);
    private static final Duration RESPONSE_TTL = Duration.ofHours(24);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public IdempotencyService(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    public IdempotencyResult claim(GatewayRoute route, String idempotencyKey) {
        if(!route.isIdempotencyEnabled()) {
            return IdempotencyResult.skipped();
        }

        if(idempotencyKey == null || idempotencyKey.trim().isEmpty()) {
            throw new GatewayPolicyException(HttpStatus.BAD_REQUEST,
                    "Idempotency-Key header is required for this route", "MISSING_IDEMPOTENCY_KEY");
        }

        String redisKey = buildKey(route, idempotencyKey.trim());

        try {
            Boolean acquired = redisTemplate.opsForValue()
                    .setIfAbsent(redisKey, IN_PROGRESS_MARKER, LOCK_TTL);

            if(Boolean.TRUE.equals(acquired)) {
                return IdempotencyResult.acquired(redisKey);
            }

            String existing = redisTemplate.opsForValue().get(redisKey);

            if(existing == null) {
                Boolean retried = redisTemplate.opsForValue()
                        .setIfAbsent(redisKey, IN_PROGRESS_MARKER, LOCK_TTL);
                if(Boolean.TRUE.equals(retried)) {
                    return IdempotencyResult.acquired(redisKey);
                }
                existing = redisTemplate.opsForValue().get(redisKey);
                if(existing == null) {
                    throw unavailable();
                }
            }

            if(IN_PROGRESS_MARKER.equals(existing)) {
                return IdempotencyResult.inProgress(redisKey);
            }

            IdempotencyRecord record = objectMapper.readValue(existing, IdempotencyRecord.class);
            return IdempotencyResult.replay(redisKey, record);
        }
        catch(GatewayPolicyException exception) {
            throw exception;
        }
        catch(Exception exception) {
            throw unavailable();
        }
    }

    public void storeResponse(String redisKey, int status, HttpHeaders responseHeaders, byte[] body) {
        if(redisKey == null) {
            return;
        }

        try {
            Map<String, List<String>> headersCopy = new LinkedHashMap<String, List<String>>();
            if(responseHeaders != null) {
                responseHeaders.forEach((name, values) -> {
                    if(name != null && values != null) {
                        headersCopy.put(name, new ArrayList<String>(values));
                    }
                });
            }

            String encodedBody = body == null ? "" : Base64.getEncoder().encodeToString(body);
            IdempotencyRecord record = new IdempotencyRecord(status, headersCopy, encodedBody);
            String payload = objectMapper.writeValueAsString(record);

            redisTemplate.opsForValue().set(redisKey, payload, RESPONSE_TTL);
        }
        catch(Exception exception) {
            log.warn("Could not store idempotency response for key {}", redisKey, exception);
            release(redisKey);
        }
    }

    public void release(String redisKey) {
        if(redisKey == null) {
            return;
        }

        try {
            redisTemplate.delete(redisKey);
        }
        catch(Exception exception) {
            log.warn("Could not release idempotency key {}", redisKey, exception);
        }
    }

    private String buildKey(GatewayRoute route, String idempotencyKey) {
        return "gateway:idempotency:" + route.getOrganizationId() + ":" + route.getRouteId() + ":" +
                idempotencyKey;
    }

    private GatewayPolicyException unavailable() {
        return new GatewayPolicyException(HttpStatus.SERVICE_UNAVAILABLE,
                "Idempotency protection is temporarily unavailable", "POLICY_UNAVAILABLE");
    }
}