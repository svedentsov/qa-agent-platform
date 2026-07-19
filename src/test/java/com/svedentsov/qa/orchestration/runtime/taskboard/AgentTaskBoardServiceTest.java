package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueMetrics;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueName;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueOperation;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueOutcome;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.data.r2dbc.core.ReactiveInsertOperation;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.FetchSpec;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentTaskBoardServiceTest {

    private static final Instant NOW = Instant.parse("2026-07-12T10:00:00Z");
    private static final UUID BOARD_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID TASK_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID PROJECT_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID SESSION_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");

    @Mock private AgentTaskBoardRepository boardRepository;
    @Mock private AgentTaskRepository taskRepository;
    @Mock private AgentTaskLeaseRepository leaseRepository;
    @Mock private DatabaseClient databaseClient;
    @Mock private R2dbcEntityTemplate entityTemplate;
    @Mock private ReactiveInsertOperation.ReactiveInsert<AgentTaskBoard> boardInsert;
    @Mock private ReactiveInsertOperation.ReactiveInsert<AgentTask> taskInsert;
    @Mock private ReactiveInsertOperation.ReactiveInsert<AgentTaskLease> leaseInsert;

    private final Map<String, Object> sqlBindings = new HashMap<>();

    @Test
    void createBoardPersistsStableIdentityScopeAndClockValues() {
        when(entityTemplate.insert(AgentTaskBoard.class)).thenReturn(boardInsert);
        when(boardInsert.using(any(AgentTaskBoard.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service().createBoard(new AgentTaskBoardRequest(
                        "release readiness", "tenant-a", PROJECT_ID, "workspace-a", SESSION_ID)))
                .assertNext(board -> {
                    assertThat(board.getId()).isEqualTo(BOARD_ID);
                    assertThat(board.getName()).isEqualTo("release readiness");
                    assertThat(board.getTenantId()).isEqualTo("tenant-a");
                    assertThat(board.getProjectId()).isEqualTo(PROJECT_ID);
                    assertThat(board.getWorkspaceId()).isEqualTo("workspace-a");
                    assertThat(board.getSessionId()).isEqualTo(SESSION_ID);
                    assertThat(board.getCreatedAt()).isEqualTo(NOW);
                    assertThat(board.getUpdatedAt()).isEqualTo(NOW);
                })
                .verifyComplete();
        verify(boardInsert).using(any(AgentTaskBoard.class));
    }

    @Test
    void enqueueTaskNormalizesInputAndKeepsTheTaskQueuedUntilClaimed() {
        when(entityTemplate.insert(AgentTask.class)).thenReturn(taskInsert);
        when(taskInsert.using(any(AgentTask.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service().enqueueTask(new AgentTaskRequest(
                        BOARD_ID,
                        null,
                        "  test-designer  ",
                        CapabilityProfile.TMS,
                        Map.of("requirement", "REQ-42", "priority", "high"),
                        "  trace-42  ")))
                .assertNext(task -> {
                    assertThat(task.getId()).isEqualTo(TASK_ID);
                    assertThat(task.getBoardId()).isEqualTo(BOARD_ID);
                    assertThat(task.getStatus()).isEqualTo(AgentTaskStatus.QUEUED);
                    assertThat(task.getAssignedAgent()).isEqualTo("test-designer");
                    assertThat(task.getCapabilityProfile()).isEqualTo("TMS");
                    assertThat(task.getInputPayload()).contains("\"requirement\":\"REQ-42\"");
                    assertThat(task.getFailureCount()).isZero();
                    assertThat(task.getTraceId()).isEqualTo("trace-42");
                    assertThat(task.getCreatedAt()).isEqualTo(NOW);
                    assertThat(task.getUpdatedAt()).isEqualTo(NOW);
                })
                .verifyComplete();
        verify(taskInsert).using(any(AgentTask.class));
    }

    @Test
    void listingUsesTheNarrowRepositoryQueryOnlyForCompleteTenantProjectScope() {
        AgentTaskBoard newest = board(BOARD_ID, NOW);
        AgentTaskBoard older = board(UUID.randomUUID(), NOW.minusSeconds(1));
        AgentTaskBoard withoutTimestamp = board(UUID.randomUUID(), null);
        when(boardRepository.findByTenantIdAndProjectIdOrderByCreatedAtDesc("tenant-a", PROJECT_ID))
                .thenReturn(Flux.just(newest));
        when(boardRepository.findAll()).thenReturn(Flux.just(older, withoutTimestamp, newest));

        StepVerifier.create(service().listBoards(" tenant-a ", PROJECT_ID))
                .expectNext(newest)
                .verifyComplete();
        StepVerifier.create(service().listBoards(" ", null))
                .expectNext(newest, older, withoutTimestamp)
                .verifyComplete();

        verify(boardRepository).findByTenantIdAndProjectIdOrderByCreatedAtDesc("tenant-a", PROJECT_ID);
        verify(boardRepository).findAll();
    }

    @Test
    void lookupAndQueueBoundariesRejectMissingIdsAndAbsentRecords() {
        when(boardRepository.findById(BOARD_ID)).thenReturn(Mono.empty());
        when(taskRepository.findById(TASK_ID)).thenReturn(Mono.empty());

        StepVerifier.create(service().getBoard(null)).expectError(IllegalArgumentException.class).verify();
        StepVerifier.create(service().getBoard(BOARD_ID)).expectError(IllegalArgumentException.class).verify();
        StepVerifier.create(service().listTasks(null)).expectError(IllegalArgumentException.class).verify();
        StepVerifier.create(service().getTask(null)).expectError(IllegalArgumentException.class).verify();
        StepVerifier.create(service().getTask(TASK_ID)).expectError(IllegalArgumentException.class).verify();
        StepVerifier.create(service().enqueueTask(null)).expectError(IllegalArgumentException.class).verify();
        StepVerifier.create(service().enqueueTask(new AgentTaskRequest(
                null, null, "agent", CapabilityProfile.AGENT, Map.of(), "trace")))
                .expectError(IllegalArgumentException.class)
                .verify();
    }

    @Test
    void boardAccessRequiresEveryPresentScopeAndAllowsExplicitAuthorityForGlobalBoards() {
        AgentTaskBoard scoped = board(BOARD_ID, NOW);
        scoped.setTenantId("tenant-a");
        scoped.setProjectId(PROJECT_ID);
        scoped.setSessionId(SESSION_ID);
        when(boardRepository.findById(BOARD_ID)).thenReturn(Mono.just(scoped));

        StepVerifier.create(service().requireBoardAccess(BOARD_ID, envelope(
                        SESSION_ID, "tenant-a", PROJECT_ID, List.of("tenant-a"), List.of(PROJECT_ID.toString()), List.of(), List.of())))
                .expectNext(scoped)
                .verifyComplete();
        StepVerifier.create(service().requireBoardAccess(BOARD_ID, envelope(
                        SESSION_ID, "tenant-b", PROJECT_ID, List.of(), List.of(PROJECT_ID.toString()), List.of(), List.of())))
                .expectError(AccessDeniedException.class)
                .verify();
        StepVerifier.create(service().requireBoardAccess(BOARD_ID, envelope(
                        UUID.randomUUID(), "tenant-a", PROJECT_ID, List.of("tenant-a"), List.of(PROJECT_ID.toString()), List.of(), List.of())))
                .expectError(AccessDeniedException.class)
                .verify();

        AgentTaskBoard global = board(BOARD_ID, NOW);
        when(boardRepository.findById(BOARD_ID)).thenReturn(Mono.just(global));
        StepVerifier.create(service().requireBoardAccess(BOARD_ID, envelope(
                        SESSION_ID, null, null, List.of(), List.of(), List.of(), List.of())))
                .expectError(AccessDeniedException.class)
                .verify();
        StepVerifier.create(service().requireBoardAccess(BOARD_ID, envelope(
                        SESSION_ID, null, null, List.of(), List.of(), List.of("ORCHESTRATION_ADMIN"), List.of())))
                .expectNext(global)
                .verifyComplete();
    }

    @Test
    void claimReportsAnEmptyQueueAndDoesNotTouchTheDatabase() {
        DurableQueueMetrics metrics = org.mockito.Mockito.mock(DurableQueueMetrics.class);
        AgentTaskBoardService service = service();
        service.configureDurableQueueMetrics(metrics);
        when(taskRepository.findFirstByBoardIdAndStatusOrderByCreatedAtAsc(BOARD_ID, AgentTaskStatus.QUEUED.name()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.claimNext(BOARD_ID, "worker-a", Duration.ofSeconds(30)))
                .verifyComplete();

        verify(metrics).recordOperation(
                eq(DurableQueueName.TASKBOARD),
                eq(DurableQueueOperation.CLAIM),
                eq(DurableQueueOutcome.EMPTY),
                any(Duration.class)
        );
        verifyNoInteractions(databaseClient, entityTemplate, leaseRepository);
    }

    @Test
    void claimAndLeaseEntryPointsFailClosedBeforeDatabaseAccessWhenIdentityIsMissing() {
        AgentTaskBoardService service = service();

        StepVerifier.create(service.claimNext(null, "worker-a", Duration.ofSeconds(30)))
                .expectError(IllegalArgumentException.class)
                .verify();
        StepVerifier.create(service.claimTask(null, "worker-a", Duration.ofSeconds(30)))
                .verifyComplete();
        StepVerifier.create(service.heartbeat(null, "worker-a", 1L, Duration.ofSeconds(30)))
                .expectError(IllegalArgumentException.class)
                .verify();
        StepVerifier.create(service.markRunning(null, "worker-a", 1L))
                .expectError(IllegalArgumentException.class)
                .verify();
    }

    @Test
    void claimCreatesAFencedLeaseAndKeepsTheTaskUnavailableToOtherWorkers() {
        AgentTask queued = task(TASK_ID, AgentTaskStatus.QUEUED, 6L);
        AgentTask claimed = task(TASK_ID, AgentTaskStatus.CLAIMED, 7L);
        when(taskRepository.findFirstByBoardIdAndStatusOrderByCreatedAtAsc(
                BOARD_ID, AgentTaskStatus.QUEUED.name())).thenReturn(Mono.just(queued));
        when(taskRepository.findById(TASK_ID)).thenReturn(Mono.just(claimed));
        when(entityTemplate.insert(AgentTaskLease.class)).thenReturn(leaseInsert);
        when(leaseInsert.using(any(AgentTaskLease.class))).thenAnswer(invocation ->
                Mono.just(invocation.getArgument(0)));
        configureRowsUpdated(1L);

        StepVerifier.create(service().claimNext(BOARD_ID, "  worker-a  ", Duration.ofSeconds(45)))
                .assertNext(claim -> {
                    assertThat(claim.task()).isSameAs(claimed);
                    assertThat(claim.lease().getTaskId()).isEqualTo(TASK_ID);
                    assertThat(claim.lease().getWorkerId()).isEqualTo("worker-a");
                    assertThat(claim.lease().getFencingToken()).isEqualTo(7L);
                    assertThat(claim.lease().getClaimedAt()).isEqualTo(NOW);
                    assertThat(claim.lease().getExpiresAt()).isEqualTo(NOW.plusSeconds(45));
                })
                .verifyComplete();

        verify(leaseInsert).using(any(AgentTaskLease.class));
    }

    @Test
    void lifecycleMutationsRequireTheCurrentLeaseAndRedactWorkerSuppliedSecrets() {
        AgentTaskLease lease = lease("worker-a", 7L, NOW.plusSeconds(30));
        AgentTask running = task(TASK_ID, AgentTaskStatus.RUNNING, 7L);
        when(leaseRepository.findById(TASK_ID)).thenReturn(Mono.just(lease));
        when(taskRepository.findById(TASK_ID)).thenReturn(Mono.just(running));
        when(leaseRepository.deleteById(TASK_ID)).thenReturn(Mono.empty());
        configureRowsUpdated(1L);
        AgentTaskBoardService service = service();

        StepVerifier.create(service.heartbeat(TASK_ID, "worker-a", 7L, Duration.ofSeconds(40)))
                .expectNext(lease)
                .verifyComplete();
        StepVerifier.create(service.markRunning(TASK_ID, "worker-a", 7L))
                .expectNext(running)
                .verifyComplete();
        StepVerifier.create(service.complete(TASK_ID, "worker-a", 7L, Map.of(
                        "summary", "done",
                        "accessToken", "token-123")))
                .expectNext(running)
                .verifyComplete();
        StepVerifier.create(service.fail(TASK_ID, "worker-a", 7L,
                        "credential=super-secret", Map.of("password", "super-secret")))
                .expectNext(running)
                .verifyComplete();

        assertThat(String.valueOf(sqlBindings.get("resultPayload")))
                .doesNotContain("token-123", "super-secret");
        assertThat(String.valueOf(sqlBindings.get("blockedReason")))
                .doesNotContain("super-secret");
        verify(leaseRepository, times(2)).deleteById(TASK_ID);
    }

    @Test
    void staleOrForeignLeasesCannotAdvanceOrCompleteATask() {
        AgentTaskBoardService service = service();
        AgentTaskLease foreignLease = lease("worker-b", 7L, NOW.plusSeconds(30));
        when(leaseRepository.findById(TASK_ID)).thenReturn(Mono.just(foreignLease));

        StepVerifier.create(service.heartbeat(TASK_ID, "worker-a", 7L, Duration.ofSeconds(30)))
                .expectError(IllegalStateException.class)
                .verify();

        AgentTaskLease expiredLease = lease("worker-a", 7L, NOW);
        when(leaseRepository.findById(TASK_ID)).thenReturn(Mono.just(expiredLease));
        StepVerifier.create(service.markRunning(TASK_ID, "worker-a", 7L))
                .expectError(IllegalStateException.class)
                .verify();

        AgentTaskLease wrongFence = lease("worker-a", 7L, NOW.plusSeconds(30));
        when(leaseRepository.findById(TASK_ID)).thenReturn(Mono.just(wrongFence));
        StepVerifier.create(service.complete(TASK_ID, "worker-a", 8L, Map.of()))
                .expectError(IllegalStateException.class)
                .verify();

        verifyNoInteractions(databaseClient, taskRepository, entityTemplate);
    }

    @Test
    void expiredLeaseRecoveryReturnsOnlyTasksWhoseFenceWasStillCurrent() {
        AgentTaskLease recoverable = lease("worker-a", 7L, NOW.minusSeconds(1));
        AgentTaskLease malformed = new AgentTaskLease();
        AgentTask recovered = task(TASK_ID, AgentTaskStatus.QUEUED, 7L);
        when(leaseRepository.findByExpiresAtBefore(NOW)).thenReturn(Flux.just(recoverable, malformed));
        when(leaseRepository.deleteById(TASK_ID)).thenReturn(Mono.empty());
        when(taskRepository.findById(TASK_ID)).thenReturn(Mono.just(recovered));
        configureRowsUpdated(1L);

        StepVerifier.create(service().reclaimStaleLeases(NOW))
                .expectNext(recovered)
                .verifyComplete();

        verify(leaseRepository).deleteById(TASK_ID);
    }

    @Test
    void boardAccessCoversAuthorizedScopesGlobalRolesAndNullBoundaries() {
        AgentTaskBoardService service = service();
        StepVerifier.create(service.requireBoardAccess(null, envelope(
                SESSION_ID, "tenant-a", PROJECT_ID, List.of(), List.of(), List.of(), List.of())))
            .expectError(IllegalArgumentException.class)
            .verify();
        StepVerifier.create(service.requireBoardAccess(BOARD_ID, null))
            .expectError(AccessDeniedException.class)
            .verify();
        when(boardRepository.findById(BOARD_ID)).thenReturn(Mono.empty());
        StepVerifier.create(service.requireBoardAccess(BOARD_ID, envelope(
                SESSION_ID, "tenant-a", PROJECT_ID, List.of(), List.of(), List.of(), List.of())))
            .expectError(IllegalArgumentException.class)
            .verify();

        AgentTaskBoard scoped = board(BOARD_ID, NOW);
        scoped.setTenantId("tenant-a");
        scoped.setProjectId(PROJECT_ID);
        when(boardRepository.findById(BOARD_ID)).thenReturn(Mono.just(scoped));
        StepVerifier.create(service.requireBoardAccess(BOARD_ID, envelope(
                SESSION_ID, "tenant-b", UUID.randomUUID(), List.of("tenant-a"),
                List.of(PROJECT_ID.toString()), List.of(), List.of())))
            .expectNext(scoped)
            .verifyComplete();
        StepVerifier.create(service.requireBoardAccess(BOARD_ID, envelope(
                SESSION_ID, "tenant-a", UUID.randomUUID(), List.of(),
                List.of(), List.of(), List.of())))
            .expectError(AccessDeniedException.class)
            .verify();

        AgentTaskBoard tenantOnly = board(BOARD_ID, NOW);
        tenantOnly.setTenantId("  ");
        when(boardRepository.findById(BOARD_ID)).thenReturn(Mono.just(tenantOnly));
        for (List<String> roles : List.of(
            List.of("ROLE_ADMIN"),
            List.of("role_agentops_admin"))) {
            StepVerifier.create(service.requireBoardAccess(BOARD_ID, envelope(
                    SESSION_ID, null, null, List.of(), List.of(), List.of(), roles)))
                .expectNext(tenantOnly)
                .verifyComplete();
        }

        assertThat((boolean) ReflectionTestUtils.invokeMethod(
            service, "hasBoardAccess", null, envelope(
                SESSION_ID, null, null, List.of(), List.of(), List.of(), List.of()))).isFalse();
        assertThat((boolean) ReflectionTestUtils.invokeMethod(
            service, "hasBoardAccess", tenantOnly, null)).isFalse();

        AgentTaskBoard sessionFree = board(BOARD_ID, NOW);
        sessionFree.setTenantId("tenant-a");
        assertThat((boolean) ReflectionTestUtils.invokeMethod(
            service, "sessionAllowed", sessionFree, envelope(
                UUID.randomUUID(), "tenant-a", null, List.of(), List.of(), List.of(), List.of())))
            .isTrue();
    }

    @Test
    void claimAndLeaseDefaultsCoverEveryInvalidTtlAndFenceShape() {
        AgentTask queued = task(TASK_ID, AgentTaskStatus.QUEUED, 6L);
        AgentTask claimed = task(TASK_ID, AgentTaskStatus.CLAIMED, 7L);
        when(taskRepository.findById(TASK_ID)).thenReturn(Mono.just(claimed));
        when(entityTemplate.insert(AgentTaskLease.class)).thenReturn(leaseInsert);
        when(leaseInsert.using(any(AgentTaskLease.class))).thenAnswer(invocation ->
            Mono.just(invocation.getArgument(0)));
        configureRowsUpdated(1L);
        AgentTaskBoardService service = service();

        for (Duration ttl : java.util.Arrays.asList(null, Duration.ZERO, Duration.ofSeconds(-1))) {
            StepVerifier.create(service.claimTask(queued, null, ttl))
                .assertNext(claim -> {
                    assertThat(claim.lease().getWorkerId()).isNotBlank();
                    assertThat(claim.lease().getExpiresAt()).isEqualTo(NOW.plusSeconds(300));
                })
                .verifyComplete();
        }
        StepVerifier.create(service.claimTask(new AgentTask(), "worker", Duration.ofSeconds(1)))
            .verifyComplete();

        when(leaseRepository.findById(TASK_ID)).thenReturn(Mono.empty());
        StepVerifier.create(service.markRunning(TASK_ID, "worker-a", 7L))
            .expectError(IllegalStateException.class)
            .verify();
        AgentTaskLease noFence = lease("worker-a", 7L, NOW.plusSeconds(30));
        noFence.setFencingToken(null);
        when(leaseRepository.findById(TASK_ID)).thenReturn(Mono.just(noFence));
        StepVerifier.create(service.markRunning(TASK_ID, "worker-a", null))
            .expectError(IllegalStateException.class)
            .verify();

        AgentTaskLease taskWithoutFence = new AgentTaskLease();
        taskWithoutFence.setTaskId(TASK_ID);
        assertThat((Mono<?>) ReflectionTestUtils.invokeMethod(
            service, "reclaimLease", taskWithoutFence, NOW)).isNotNull();
        StepVerifier.create((Mono<?>) ReflectionTestUtils.invokeMethod(
                service, "reclaimLease", taskWithoutFence, NOW))
            .verifyComplete();

        service.configureTelemetry(null);
        service.configureTelemetry(OrchestrationTelemetry.noop());
    }

    @Test
    void nullBoardDefaultsAndValidTaskLeaseListingsArePersisted() {
        when(entityTemplate.insert(AgentTaskBoard.class)).thenReturn(boardInsert);
        when(boardInsert.using(any(AgentTaskBoard.class))).thenAnswer(invocation ->
            Mono.just(invocation.getArgument(0)));
        AgentTaskBoardService service = service();
        StepVerifier.create(service.createBoard(null))
            .assertNext(board -> {
                assertThat(board.getName()).isNotBlank();
                assertThat(board.getTenantId()).isNull();
                assertThat(board.getProjectId()).isNull();
                assertThat(board.getWorkspaceId()).isNull();
                assertThat(board.getSessionId()).isNull();
            })
            .verifyComplete();

        AgentTask first = task(TASK_ID, AgentTaskStatus.QUEUED, 0L);
        AgentTask second = task(UUID.randomUUID(), AgentTaskStatus.RUNNING, 1L);
        AgentTaskLease firstLease = lease("worker", 1L, NOW.plusSeconds(30));
        when(taskRepository.findByBoardIdOrderByCreatedAtAsc(BOARD_ID))
            .thenReturn(Flux.just(first, second), Flux.just(first, second));
        when(leaseRepository.findById(first.getId())).thenReturn(Mono.just(firstLease));
        when(leaseRepository.findById(second.getId())).thenReturn(Mono.empty());
        StepVerifier.create(service.listTasks(BOARD_ID)).expectNext(first, second).verifyComplete();
        StepVerifier.create(service.listLeases(BOARD_ID)).expectNext(firstLease).verifyComplete();
    }

    @Test
    void heartbeatDefaultsAndEveryZeroRowFenceFailClosed() {
        AgentTaskLease lease = lease("worker-a", 7L, NOW.plusSeconds(30));
        when(leaseRepository.findById(TASK_ID)).thenReturn(Mono.just(lease));
        when(taskRepository.findById(TASK_ID)).thenReturn(Mono.empty());
        configureRowsUpdated(1L);
        AgentTaskBoardService service = service();
        for (Duration ttl : java.util.Arrays.asList(null, Duration.ZERO, Duration.ofSeconds(-1))) {
            StepVerifier.create(service.heartbeat(TASK_ID, "worker-a", 7L, ttl))
                .expectNext(lease)
                .verifyComplete();
        }

        configureRowsUpdated(0L);
        StepVerifier.create(service.heartbeat(TASK_ID, "worker-a", 7L, Duration.ofSeconds(30)))
            .expectError(IllegalStateException.class)
            .verify();
        StepVerifier.create(service.markRunning(TASK_ID, "worker-a", 7L))
            .expectError(IllegalStateException.class)
            .verify();
        StepVerifier.create(service.complete(TASK_ID, "worker-a", 7L, Map.of()))
            .expectError(IllegalStateException.class)
            .verify();
        StepVerifier.create(service.fail(TASK_ID, "worker-a", 7L, "failed", Map.of()))
            .expectError(IllegalStateException.class)
            .verify();
    }

    @Test
    void staleReclaimCoversDefaultClockAndLostFence() {
        AgentTaskBoardService service = service();
        when(leaseRepository.findByExpiresAtBefore(NOW)).thenReturn(Flux.empty());
        StepVerifier.create(service.reclaimStaleLeases(null)).verifyComplete();

        AgentTaskLease expired = lease("worker", 7L, NOW.minusSeconds(1));
        when(leaseRepository.findByExpiresAtBefore(NOW)).thenReturn(Flux.just(expired));
        when(leaseRepository.deleteById(TASK_ID)).thenReturn(Mono.empty());
        configureRowsUpdated(0L);
        StepVerifier.create(service.reclaimStaleLeases(NOW)).verifyComplete();
        verify(leaseRepository).deleteById(TASK_ID);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void configureRowsUpdated(long rows) {
        DatabaseClient.GenericExecuteSpec spec = org.mockito.Mockito.mock(DatabaseClient.GenericExecuteSpec.class);
        FetchSpec<?> fetch = org.mockito.Mockito.mock(FetchSpec.class);
        when(databaseClient.sql(anyString())).thenReturn(spec);
        when(spec.bind(anyString(), any())).thenAnswer(invocation -> {
            sqlBindings.put(invocation.getArgument(0), invocation.getArgument(1));
            return spec;
        });
        when(spec.fetch()).thenReturn((FetchSpec) fetch);
        when(fetch.rowsUpdated()).thenReturn(Mono.just(rows));
    }

    private AgentTaskBoardService service() {
        OrchestrationTimeSource timeSource = () -> NOW;
        OrchestrationIdSource idSource = namespace -> "task-board".equals(namespace) ? BOARD_ID : TASK_ID;
        return new AgentTaskBoardService(
                boardRepository,
                taskRepository,
                leaseRepository,
                databaseClient,
                entityTemplate,
                new ObjectMapper(),
                timeSource,
                idSource
        );
    }

    private static AgentTaskBoard board(UUID id, Instant createdAt) {
        AgentTaskBoard board = new AgentTaskBoard();
        board.setId(id);
        board.setCreatedAt(createdAt);
        return board;
    }

    private static AgentTask task(UUID id, AgentTaskStatus status, long claimVersion) {
        AgentTask task = new AgentTask();
        task.setId(id);
        task.setStatus(status);
        task.setClaimVersion(claimVersion);
        return task;
    }

    private static AgentTaskLease lease(String workerId, long fencingToken, Instant expiresAt) {
        AgentTaskLease lease = new AgentTaskLease();
        lease.setTaskId(TASK_ID);
        lease.setWorkerId(workerId);
        lease.setFencingToken(fencingToken);
        lease.setClaimedAt(NOW.minusSeconds(10));
        lease.setHeartbeatAt(NOW.minusSeconds(5));
        lease.setExpiresAt(expiresAt);
        return lease;
    }

    private static AgentRuntimeIsolationEnvelope envelope(
            UUID sessionId,
            String tenantId,
            UUID projectId,
            List<String> authorizedTenantIds,
            List<String> authorizedProjectIds,
            List<String> permissions,
            List<String> roles
    ) {
        return new AgentRuntimeIsolationEnvelope(
                sessionId,
                "tester",
                "tester-id",
                roles,
                permissions,
                tenantId,
                projectId == null ? null : projectId.toString(),
                authorizedTenantIds,
                authorizedProjectIds,
                null,
                CapabilityProfile.AGENT,
                "test"
        );
    }
}
