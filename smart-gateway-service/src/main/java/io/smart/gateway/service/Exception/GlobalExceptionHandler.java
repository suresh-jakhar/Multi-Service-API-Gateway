package io.smart.gateway.service.Exception;

import io.smart.gateway.service.Dto.responseDto.GatewayErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.LocalDateTime;
import java.util.UUID;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(GatewayPolicyException.class)
    public ResponseEntity<GatewayErrorResponse> handleGatewayPolicyException(
            GatewayPolicyException exception,
            HttpServletRequest request) {
        String correlationId = correlationId(request);

        GatewayErrorResponse body = new GatewayErrorResponse(
                exception.getStatus().value(),
                exception.getMessage(),
                correlationId,
                LocalDateTime.now());

        return ResponseEntity.status(exception.getStatus())
                .header("X-Correlation-ID", correlationId)
                .body(body);
    }

    private String correlationId(HttpServletRequest request) {
        Object attribute = request.getAttribute("X-Correlation-ID");
        if(attribute instanceof String) {
            return (String) attribute;
        }

        String header = request.getHeader("X-Correlation-ID");
        if (header == null || header.trim().isEmpty()) {
            return UUID.randomUUID().toString();
        }
        return header;
    }
}
