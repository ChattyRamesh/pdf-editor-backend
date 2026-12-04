package com.pdfutility.backend.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class DatabaseConfigTest {
    @Test
    void convertsNeonPostgresUriToJdbcWithoutExposingCredentialsInUrl() {
        DatabaseConfig.ConnectionDetails details = DatabaseConfig.parsePostgresUri(
                "postgresql://neon_user:p%40ss%2Bword@db.example.test/neondb"
                        + "?sslmode=require&channel_binding=require");

        assertEquals("jdbc:postgresql://db.example.test/neondb?sslmode=require&channelBinding=require",
                details.jdbcUrl());
        assertEquals("neon_user", details.username());
        assertEquals("p@ss+word", details.password());
    }

    @Test
    void requiresTlsForPostgresConnectionUris() {
        assertThrows(IllegalArgumentException.class,
                () -> DatabaseConfig.parsePostgresUri("postgresql://user:password@db.example.test/neondb?sslmode=disable"));
    }
}
