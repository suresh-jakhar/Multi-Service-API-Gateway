package io.api.management.service.Service;

import io.api.management.service.Entity.ControlPlaneAuditRecord;
import io.api.management.service.Entity.Organization;
import io.api.management.service.Repository.ControlPlaneAuditRecordRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.LocalDateTime;

@Service
public class AuditService {

    private final ControlPlaneAuditRecordRepository auditRecordRepository;

    public AuditService(ControlPlaneAuditRecordRepository auditRecordRepository) {
        this.auditRecordRepository = auditRecordRepository;
    }

    public void record(Organization organization, String action,
            String resourceType, String resourceId,
            long startedAt, String result, String details) {

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        String actor = authentication == null ? "system" : authentication.getName();

        ControlPlaneAuditRecord record = new ControlPlaneAuditRecord();
        record.setOrganization(organization);
        record.setActor(actor);
        record.setAction(action);
        record.setResourceType(resourceType);
        record.setResourceId(resourceId);
        record.setCorrelationId(getCorrelationId());
        record.setDurationMs((System.nanoTime() - startedAt) / 1000000);
        record.setResult(result);
        record.setDetails(details);
        record.setCreatedAt(LocalDateTime.now());

        auditRecordRepository.save(record);
    }

    private String getCorrelationId() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes)) {
            return null;
        }

        HttpServletRequest request = ((ServletRequestAttributes) RequestContextHolder.getRequestAttributes())
                .getRequest();
        Object attribute = request.getAttribute("X-Correlation-ID");
        if(attribute instanceof String) {
            return (String) attribute;
        }
        return request.getHeader("X-Correlation-ID");
    }
}