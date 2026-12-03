package io.analytics.service.Service;

import io.analytics.service.Dto.responseDto.AnalyticsSummaryResponse;
import io.analytics.service.Dto.responseDto.OrganizationAnalyticsResponse;
import io.analytics.service.Dto.responseDto.RouteAnalyticsResponse;
import io.analytics.service.Dto.responseDto.TrafficEventResponse;
import io.analytics.service.Entity.TrafficEventDocument;
import io.analytics.service.Repository.TrafficEventRepository;
import org.bson.Document;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationResults;
import org.springframework.data.mongodb.core.aggregation.ConditionalOperators;
import org.springframework.data.mongodb.core.aggregation.GroupOperation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
public class AnalyticsService {

    private static final String COLLECTION_NAME = "traffic_events";
    private static final int DEFAULT_EVENT_LIMIT = 50;
    private static final int MAX_EVENT_LIMIT = 200;

    private final MongoTemplate mongoTemplate;
    private final TrafficEventRepository trafficEventRepository;

    public AnalyticsService(MongoTemplate mongoTemplate,
                            TrafficEventRepository trafficEventRepository) {
        this.mongoTemplate = mongoTemplate;
        this.trafficEventRepository = trafficEventRepository;
    }

    public AnalyticsSummaryResponse getSummary(Long organizationId,
                                               LocalDateTime from,
                                               LocalDateTime to) {
        Criteria criteria = buildCriteria(organizationId, from, to, false);

        GroupOperation group = Aggregation.group()
                .count().as("totalRequests")
                .sum(ConditionalOperators.when(Criteria.where("statusCode").gte(400))
                        .then(1).otherwise(0)).as("errorCount")
                .sum(ConditionalOperators.when(Criteria.where("rateLimited").is(true))
                        .then(1).otherwise(0)).as("rateLimitedCount")
                .sum(ConditionalOperators.when(Criteria.where("idempotencyReplayed").is(true))
                        .then(1).otherwise(0)).as("idempotencyReplayedCount")
                .avg("durationMs").as("avgDurationMs");

        Aggregation aggregation = Aggregation.newAggregation(
                Aggregation.match(criteria),
                group
        );

        AggregationResults<Document> results =
                mongoTemplate.aggregate(aggregation, COLLECTION_NAME, Document.class);
        Document doc = results.getUniqueMappedResult();

        if(doc == null) {
            return new AnalyticsSummaryResponse(0, 0, 0, 0.0, 0, 0, 0.0);
        }

        long total = toLong(doc.get("totalRequests"));
        long errors = toLong(doc.get("errorCount"));
        long success = Math.max(total - errors, 0);
        double errorRate = total == 0 ? 0.0 : round2((errors * 100.0) / total);
        long rateLimited = toLong(doc.get("rateLimitedCount"));
        long replayed = toLong(doc.get("idempotencyReplayedCount"));
        double avgDuration = round2(toDouble(doc.get("avgDurationMs")));

        return new AnalyticsSummaryResponse(total, success, errors, errorRate,
                rateLimited, replayed, avgDuration);
    }

    public List<RouteAnalyticsResponse> getRouteBreakdown(Long organizationId,
                                                          LocalDateTime from,
                                                          LocalDateTime to) {
        Criteria criteria = buildCriteria(organizationId, from, to, true);

        GroupOperation group = Aggregation.group("routeId")
                .count().as("totalRequests")
                .sum(ConditionalOperators.when(Criteria.where("statusCode").gte(400))
                        .then(1).otherwise(0)).as("errorCount")
                .sum(ConditionalOperators.when(Criteria.where("rateLimited").is(true))
                        .then(1).otherwise(0)).as("rateLimitedCount")
                .sum(ConditionalOperators.when(Criteria.where("idempotencyReplayed").is(true))
                        .then(1).otherwise(0)).as("idempotencyReplayedCount")
                .avg("durationMs").as("avgDurationMs");

        Aggregation aggregation = Aggregation.newAggregation(
                Aggregation.match(criteria),
                group,
                Aggregation.sort(Sort.Direction.DESC, "totalRequests")
        );

        AggregationResults<Document> results =
                mongoTemplate.aggregate(aggregation, COLLECTION_NAME, Document.class);

        List<RouteAnalyticsResponse> response = new ArrayList<RouteAnalyticsResponse>();
        for(Document doc : results.getMappedResults()) {
            response.add(new RouteAnalyticsResponse(
                    doc.getString("_id"),
                    toLong(doc.get("totalRequests")),
                    toLong(doc.get("errorCount")),
                    toLong(doc.get("rateLimitedCount")),
                    toLong(doc.get("idempotencyReplayedCount")),
                    round2(toDouble(doc.get("avgDurationMs")))
            ));
        }

        return response;
    }

    public List<OrganizationAnalyticsResponse> getOrganizationBreakdown(LocalDateTime from,
                                                                        LocalDateTime to) {
        Criteria criteria = buildCriteria(null, from, to, false);

        GroupOperation group = Aggregation.group("organizationId")
                .count().as("totalRequests")
                .sum(ConditionalOperators.when(Criteria.where("statusCode").gte(400))
                        .then(1).otherwise(0)).as("errorCount")
                .sum(ConditionalOperators.when(Criteria.where("rateLimited").is(true))
                        .then(1).otherwise(0)).as("rateLimitedCount")
                .sum(ConditionalOperators.when(Criteria.where("idempotencyReplayed").is(true))
                        .then(1).otherwise(0)).as("idempotencyReplayedCount")
                .avg("durationMs").as("avgDurationMs");

        Aggregation aggregation = Aggregation.newAggregation(
                Aggregation.match(criteria),
                group,
                Aggregation.sort(Sort.Direction.DESC, "totalRequests")
        );

        AggregationResults<Document> results =
                mongoTemplate.aggregate(aggregation, COLLECTION_NAME, Document.class);

        List<OrganizationAnalyticsResponse> response = new ArrayList<OrganizationAnalyticsResponse>();
        for(Document doc : results.getMappedResults()) {
            Object rawOrgId = doc.get("_id");
            Long orgId = rawOrgId instanceof Number ? ((Number) rawOrgId).longValue() : null;
            response.add(new OrganizationAnalyticsResponse(
                    orgId,
                    toLong(doc.get("totalRequests")),
                    toLong(doc.get("errorCount")),
                    toLong(doc.get("rateLimitedCount")),
                    toLong(doc.get("idempotencyReplayedCount")),
                    round2(toDouble(doc.get("avgDurationMs")))
            ));
        }

        return response;
    }

    public List<TrafficEventResponse> getRecentEvents(Long organizationId,
                                                      String routeId,
                                                      LocalDateTime from,
                                                      LocalDateTime to,
                                                      Integer limit) {
        int effectiveLimit = normalizeLimit(limit);
        Pageable pageable = PageRequest.of(0, effectiveLimit);
        boolean hasRoute = routeId != null && !routeId.trim().isEmpty();
        boolean hasRange = from != null || to != null;
        String normalizedRoute = hasRoute ? routeId.trim() : null;

        List<TrafficEventDocument> documents;
        if(hasRange) {
            LocalDateTime effectiveFrom = from == null ? LocalDateTime.of(1970, 1, 1, 0, 0) : from;
            LocalDateTime effectiveTo = to == null ? LocalDateTime.now().plusDays(1) : to;
            if(hasRoute) {
                documents = trafficEventRepository
                        .findAllByOrganizationIdAndRouteIdAndOccurredAtBetweenOrderByOccurredAtDesc(
                                organizationId, normalizedRoute, effectiveFrom, effectiveTo, pageable);
            }
            else {
                documents = trafficEventRepository
                        .findAllByOrganizationIdAndOccurredAtBetweenOrderByOccurredAtDesc(
                                organizationId, effectiveFrom, effectiveTo, pageable);
            }
        }
        else if(hasRoute) {
            documents = trafficEventRepository
                    .findAllByOrganizationIdAndRouteIdOrderByOccurredAtDesc(
                            organizationId, normalizedRoute, pageable);
        }
        else {
            documents = trafficEventRepository
                    .findAllByOrganizationIdOrderByOccurredAtDesc(organizationId, pageable);
        }

        List<TrafficEventResponse> response = new ArrayList<TrafficEventResponse>();
        for(TrafficEventDocument document : documents) {
            response.add(TrafficEventResponse.from(document));
        }
        return response;
    }

    private Criteria buildCriteria(Long organizationId,
                                   LocalDateTime from,
                                   LocalDateTime to,
                                   boolean requireRouteId) {
        List<Criteria> filters = new ArrayList<Criteria>();

        if(organizationId != null) {
            filters.add(Criteria.where("organizationId").is(organizationId));
        }
        if(requireRouteId) {
            filters.add(Criteria.where("routeId").ne(null));
        }
        if(from != null && to != null) {
            filters.add(Criteria.where("occurredAt").gte(from).lte(to));
        }
        else if(from != null) {
            filters.add(Criteria.where("occurredAt").gte(from));
        }
        else if(to != null) {
            filters.add(Criteria.where("occurredAt").lte(to));
        }

        if(filters.isEmpty()) {
            return new Criteria();
        }
        return new Criteria().andOperator(filters.toArray(new Criteria[0]));
    }

    private int normalizeLimit(Integer limit) {
        if(limit == null || limit <= 0) {
            return DEFAULT_EVENT_LIMIT;
        }
        return Math.min(limit, MAX_EVENT_LIMIT);
    }

    private long toLong(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : 0L;
    }

    private double toDouble(Object value) {
        return value instanceof Number ? ((Number) value).doubleValue() : 0.0;
    }

    private double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
