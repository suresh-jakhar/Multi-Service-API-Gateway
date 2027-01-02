package io.analytics.service.Repository;

import io.analytics.service.Entity.TrafficEventDocument;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface TrafficEventRepository extends MongoRepository<TrafficEventDocument, String> {

    List<TrafficEventDocument> findAllByOrganizationIdOrderByOccurredAtDesc(
            Long organizationId, Pageable pageable);

    List<TrafficEventDocument> findAllByOrganizationIdAndRouteIdOrderByOccurredAtDesc(
            Long organizationId, String routeId, Pageable pageable);

    List<TrafficEventDocument> findAllByOrganizationIdAndOccurredAtBetweenOrderByOccurredAtDesc(
            Long organizationId, LocalDateTime from, LocalDateTime to, Pageable pageable);

    List<TrafficEventDocument> findAllByOrganizationIdAndRouteIdAndOccurredAtBetweenOrderByOccurredAtDesc(
            Long organizationId, String routeId, LocalDateTime from, LocalDateTime to, Pageable pageable);
}
