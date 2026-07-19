package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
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
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

@DataR2dbcTest
@Import({
        AgentTaskBoardService.class,
        DataR2dbcSliceSupportConfig.class,
        com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource.class,
        com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource.class
})
@Testcontainers(disabledWithoutDocker = true)
class AgentTaskBoardServiceIntegrationTest {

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
        registry.add("app.integrations.github.webhook-secret", () -> "test-webhook-secret");
        registry.add("app.integrations.github.api-token", () -> "test-api-token");
        registry.add("app.integrations.git.personal-access-token", () -> "test-git-token");
        registry.add("app.integrations.jira.api-token", () -> "test-jira-token");
        registry.add("app.integrations.confluence.api-token", () -> "test-confluence-token");
        registry.add("app.integrations.ci.api-token", () -> "test-ci-token");
    }

    @Autowired
    private DatabaseClient databaseClient;

    @Autowired
    private AgentTaskBoardService service;

    @Autowired
    private AgentTaskRepository taskRepository;

    @Autowired
    private AgentTaskLeaseRepository leaseRepository;

    @BeforeEach
    void initSchema() {
        databaseClient.sql("""
                CREATE TABLE IF NOT EXISTS agent_runtime_task_boards
                (
                    id UUID PRIMARY KEY,
                    tenant_id VARCHAR(120),
                    project_id UUID,
                    workspace_id VARCHAR(120),
                    session_id UUID,
                    name VARCHAR(255) NOT NULL,
                    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
                    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
                );
                """).then().block();
        databaseClient.sql("""
                CREATE TABLE IF NOT EXISTS agent_runtime_tasks
                (
                    id UUID PRIMARY KEY,
                    board_id UUID NOT NULL REFERENCES agent_runtime_task_boards(id) ON DELETE CASCADE,
                    parent_task_id UUID REFERENCES agent_runtime_tasks(id) ON DELETE SET NULL,
                    status VARCHAR(40) NOT NULL,
                    assigned_agent VARCHAR(160),
                    capability_profile VARCHAR(40),
                    input_payload TEXT,
                    result_payload TEXT,
                    failure_count INTEGER NOT NULL DEFAULT 0,
                    claim_version BIGINT NOT NULL DEFAULT 0,
                    blocked_reason TEXT,
                    trace_id VARCHAR(160),
                    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
                    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
                );
                """).then().block();
        databaseClient.sql("""
                CREATE TABLE IF NOT EXISTS agent_runtime_task_leases
                (
                    task_id UUID PRIMARY KEY REFERENCES agent_runtime_tasks(id) ON DELETE CASCADE,
                    worker_id VARCHAR(160) NOT NULL,
                    claimed_at TIMESTAMP WITH TIME ZONE NOT NULL,
                    heartbeat_at TIMESTAMP WITH TIME ZONE NOT NULL,
                    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
                    fencing_token BIGINT NOT NULL DEFAULT 0
                );
                """).then().block();
        databaseClient.sql("ALTER TABLE agent_runtime_tasks ADD COLUMN IF NOT EXISTS claim_version BIGINT NOT NULL DEFAULT 0").then().block();
        databaseClient.sql("ALTER TABLE agent_runtime_task_leases ADD COLUMN IF NOT EXISTS fencing_token BIGINT NOT NULL DEFAULT 0").then().block();
        databaseClient.sql("DELETE FROM agent_runtime_task_leases").then().block();
        databaseClient.sql("DELETE FROM agent_runtime_tasks").then().block();
        databaseClient.sql("DELETE FROM agent_runtime_task_boards").then().block();
    }

    @Test
    void completesClaimedTaskAndRemovesLease() {
        AtomicReference<UUID> taskId = new AtomicReference<>();

        Mono<AgentTask> flow = service.createBoard(boardRequest())
                .flatMap(board -> service.enqueueTask(taskRequest(board.getId()))
                        .then(service.claimNext(board.getId(), "worker-1", Duration.ofSeconds(30))))
                .flatMap(claim -> {
                    taskId.set(claim.task().getId());
                    assertThat(claim.task().getStatus()).isEqualTo(AgentTaskStatus.CLAIMED);
                    assertThat(claim.lease().getWorkerId()).isEqualTo("worker-1");
                    return service.heartbeat(claim.task().getId(), "worker-1", Duration.ofMinutes(1))
                            .then(service.markRunning(claim.task().getId(), "worker-1"))
                            .then(service.complete(claim.task().getId(), "worker-1", Map.of("ok", true)));
                });

        StepVerifier.create(flow)
                .assertNext(task -> {
                    assertThat(task.getStatus()).isEqualTo(AgentTaskStatus.SUCCEEDED);
                    assertThat(task.getResultPayload()).contains("\"ok\":true");
                })
                .verifyComplete();

        StepVerifier.create(leaseRepository.findById(taskId.get()))
                .verifyComplete();
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void normalizesApiInputBeforePersistingTaskPayload() {
        Map nested = new LinkedHashMap();
        nested.put(456, "вложенное значение");
        Map input = new LinkedHashMap();
        input.put(123, "значение");
        input.put(null, "лишнее значение");
        input.put("nested", nested);

        Mono<AgentTask> flow = service.createBoard(boardRequest())
                .flatMap(board -> service.enqueueTask(new AgentTaskRequest(
                        board.getId(),
                        null,
                        "root-cause-analyzer",
                        CapabilityProfile.AGENT,
                        (Map<String, Object>) input,
                        "trace-raw"
                )));

        StepVerifier.create(flow)
                .assertNext(task -> assertThat(task.getInputPayload())
                        .contains("\"123\":\"значение\"")
                        .contains("\"456\":\"вложенное значение\"")
                        .doesNotContain("лишнее значение"))
                .verifyComplete();
    }

    @Test
    void redactsSecretsBeforePersistingTaskResultPayloadAndBlockedReason() {
        String secret = "TOKEN_SECRET_TASKBOARD_PAYLOAD_20260630";

        Mono<AgentTask> completeFlow = service.createBoard(boardRequest())
                .flatMap(board -> service.enqueueTask(taskRequest(board.getId()))
                        .then(service.claimNext(board.getId(), "worker-secret-complete", Duration.ofSeconds(30))))
                .flatMap(claim -> service.complete(
                        claim.task().getId(),
                        "worker-secret-complete",
                        Map.of(
                                "token", secret,
                                "message", "done token=" + secret,
                                "safe", "visible"
                        )
                ));

        StepVerifier.create(completeFlow)
                .assertNext(task -> {
                    assertThat(task.getStatus()).isEqualTo(AgentTaskStatus.SUCCEEDED);
                    assertThat(task.getResultPayload())
                            .doesNotContain(secret)
                            .contains(AgentRuntimeRedactor.REDACTED)
                            .contains("\"safe\":\"visible\"");
                })
                .verifyComplete();

        Mono<AgentTask> blockedFlow = service.createBoard(boardRequest())
                .flatMap(board -> service.enqueueTask(taskRequest(board.getId())).thenReturn(board))
                .flatMap(board -> service.claimNext(board.getId(), "worker-secret-fail", Duration.ofSeconds(30))
                        .flatMap(claim -> service.fail(claim.task().getId(), "worker-secret-fail", "first failure", Map.of("attempt", 1)))
                        .then(service.claimNext(board.getId(), "worker-secret-fail", Duration.ofSeconds(30)))
                        .flatMap(claim -> service.fail(claim.task().getId(), "worker-secret-fail", "second failure", Map.of("attempt", 2)))
                        .then(service.claimNext(board.getId(), "worker-secret-fail", Duration.ofSeconds(30)))
                        .flatMap(claim -> service.fail(
                                claim.task().getId(),
                                "worker-secret-fail",
                                "failure token=" + secret,
                                Map.of(
                                        "token", secret,
                                        "error", "token=" + secret
                                )
                        )));

        StepVerifier.create(blockedFlow)
                .assertNext(task -> {
                    assertThat(task.getStatus()).isEqualTo(AgentTaskStatus.BLOCKED);
                    assertThat(task.getBlockedReason())
                            .doesNotContain(secret)
                            .contains(AgentRuntimeRedactor.REDACTED);
                    assertThat(task.getResultPayload())
                            .doesNotContain(secret)
                            .contains(AgentRuntimeRedactor.REDACTED);
                })
                .verifyComplete();
    }

    @Test
    void reclaimsExpiredLeaseBackToQueue() {
        AtomicReference<UUID> taskId = new AtomicReference<>();

        Mono<AgentTask> flow = service.createBoard(boardRequest())
                .flatMap(board -> service.enqueueTask(taskRequest(board.getId()))
                        .then(service.claimNext(board.getId(), "worker-2", Duration.ofMillis(1))))
                .flatMap(claim -> {
                    taskId.set(claim.task().getId());
                    return service.reclaimStaleLeases(Instant.now().plusSeconds(5)).then(taskRepository.findById(taskId.get()));
                });

        StepVerifier.create(flow)
                .assertNext(task -> assertThat(task.getStatus()).isEqualTo(AgentTaskStatus.QUEUED))
                .verifyComplete();

        StepVerifier.create(leaseRepository.findById(taskId.get()))
                .verifyComplete();
    }

    @Test
    void staleWorkerCannotCompleteNewClaimGenerationEvenWithSameWorkerId() {
        AtomicReference<Long> staleToken = new AtomicReference<>();
        AtomicReference<Long> currentToken = new AtomicReference<>();

        Mono<AgentTask> flow = service.createBoard(boardRequest())
                .flatMap(board -> service.enqueueTask(taskRequest(board.getId())).thenReturn(board))
                .flatMap(board -> service.claimNext(board.getId(), "worker-same", Duration.ofMillis(1))
                        .flatMap(first -> {
                            staleToken.set(first.lease().getFencingToken());
                            return service.reclaimStaleLeases(Instant.now().plusSeconds(5)).then(Mono.just(board));
                        })
                        .flatMap(reclaimedBoard -> service.claimNext(
                                reclaimedBoard.getId(), "worker-same", Duration.ofSeconds(30)))
                        .flatMap(second -> {
                            currentToken.set(second.lease().getFencingToken());
                            assertThat(currentToken.get()).isGreaterThan(staleToken.get());
                            return service.complete(
                                            second.task().getId(), "worker-same", staleToken.get(), Map.of("stale", true))
                                    .then(Mono.<AgentTask>error(new AssertionError("stale fencing token was accepted")))
                                    .onErrorResume(IllegalStateException.class, ignored -> service.complete(
                                            second.task().getId(), "worker-same", currentToken.get(), Map.of("ok", true)));
                        }));

        StepVerifier.create(flow)
                .assertNext(task -> assertThat(task.getStatus()).isEqualTo(AgentTaskStatus.SUCCEEDED))
                .verifyComplete();
    }

    @Test
    void fiftyConcurrentWorkersProduceExactlyOneClaim() {
        Mono<java.util.List<AgentTaskClaim>> claims = service.createBoard(boardRequest())
                .flatMap(board -> service.enqueueTask(taskRequest(board.getId())).thenReturn(board))
                .flatMapMany(board -> Flux.range(0, 50)
                        .flatMap(index -> service.claimNext(
                                board.getId(), "worker-" + index, Duration.ofSeconds(30)), 50))
                .collectList();

        StepVerifier.create(claims)
                .assertNext(result -> {
                    assertThat(result).hasSize(1);
                    assertThat(result.getFirst().lease().getFencingToken()).isEqualTo(1L);
                })
                .verifyComplete();
    }

    @Test
    void staleLeaseCannotRequeueTerminalTask() {
        AtomicReference<UUID> taskId = new AtomicReference<>();
        AtomicReference<Long> token = new AtomicReference<>();

        Mono<AgentTask> flow = service.createBoard(boardRequest())
                .flatMap(board -> service.enqueueTask(taskRequest(board.getId()))
                        .then(service.claimNext(board.getId(), "worker-terminal", Duration.ofSeconds(30))))
                .flatMap(claim -> {
                    taskId.set(claim.task().getId());
                    token.set(claim.lease().getFencingToken());
                    return service.complete(taskId.get(), "worker-terminal", token.get(), Map.of("ok", true));
                })
                .flatMap(completed -> {
                    AgentTaskLease stale = new AgentTaskLease();
                    stale.setTaskId(taskId.get());
                    stale.setWorkerId("stale-worker");
                    stale.setClaimedAt(Instant.now().minusSeconds(10));
                    stale.setHeartbeatAt(Instant.now().minusSeconds(10));
                    stale.setExpiresAt(Instant.now().minusSeconds(5));
                    stale.setFencingToken(token.get());
                    return leaseRepository.save(stale)
                            .thenMany(service.reclaimStaleLeases(Instant.now()))
                            .then(taskRepository.findById(taskId.get()));
                });

        StepVerifier.create(flow)
                .assertNext(task -> assertThat(task.getStatus()).isEqualTo(AgentTaskStatus.SUCCEEDED))
                .verifyComplete();
    }

    @Test
    void requeuesFailuresUntilFailureLimitThenBlocksTask() {
        AtomicReference<UUID> taskId = new AtomicReference<>();

        Mono<AgentTask> flow = service.createBoard(boardRequest())
                .flatMap(board -> service.enqueueTask(taskRequest(board.getId())).thenReturn(board))
                .flatMap(board -> service.claimNext(board.getId(), "worker-fail", Duration.ofSeconds(30))
                        .flatMap(claim -> {
                            taskId.set(claim.task().getId());
                            return service.fail(claim.task().getId(), "worker-fail", "first failure", Map.of("attempt", 1));
                        })
                        .doOnNext(task -> {
                            assertThat(task.getStatus()).isEqualTo(AgentTaskStatus.QUEUED);
                            assertThat(task.getFailureCount()).isEqualTo(1);
                            assertThat(task.getBlockedReason()).isNull();
                        })
                        .then(service.claimNext(board.getId(), "worker-fail", Duration.ofSeconds(30)))
                        .flatMap(claim -> service.fail(claim.task().getId(), "worker-fail", "second failure", Map.of("attempt", 2)))
                        .doOnNext(task -> {
                            assertThat(task.getStatus()).isEqualTo(AgentTaskStatus.QUEUED);
                            assertThat(task.getFailureCount()).isEqualTo(2);
                            assertThat(task.getBlockedReason()).isNull();
                        })
                        .then(service.claimNext(board.getId(), "worker-fail", Duration.ofSeconds(30)))
                        .flatMap(claim -> service.fail(claim.task().getId(), "worker-fail", "failure limit reached", Map.of("attempt", 3))));

        StepVerifier.create(flow)
                .assertNext(task -> {
                    assertThat(task.getStatus()).isEqualTo(AgentTaskStatus.BLOCKED);
                    assertThat(task.getFailureCount()).isEqualTo(3);
                    assertThat(task.getBlockedReason()).isEqualTo("failure limit reached");
                })
                .verifyComplete();

        StepVerifier.create(leaseRepository.findById(taskId.get()))
                .verifyComplete();

        StepVerifier.create(taskRepository.findById(taskId.get()))
                .assertNext(task -> {
                    assertThat(task.getStatus()).isEqualTo(AgentTaskStatus.BLOCKED);
                    assertThat(task.getResultPayload()).contains("\"attempt\":3");
                })
                .verifyComplete();
    }

    @Test
    void scopedClaimRejectsBoardOutsideIsolationEnvelope() {
        UUID projectId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();

        Mono<AgentTaskClaim> flow = service.createBoard(new AgentTaskBoardRequest(
                        "Runtime board",
                        "tenant-a",
                        projectId,
                        "workspace-a",
                        sessionId
                ))
                .flatMap(board -> service.enqueueTask(taskRequest(board.getId())).thenReturn(board))
                .flatMap(board -> service.claimNext(
                        board.getId(),
                        "worker-3",
                        Duration.ofSeconds(30),
                        envelope(
                                UUID.randomUUID(),
                                "tenant-b",
                                UUID.randomUUID().toString(),
                                "tenant-b",
                                UUID.randomUUID().toString()
                        )
                ));

        StepVerifier.create(flow)
                .expectError(AccessDeniedException.class)
                .verify();
    }

    @Test
    void scopedClaimAllowsAuthorizedBoard() {
        UUID projectId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();

        Mono<AgentTaskClaim> flow = service.createBoard(new AgentTaskBoardRequest(
                        "Runtime board",
                        "tenant-a",
                        projectId,
                        "workspace-a",
                        sessionId
                ))
                .flatMap(board -> service.enqueueTask(taskRequest(board.getId())).thenReturn(board))
                .flatMap(board -> service.claimNext(
                        board.getId(),
                        "worker-4",
                        Duration.ofSeconds(30),
                        envelope(sessionId, "tenant-a", projectId.toString(), "tenant-a", projectId.toString())
                ));

        StepVerifier.create(flow)
                .assertNext(claim -> {
                    assertThat(claim.task().getStatus()).isEqualTo(AgentTaskStatus.CLAIMED);
                    assertThat(claim.lease().getWorkerId()).isEqualTo("worker-4");
                })
                .verifyComplete();
    }

    private AgentTaskBoardRequest boardRequest() {
        return new AgentTaskBoardRequest(
                "Runtime board",
                "tenant-a",
                UUID.randomUUID(),
                "workspace-a",
                UUID.randomUUID()
        );
    }

    private AgentTaskRequest taskRequest(UUID boardId) {
        return new AgentTaskRequest(
                boardId,
                null,
                "root-cause-analyzer",
                CapabilityProfile.AGENT,
                Map.of("query", "Find RCA"),
                "trace-1"
        );
    }

    private AgentRuntimeIsolationEnvelope envelope(
            UUID sessionId,
            String tenantId,
            String projectId,
            String authorizedTenantId,
            String authorizedProjectId
    ) {
        return new AgentRuntimeIsolationEnvelope(
                sessionId,
                "qa@example.test",
                "user-1",
                java.util.List.of("ROLE_QA"),
                java.util.List.of("AGENT_WORKFLOW_RUN"),
                tenantId,
                projectId,
                java.util.List.of(authorizedTenantId),
                java.util.List.of(authorizedProjectId),
                InteractionMode.AGENT,
                CapabilityProfile.AGENT,
                "test"
        );
    }
}
