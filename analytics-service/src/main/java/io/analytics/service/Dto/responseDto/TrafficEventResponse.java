package io.analytics.service.Dto.responseDto;

import io.analytics.service.Entity.TrafficEventDocument;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.LocalDateTime;

@Getter
@AllArgsConstructor
public class TrafficEventResponse {

    private String eventId;
    private String correlationId;
    private Long organizationId;
    private String routeId;
    private String method;
    private String path;
    private int statusCode;
    private String outcome;
    private boolean rateLimited;
    private boolean idempotencyReplayed;
    private long durationMs;
    private LocalDateTime occurredAt;

    public static TrafficEventResponse from(TrafficEventDocument document) {
        return new TrafficEventResponse(
                document.getEventId(),
                document.getCorrelationId(),
                document.getOrganizationId(),
                document.getRouteId(),
                document.getMethod(),
                document.getPath(),
                document.getStatusCode(),
                document.getOutcome(),
                document.isRateLimited(),
                document.isIdempotencyReplayed(),
                document.getDurationMs(),
                document.getOccurredAt()
        );
    }
}
