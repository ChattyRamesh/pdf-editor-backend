package com.pdfutility.backend.config;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.sql.DataSource;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration
public class DatabaseConfig {
    @Bean
    DataSource dataSource(Environment environment) {
        String databaseUrl = environment.getProperty("DATABASE_URL", "").trim();
        String url = environment.getProperty("spring.datasource.url");
        String username = environment.getProperty("spring.datasource.username", "sa");
        String password = environment.getProperty("spring.datasource.password", "");

        if (!databaseUrl.isEmpty()) {
            ConnectionDetails details = parsePostgresUri(databaseUrl);
            url = details.jdbcUrl();
            username = details.username();
            password = details.password();
        }

        return DataSourceBuilder.create()
                .url(url)
                .username(username)
                .password(password)
                .build();
    }

    static ConnectionDetails parsePostgresUri(String connectionUri) {
        try {
            URI uri = new URI(connectionUri);
            String scheme = uri.getScheme();
            if (!"postgresql".equalsIgnoreCase(scheme) && !"postgres".equalsIgnoreCase(scheme)) {
                throw invalidConnectionUri();
            }
            String authority = uri.getRawAuthority();
            String userInfo = uri.getRawUserInfo();
            String path = uri.getRawPath();
            if (authority == null || userInfo == null || uri.getHost() == null
                    || uri.getRawFragment() != null || path == null || path.length() < 2) {
                throw invalidConnectionUri();
            }
            int separator = userInfo.indexOf(':');
            if (separator <= 0 || separator == userInfo.length() - 1) {
                throw invalidConnectionUri();
            }
            String username = decode(userInfo.substring(0, separator));
            String password = decode(userInfo.substring(separator + 1));
            String hostAuthority = authority.substring(authority.lastIndexOf('@') + 1);
            List<String> queryParameters = new ArrayList<>();
            boolean hasSslMode = false;
            String rawQuery = uri.getRawQuery();
            if (rawQuery != null && !rawQuery.isBlank()) {
                for (String parameter : rawQuery.split("&")) {
                    if (parameter.isBlank()) {
                        continue;
                    }
                    int equals = parameter.indexOf('=');
                    String rawName = equals < 0 ? parameter : parameter.substring(0, equals);
                    String name = decode(rawName);
                    String value = equals < 0 ? "" : parameter.substring(equals + 1);
                    if ("sslmode".equalsIgnoreCase(name)) {
                        hasSslMode = true;
                        String sslMode = decode(value).toLowerCase(Locale.ROOT);
                        if (!List.of("require", "verify-ca", "verify-full").contains(sslMode)) {
                            throw invalidConnectionUri();
                        }
                    }
                    if ("channel_binding".equalsIgnoreCase(name)) {
                        name = "channelBinding";
                    }
                    queryParameters.add(name + (equals < 0 ? "" : "=" + value));
                }
            }
            if (!hasSslMode) {
                queryParameters.add("sslmode=require");
            }
            String jdbcUrl = "jdbc:postgresql://" + hostAuthority + path + "?"
                    + String.join("&", queryParameters);
            return new ConnectionDetails(jdbcUrl, username, password);
        } catch (IllegalArgumentException | java.net.URISyntaxException exception) {
            throw invalidConnectionUri();
        }
    }

    private static String decode(String value) {
        return URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8);
    }

    private static IllegalArgumentException invalidConnectionUri() {
        return new IllegalArgumentException(
                "DATABASE_URL must be a valid PostgreSQL URI with SSL enabled and encoded credentials.");
    }

    record ConnectionDetails(String jdbcUrl, String username, String password) {
    }
}
