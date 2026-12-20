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

    static Map<String, Object> parse(Object value) {
        try {
            URI uri = URI.create((String) value);
            if (!("postgresql".equals(uri.getScheme()) || "postgres".equals(uri.getScheme()))
                    || !"panel-postgresql".equals(uri.getHost())
                    || !"/project_test".equals(uri.getPath())
                    || (uri.getPort() != 5432 && uri.getPort() != -1)
                    || uri.getRawFragment() != null) throw new IllegalArgumentException();
            String[] parts = uri.getRawUserInfo().split(":", 2);
            if (parts.length != 2 || !"project_test".equals(decode(parts[0])) || parts[1].isEmpty())
                throw new IllegalArgumentException();
            return Map.of(
                    "spring.datasource.url",
                    "jdbc:postgresql://panel-postgresql:5432/project_test",
                    "spring.datasource.username",
                    decode(parts[0]),
                    "spring.datasource.password",
                    decode(parts[1]));
        } catch (RuntimeException invalid) {
            // URI parsing exceptions can echo the entire connection string.
            throw new IllegalStateException("Invalid project_test DATABASE_URL");
        }
    }

    private static String decode(String raw) {
        return URLDecoder.decode(raw.replace("+", "%2B"), StandardCharsets.UTF_8);
    }
}
