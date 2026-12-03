package com.pdfutility.backend.audit;

import java.time.Instant;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

@Service
public class AuditLogService {
    private final AuditLogRepository logs;

    public AuditLogService(AuditLogRepository logs) {
        this.logs = logs;
    }

    public void record(String documentId, String action, String details) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        String userId = authentication != null && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof String principal ? principal : null;
        logs.save(new AuditLogEntity(UUID.randomUUID().toString(), documentId, userId,
                action, details, Instant.now()));
    }
}
