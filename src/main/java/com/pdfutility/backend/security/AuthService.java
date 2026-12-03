package com.pdfutility.backend.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AuthService {
    private static final long REFRESH_TOKEN_DAYS = 30;
    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final SecureRandom secureRandom = new SecureRandom();

    public AuthService(UserRepository users, RefreshTokenRepository refreshTokens,
                       PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @Transactional
    public Map<String, Object> register(String username, String email, String password) {
        String normalizedUsername = username.trim();
        String normalizedEmail = email.trim().toLowerCase(java.util.Locale.ROOT);
        if (users.existsByUsernameIgnoreCase(normalizedUsername)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Username is already registered.");
        }
        if (users.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Email is already registered.");
        }
        UserEntity user = users.save(new UserEntity(UUID.randomUUID().toString(), normalizedUsername, normalizedEmail,
                passwordEncoder.encode(password), "USER", Instant.now()));
        return issueTokens(user);
    }

    @Transactional
    public Map<String, Object> login(String username, String password) {
        UserEntity user = users.findByUsernameIgnoreCase(username.trim())
                .orElseThrow(this::invalidCredentials);
        if (!passwordEncoder.matches(password, user.getPassword())) {
            throw invalidCredentials();
        }
        return issueTokens(user);
    }

    @Transactional
    public Map<String, Object> refresh(String token) {
        String hash = hash(token);
        RefreshTokenEntity refreshToken = refreshTokens.findById(hash)
                .orElseThrow(this::invalidRefreshToken);
        if (refreshToken.getExpiresAt().isBefore(Instant.now())) {
            refreshTokens.delete(refreshToken);
            throw invalidRefreshToken();
        }
        UserEntity user = users.findById(refreshToken.getUserId())
                .orElseThrow(this::invalidRefreshToken);
        refreshTokens.delete(refreshToken);
        return issueTokens(user);
    }

    @Transactional
    public void logout(String token) {
        refreshTokens.deleteById(hash(token));
    }

    private Map<String, Object> issueTokens(UserEntity user) {
        byte[] random = new byte[48];
        secureRandom.nextBytes(random);
        String refreshToken = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
        refreshTokens.save(new RefreshTokenEntity(hash(refreshToken), user.getId(),
                Instant.now().plusSeconds(REFRESH_TOKEN_DAYS * 24 * 60 * 60)));
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("accessToken", jwtService.issueAccessToken(user));
        response.put("refreshToken", refreshToken);
        response.put("tokenType", "Bearer");
        response.put("expiresIn", jwtService.accessTokenLifetimeSeconds());
        response.put("user", Map.of(
                "id", user.getId(),
                "username", user.getUsername(),
                "email", user.getEmail(),
                "role", user.getRole()));
        return response;
    }

    private String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available.", exception);
        }
    }

    private ResponseStatusException invalidCredentials() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username or password.");
    }

    private ResponseStatusException invalidRefreshToken() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid or expired refresh token.");
    }
}
