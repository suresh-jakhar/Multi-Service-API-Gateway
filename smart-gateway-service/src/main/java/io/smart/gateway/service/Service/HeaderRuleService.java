package io.smart.gateway.service.Service;

import io.smart.gateway.service.Dto.GatewayRoute;
import io.smart.gateway.service.Dto.HeaderRule;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class HeaderRuleService {

    private static final String DIRECTION_REQUEST = "REQUEST";
    private static final String DIRECTION_RESPONSE = "RESPONSE";
    private static final String ACTION_ADD = "ADD";
    private static final String ACTION_REMOVE = "REMOVE";

    private static final Set<String> HOP_BY_HOP_HEADERS = Set.of(
            "connection",
            "keep-alive",
            "proxy-authenticate",
            "proxy-authorization",
            "te",
            "trailers",
            "transfer-encoding",
            "upgrade",
            "host",
            "content-length"
    );

    private static final Set<String> CORS_RESPONSE_HEADERS = Set.of(
            "access-control-allow-origin",
            "access-control-allow-credentials",
            "access-control-allow-methods",
            "access-control-allow-headers",
            "access-control-expose-headers",
            "access-control-max-age"
    );

    public HttpHeaders buildRequestHeaders(HttpServletRequest request,
                                           GatewayRoute route,
                                           String correlationId) {
        HttpHeaders headers = new HttpHeaders();
        Set<String> connectionTokens = connectionHeaderTokens(request.getHeaders(HttpHeaders.CONNECTION));

        Enumeration<String> headerNames = request.getHeaderNames();
        if(headerNames != null) {
            while(headerNames.hasMoreElements()) {
                String name = headerNames.nextElement();
                if(isHopByHop(name, connectionTokens)) {
                    continue;
                }
                List<String> values = Collections.list(request.getHeaders(name));
                headers.addAll(name, values);
            }
        }

        applyRules(headers, route.getHeaderRules(), DIRECTION_REQUEST, connectionTokens);
        headers.set("X-Correlation-ID", correlationId);

        return headers;
    }

    public HttpHeaders buildResponseHeaders(HttpHeaders upstreamHeaders,
                                            GatewayRoute route,
                                            String correlationId,
                                            HttpHeaders policyHeaders) {
        HttpHeaders headers = new HttpHeaders();
        Set<String> connectionTokens = upstreamHeaders == null
                ? Collections.emptySet()
                : connectionHeaderTokens(upstreamHeaders.get(HttpHeaders.CONNECTION));

        if(upstreamHeaders != null) {
            upstreamHeaders.forEach((name, values) -> {
                if(name != null && values != null &&
                        !isHopByHop(name, connectionTokens) &&
                        !isCorsResponseHeader(name)) {
                    headers.addAll(name, values);
                }
            });
        }

        applyRules(headers, route.getHeaderRules(), DIRECTION_RESPONSE, connectionTokens);

        if(policyHeaders != null) {
            policyHeaders.forEach((name, values) -> {
                if(name != null && values != null) {
                    headers.put(name, values);
                }
            });
        }
        headers.set("X-Correlation-ID", correlationId);

        return headers;
    }

    private void applyRules(HttpHeaders headers,
                            List<HeaderRule> rules,
                            String direction,
                            Set<String> connectionTokens) {
        if(rules == null || rules.isEmpty()) {
            return;
        }

        for(HeaderRule rule : rules) {
            if(rule == null || rule.getHeaderName() == null || rule.getHeaderName().trim().isEmpty()) {
                continue;
            }
            if(!direction.equalsIgnoreCase(rule.getDirection())) {
                continue;
            }

            String headerName = rule.getHeaderName().trim();
            if(ACTION_REMOVE.equalsIgnoreCase(rule.getAction())) {
                headers.remove(headerName);
            }
            else if(ACTION_ADD.equalsIgnoreCase(rule.getAction()) &&
                    rule.getHeaderValue() != null &&
                    !isHopByHop(headerName, connectionTokens)) {
                headers.set(headerName, rule.getHeaderValue());
            }
        }
    }

    private boolean isHopByHop(String headerName, Set<String> connectionTokens) {
        if(headerName == null || headerName.startsWith(":")) {
            return true;
        }
        String normalized = headerName.toLowerCase(Locale.ENGLISH);
        return HOP_BY_HOP_HEADERS.contains(normalized) || connectionTokens.contains(normalized);
    }

    private boolean isCorsResponseHeader(String headerName) {
        if(headerName == null) {
            return false;
        }
        return CORS_RESPONSE_HEADERS.contains(headerName.toLowerCase(Locale.ENGLISH));
    }

    private Set<String> connectionHeaderTokens(Enumeration<String> values) {
        if(values == null) {
            return Collections.emptySet();
        }
        return connectionHeaderTokens(Collections.list(values));
    }

    private Set<String> connectionHeaderTokens(List<String> values) {
        if(values == null || values.isEmpty()) {
            return Collections.emptySet();
        }

        Set<String> tokens = new HashSet<String>();
        for(String value : values) {
            if(value == null) {
                continue;
            }
            for(String token : value.split(",")) {
                String trimmed = token.trim().toLowerCase(Locale.ENGLISH);
                if(!trimmed.isEmpty()) {
                    tokens.add(trimmed);
                }
            }
        }
        return tokens;
    }
}
