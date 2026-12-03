package com.pdfutility.backend.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Date;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class JwtService {
    private static final long ACCESS_TOKEN_SECONDS = 15 * 60;
    private final SecretKey signingKey;

    public JwtService(@Value("${pdf.security.jwt-secret:}") String secret,
                      @Value("${pdf.security.enabled:false}") boolean securityEnabled) {
        byte[] keyBytes;
        if (secret == null || secret.isBlank()) {
            if (securityEnabled) {
                throw new IllegalArgumentException("Set JWT_SECRET before enabling PDF_SECURITY_ENABLED.");
            }
            keyBytes = new byte[32];
            new SecureRandom().nextBytes(keyBytes);
        } else {
            keyBytes = Decoders.BASE64.decode(secret);
        }
        if (keyBytes.length < 32) {
            throw new IllegalArgumentException("JWT_SECRET must decode to at least 32 bytes.");
        }
        signingKey = Keys.hmacShaKeyFor(keyBytes);
    }

    public String issueAccessToken(UserEntity user) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(user.getId())
                .claim("username", user.getUsername())
                .claim("role", user.getRole())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(ACCESS_TOKEN_SECONDS)))
                .signWith(signingKey)
                .compact();
    }

    public Claims verify(String token) {
        Jws<Claims> claims = Jwts.parser().verifyWith(signingKey).build().parseSignedClaims(token);
        return claims.getPayload();
    }

    public long accessTokenLifetimeSeconds() {
        return ACCESS_TOKEN_SECONDS;
    }
}
