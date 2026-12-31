package com.wangchen.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Keep test credentials out of JDBC URLs, Compose interpolation and exception messages. */
public final class ProjectTestDataSource implements EnvironmentPostProcessor {
    @Override
    public void postProcessEnvironment(ConfigurableEnvironment env, SpringApplication application) {
        if (!env.getProperty("WANGCHEN_PROJECT_TEST", Boolean.class, false)) return;
        var properties = parse(env.getSystemEnvironment().get("DATABASE_URL"));
        env.getPropertySources()
                .addFirst(new MapPropertySource("projectTestDataSource", properties));
    }

    private static final String ALLOWED_HOST = "panel-pg";
    private static final java.util.regex.Pattern SAFE_IDENTIFIER =
            java.util.regex.Pattern.compile("[a-z][a-z0-9_-]{1,62}");

    static Map<String, Object> parse(Object value) {
        try {
            URI uri = URI.create((String) value);
            String path = uri.getPath();
            if (!("postgresql".equals(uri.getScheme()) || "postgres".equals(uri.getScheme()))
                    || !ALLOWED_HOST.equals(uri.getHost())
                    || path == null
                    || !path.startsWith("/")
                    || (uri.getPort() != 5432 && uri.getPort() != -1)
                    || uri.getRawFragment() != null) throw new IllegalArgumentException();
            String database = path.substring(1);
            if (!SAFE_IDENTIFIER.matcher(database).matches()
                    || "project_test".equals(database)
                    || "postgres".equals(database)) throw new IllegalArgumentException();
            String[] parts = uri.getRawUserInfo().split(":", 2);
            if (parts.length != 2) throw new IllegalArgumentException();
            String username = decode(parts[0]);
            String password = decode(parts[1]);
            if (!SAFE_IDENTIFIER.matcher(username).matches()
                    || "project_test".equals(username)
                    || password.isEmpty()) throw new IllegalArgumentException();
            return Map.of(
                    "spring.datasource.url",
                    "jdbc:postgresql://" + ALLOWED_HOST + ":5432/" + database,
                    "spring.datasource.username",
                    username,
                    "spring.datasource.password",
                    password);
        } catch (RuntimeException invalid) {
            // URI parsing exceptions can echo the entire connection string.
            throw new IllegalStateException("Invalid wangcheng-test DATABASE_URL");
        }
    }

    private static String decode(String raw) {
        return URLDecoder.decode(raw.replace("+", "%2B"), StandardCharsets.UTF_8);
    }
}
