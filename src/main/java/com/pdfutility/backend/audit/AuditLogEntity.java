package com.pdfutility.backend.audit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "audit_log")
public class AuditLogEntity {
    @Id
    private String id;

    @Column(name = "document_id", length = 36)
    private String documentId;

    @Column(name = "user_id", length = 36)
    private String userId;

    @Column(nullable = false, length = 200)
    private String action;

    @Lob
    private String details;

    @Column(nullable = false)
    private Instant createdAt;

    protected AuditLogEntity() {
    }

    public AuditLogEntity(String id, String documentId, String userId, String action,
                          String details, Instant createdAt) {
        this.id = id;
        this.documentId = documentId;
        this.userId = userId;
        this.action = action;
        this.details = details;
        this.createdAt = createdAt;
    }
}
