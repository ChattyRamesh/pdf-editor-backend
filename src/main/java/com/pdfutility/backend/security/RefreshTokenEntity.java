package com.pdfutility.backend.security;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "refresh_tokens")
public class RefreshTokenEntity {
    @Id
    @Column(length = 64)
    private String tokenHash;

    @Column(nullable = false, length = 36)
    private String userId;

    @Column(nullable = false)
    private Instant expiresAt;

    protected RefreshTokenEntity() {
    }

    public RefreshTokenEntity(String tokenHash, String userId, Instant expiresAt) {
        this.tokenHash = tokenHash;
        this.userId = userId;
        this.expiresAt = expiresAt;
    }

    public String getTokenHash() { return tokenHash; }
    public String getUserId() { return userId; }
    public Instant getExpiresAt() { return expiresAt; }
}
