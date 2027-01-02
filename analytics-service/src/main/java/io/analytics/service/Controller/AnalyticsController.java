package io.analytics.service.Controller;

import io.analytics.service.Dto.responseDto.AnalyticsSummaryResponse;
import io.analytics.service.Dto.responseDto.RouteAnalyticsResponse;
import io.analytics.service.Dto.responseDto.TrafficEventResponse;
import io.analytics.service.Service.AnalyticsService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/analytics")
public class AnalyticsController {

    private final AnalyticsService analyticsService;

    public AnalyticsController(AnalyticsService analyticsService) {
        this.analyticsService = analyticsService;
    }

    @GetMapping("/summary")
    public ResponseEntity<AnalyticsSummaryResponse> summary(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to) {
        Long organizationId = extractOrganizationId(jwt);
        return ResponseEntity.ok(analyticsService.getSummary(organizationId, from, to));
    }

    @GetMapping("/routes")
    public ResponseEntity<List<RouteAnalyticsResponse>> routes(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to) {
        Long organizationId = extractOrganizationId(jwt);
        return ResponseEntity.ok(analyticsService.getRouteBreakdown(organizationId, from, to));
    }

    @GetMapping("/events")
    public ResponseEntity<List<TrafficEventResponse>> events(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String routeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
            @RequestParam(required = false) Integer limit) {
        Long organizationId = extractOrganizationId(jwt);
        return ResponseEntity.ok(analyticsService.getRecentEvents(organizationId, routeId, from, to, limit));
    }

    private Long extractOrganizationId(Jwt jwt) {
        if(jwt == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tenant identity is missing");
        }
        Object claim = jwt.getClaim("organizationId");
        if(claim instanceof Number) {
            return ((Number) claim).longValue();
        }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tenant identity is missing");
    }
}
