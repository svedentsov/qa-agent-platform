package com.svedentsov.qa.shared.task;

import com.svedentsov.qa.shared.task.model.AsyncTask;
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
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataR2dbcTest
@Import(DataR2dbcSliceSupportConfig.class)
@Testcontainers(disabledWithoutDocker = true)
class AsyncTaskRepositoryIntegrationTest {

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
    private AsyncTaskRepository repository;

    @BeforeEach
    void initSchema() {
        databaseClient.sql("""
                CREATE TABLE IF NOT EXISTS async_tasks
                (
                    id UUID PRIMARY KEY,
                    session_id UUID,
                    status VARCHAR(50) NOT NULL,
                    error_message TEXT,
                    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
                    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
                )
                """).then().block();
        databaseClient.sql("DELETE FROM async_tasks").then().block();
    }

    @Test
    void completesRunningTaskWithPostgresStatusArrayBinding() {
        UUID taskId = UUID.randomUUID();

        StepVerifier.create(insertTask(taskId, TaskStatus.RUNNING)
                        .then(repository.compareAndSetStatus(
                                taskId,
                                TaskStatus.COMPLETED,
                                new String[]{TaskStatus.RUNNING.name()}
                        )))
                .assertNext(task -> assertThat(task.getStatus()).isEqualTo(TaskStatus.COMPLETED))
                .verifyComplete();
    }

    @Test
    void controlledStopIsPersistedAsAnImmutableTerminalStatus() {
        UUID taskId = UUID.randomUUID();

        StepVerifier.create(insertTask(taskId, TaskStatus.RUNNING)
                        .then(repository.compareAndSetStatus(
                                taskId,
                                TaskStatus.CONTROLLED_STOP,
                                new String[]{TaskStatus.RUNNING.name()}
                        )))
                .assertNext(task -> assertThat(task.getStatus()).isEqualTo(TaskStatus.CONTROLLED_STOP))
                .verifyComplete();

        StepVerifier.create(repository.compareAndSetStatus(
                        taskId,
                        TaskStatus.COMPLETED,
                        new String[]{TaskStatus.CONTROLLED_STOP.name()}
                ))
                .verifyComplete();

        StepVerifier.create(repository.findById(taskId))
                .assertNext(task -> assertThat(task.getStatus()).isEqualTo(TaskStatus.CONTROLLED_STOP))
                .verifyComplete();
    }

    @Test
    void failsPendingApprovalTaskWithPostgresStatusArrayBinding() {
        UUID taskId = UUID.randomUUID();

        StepVerifier.create(insertTask(taskId, TaskStatus.PENDING_APPROVAL)
                        .then(repository.compareAndSetStatusWithError(
                                taskId,
                                TaskStatus.FAILED,
                                "provider unavailable",
                                nonTerminalSources()
                        )))
                .assertNext(task -> {
                    assertThat(task.getStatus()).isEqualTo(TaskStatus.FAILED);
                    assertThat(task.getErrorMessage()).isEqualTo("provider unavailable");
                })
                .verifyComplete();
    }

    @Test
    void cancelsRequestedTaskWithPostgresStatusArrayBinding() {
        UUID taskId = UUID.randomUUID();

        StepVerifier.create(insertTask(taskId, TaskStatus.CANCELLATION_REQUESTED)
                        .then(repository.compareAndSetStatus(
                                taskId,
                                TaskStatus.CANCELLED,
                                nonTerminalSources()
                        )))
                .assertNext(task -> assertThat(task.getStatus()).isEqualTo(TaskStatus.CANCELLED))
                .verifyComplete();
    }

    @Test
    void terminalStatusCannotBeOverwrittenByLateCompletion() {
        UUID taskId = UUID.randomUUID();

        StepVerifier.create(insertRunningTask(taskId)
                        .then(repository.compareAndSetStatusWithError(
                                taskId,
                                TaskStatus.FAILED,
                                "provider unavailable",
                                nonTerminalSources()
                        )))
                .assertNext(task -> {
                    assertThat(task.getStatus()).isEqualTo(TaskStatus.FAILED);
                    assertThat(task.getErrorMessage()).isEqualTo("provider unavailable");
                })
                .verifyComplete();

        StepVerifier.create(repository.compareAndSetStatus(
                        taskId,
                        TaskStatus.COMPLETED,
                        // Even a buggy caller cannot opt a terminal row back into a transition.
                        new String[]{TaskStatus.RUNNING.name(), TaskStatus.FAILED.name()}
                ))
                .verifyComplete();

        StepVerifier.create(repository.findById(taskId))
                .assertNext(task -> {
                    assertThat(task.getStatus()).isEqualTo(TaskStatus.FAILED);
                    assertThat(task.getErrorMessage()).isEqualTo("provider unavailable");
                })
                .verifyComplete();
    }

    @Test
    void concurrentTerminalTransitionsHaveExactlyOneWinner() {
        UUID taskId = UUID.randomUUID();
        Mono<AsyncTask> completion = repository.compareAndSetStatus(
                taskId,
                TaskStatus.COMPLETED,
                new String[]{TaskStatus.RUNNING.name()}
        );
        Mono<AsyncTask> failure = repository.compareAndSetStatusWithError(
                taskId,
                TaskStatus.FAILED,
                "timeout",
                new String[]{TaskStatus.RUNNING.name()}
        );

        StepVerifier.create(insertRunningTask(taskId)
                        .thenMany(Flux.merge(completion, failure))
                        .collectList())
                .assertNext(winners -> {
                    assertThat(winners).hasSize(1);
                    assertThat(winners.getFirst().getStatus())
                            .isIn(TaskStatus.COMPLETED, TaskStatus.FAILED);
                })
                .verifyComplete();

        StepVerifier.create(repository.findById(taskId))
                .assertNext(task -> assertThat(task.getStatus())
                        .isIn(TaskStatus.COMPLETED, TaskStatus.FAILED))
                .verifyComplete();
    }

    private Mono<Void> insertRunningTask(UUID taskId) {
        return insertTask(taskId, TaskStatus.RUNNING);
    }

    private Mono<Void> insertTask(UUID taskId, TaskStatus status) {
        return databaseClient.sql("""
                        INSERT INTO async_tasks (id, session_id, status)
                        VALUES (:id, :sessionId, :status)
                        """)
                .bind("id", taskId)
                .bind("sessionId", UUID.randomUUID())
                .bind("status", status.name())
                .then();
    }

    private String[] nonTerminalSources() {
        return new String[]{
                TaskStatus.RUNNING.name(),
                TaskStatus.PENDING_APPROVAL.name(),
                TaskStatus.CANCELLATION_REQUESTED.name()
        };
    }
}
