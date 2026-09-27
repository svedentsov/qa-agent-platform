package com.svedentsov.qa.shared.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import javax.sql.DataSource;

class RuntimeIsolationHealthIndicatorTest {

    @Test
    void extractsDatabaseNameFromJdbcAndR2dbcUrls() {
        assertThat(RuntimeIsolationHealthIndicator.databaseName(
                "jdbc:postgresql://postgres:5432/ragdb_push_profile_decision?sslmode=disable"))
                .isEqualTo("ragdb_push_profile_decision");
        assertThat(RuntimeIsolationHealthIndicator.databaseName(
                "r2dbc:postgresql://postgres:5432/ragdb_push_profile_decision"))
                .isEqualTo("ragdb_push_profile_decision");
        assertThat(RuntimeIsolationHealthIndicator.databaseName(" ")).isEmpty();
        assertThat(RuntimeIsolationHealthIndicator.databaseEndpoint(
                "r2dbc:postgresql://postgres:5432/ragdb_push_profile_decision"))
                .isEqualTo(new RuntimeIsolationHealthIndicator.DatabaseEndpoint(
                        "postgres",
                        5432,
                        "ragdb_push_profile_decision"
                ));
    }

    @Test
    void acceptsFullyIsolatedRuntimeIdentity() {
        MockEnvironment environment = isolatedEnvironment();
        RuntimeIsolationHealthIndicator indicator = new RuntimeIsolationHealthIndicator(
                mock(DataSource.class),
                environment
        );

        RuntimeIsolationHealthIndicator.RuntimeSnapshot snapshot = snapshot(
                "ragdb_push_profile_decision",
                "18081",
                allDatabaseEndpoints("postgres", "ragdb_push_profile_decision")
        );

        assertThat(indicator.validationErrors(snapshot)).isEmpty();
    }

    @Test
    void rejectsPrimaryPortDatabaseAndMixedConnectionUrls() {
        MockEnvironment environment = isolatedEnvironment();
        RuntimeIsolationHealthIndicator indicator = new RuntimeIsolationHealthIndicator(
                mock(DataSource.class),
                environment
        );
        Map<String, RuntimeIsolationHealthIndicator.DatabaseEndpoint> endpoints =
                allDatabaseEndpoints("postgres", "ragdb_push_profile_decision");
        endpoints.put(
                "spring.flyway.url",
                new RuntimeIsolationHealthIndicator.DatabaseEndpoint(
                        "primary-postgres",
                        5432,
                        "ragdb_push_profile_decision"
                )
        );

        RuntimeIsolationHealthIndicator.RuntimeSnapshot snapshot = snapshot(
                "ragdb",
                "8080",
                endpoints
        );

        assertThat(indicator.validationErrors(snapshot))
                .contains(
                        "the primary backend port 8080 is forbidden",
                        "actual database does not match APP_EXPECTED_DATABASE_NAME",
                        "one or more runtime/migration/audit URLs target another PostgreSQL endpoint"
                );
    }

    @Test
    void rejectsLoopbackExpectedHostAndWrongPort() {
        MockEnvironment environment = isolatedEnvironment()
                .withProperty("APP_EXPECTED_DATABASE_HOST", "127.0.0.1")
                .withProperty("APP_EXPECTED_DATABASE_PORT", "55433");
        RuntimeIsolationHealthIndicator indicator = new RuntimeIsolationHealthIndicator(
                mock(DataSource.class),
                environment
        );
        RuntimeIsolationHealthIndicator.RuntimeSnapshot snapshot =
                new RuntimeIsolationHealthIndicator.RuntimeSnapshot(
                        "push-profile-decision-policy",
                        "local-operator/push-profile-decision-policy",
                        "ragdb_push_profile_decision",
                        "127.0.0.1",
                        55433,
                        "ragdb_push_profile_decision",
                        "18081",
                        allDatabaseEndpoints("postgres", "ragdb_push_profile_decision")
                );

        assertThat(indicator.validationErrors(snapshot))
                .contains(
                        "a loopback database host is forbidden",
                        "one or more runtime/migration/audit URLs target another PostgreSQL endpoint"
                );
    }

    private static MockEnvironment isolatedEnvironment() {
        return new MockEnvironment()
                .withProperty("APP_RUNTIME_ISOLATION_REQUIRED", "true")
                .withProperty("APP_INSTANCE_ID", "push-profile-decision-policy")
                .withProperty("APP_SOURCE_REF", "local-operator/push-profile-decision-policy")
                .withProperty("APP_EXPECTED_DATABASE_NAME", "ragdb_push_profile_decision")
                .withProperty("APP_EXPECTED_DATABASE_HOST", "postgres")
                .withProperty("APP_EXPECTED_DATABASE_PORT", "5432");
    }

    private static RuntimeIsolationHealthIndicator.RuntimeSnapshot snapshot(
            String actualDatabase,
            String serverPort,
            Map<String, RuntimeIsolationHealthIndicator.DatabaseEndpoint> configuredEndpoints
    ) {
        return new RuntimeIsolationHealthIndicator.RuntimeSnapshot(
                "push-profile-decision-policy",
                "local-operator/push-profile-decision-policy",
                "ragdb_push_profile_decision",
                "postgres",
                5432,
                actualDatabase,
                serverPort,
                configuredEndpoints
        );
    }

    private static Map<String, RuntimeIsolationHealthIndicator.DatabaseEndpoint>
    allDatabaseEndpoints(String host, String database) {
        Map<String, RuntimeIsolationHealthIndicator.DatabaseEndpoint> endpoints =
                new LinkedHashMap<>();
        RuntimeIsolationHealthIndicator.DatabaseEndpoint endpoint =
                new RuntimeIsolationHealthIndicator.DatabaseEndpoint(
                        host,
                        5432,
                        database
                );
        endpoints.put("spring.r2dbc.url", endpoint);
        endpoints.put("spring.datasource.url", endpoint);
        endpoints.put("spring.flyway.url", endpoint);
        endpoints.put("app.audit.query.database.url", endpoint);
        endpoints.put("app.audit.retention.database.url", endpoint);
        return endpoints;
    }
}
