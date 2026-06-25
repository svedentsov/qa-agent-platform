package com.svedentsov.qa.agentops.domain.metrics.repository;

import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsDashboardSnapshot;
import com.svedentsov.qa.testsupport.DataR2dbcSliceSupportConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.data.r2dbc.DataR2dbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

@DataR2dbcTest
@Import(DataR2dbcSliceSupportConfig.class)
@Testcontainers(disabledWithoutDocker = true)
class AgentOpsDashboardSnapshotRepositoryIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        registry.add("spring.r2dbc.url", () ->
                "r2dbc:postgresql://%s:%d/%s".formatted(
                        postgres.getHost(), postgres.getFirstMappedPort(), postgres.getDatabaseName()));
        registry.add("spring.r2dbc.username", postgres::getUsername);
        registry.add("spring.r2dbc.password", postgres::getPassword);
    }

    @Autowired
    private DatabaseClient databaseClient;

    @Autowired
    private AgentOpsDashboardSnapshotRepository repository;

    @BeforeEach
    void initSchema() {
        String ddl = """
                CREATE TABLE IF NOT EXISTS agentops_dashboard_snapshots
                (
                    id UUID PRIMARY KEY,
                    dashboard_type VARCHAR(100) NOT NULL,
                    period_start TIMESTAMP WITH TIME ZONE NOT NULL,
                    period_end TIMESTAMP WITH TIME ZONE NOT NULL,
                    project_id UUID,
                    granularity VARCHAR(512) NOT NULL,
                    payload_json JSONB NOT NULL,
                    generated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
                    expires_at TIMESTAMP WITH TIME ZONE
                );
                """;
        databaseClient.sql(ddl).then().block();
        databaseClient.sql("DELETE FROM agentops_dashboard_snapshots").then().block();
    }

    @Test
    void shouldFindActualSnapshot() {
        OffsetDateTime start = OffsetDateTime.of(2026, 4, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        OffsetDateTime end = OffsetDateTime.of(2026, 4, 8, 0, 0, 0, 0, ZoneOffset.UTC);
        UUID projectId = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");

        AgentOpsDashboardSnapshot snapshot = AgentOpsDashboardSnapshot.builder()
                .id(UUID.randomUUID())
                .dashboardType("cost-performance")
                .periodStart(start)
                .periodEnd(end)
                .projectId(projectId)
                .granularity("day")
                .payloadJson("{\"ok\":true}")
                .generatedAt(OffsetDateTime.now(ZoneOffset.UTC))
                .expiresAt(OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(5))
                .build();

        StepVerifier.create(insert(snapshot))
                .verifyComplete();

        StepVerifier.create(repository.findActualSnapshot("cost-performance", start, end, "day", projectId))
                .assertNext(found -> {
                    org.junit.jupiter.api.Assertions.assertEquals(projectId, found.getProjectId());
                    org.junit.jupiter.api.Assertions.assertEquals("{\"ok\": true}", found.getPayloadJson());
                })
                .verifyComplete();
    }

    @Test
    void shouldDeleteExpiredSnapshots() {
        OffsetDateTime start = OffsetDateTime.of(2026, 4, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        OffsetDateTime end = OffsetDateTime.of(2026, 4, 8, 0, 0, 0, 0, ZoneOffset.UTC);

        AgentOpsDashboardSnapshot expired = AgentOpsDashboardSnapshot.builder()
                .id(UUID.randomUUID())
                .dashboardType("cost-performance")
                .periodStart(start)
                .periodEnd(end)
                .projectId(null)
                .granularity("day")
                .payloadJson("{\"expired\":true}")
                .generatedAt(OffsetDateTime.now(ZoneOffset.UTC).minusHours(1))
                .expiresAt(OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(1))
                .build();

        StepVerifier.create(insert(expired))
                .verifyComplete();

        StepVerifier.create(repository.deleteExpired(OffsetDateTime.now(ZoneOffset.UTC)))
                .expectNextMatches(deleted -> deleted >= 1)
                .verifyComplete();
    }

    private reactor.core.publisher.Mono<Void> insert(AgentOpsDashboardSnapshot snapshot) {
        return repository.insertSnapshot(
                snapshot.getId(),
                snapshot.getDashboardType(),
                snapshot.getPeriodStart(),
                snapshot.getPeriodEnd(),
                snapshot.getProjectId(),
                snapshot.getGranularity(),
                snapshot.getPayloadJson(),
                snapshot.getGeneratedAt(),
                snapshot.getExpiresAt()
        );
    }
}
