package com.svedentsov.qa.shared.config;

import java.net.URI;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import javax.sql.DataSource;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.boot.actuate.info.Info;
import org.springframework.boot.actuate.info.InfoContributor;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Fails a deliberately isolated runtime before it can serve requests against an
 * unexpected database and publishes a non-secret identity through Actuator.
 */
@Component("runtimeIsolation")
public final class RuntimeIsolationHealthIndicator
        implements HealthIndicator, InfoContributor, ApplicationRunner, Ordered {

    static final String DEFAULT_DATABASE_NAME = "ragdb";

    private static final List<String> DATABASE_URL_PROPERTIES = List.of(
            "spring.r2dbc.url",
            "spring.datasource.url",
            "spring.flyway.url",
            "app.audit.query.database.url",
            "app.audit.retention.database.url"
    );

    private final DataSource dataSource;
    private final Environment environment;
    private volatile RuntimeSnapshot lastSnapshot;

    public RuntimeIsolationHealthIndicator(DataSource dataSource, Environment environment) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
        this.environment = Objects.requireNonNull(environment, "environment");
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 50;
    }

    @Override
    public void run(ApplicationArguments args) {
        RuntimeSnapshot snapshot = probe();
        lastSnapshot = snapshot;
        List<String> errors = validationErrors(snapshot);
        if (isIsolationRequired() && !errors.isEmpty()) {
            throw new IllegalStateException("Runtime isolation preflight failed: " + String.join("; ", errors));
        }
    }

    @Override
    public Health health() {
        try {
            RuntimeSnapshot snapshot = probe();
            lastSnapshot = snapshot;
            List<String> errors = validationErrors(snapshot);
            Health.Builder builder = isIsolationRequired() && !errors.isEmpty() ? Health.down() : Health.up();
            return builder
                    .withDetails(snapshot.asDetails())
                    .withDetail("isolationRequired", isIsolationRequired())
                    .withDetail("validationErrors", errors)
                    .build();
        } catch (Exception exception) {
            return Health.down(exception)
                    .withDetail("instanceId", instanceId())
                    .withDetail("sourceRef", sourceRef())
                    .withDetail("expectedDatabase", expectedDatabase())
                    .withDetail("isolationRequired", isIsolationRequired())
                    .build();
        }
    }

    @Override
    public void contribute(Info.Builder builder) {
        RuntimeSnapshot snapshot = lastSnapshot;
        if (snapshot == null) {
            snapshot = probe();
            lastSnapshot = snapshot;
        }
        builder.withDetail("runtime", snapshot.asDetails());
    }

    RuntimeSnapshot probe() {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("select current_database()")) {
            if (!resultSet.next()) {
                throw new IllegalStateException("current_database() returned no rows");
            }
            Map<String, DatabaseEndpoint> configuredEndpoints =
                    new LinkedHashMap<>();
            for (String property : DATABASE_URL_PROPERTIES) {
                configuredEndpoints.put(
                        property,
                        databaseEndpoint(environment.getProperty(property))
                );
            }
            return new RuntimeSnapshot(
                    instanceId(),
                    sourceRef(),
                    expectedDatabase(),
                    expectedDatabaseHost(),
                    expectedDatabasePort(),
                    resultSet.getString(1),
                    environment.getProperty("server.port", "8080"),
                    configuredEndpoints
            );
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to inspect runtime database identity", exception);
        }
    }

    List<String> validationErrors(RuntimeSnapshot snapshot) {
        if (!isIsolationRequired()) {
            return List.of();
        }
        return Stream.of(
                        !StringUtils.hasText(snapshot.instanceId()) ? "APP_INSTANCE_ID is required" : null,
                        !StringUtils.hasText(snapshot.sourceRef()) ? "APP_SOURCE_REF is required" : null,
                        !StringUtils.hasText(snapshot.expectedDatabase()) ? "APP_EXPECTED_DATABASE_NAME is required" : null,
                        !StringUtils.hasText(snapshot.expectedDatabaseHost())
                                ? "APP_EXPECTED_DATABASE_HOST is required" : null,
                        snapshot.expectedDatabasePort() < 1
                                || snapshot.expectedDatabasePort() > 65535
                                ? "APP_EXPECTED_DATABASE_PORT is invalid" : null,
                        DEFAULT_DATABASE_NAME.equals(snapshot.expectedDatabase())
                                ? "the primary database name ragdb is forbidden" : null,
                        isLoopback(snapshot.expectedDatabaseHost())
                                ? "a loopback database host is forbidden" : null,
                        "8080".equals(snapshot.serverPort()) ? "the primary backend port 8080 is forbidden" : null,
                        !Objects.equals(snapshot.expectedDatabase(), snapshot.actualDatabase())
                                ? "actual database does not match APP_EXPECTED_DATABASE_NAME" : null,
                        snapshot.configuredEndpoints().values().stream()
                                .anyMatch(endpoint -> !snapshot.matches(endpoint))
                                ? "one or more runtime/migration/audit URLs target another PostgreSQL endpoint" : null
                )
                .filter(Objects::nonNull)
                .toList();
    }

    private boolean isIsolationRequired() {
        return environment.getProperty("APP_RUNTIME_ISOLATION_REQUIRED", Boolean.class, false);
    }

    private String instanceId() {
        return environment.getProperty("APP_INSTANCE_ID", "default").trim();
    }

    private String sourceRef() {
        return environment.getProperty("APP_SOURCE_REF", "unknown").trim();
    }

    private String expectedDatabase() {
        return environment.getProperty("APP_EXPECTED_DATABASE_NAME", "").trim();
    }

    private String expectedDatabaseHost() {
        return environment.getProperty("APP_EXPECTED_DATABASE_HOST", "").trim();
    }

    private int expectedDatabasePort() {
        return environment.getProperty(
                "APP_EXPECTED_DATABASE_PORT",
                Integer.class,
                -1
        );
    }

    static String databaseName(String databaseUrl) {
        return databaseEndpoint(databaseUrl).database();
    }

    static DatabaseEndpoint databaseEndpoint(String databaseUrl) {
        if (!StringUtils.hasText(databaseUrl)) {
            return DatabaseEndpoint.missing();
        }
        String normalized = databaseUrl.trim();
        if (normalized.startsWith("jdbc:")) {
            normalized = normalized.substring("jdbc:".length());
        } else if (normalized.startsWith("r2dbc:")) {
            normalized = normalized.substring("r2dbc:".length());
        }
        try {
            URI uri = URI.create(normalized);
            String path = uri.getPath();
            String database = path == null || path.length() < 2
                    ? ""
                    : path.substring(1);
            int port = uri.getPort() < 0 ? 5432 : uri.getPort();
            return new DatabaseEndpoint(uri.getHost(), port, database);
        } catch (IllegalArgumentException exception) {
            return DatabaseEndpoint.missing();
        }
    }

    private static boolean isLoopback(String host) {
        return host != null && switch (host.toLowerCase(java.util.Locale.ROOT)) {
            case "localhost", "127.0.0.1", "::1" -> true;
            default -> false;
        };
    }

    record RuntimeSnapshot(
            String instanceId,
            String sourceRef,
            String expectedDatabase,
            String expectedDatabaseHost,
            int expectedDatabasePort,
            String actualDatabase,
            String serverPort,
            Map<String, DatabaseEndpoint> configuredEndpoints
    ) {
        RuntimeSnapshot {
            configuredEndpoints = Map.copyOf(configuredEndpoints);
        }

        boolean matches(DatabaseEndpoint endpoint) {
            return endpoint != null
                    && expectedDatabaseHost.equalsIgnoreCase(endpoint.host())
                    && expectedDatabasePort == endpoint.port()
                    && expectedDatabase.equals(endpoint.database());
        }

        Map<String, Object> asDetails() {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("instanceId", instanceId);
            details.put("sourceRef", sourceRef);
            details.put("expectedDatabase", expectedDatabase);
            details.put("expectedDatabaseHost", expectedDatabaseHost);
            details.put("expectedDatabasePort", expectedDatabasePort);
            details.put("actualDatabase", actualDatabase);
            details.put("serverPort", serverPort);
            details.put("configuredDatabaseEndpoints", configuredEndpoints);
            return details;
        }
    }

    record DatabaseEndpoint(String host, int port, String database) {
        DatabaseEndpoint {
            host = host == null ? "" : host.trim();
            database = database == null ? "" : database.trim();
        }

        static DatabaseEndpoint missing() {
            return new DatabaseEndpoint("", -1, "");
        }
    }
}
