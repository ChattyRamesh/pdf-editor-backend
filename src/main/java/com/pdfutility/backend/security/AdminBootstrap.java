package com.pdfutility.backend.security;

import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class AdminBootstrap implements ApplicationRunner {
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final String username;
    private final String email;
    private final String password;

    public AdminBootstrap(UserRepository users, PasswordEncoder passwordEncoder,
                          @Value("${pdf.security.admin-username:}") String username,
                          @Value("${pdf.security.admin-email:}") String email,
                          @Value("${pdf.security.admin-password:}") String password) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.username = username.trim();
        this.email = email.trim().toLowerCase(java.util.Locale.ROOT);
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (username.isBlank() && email.isBlank() && password.isBlank()) {
            return;
        }
        if (username.isBlank() || email.isBlank() || password.length() < 12 || password.length() > 72) {
            throw new IllegalStateException(
                    "Configure PDF_ADMIN_USERNAME, PDF_ADMIN_EMAIL, and a 12–72 character PDF_ADMIN_PASSWORD together.");
        }
        UserEntity existing = users.findByUsernameIgnoreCase(username).orElse(null);
        if (existing != null) {
            if (!"ADMIN".equals(existing.getRole()) || !existing.getEmail().equalsIgnoreCase(email)) {
                throw new IllegalStateException("The configured admin username already belongs to a non-admin account.");
            }
            return;
        }
        if (users.existsByEmailIgnoreCase(email)) {
            throw new IllegalStateException("The configured admin email is already registered to another account.");
        }
        users.save(new UserEntity(UUID.randomUUID().toString(), username, email,
                passwordEncoder.encode(password), "ADMIN", Instant.now()));
    }
}
