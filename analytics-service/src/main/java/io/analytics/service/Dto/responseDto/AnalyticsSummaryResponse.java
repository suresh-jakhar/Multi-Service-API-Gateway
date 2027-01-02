package io.analytics.service.Dto.responseDto;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class AnalyticsSummaryResponse {

    private long totalRequests;
    private long successCount;
    private long errorCount;
    private double errorRatePercent;
    private long rateLimitedCount;
    private long idempotencyReplayedCount;
    private double avgDurationMs;
}
