package io.api.management.service.audit;

import io.api.management.service.Entity.Organization;
import io.api.management.service.Service.AuditService;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Aspect
@Component
@Order(100)
public class AuditAspect {

    private static final Logger log = LoggerFactory.getLogger(AuditAspect.class);

    private final AuditService auditService;

    public AuditAspect(AuditService auditService) {
        this.auditService = auditService;
    }

    @Around("@annotation(audited)")
    public Object audit(ProceedingJoinPoint joinPoint, Audited audited) throws Throwable {
        long startedAt = System.nanoTime();
        AuditContext.init();

        try {
            Object result = joinPoint.proceed();
            record(audited, joinPoint, startedAt, "SUCCESS", null);
            return result;
        }
        catch(Throwable exception) {
            record(audited, joinPoint, startedAt, "FAILED", exception.getMessage());
            throw exception;
        }
        finally {
            AuditContext.clear();
        }
    }

    private void record(Audited audited,
                        ProceedingJoinPoint joinPoint,
                        long startedAt,
                        String resultStatus,
                        String failureMessage) {
        try {
            AuditContext.Data data = AuditContext.get();
            Organization organization = data == null ? null : data.organization;
            if(organization != null && organization.getId() == null) {
                organization = null;
            }

            String action = (data != null && data.action != null) ? data.action : audited.action();
            String resourceId = resolveResourceId(data, joinPoint);
            String details = resolveDetails(audited, data, resultStatus, failureMessage);

            auditService.record(organization, action, audited.resourceType(),
                    resourceId, startedAt, resultStatus, details);
        }
        catch(Exception exception) {
            log.warn("Could not write audit record for action {}", audited.action(), exception);
        }
    }

    private String resolveResourceId(AuditContext.Data data, ProceedingJoinPoint joinPoint) {
        if(data != null && data.resourceId != null && !data.resourceId.isEmpty()) {
            return data.resourceId;
        }
        Object[] args = joinPoint.getArgs();
        if(args != null && args.length > 0 && args[0] != null &&
                (args[0] instanceof Long || args[0] instanceof String || args[0] instanceof Integer)) {
            return args[0].toString();
        }
        return "unknown";
    }

    private String resolveDetails(Audited audited,
                                  AuditContext.Data data,
                                  String resultStatus,
                                  String failureMessage) {
        if("FAILED".equals(resultStatus)) {
            String message = failureMessage == null || failureMessage.isEmpty()
                    ? "Operation failed"
                    : failureMessage;
            return message.length() > 1900 ? message.substring(0, 1900) : message;
        }
        return (data != null && data.details != null) ? data.details : audited.details();
    }
}
