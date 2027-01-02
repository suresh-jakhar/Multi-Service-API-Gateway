package io.analytics.service.Dto.responseDto;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class RouteAnalyticsResponse {

    private String routeId;
    private long totalRequests;
    private long errorCount;
    private long rateLimitedCount;
    private long idempotencyReplayedCount;
    private double avgDurationMs;
}
