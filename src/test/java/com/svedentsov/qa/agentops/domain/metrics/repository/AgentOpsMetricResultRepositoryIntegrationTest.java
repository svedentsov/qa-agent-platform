package com.svedentsov.qa.agentops.domain.metrics.repository;

import com.svedentsov.qa.testsupport.DataR2dbcSliceSupportConfig;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DataR2dbcTest
@Import(DataR2dbcSliceSupportConfig.class)
@Testcontainers(disabledWithoutDocker = true)
class AgentOpsMetricResultRepositoryIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        registry.add("spring.r2dbc.url", () ->
                "r2dbc:postgresql://%s:%d/%s".formatted(
                        postgres.getHost(),
                        postgres.getFirstMappedPort(),
                        postgres.getDatabaseName()
                ));
        registry.add("spring.r2dbc.username", postgres::getUsername);
        registry.add("spring.r2dbc.password", postgres::getPassword);
    }

    @Autowired
    private DatabaseClient databaseClient;

    @Autowired
    private AgentOpsMetricResultRepository repository;

    @BeforeEach
    void initSchema() {
        databaseClient.sql("""
                CREATE TABLE IF NOT EXISTS agentops_metric_results
                (
                    id UUID PRIMARY KEY,
                    scorecard_id UUID,
                    model_version_id UUID,
                    project_id UUID,
                    agent_name VARCHAR(255),
                    metric_code VARCHAR(120) NOT NULL,
                    metric_name VARCHAR(255),
                    group_code VARCHAR(120),
                    group_name VARCHAR(255),
                    raw_value NUMERIC(18, 6),
                    normalized_score NUMERIC(18, 6),
                    weight_percent NUMERIC(9, 4),
                    contribution NUMERIC(18, 6),
                    status VARCHAR(40),
                    hard_gate BOOLEAN NOT NULL DEFAULT FALSE,
                    collector_type VARCHAR(80),
                    source_confidence NUMERIC(6, 3),
                    missing_data_reason TEXT,
                    provenance JSONB NOT NULL DEFAULT '{}'::jsonb,
                    period_start TIMESTAMP WITH TIME ZONE,
                    period_end TIMESTAMP WITH TIME ZONE,
                    calculated_at TIMESTAMP WITH TIME ZONE NOT NULL
                )
                """).then().block();
        databaseClient.sql("DELETE FROM agentops_metric_results").then().block();
    }

    @Test
    void collectableQueriesNeverReuseScorecardDerivedOutput() {
        OffsetDateTime now = OffsetDateTime.of(
                2026,
                7,
                24,
                10,
                0,
                0,
                0,
                ZoneOffset.UTC
        );
        UUID sourceId = UUID.randomUUID();
        insert(
                sourceId,
                null,
                "p95_latency_sec",
                new BigDecimal("1.250000"),
                "telemetry",
                now.minusMinutes(2)
        );
        insert(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "p95_latency_sec",
                new BigDecimal("9.990000"),
                "telemetry",
                now
        );

        StepVerifier.create(repository.findLatestCollectable(
                        "p95_latency_sec",
                        null,
                        null,
                        null,
                        null,
                        null,
                        null
                ).next())
                .assertNext(result -> {
                    assertEquals(sourceId, result.getId());
                    assertNull(result.getScorecardId());
                    assertEquals(
                            0,
                            new BigDecimal("1.250000").compareTo(result.getRawValue())
                    );
                })
                .verifyComplete();

        StepVerifier.create(repository.findLatestCollectableByCollectorTypes(
                        "p95_latency_sec",
                        new String[]{"telemetry"},
                        null,
                        null,
                        null,
                        null,
                        null,
                        null
                ).next())
                .assertNext(result -> assertEquals(sourceId, result.getId()))
                .verifyComplete();
    }

    @ParameterizedTest(name = "{0} source collector persistence contract")
    @ValueSource(strings = {
            "audit",
            "billing",
            "business",
            "cache",
            "evaluation",
            "feedback",
            "policy",
            "rag",
            "security",
            "source_health",
            "telemetry",
            "testing",
            "tooling",
            "traceability",
            "tracing",
            "validator",
            "workflow"
    })
    void everySourceTypeHonorsIsolationIdempotencyFreshnessAvailabilityAndRunLineage(String sourceType) {
        OffsetDateTime now = OffsetDateTime.of(
                2026,
                7,
                24,
                12,
                0,
                0,
                0,
                ZoneOffset.UTC
        );
        OffsetDateTime periodStart = now.minusMinutes(5);
        OffsetDateTime periodEnd = now.plusMinutes(5);
        UUID modelVersionId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        String agentName = "contract-agent";
        String metricCode = "collector_contract_" + sourceType;
        UUID acceptedId = UUID.randomUUID();

        upsertSourceResult(
                acceptedId,
                metricCode,
                new BigDecimal("0.750000"),
                sourceType,
                modelVersionId,
                projectId,
                agentName,
                runId,
                now
        );
        upsertSourceResult(
                acceptedId,
                metricCode,
                new BigDecimal("0.800000"),
                sourceType,
                modelVersionId,
                projectId,
                agentName,
                runId,
                now.plusMinutes(1)
        );

        upsertSourceResult(
                UUID.randomUUID(),
                metricCode,
                new BigDecimal("0.100000"),
                sourceType,
                modelVersionId,
                projectId,
                agentName,
                runId,
                now.minusHours(2)
        );
        upsertSourceResult(
                UUID.randomUUID(),
                metricCode,
                new BigDecimal("0.200000"),
                sourceType,
                modelVersionId,
                UUID.randomUUID(),
                agentName,
                runId,
                now.plusMinutes(4)
        );
        upsertSourceResult(
                UUID.randomUUID(),
                metricCode,
                new BigDecimal("0.300000"),
                sourceType,
                modelVersionId,
                projectId,
                "another-agent",
                runId,
                now.plusMinutes(3)
        );
        upsertSourceResult(
                UUID.randomUUID(),
                metricCode,
                new BigDecimal("0.400000"),
                sourceType,
                modelVersionId,
                projectId,
                agentName,
                UUID.randomUUID(),
                now.plusMinutes(2)
        );
        upsertSourceResult(
                UUID.randomUUID(),
                metricCode,
                null,
                sourceType,
                modelVersionId,
                projectId,
                agentName,
                runId,
                now.plusMinutes(4)
        );

        StepVerifier.create(repository.findLatestCollectableByCollectorTypes(
                        metricCode,
                        new String[]{sourceType},
                        modelVersionId,
                        projectId,
                        agentName,
                        runId,
                        periodStart,
                        periodEnd
                ).next())
                .assertNext(result -> {
                    assertEquals(acceptedId, result.getId());
                    assertEquals(0, new BigDecimal("0.800000").compareTo(result.getRawValue()));
                    assertTrue(result.getProvenance().asString().contains(runId.toString()));
                })
                .verifyComplete();

        StepVerifier.create(repository.findLatestCollectableByCollectorTypes(
                        metricCode,
                        new String[]{sourceType + "_unavailable"},
                        modelVersionId,
                        projectId,
                        agentName,
                        runId,
                        periodStart,
                        periodEnd
                ))
                .verifyComplete();

        Long acceptedRows = databaseClient.sql("""
                        SELECT COUNT(*)
                        FROM agentops_metric_results
                        WHERE id = :id
                        """)
                .bind("id", acceptedId)
                .map((row, metadata) -> row.get(0, Long.class))
                .one()
                .block();
        assertEquals(1L, acceptedRows);
    }

    private void insert(
            UUID id,
            UUID scorecardId,
            String metricCode,
            BigDecimal rawValue,
            String collectorType,
            OffsetDateTime calculatedAt
    ) {
        DatabaseClient.GenericExecuteSpec insert = databaseClient.sql("""
                        INSERT INTO agentops_metric_results
                            (id, scorecard_id, metric_code, raw_value, collector_type, calculated_at)
                        VALUES
                            (:id, :scorecardId, :metricCode, :rawValue, :collectorType, :calculatedAt)
                        """)
                .bind("id", id)
                .bind("metricCode", metricCode)
                .bind("rawValue", rawValue)
                .bind("collectorType", collectorType)
                .bind("calculatedAt", calculatedAt);
        insert = scorecardId == null
                ? insert.bindNull("scorecardId", UUID.class)
                : insert.bind("scorecardId", scorecardId);
        insert.then().block();
    }

    private void upsertSourceResult(
            UUID id,
            String metricCode,
            BigDecimal rawValue,
            String collectorType,
            UUID modelVersionId,
            UUID projectId,
            String agentName,
            UUID runId,
            OffsetDateTime calculatedAt
    ) {
        DatabaseClient.GenericExecuteSpec upsert = databaseClient.sql("""
                        INSERT INTO agentops_metric_results
                            (
                                id,
                                metric_code,
                                raw_value,
                                collector_type,
                                model_version_id,
                                project_id,
                                agent_name,
                                provenance,
                                calculated_at
                            )
                        VALUES
                            (
                                :id,
                                :metricCode,
                                :rawValue,
                                :collectorType,
                                :modelVersionId,
                                :projectId,
                                :agentName,
                                :provenance,
                                :calculatedAt
                            )
                        ON CONFLICT (id) DO UPDATE SET
                            raw_value = EXCLUDED.raw_value,
                            calculated_at = EXCLUDED.calculated_at,
                            provenance = EXCLUDED.provenance
                        """)
                .bind("id", id)
                .bind("metricCode", metricCode)
                .bind("collectorType", collectorType)
                .bind("modelVersionId", modelVersionId)
                .bind("projectId", projectId)
                .bind("agentName", agentName)
                .bind("provenance", Json.of("{\"runId\":\"" + runId + "\"}"))
                .bind("calculatedAt", calculatedAt);
        upsert = rawValue == null
                ? upsert.bindNull("rawValue", BigDecimal.class)
                : upsert.bind("rawValue", rawValue);
        upsert.then().block();
    }

}
