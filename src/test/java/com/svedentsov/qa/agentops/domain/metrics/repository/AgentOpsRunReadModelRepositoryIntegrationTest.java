package com.svedentsov.qa.agentops.domain.metrics.repository;

import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.infrastructure.persistence.AgentOpsRunReadModelRepositoryImpl;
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

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@DataR2dbcTest
@Import({AgentOpsRunReadModelRepositoryImpl.class, DataR2dbcSliceSupportConfig.class})
@Testcontainers(disabledWithoutDocker = true)
class AgentOpsRunReadModelRepositoryIntegrationTest {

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
    private AgentOpsRunReadModelRepository repository;

    @BeforeEach
    void initSchema() {
        String ddl = """
                CREATE TABLE IF NOT EXISTS agent_execution_history
                (
                    id UUID PRIMARY KEY,
                    agent_name VARCHAR(255) NOT NULL,
                    status VARCHAR(50) NOT NULL,
                    duration_ms BIGINT,
                    started_at TIMESTAMP WITH TIME ZONE NOT NULL,
                    project_id UUID,
                    execution_id UUID,
                    input_payload JSONB,
                    output_result JSONB
                );
                """;
        databaseClient.sql(ddl).then().block();
        databaseClient.sql("""
                CREATE TABLE IF NOT EXISTS test_cases
                (
                    id UUID PRIMARY KEY,
                    input_tokens BIGINT,
                    output_tokens BIGINT
                );
                """).then().block();
        databaseClient.sql("""
                CREATE TABLE IF NOT EXISTS agent_token_usage
                (
                    id UUID PRIMARY KEY,
                    execution_id VARCHAR(255) NOT NULL,
                    agent_id VARCHAR(255),
                    agent_name VARCHAR(255),
                    model_name VARCHAR(255),
                    prompt_tokens INTEGER,
                    completion_tokens INTEGER,
                    total_tokens INTEGER,
                    input_cost_usd DOUBLE PRECISION,
                    output_cost_usd DOUBLE PRECISION,
                    total_cost_usd DOUBLE PRECISION,
                    duration_ms INTEGER,
                    status VARCHAR(50),
                    created_at TIMESTAMP WITH TIME ZONE
                );
                """).then().block();
        databaseClient.sql("DELETE FROM agent_execution_history").then().block();
        databaseClient.sql("DELETE FROM test_cases").then().block();
        databaseClient.sql("DELETE FROM agent_token_usage").then().block();
    }

    @Test
    void shouldExtractRunsFromAlternativeJsonKeys() {
        UUID id = UUID.randomUUID();
        OffsetDateTime startedAt = OffsetDateTime.of(2026, 4, 23, 10, 30, 0, 0, ZoneOffset.UTC);

        databaseClient.sql("""
                        INSERT INTO agent_execution_history
                        (id, agent_name, status, duration_ms, started_at, project_id, input_payload, output_result)
                        VALUES (:id, :agentName, :status, :durationMs, :startedAt, :projectId, CAST(:inputPayload AS jsonb), CAST(:outputResult AS jsonb))
                        """)
                .bind("id", id)
                .bind("agentName", "Support Agent")
                .bind("status", "SUCCESS")
                .bind("durationMs", 2340L)
                .bind("startedAt", startedAt)
                .bindNull("projectId", UUID.class)
                .bind("inputPayload", "{\"agent_group\":\"L3\",\"modelName\":\"gpt-4.1\"}")
                .bind("outputResult", "{\"usage\":{\"prompt_tokens\":321,\"completion_tokens\":123},\"total_cost_usd\":0.0412,\"cost_delta_percent\":12.3}")
                .then()
                .block();

        Instant start = startedAt.minusDays(1).toInstant();
        Instant end = startedAt.plusDays(1).toInstant();

        StepVerifier.create(repository.findRuns(start, end, null, 10).collectList())
                .assertNext(rows -> {
                    assertEquals(1, rows.size());
                    AgentRunReadModel row = rows.get(0);

                    assertEquals("L3", row.agentLevel());
                    assertEquals("gpt-4.1", row.modelName());
                    assertEquals(321, row.inputTokens());
                    assertEquals(123, row.outputTokens());
                    assertEquals(444, row.totalTokens());
                    assertEquals(0.0412, row.costUsd());
                    assertEquals(12.3, row.baselineCostDeltaPercent());
                    assertNotNull(row.startedAt());
                })
                .verifyComplete();
    }

    @Test
    void shouldExtractPromotedSkillTokenUsageForRunById() {
        UUID id = UUID.randomUUID();
        OffsetDateTime startedAt = OffsetDateTime.of(2026, 4, 23, 10, 45, 0, 0, ZoneOffset.UTC);

        databaseClient.sql("""
                        INSERT INTO agent_execution_history
                        (id, agent_name, status, duration_ms, started_at, project_id, input_payload, output_result)
                        VALUES (:id, :agentName, :status, :durationMs, :startedAt, :projectId, CAST(:inputPayload AS jsonb), CAST(:outputResult AS jsonb))
                        """)
                .bind("id", id)
                .bind("agentName", "test-case-generator")
                .bind("status", "SUCCESS")
                .bind("durationMs", 9781L)
                .bind("startedAt", startedAt)
                .bindNull("projectId", UUID.class)
                .bind("inputPayload", "{}")
                .bind("outputResult", """
                        {
                          "data": {
                            "inputTokens": 321,
                            "outputTokens": 123,
                            "totalTokens": 444,
                            "modelName": "gpt-oss:20b",
                            "usage": {
                              "promptTokens": 321,
                              "completionTokens": 123,
                              "totalTokens": 444,
                              "modelName": "gpt-oss:20b"
                            }
                          },
                          "metrics": {
                            "inputTokens": 321,
                            "outputTokens": 123,
                            "totalTokens": 444
                          }
                        }
                        """)
                .then()
                .block();

        StepVerifier.create(repository.findRunById(id, null))
                .assertNext(row -> {
                    assertEquals("gpt-oss:20b", row.modelName());
                    assertEquals(321, row.inputTokens());
                    assertEquals(123, row.outputTokens());
                    assertEquals(444, row.totalTokens());
                })
                .verifyComplete();
    }

    @Test
    void shouldRespectProjectFilter() {
        UUID projectA = UUID.randomUUID();
        UUID projectB = UUID.randomUUID();
        OffsetDateTime startedAt = OffsetDateTime.of(2026, 4, 23, 10, 30, 0, 0, ZoneOffset.UTC);

        insertRun(UUID.randomUUID(), projectA, startedAt);
        insertRun(UUID.randomUUID(), projectB, startedAt.minusHours(1));

        Instant start = startedAt.minusDays(1).toInstant();
        Instant end = startedAt.plusDays(1).toInstant();

        StepVerifier.create(repository.findRuns(start, end, projectA, 10).collectList())
                .assertNext(rows -> {
                    assertEquals(1, rows.size());
                    assertEquals(projectA, rows.getFirst().projectId());
                })
                .verifyComplete();
    }

    @Test
    void shouldFallbackToTestCaseTokensFromNestedResult() {
        UUID runId = UUID.randomUUID();
        UUID testCaseA = UUID.randomUUID();
        UUID testCaseB = UUID.randomUUID();
        OffsetDateTime startedAt = OffsetDateTime.of(2026, 4, 23, 11, 0, 0, 0, ZoneOffset.UTC);

        databaseClient.sql("""
                        INSERT INTO test_cases (id, input_tokens, output_tokens)
                        VALUES (:id, :inputTokens, :outputTokens)
                        """)
                .bind("id", testCaseA)
                .bind("inputTokens", 120L)
                .bind("outputTokens", 30L)
                .then()
                .block();
        databaseClient.sql("""
                        INSERT INTO test_cases (id, input_tokens, output_tokens)
                        VALUES (:id, :inputTokens, :outputTokens)
                        """)
                .bind("id", testCaseB)
                .bind("inputTokens", 80L)
                .bind("outputTokens", 20L)
                .then()
                .block();

        databaseClient.sql("""
                        INSERT INTO agent_execution_history
                        (id, agent_name, status, duration_ms, started_at, project_id, input_payload, output_result)
                        VALUES (:id, :agentName, :status, :durationMs, :startedAt, :projectId, CAST(:inputPayload AS jsonb), CAST(:outputResult AS jsonb))
                        """)
                .bind("id", runId)
                .bind("agentName", "test-draft")
                .bind("status", "SUCCESS")
                .bind("durationMs", 1200L)
                .bind("startedAt", startedAt)
                .bindNull("projectId", UUID.class)
                .bind("inputPayload", "{\"projectId\":\"52e345d1-0d7a-4d93-bcf2-798b22733668\"}")
                .bind("outputResult", """
                        {"data":{"results":{"test-case-draft":{"skillResult":{"data":{"testCaseIds":["%s","%s"]}}}}}}
                        """.formatted(testCaseA, testCaseB))
                .then()
                .block();

        Instant start = startedAt.minusDays(1).toInstant();
        Instant end = startedAt.plusDays(1).toInstant();

        StepVerifier.create(repository.findRuns(start, end, null, 10).collectList())
                .assertNext(rows -> {
                    assertEquals(1, rows.size());
                    AgentRunReadModel row = rows.get(0);
                    assertEquals(200, row.inputTokens());
                    assertEquals(50, row.outputTokens());
                    assertEquals(250, row.totalTokens());
                })
                .verifyComplete();
    }

    @Test
    void shouldFallbackToAgentTokenUsageWhenOutputResultHasNoTokenFields() {
        UUID runId = UUID.randomUUID();
        UUID pipelineExecutionId = UUID.randomUUID();
        OffsetDateTime startedAt = OffsetDateTime.of(2026, 4, 23, 12, 0, 0, 0, ZoneOffset.UTC);

        databaseClient.sql("""
                        INSERT INTO agent_execution_history
                        (id, agent_name, status, duration_ms, started_at, project_id, execution_id, input_payload, output_result)
                        VALUES (:id, :agentName, :status, :durationMs, :startedAt, :projectId, :executionId, CAST(:inputPayload AS jsonb), CAST(:outputResult AS jsonb))
                        """)
                .bind("id", runId)
                .bind("agentName", "test-draft")
                .bind("status", "SUCCESS")
                .bind("durationMs", 1800L)
                .bind("startedAt", startedAt)
                .bindNull("projectId", UUID.class)
                .bind("executionId", pipelineExecutionId)
                .bind("inputPayload", "{\"model\":\"gpt-oss:20b\"}")
                .bind("outputResult", "{\"data\":{\"ok\":true}}")
                .then()
                .block();

        databaseClient.sql("""
                        INSERT INTO agent_token_usage
                        (id, execution_id, agent_id, agent_name, model_name, prompt_tokens, completion_tokens, total_tokens, input_cost_usd, output_cost_usd, total_cost_usd, duration_ms, status, created_at)
                        VALUES (:id, :executionId, :agentId, :agentName, :modelName, :promptTokens, :completionTokens, :totalTokens, :inputCost, :outputCost, :totalCost, :durationMs, :status, :createdAt)
                        """)
                .bind("id", UUID.randomUUID())
                .bind("executionId", pipelineExecutionId.toString())
                .bind("agentId", "agent-1")
                .bind("agentName", "test-draft")
                .bind("modelName", "gpt-oss:20b")
                .bind("promptTokens", 210)
                .bind("completionTokens", 90)
                .bind("totalTokens", 300)
                .bind("inputCost", 0.00021)
                .bind("outputCost", 0.00027)
                .bind("totalCost", 0.00048)
                .bind("durationMs", 1800)
                .bind("status", "SUCCESS")
                .bind("createdAt", startedAt)
                .then()
                .block();

        Instant start = startedAt.minusDays(1).toInstant();
        Instant end = startedAt.plusDays(1).toInstant();

        StepVerifier.create(repository.findRuns(start, end, null, 10).collectList())
                .assertNext(rows -> {
                    assertEquals(1, rows.size());
                    AgentRunReadModel row = rows.get(0);
                    assertEquals("gpt-oss:20b", row.modelName());
                    assertEquals(210, row.inputTokens());
                    assertEquals(90, row.outputTokens());
                    assertEquals(300, row.totalTokens());
                    assertEquals(0.00048, row.costUsd());
                })
                .verifyComplete();
    }

    private void insertRun(UUID id, UUID projectId, OffsetDateTime startedAt) {
        databaseClient.sql("""
                        INSERT INTO agent_execution_history
                        (id, agent_name, status, duration_ms, started_at, project_id, input_payload, output_result)
                        VALUES (:id, :agentName, :status, :durationMs, :startedAt, :projectId, CAST(:inputPayload AS jsonb), CAST(:outputResult AS jsonb))
                        """)
                .bind("id", id)
                .bind("agentName", "Any Agent")
                .bind("status", "SUCCESS")
                .bind("durationMs", 1200L)
                .bind("startedAt", startedAt)
                .bind("projectId", projectId)
                .bind("inputPayload", "{\"agentLevel\":\"L4\",\"model\":\"gpt-4o\"}")
                .bind("outputResult", "{\"inputTokens\":100,\"outputTokens\":50,\"totalTokens\":150,\"costUsd\":0.02}")
                .then()
                .block();
    }
}
