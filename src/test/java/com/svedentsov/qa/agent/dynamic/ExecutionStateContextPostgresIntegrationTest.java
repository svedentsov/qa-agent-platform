package com.svedentsov.qa.agent.dynamic;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.shared.config.R2dbcPersistenceConfig;
import com.svedentsov.qa.testsupport.DataR2dbcSliceSupportConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.data.r2dbc.DataR2dbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataR2dbcTest
@Import({
        DataR2dbcSliceSupportConfig.class,
        R2dbcPersistenceConfig.class,
        ExecutionStateContextCodec.class
})
@Testcontainers(disabledWithoutDocker = true)
class ExecutionStateContextPostgresIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_execution_context")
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
    private R2dbcEntityTemplate entityTemplate;

    @Autowired
    private ExecutionStateRepository repository;

    @Autowired
    private ExecutionStateContextCodec contextCodec;

    @BeforeEach
    void initSchema() {
        databaseClient.sql("""
                CREATE TABLE IF NOT EXISTS pipeline_executions
                (
                    id UUID PRIMARY KEY,
                    session_id UUID,
                    trace_id VARCHAR(255),
                    status VARCHAR(50) NOT NULL,
                    plan_steps JSONB,
                    accumulated_context JSONB,
                    execution_history JSONB,
                    current_step_index INTEGER NOT NULL DEFAULT 0,
                    resumed_after_approval BOOLEAN NOT NULL DEFAULT FALSE,
                    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
                    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
                )
                """).then().block();
        databaseClient.sql("DELETE FROM pipeline_executions").then().block();
    }

    @Test
    void persistsTypedRuntimeContextOnlyAsUntrustedJsonCoordinates() {
        UUID id = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeCorrelationIds correlation = correlation(sessionId);
        Map<String, Object> durableContext = contextCodec.durableSnapshot(Map.of(
                "mode", "AGENT",
                "dryRun", true,
                "tableSchema", "CREATE TABLE users(id BIGINT, email TEXT)",
                "goal", "select one row and mask email",
                AgentRuntimeCorrelationIds.CONTEXT_KEY, correlation
        ));
        OffsetDateTime now = OffsetDateTime.now();
        ExecutionState state = ExecutionState.builder()
                .id(id)
                .sessionId(sessionId)
                .status(ExecutionState.Status.RUNNING)
                .planSteps(List.of(new ComputableGraph.Node(
                        "data-subset-masker",
                        "data-subset-masker",
                        Map.of(),
                        List.of()
                )))
                .accumulatedContext(durableContext)
                .executionHistory(new ArrayList<>())
                .currentStepIndex(0)
                .resumedAfterApproval(false)
                .createdAt(now)
                .updatedAt(now)
                .build();

        StepVerifier.create(entityTemplate.insert(state).then(repository.findById(id)))
                .assertNext(restored -> {
                    Object storedCorrelation = restored.getAccumulatedContext()
                            .get(AgentRuntimeCorrelationIds.CONTEXT_KEY);
                    assertThat(storedCorrelation)
                            .isInstanceOf(Map.class)
                            .isNotInstanceOf(AgentRuntimeCorrelationIds.class);
                    @SuppressWarnings("unchecked")
                    Map<String, Object> coordinates = (Map<String, Object>) storedCorrelation;
                    assertThat(coordinates)
                            .containsEntry("sessionId", correlation.sessionId().toString())
                            .containsEntry("branchId", correlation.branchId().toString())
                            .containsEntry("turnId", correlation.turnId().toString())
                            .containsEntry("taskId", correlation.taskId().toString())
                            .containsEntry("runId", correlation.runId().toString())
                            .containsEntry("toolCallId", correlation.toolCallId().toString());
                    assertThat(AgentRuntimeCorrelationIds.from(new AgentContext(
                            restored.getSessionId(),
                            null,
                            restored.getAccumulatedContext()
                    ))).isNull();
                })
                .verifyComplete();
    }

    private AgentRuntimeCorrelationIds correlation(UUID sessionId) {
        return AgentRuntimeCorrelationIds.forAcceptedTurn(
                        new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                                new AgentRuntimeCorrelationIds.SessionId(sessionId),
                                new AgentRuntimeCorrelationIds.BranchId(UUID.randomUUID()),
                                new AgentRuntimeCorrelationIds.TurnId(UUID.randomUUID())
                        ),
                        new AgentRuntimeCorrelationIds.TaskId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.ExecutionId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.WorkspaceId(UUID.randomUUID())
                )
                .withNewToolCallId();
    }
}
