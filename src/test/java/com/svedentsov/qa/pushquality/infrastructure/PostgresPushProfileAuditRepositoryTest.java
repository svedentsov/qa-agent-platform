package com.svedentsov.qa.pushquality.infrastructure;

import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.DriverManager;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PostgresPushProfileAuditRepositoryTest {
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    private static final UUID PROJECT = new UUID(0, 1);
    private static final UUID FAMILY = new UUID(0, 2);
    private static PostgresPushProfileAuditRepository repository;

    @BeforeAll
    static void prepare() throws Exception {
        POSTGRES.start();
        try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             var statement = connection.createStatement()) {
            statement.execute("""
                CREATE TABLE push_evaluation_profiles (id uuid, project_id uuid, version int, status text);
                CREATE TABLE push_evaluation_profile_version_bindings (
                    profile_id uuid, project_id uuid, profile_family_id uuid, availability_status text);
                CREATE TABLE test_runs (id uuid, project_id uuid, profile_id uuid, profile_version int,
                    preflight_summary_json jsonb, status text, started_at timestamptz, created_at timestamptz,
                    audit_api_version text, purpose text, deleted_at timestamptz);
                CREATE VIEW push_quality_product_runs_v1_api AS
                    SELECT * FROM test_runs WHERE purpose = 'PRODUCT' AND deleted_at IS NULL;
                """);
            for (int version = 1; version <= 2; version++) {
                String status = version == 1 ? "RETIRED" : "PUBLISHED";
                statement.execute("INSERT INTO push_evaluation_profiles VALUES ('" + new UUID(0, 10 + version)
                    + "','" + PROJECT + "'," + version + ",'" + status + "')");
                statement.execute("INSERT INTO push_evaluation_profile_version_bindings VALUES ('" + new UUID(0, 10 + version)
                    + "','" + PROJECT + "','" + FAMILY + "','" + status + "')");
            }
            // Two exact versions and duplicate filenames are separate audit runs, not deduplicated files.
            for (int id = 1; id <= 8; id++) {
                int version = id == 1 ? 1 : 2;
                String started = id == 3 ? "NULL" : "'2026-09-22T10:00:00Z'";
                String status = id == 3 ? "UPLOADED" : "COMPLETED";
                String purpose = id == 4 ? "GOLDEN" : "PRODUCT";
                String deleted = id == 5 ? "now()" : "NULL";
                String api = id == 6 ? "V2" : "V1";
                UUID project = id == 7 ? new UUID(0, 9) : PROJECT;
                int pinnedVersion = id == 8 ? 99 : version;
                statement.execute("INSERT INTO test_runs VALUES ('" + new UUID(0, 100 + id) + "','" + project
                    + "','" + new UUID(0, 10 + version) + "'," + pinnedVersion
                    + ",'{\"sourceFilename\":\"synthetic.csv\"}', '" + status + "'," + started
                    + ",'2026-09-22T10:00:00Z','" + api + "','" + purpose + "'," + deleted + ")");
            }
        }
        var factory = ConnectionFactories.get("r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
            + POSTGRES.getPassword() + "@" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432)
            + "/" + POSTGRES.getDatabaseName());
        // Production exception translation uses class-based Spring proxies for repositories.
        var proxyFactory = new ProxyFactory(new PostgresPushProfileAuditRepository(DatabaseClient.create(factory)));
        proxyFactory.setProxyTargetClass(true);
        repository = (PostgresPushProfileAuditRepository) proxyFactory.getProxy();
    }

    @AfterAll
    static void stop() { POSTGRES.stop(); }

    @Test
    void supportsProductionClassBasedProxying() {
        assertThat(AopUtils.isCglibProxy(repository)).isTrue();
    }

    @Test
    void includesAllUsedVersionsAndFiltersUnstartedHiddenForeignAndMismatchedRuns() {
        var result = repository.list(PROJECT, FAMILY, 0, 20).block(Duration.ofSeconds(10));
        assertThat(result.totalItems()).isEqualTo(2);
        assertThat(result.totalPages()).isEqualTo(1);
        assertThat(result.items()).extracting(item -> item.profileVersion()).containsExactly(2, 1);
        assertThat(result.items()).extracting(item -> item.sourceFilename()).containsOnly("synthetic.csv");
    }

    @Test
    void stablePaginationKeepsCountsBeyondLastPage() {
        var first = repository.list(PROJECT, FAMILY, 0, 1).block(Duration.ofSeconds(10));
        var second = repository.list(PROJECT, FAMILY, 1, 1).block(Duration.ofSeconds(10));
        var beyond = repository.list(PROJECT, FAMILY, 2, 1).block(Duration.ofSeconds(10));
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(first.items().getFirst().runId()).isNotEqualTo(second.items().getFirst().runId());
        assertThat(beyond.items()).isEmpty();
        assertThat(beyond.totalItems()).isEqualTo(2);
    }

    @Test
    void unusedFamilyAndOtherProjectReturnEmptyPages() {
        assertThat(repository.list(PROJECT, new UUID(0, 999), 0, 20).block(Duration.ofSeconds(10)).items()).isEmpty();
        assertThat(repository.list(new UUID(0, 999), FAMILY, 0, 20).block(Duration.ofSeconds(10)).totalItems()).isZero();
    }
}
