package io.analytics.service.Dto.responseDto;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class OrganizationAnalyticsResponse {

    private Long organizationId;
    private long totalRequests;
    private long errorCount;
    private long rateLimitedCount;
    private long idempotencyReplayedCount;
    private double avgDurationMs;
}
