package io.smart.gateway.service.Model;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class IdempotencyResult {

    public enum Status {
        SKIPPED,
        ACQUIRED,
        REPLAY,
        IN_PROGRESS
    }

    private final Status status;
    private final String redisKey;
    private final IdempotencyRecord cachedResponse;

    public static IdempotencyResult skipped() {
        return new IdempotencyResult(Status.SKIPPED, null, null);
    }

    public static IdempotencyResult acquired(String redisKey) {
        return new IdempotencyResult(Status.ACQUIRED, redisKey, null);
    }

    public static IdempotencyResult replay(String redisKey, IdempotencyRecord cachedResponse) {
        return new IdempotencyResult(Status.REPLAY, redisKey, cachedResponse);
    }

    public static IdempotencyResult inProgress(String redisKey) {
        return new IdempotencyResult(Status.IN_PROGRESS, redisKey, null);
    }
}
