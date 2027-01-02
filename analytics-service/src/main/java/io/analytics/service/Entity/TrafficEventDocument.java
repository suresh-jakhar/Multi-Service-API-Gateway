package io.analytics.service.Entity;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;

@Document(collection = "traffic_events")
@CompoundIndexes({
        @CompoundIndex(name = "idx_org_occurred", def = "{'organizationId': 1, 'occurredAt': -1}"),
        @CompoundIndex(name = "idx_org_route_occurred", def = "{'organizationId': 1, 'routeId': 1, 'occurredAt': -1}")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class TrafficEventDocument {

    @Id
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
}
