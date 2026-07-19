package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.agent.orchestration.model.ApprovalStatus;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.orchestration.runtime.AgentAsyncDelegationRegistry;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeDiagnosticsService;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.approval.AgentRuntimeApprovalDecisionResult;
import com.svedentsov.qa.orchestration.runtime.approval.AgentRuntimeApprovalResumeService;
import com.svedentsov.qa.orchestration.runtime.checkpoint.AgentRuntimeCheckpointResumeResponse;
import com.svedentsov.qa.orchestration.runtime.checkpoint.AgentRuntimeCheckpointResumeService;
import com.svedentsov.qa.orchestration.runtime.control.AgentRuntimeControlService;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationDatabaseClock;
import com.svedentsov.qa.orchestration.runtime.delegation.DurableDelegationStore;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposal;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposalService;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposalStatus;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposalType;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTask;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoard;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoardService;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskClaim;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskDispatcher;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskLease;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskRequest;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskStatus;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentRuntimeControllerTaskBoardTest {

    @Mock
    private AgentRuntimeDiagnosticsService diagnosticsService;

    @Mock
    private AgentRuntimeControlService controlService;

    @Mock
    private AgentRuntimeApprovalResumeService approvalResumeService;

    @Mock
    private AgentRuntimeUpdateProposalService updateProposalService;

    @Mock
    private OrchestrationResourceScopeAuthorizer resourceScopeAuthorizer;

    @Mock
    private DurableDelegationStore durableDelegationStore;

    @Mock
    private DelegationDatabaseClock delegationDatabaseClock;

    @Mock
    private AgentRuntimeCheckpointResumeService checkpointResumeService;

    @Mock
    private AgentTaskBoardService taskBoardService;

    @Mock
    private AgentTaskDispatcher taskDispatcher;

    @Mock
    private AgentRuntimeTrajectoryService trajectoryService;

    private AgentAsyncDelegationRegistry asyncDelegationRegistry;

    private WebTestClient webTestClient;

    @BeforeEach
    void setUp() {
        asyncDelegationRegistry = new AgentAsyncDelegationRegistry(
                1,
                com.svedentsov.qa.orchestration.support.DeterministicOrchestrationSources.fixedTime(),
                com.svedentsov.qa.orchestration.support.DeterministicOrchestrationSources.sequentialIds());
        org.mockito.Mockito.lenient().when(resourceScopeAuthorizer.verify(
                org.mockito.ArgumentMatchers.nullable(String.class),
                org.mockito.ArgumentMatchers.nullable(UUID.class),
                org.mockito.ArgumentMatchers.nullable(UUID.class)
        )).thenReturn(Mono.empty());
        org.mockito.Mockito.lenient().when(resourceScopeAuthorizer.verifyRequiredSession(
                org.mockito.ArgumentMatchers.nullable(UUID.class)
        )).thenReturn(Mono.empty());
        org.mockito.Mockito.lenient().when(resourceScopeAuthorizer.verifyAtLeastOneScope(
                org.mockito.ArgumentMatchers.nullable(String.class),
                org.mockito.ArgumentMatchers.nullable(UUID.class),
                org.mockito.ArgumentMatchers.nullable(UUID.class)
        )).thenReturn(Mono.empty());
        org.mockito.Mockito.lenient().when(durableDelegationStore.list(
                org.mockito.ArgumentMatchers.nullable(UUID.class),
                org.mockito.ArgumentMatchers.nullable(UUID.class),
                eq(200)
        )).thenReturn(Flux.empty());
        org.mockito.Mockito.lenient().when(durableDelegationStore.find(any(UUID.class)))
                .thenReturn(Mono.empty());
        webTestClient = WebTestClient
                .bindToController(new AgentRuntimeController(
                        diagnosticsService,
                        controlService
                ), new AgentRuntimeAsyncDelegationController(
                        asyncDelegationRegistry,
                        durableDelegationStore,
                        delegationDatabaseClock,
                        resourceScopeAuthorizer
                ), new AgentRuntimeApprovalController(
                        approvalResumeService
                ), new AgentRuntimeUpdateProposalController(
                        updateProposalService,
                        resourceScopeAuthorizer
                ), new AgentRuntimeCheckpointController(
                        checkpointResumeService
                ), new AgentRuntimeTrajectoryController(
                        trajectoryService,
                        resourceScopeAuthorizer
                ), new AgentRuntimeTaskBoardController(
                        taskBoardService,
                        taskDispatcher,
                        resourceScopeAuthorizer
                ))
                .webFilter((exchange, chain) -> {
                    String actor = exchange.getRequest().getHeaders().getFirst("X-Test-Authenticated-User");
                    Mono<Void> result = chain.filter(exchange);
                    return actor == null || actor.isBlank()
                            ? result
                            : result.contextWrite(context -> context.put(
                            RequestIdentity.CONTEXT_KEY,
                            RequestIdentity.serverFixed(
                                    actor, actor, java.util.List.of("ROLE_REVIEWER"),
                                    java.util.List.of("AGENT_RUNTIME_APPROVAL_REVIEW"),
                                    java.util.List.of(), java.util.List.of()
                            )
                    ));
                })
                .build();
    }

    @Test
    void invalidatesRuntimeCatalogWithTypedGenerationResponse() {
        when(diagnosticsService.invalidateCatalog()).thenReturn(7L);

        webTestClient.post()
                .uri("/api/v1/orchestrator/agent-runtime/catalog/invalidate")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.generation").isEqualTo(7);

        verify(diagnosticsService).invalidateCatalog();
    }

    @Test
    void approvesRuntimeApprovalThroughRuntimeApi() {
        UUID approvalId = UUID.randomUUID();
        PendingApproval approval = approval(approvalId, ApprovalStatus.APPROVED);
        approval.setApprovedBy("reviewer-1");
        approval.setComment("Looks safe");

        AgentRuntimeObservation execution = new AgentRuntimeObservation(
                "knowledge-ci-cd-pipeline",
                AgentRuntimeObservation.Status.SUCCESS,
                "Конвейер завершен.",
                Map.of("approvalSatisfied", true)
        );

        when(approvalResumeService.approveAndExecute(eq(approvalId), eq("reviewer-1"), eq("Looks safe")))
                .thenReturn(Mono.just(AgentRuntimeApprovalDecisionResult.from(approval, execution)));

        webTestClient.post()
                .uri("/api/v1/orchestrator/agent-runtime/approvals/{approvalId}/approve", approvalId)
                .header("X-Test-Authenticated-User", "reviewer-1")
                .bodyValue(Map.of(
                        "actorUserId", "reviewer-1",
                        "comment", "Looks safe"
                ))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(approvalId.toString())
                .jsonPath("$.status").isEqualTo("APPROVED")
                .jsonPath("$.approvedBy").isEqualTo("reviewer-1")
                .jsonPath("$.context").doesNotExist()
                .jsonPath("$.execution.status").isEqualTo("SUCCESS")
                .jsonPath("$.execution.summary").isEqualTo("Конвейер завершен.");
    }

    @Test
    void returnsRuntimeApprovalThroughRuntimeApi() {
        UUID approvalId = UUID.randomUUID();
        PendingApproval approval = approval(approvalId, ApprovalStatus.REJECTED);
        approval.setRejectedBy("reviewer-2");

        when(approvalResumeService.readForCurrentReviewer(approvalId)).thenReturn(Mono.just(approval));

        webTestClient.get()
                .uri("/api/v1/orchestrator/agent-runtime/approvals/{approvalId}", approvalId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(approvalId.toString())
                .jsonPath("$.status").isEqualTo("REJECTED")
                .jsonPath("$.rejectedBy").isEqualTo("reviewer-2")
                .jsonPath("$.context").doesNotExist();
    }

    @Test
    void exposesAsyncDelegationCapacityRejectionAndCancellationThroughRuntimeApi() {
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        String metadataSecret = "TOKEN_SECRET_ASYNC_METADATA_API_20260630";
        AgentAsyncDelegationRegistry.Registration accepted = asyncDelegationRegistry.register(
                parentExecutionId,
                childExecutionId,
                "read-only-checklist",
                "Run long background checklist with Bearer SECRET_DELEGATION_123",
                Map.of(
                        "source", "api-test",
                        "sessionId", sessionId.toString(),
                        "authorization", "Bearer " + metadataSecret,
                        "debug", Map.of("rawPrompt", "prompt token=" + metadataSecret)
                )
        );
        AgentAsyncDelegationRegistry.Registration rejected = asyncDelegationRegistry.register(
                parentExecutionId,
                UUID.randomUUID(),
                "read-only-checklist",
                "Run second background checklist",
                Map.of("source", "api-test", "sessionId", sessionId.toString())
        );

        assertThat(accepted.accepted()).isTrue();
        assertThat(rejected.accepted()).isFalse();

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/orchestrator/agent-runtime/async-delegations")
                        .queryParam("parentExecutionId", parentExecutionId)
                        .queryParam("sessionId", sessionId)
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].handleId").isEqualTo(accepted.entry().handleId().toString())
                .jsonPath("$[0].status").isEqualTo("RUNNING")
                .jsonPath("$[0].metadata.rawPromptIncluded").isEqualTo(false)
                .jsonPath("$[0].metadata.authorization").value((String value) ->
                        assertThat(value).isEqualTo(AgentRuntimeRedactor.REDACTED))
                .jsonPath("$[0].metadata.debug.rawPrompt").value((String value) ->
                        assertThat(value).isEqualTo(AgentRuntimeRedactor.REDACTED))
                .jsonPath("$[0].metadata").value((Map<?, ?> value) ->
                        assertThat(value.toString()).doesNotContain(metadataSecret))
                .jsonPath("$[0].subtaskPreview").value((String value) -> {
                    assertThat(value).contains("[скрыто]");
                    assertThat(value).doesNotContain("SECRET_DELEGATION_123");
                })
                .jsonPath("$[1].handleId").isEqualTo(rejected.entry().handleId().toString())
                .jsonPath("$[1].status").isEqualTo("REJECTED")
                .jsonPath("$[1].failureReason").isEqualTo("BACKGROUND_CAPACITY_EXCEEDED");

        webTestClient.post()
                .uri("/api/v1/orchestrator/agent-runtime/async-delegations/{handleId}/cancel", accepted.entry().handleId())
                .bodyValue(Map.of("reason", "Stop active background child"))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.outcome").isEqualTo("REQUESTED")
                .jsonPath("$.handleId").isEqualTo(accepted.entry().handleId().toString())
                .jsonPath("$.status").isEqualTo("CANCELLED")
                .jsonPath("$.failureReason").isEqualTo("Stop active background child");

        webTestClient.get()
                .uri("/api/v1/orchestrator/agent-runtime/async-delegations/{handleId}", accepted.entry().handleId())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("CANCELLED")
                .jsonPath("$.childExecutionId").isEqualTo(childExecutionId.toString());
    }

    @Test
    void filtersAsyncDelegationsAndProcessesBySessionIdWithHumanReadableTaskPreview() {
        UUID sessionId = UUID.randomUUID();
        UUID otherSessionId = UUID.randomUUID();
        AgentAsyncDelegationRegistry.Registration expected = asyncDelegationRegistry.register(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "read-only-checklist",
                "use delegate task target read-only-checklist background child result reentry. Сложный сценарий SESSION_FILTER_MARKER: проверить фоновой дочерний запуск.",
                Map.of("source", "api-test", "sessionId", sessionId.toString())
        );
        asyncDelegationRegistry.register(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "read-only-checklist",
                "use delegate task target read-only-checklist background child result reentry. OTHER_SESSION_MARKER",
                Map.of("source", "api-test", "sessionId", otherSessionId.toString())
        );
        asyncDelegationRegistry.complete(
                expected.entry().handleId(),
                new AgentRuntimeObservation(
                        "read-only-checklist",
                        AgentRuntimeObservation.Status.SUCCESS,
                        "Готово",
                        Map.of()
                )
        );

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/orchestrator/agent-runtime/async-delegations")
                        .queryParam("sessionId", sessionId)
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].handleId").isEqualTo(expected.entry().handleId().toString())
                .jsonPath("$[0].subtaskPreview").value((String value) -> assertThat(value)
                        .contains("Сложный сценарий SESSION_FILTER_MARKER")
                        .doesNotContain("use delegate task target", "background child result reentry"))
                .jsonPath("$[1]").doesNotExist();

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/orchestrator/agent-runtime/processes")
                        .queryParam("sessionId", sessionId)
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].processId").isEqualTo(expected.entry().handleId().toString())
                .jsonPath("$[1]").doesNotExist();
    }

    @Test
    void exposesReadOnlyRuntimeProcessesWithRedactedPreview() {
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentAsyncDelegationRegistry.Registration registration = asyncDelegationRegistry.register(
                parentExecutionId,
                childExecutionId,
                "read-only-checklist",
                "Run background checklist",
                Map.of("source", "api-test", "sessionId", sessionId.toString())
        );
        asyncDelegationRegistry.complete(
                registration.entry().handleId(),
                new AgentRuntimeObservation(
                        "read-only-checklist",
                        AgentRuntimeObservation.Status.SUCCESS,
                        "Completed with token=TOKEN_SECRET_123",
                        Map.of()
                )
        );

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/orchestrator/agent-runtime/processes")
                        .queryParam("parentExecutionId", parentExecutionId)
                        .queryParam("sessionId", sessionId)
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].processId").isEqualTo(registration.entry().handleId().toString())
                .jsonPath("$[0].status").isEqualTo("SUCCEEDED")
                .jsonPath("$[0].readOnly").isEqualTo(true)
                .jsonPath("$[0].redacted").isEqualTo(true)
                .jsonPath("$[0].outputPreview").value((String value) -> assertThat(value).doesNotContain("TOKEN_SECRET_123"))
                .jsonPath("$[0].links.parentExecutionId").isEqualTo(parentExecutionId.toString())
                .jsonPath("$[0].links.childExecutionId").isEqualTo(childExecutionId.toString())
                .jsonPath("$[0].links.handleId").isEqualTo(registration.entry().handleId().toString());
    }


    @Test
    void rejectsRuntimeApprovalThroughRuntimeApi() {
        UUID approvalId = UUID.randomUUID();
        PendingApproval approval = approval(approvalId, ApprovalStatus.REJECTED);
        approval.setRejectedBy("reviewer-2");
        approval.setRejectionReason("Not enough context");

        when(approvalResumeService.rejectAndPublish(eq(approvalId), eq("reviewer-2"), eq("Not enough context")))
                .thenReturn(Mono.just(approval));

        webTestClient.post()
                .uri("/api/v1/orchestrator/agent-runtime/approvals/{approvalId}/reject", approvalId)
                .header("X-Test-Authenticated-User", "reviewer-2")
                .bodyValue(Map.of(
                        "actorUserId", "reviewer-2",
                        "rejectionReason", "Not enough context"
                ))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(approvalId.toString())
                .jsonPath("$.status").isEqualTo("REJECTED")
                .jsonPath("$.rejectedBy").isEqualTo("reviewer-2")
                .jsonPath("$.rejectionReason").isEqualTo("Not enough context")
                .jsonPath("$.context").doesNotExist();
    }

    @Test
    void listsRuntimeUpdateProposalsThroughRedactedRuntimeApi() {
        UUID sessionId = UUID.randomUUID();
        UUID proposalId = UUID.randomUUID();
        AgentRuntimeUpdateProposal proposal = proposal(
                proposalId,
                AgentRuntimeUpdateProposalType.SKILL_UPDATE,
                AgentRuntimeUpdateProposalStatus.PENDING,
                sessionId
        );
        proposal.setPayloadJson("{\"patch\":\"SECRET_SKILL_PATCH\"}");
        proposal.setDetailsJson("{\"raw\":\"SECRET_DETAILS\"}");

        when(updateProposalService.list(eq(sessionId), eq(AgentRuntimeUpdateProposalStatus.PENDING), eq(25)))
                .thenReturn(Flux.just(proposal));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/orchestrator/agent-runtime/update-proposals")
                        .queryParam("sessionId", sessionId)
                        .queryParam("status", "PENDING")
                        .queryParam("limit", "25")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].id").isEqualTo(proposalId.toString())
                .jsonPath("$[0].proposalType").isEqualTo("SKILL_UPDATE")
                .jsonPath("$[0].status").isEqualTo("PENDING")
                .jsonPath("$[0].targetRef").isEqualTo("skill:api-e2e")
                .jsonPath("$[0].payloadRedacted").isEqualTo(true)
                .jsonPath("$[0].detailsRedacted").isEqualTo(true)
                .jsonPath("$[0].payloadJson").doesNotExist()
                .jsonPath("$[0].detailsJson").doesNotExist();
    }

    @Test
    void approvesRuntimeUpdateProposalThroughRuntimeApi() {
        UUID sessionId = UUID.randomUUID();
        UUID proposalId = UUID.randomUUID();
        AgentRuntimeUpdateProposal proposal = proposal(
                proposalId,
                AgentRuntimeUpdateProposalType.SKILL_UPDATE,
                AgentRuntimeUpdateProposalStatus.APPROVED,
                sessionId
        );
        proposal.setDecidedBy("reviewer-1");
        proposal.setDecisionReason("Looks safe");
        proposal.setDecidedAt(Instant.now());

        when(updateProposalService.approve(eq(proposalId), eq("reviewer-1"), eq("Looks safe")))
                .thenReturn(Mono.just(proposal));
        when(updateProposalService.get(proposalId)).thenReturn(Mono.just(proposal));

        webTestClient.post()
                .uri("/api/v1/orchestrator/agent-runtime/update-proposals/{proposalId}/approve", proposalId)
                .bodyValue(Map.of(
                        "actorUserId", "reviewer-1",
                        "comment", "Looks safe"
                ))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(proposalId.toString())
                .jsonPath("$.status").isEqualTo("APPROVED")
                .jsonPath("$.decidedBy").isEqualTo("reviewer-1")
                .jsonPath("$.decisionReason").isEqualTo("Looks safe")
                .jsonPath("$.payloadRedacted").isEqualTo(true)
                .jsonPath("$.detailsRedacted").isEqualTo(true)
                .jsonPath("$.payloadJson").doesNotExist();
    }

    @Test
    void resumesRuntimeCheckpointThroughRuntimeApi() {
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        when(checkpointResumeService.resume(eq(taskId), eq("reviewer-1")))
                .thenReturn(Mono.just(new AgentRuntimeCheckpointResumeResponse(
                        taskId,
                        sessionId,
                        "RESUMED",
                        "E2E040_RECOVERABLE_RESUMED_FROM_CHECKPOINT",
                        "E2E040_RECOVERABLE",
                        true
                )));

        webTestClient.post()
                .uri("/api/v1/orchestrator/agent-runtime/checkpoints/{taskId}/resume", taskId)
                .bodyValue(Map.of(
                        "actorUserId", "reviewer-1",
                        "comment", "Resume it"
                ))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.taskId").isEqualTo(taskId.toString())
                .jsonPath("$.sessionId").isEqualTo(sessionId.toString())
                .jsonPath("$.status").isEqualTo("RESUMED")
                .jsonPath("$.answer").isEqualTo("E2E040_RECOVERABLE_RESUMED_FROM_CHECKPOINT")
                .jsonPath("$.marker").isEqualTo("E2E040_RECOVERABLE")
                .jsonPath("$.resumed").isEqualTo(true);
    }

    @Test
    void returnsTaskBoardSnapshotWithTasksAndLeases() {
        UUID boardId = UUID.randomUUID();
        AgentTaskBoard board = board(boardId);
        AgentTask task = task(boardId, AgentTaskStatus.CLAIMED);
        AgentTaskLease lease = lease(task.getId(), "worker-1");

        when(taskBoardService.requireBoardAccess(eq(boardId), any())).thenReturn(Mono.just(board));
        when(taskBoardService.listTasks(boardId)).thenReturn(Flux.just(task));
        when(taskBoardService.listLeases(boardId)).thenReturn(Flux.just(lease));

        webTestClient.get()
                .uri("/api/v1/orchestrator/agent-runtime/task-boards/{boardId}", boardId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.board.id").isEqualTo(boardId.toString())
                .jsonPath("$.tasks[0].status").isEqualTo("CLAIMED")
                .jsonPath("$.leases[0].workerId").isEqualTo("worker-1")
                .jsonPath("$.counts.CLAIMED").isEqualTo(1);
    }

    @Test
    void rejectsTaskBoardSnapshotOutsideIsolationScope() {
        UUID boardId = UUID.randomUUID();

        when(taskBoardService.requireBoardAccess(eq(boardId), any()))
                .thenReturn(Mono.error(new AccessDeniedException("Task board is outside the current runtime isolation scope.")));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/orchestrator/agent-runtime/task-boards/{boardId}")
                        .queryParam("sessionId", UUID.randomUUID())
                        .build(boardId))
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void enqueuesTaskThroughPathBoardId() {
        UUID boardId = UUID.randomUUID();
        AgentTaskBoard board = board(boardId);
        AgentTask queued = task(boardId, AgentTaskStatus.QUEUED);

        when(taskBoardService.requireBoardAccess(eq(boardId), any())).thenReturn(Mono.just(board));
        when(taskBoardService.enqueueTask(any(AgentTaskRequest.class))).thenReturn(Mono.just(queued));

        webTestClient.post()
                .uri("/api/v1/orchestrator/agent-runtime/task-boards/{boardId}/tasks", boardId)
                .bodyValue(Map.of(
                        "assignedAgent", "root-cause-analyzer",
                        "capabilityProfile", "AGENT",
                        "input", Map.of("query", "Inspect durable task board")
                ))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.boardId").isEqualTo(boardId.toString())
                .jsonPath("$.status").isEqualTo("QUEUED");

        ArgumentCaptor<AgentTaskRequest> requestCaptor = ArgumentCaptor.forClass(AgentTaskRequest.class);
        verify(taskBoardService).enqueueTask(requestCaptor.capture());
        assertThat(requestCaptor.getValue().boardId()).isEqualTo(boardId);
        assertThat(requestCaptor.getValue().assignedAgent()).isEqualTo("root-cause-analyzer");
        assertThat(requestCaptor.getValue().capabilityProfile()).isEqualTo(CapabilityProfile.AGENT);
        assertThat(requestCaptor.getValue().input()).containsEntry("query", "Inspect durable task board");
    }

    @Test
    void enqueuesTaskWithScopedSessionIdInInputPayload() {
        UUID boardId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentTaskBoard board = board(boardId);
        AgentTask queued = task(boardId, AgentTaskStatus.QUEUED);

        when(taskBoardService.requireBoardAccess(eq(boardId), any())).thenReturn(Mono.just(board));
        when(taskBoardService.enqueueTask(any(AgentTaskRequest.class))).thenReturn(Mono.just(queued));

        webTestClient.post()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/orchestrator/agent-runtime/task-boards/{boardId}/tasks")
                        .queryParam("sessionId", sessionId)
                        .build(boardId))
                .bodyValue(Map.of(
                        "assignedAgent", "root-cause-analyzer",
                        "capabilityProfile", "AGENT",
                        "input", Map.of("query", "Inspect durable task board")
                ))
                .exchange()
                .expectStatus().isOk();

        ArgumentCaptor<AgentTaskRequest> requestCaptor = ArgumentCaptor.forClass(AgentTaskRequest.class);
        verify(taskBoardService).enqueueTask(requestCaptor.capture());
        assertThat(requestCaptor.getValue().input())
                .containsEntry("query", "Inspect durable task board")
                .containsEntry("sessionId", sessionId.toString());
    }

    @Test
    void rejectsTaskInputSessionIdOutsideScopedRequestBeforeEnqueue() {
        UUID boardId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID otherSessionId = UUID.randomUUID();

        webTestClient.post()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/orchestrator/agent-runtime/task-boards/{boardId}/tasks")
                        .queryParam("sessionId", sessionId)
                        .build(boardId))
                .bodyValue(Map.of(
                        "assignedAgent", "root-cause-analyzer",
                        "capabilityProfile", "AGENT",
                        "input", Map.of(
                                "query", "Inspect durable task board",
                                "sessionId", otherSessionId.toString()
                        )
                ))
                .exchange()
                .expectStatus().isBadRequest();

        verify(taskBoardService, never()).enqueueTask(any(AgentTaskRequest.class));
    }

    @Test
    void redactsTaskBoardTaskPayloadsInRuntimeApi() {
        UUID boardId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        String secret = "TOKEN_SECRET_TASK_BOARD_API_20260630";
        String leaseSecret = "TOKEN_SECRET_TASK_BOARD_LEASE_20260630";
        AgentTaskBoard board = board(boardId);
        AgentTask task = task(boardId, AgentTaskStatus.BLOCKED);
        task.setInputPayload("{\"query\":\"Inspect token=" + secret + "\"}");
        task.setResultPayload("{\"message\":\"Failed with token=" + secret + "\"}");
        task.setBlockedReason("Failure token=" + secret);
        AgentTaskLease lease = lease(task.getId(), "worker token=" + leaseSecret);

        when(taskBoardService.requireBoardAccess(eq(boardId), any())).thenReturn(Mono.just(board));
        when(taskBoardService.listTasks(boardId)).thenReturn(Flux.just(task));
        when(taskBoardService.listLeases(boardId)).thenReturn(Flux.just(lease));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/orchestrator/agent-runtime/task-boards/{boardId}")
                        .queryParam("sessionId", sessionId)
                        .build(boardId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.tasks[0].inputPayload")
                .value((String value) -> assertThat(value)
                        .doesNotContain(secret)
                        .contains(AgentRuntimeRedactor.REDACTED))
                .jsonPath("$.tasks[0].resultPayload")
                .value((String value) -> assertThat(value)
                        .doesNotContain(secret)
                        .contains(AgentRuntimeRedactor.REDACTED))
                .jsonPath("$.tasks[0].blockedReason")
                .value((String value) -> assertThat(value)
                        .doesNotContain(secret)
                        .contains(AgentRuntimeRedactor.REDACTED))
                .jsonPath("$.leases[0].workerId")
                .value((String value) -> assertThat(value)
                        .doesNotContain(leaseSecret)
                        .contains(AgentRuntimeRedactor.REDACTED));
    }

    @Test
    void claimsNextTaskWithWorkerLease() {
        UUID boardId = UUID.randomUUID();
        AgentTask task = task(boardId, AgentTaskStatus.CLAIMED);
        AgentTaskLease lease = lease(task.getId(), "worker-2");

        when(taskBoardService.claimNext(eq(boardId), eq("worker-2"), any(Duration.class), any()))
                .thenReturn(Mono.just(new AgentTaskClaim(task, lease)));

        webTestClient.post()
                .uri("/api/v1/orchestrator/agent-runtime/task-boards/{boardId}/claim", boardId)
                .bodyValue(Map.of("workerId", "worker-2", "leaseTtlSeconds", 7))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.task.status").isEqualTo("CLAIMED")
                .jsonPath("$.lease.workerId").isEqualTo("worker-2");
    }

    @Test
    void failsTaskThroughWorkerCommand() {
        UUID boardId = UUID.randomUUID();
        AgentTaskBoard board = board(boardId);
        AgentTask claimed = task(boardId, AgentTaskStatus.CLAIMED);
        AgentTask blocked = task(boardId, AgentTaskStatus.BLOCKED);
        blocked.setId(claimed.getId());
        blocked.setFailureCount(3);
        blocked.setBlockedReason("failure limit reached");

        when(taskBoardService.getTask(claimed.getId())).thenReturn(Mono.just(claimed));
        when(taskBoardService.requireBoardAccess(eq(boardId), any())).thenReturn(Mono.just(board));
        when(taskBoardService.fail(eq(claimed.getId()), eq("worker-3"), eq(7L), eq("failure limit reached"), any()))
                .thenReturn(Mono.just(blocked));

        webTestClient.post()
                .uri("/api/v1/orchestrator/agent-runtime/task-boards/tasks/{taskId}/fail", claimed.getId())
                .bodyValue(Map.of(
                        "workerId", "worker-3",
                        "fencingToken", 7,
                        "leaseTtlSeconds", 7,
                        "reason", "failure limit reached",
                        "result", Map.of("attempt", 3)
                ))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("BLOCKED")
                .jsonPath("$.blockedReason").isEqualTo("failure limit reached")
                .jsonPath("$.failureCount").isEqualTo(3);

        verify(taskBoardService).fail(eq(claimed.getId()), eq("worker-3"), eq(7L), eq("failure limit reached"), any());
    }

    @Test
    void redactsWorkerCommandSecretsBeforeCallingTaskBoardService() {
        UUID boardId = UUID.randomUUID();
        String secret = "TOKEN_SECRET_WORKER_COMMAND_API_20260630";
        String rawWorkerId = "worker token=" + secret;
        String rawReason = "failure authorization=Bearer " + secret;
        String safeWorkerId = AgentRuntimeRedactor.redactText(rawWorkerId);
        String safeReason = AgentRuntimeRedactor.redactText(rawReason);
        AgentTaskBoard board = board(boardId);
        AgentTask claimed = task(boardId, AgentTaskStatus.CLAIMED);
        AgentTask failed = task(boardId, AgentTaskStatus.QUEUED);
        failed.setId(claimed.getId());

        when(taskBoardService.getTask(claimed.getId())).thenReturn(Mono.just(claimed));
        when(taskBoardService.requireBoardAccess(eq(boardId), any())).thenReturn(Mono.just(board));
        when(taskBoardService.fail(eq(claimed.getId()), eq(safeWorkerId), eq(8L), eq(safeReason), any()))
                .thenReturn(Mono.just(failed));

        webTestClient.post()
                .uri("/api/v1/orchestrator/agent-runtime/task-boards/tasks/{taskId}/fail", claimed.getId())
                .bodyValue(Map.of(
                        "workerId", rawWorkerId,
                        "reason", rawReason,
                        "fencingToken", 8
                ))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("QUEUED");

        verify(taskBoardService).fail(
                eq(claimed.getId()),
                eq(safeWorkerId),
                eq(8L),
                eq(safeReason),
                argThat(payload -> {
                    assertThat(payload.toString())
                            .contains(AgentRuntimeRedactor.REDACTED)
                            .doesNotContain(secret);
                    return true;
                })
        );
    }

    @Test
    void completesTaskWithDefaultTypedMessagePayload() {
        UUID boardId = UUID.randomUUID();
        AgentTaskBoard board = board(boardId);
        AgentTask claimed = task(boardId, AgentTaskStatus.CLAIMED);
        AgentTask completed = task(boardId, AgentTaskStatus.SUCCEEDED);
        completed.setId(claimed.getId());

        when(taskBoardService.getTask(claimed.getId())).thenReturn(Mono.just(claimed));
        when(taskBoardService.requireBoardAccess(eq(boardId), any())).thenReturn(Mono.just(board));
        when(taskBoardService.complete(eq(claimed.getId()), eq("worker-4"), eq(9L), any()))
                .thenReturn(Mono.just(completed));

        webTestClient.post()
                .uri("/api/v1/orchestrator/agent-runtime/task-boards/tasks/{taskId}/complete", claimed.getId())
                .bodyValue(Map.of("workerId", "worker-4", "fencingToken", 9))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("SUCCEEDED");

        verify(taskBoardService).complete(
                eq(claimed.getId()),
                eq("worker-4"),
                eq(9L),
                argThat(payload -> {
                    assertThat(payload)
                            .containsOnlyKeys("message")
                            .containsEntry("message", "Задача завершена через API управления.");
                    return true;
                })
        );
    }

    private AgentTaskBoard board(UUID boardId) {
        AgentTaskBoard board = new AgentTaskBoard();
        board.setId(boardId);
        board.setName("Runtime board");
        board.setCreatedAt(Instant.now());
        board.setUpdatedAt(Instant.now());
        return board;
    }

    private AgentTask task(UUID boardId, AgentTaskStatus status) {
        Instant now = Instant.now();
        AgentTask task = new AgentTask();
        task.setId(UUID.randomUUID());
        task.setBoardId(boardId);
        task.setStatus(status);
        task.setAssignedAgent("root-cause-analyzer");
        task.setCapabilityProfile("AGENT");
        task.setInputPayload("{\"query\":\"Inspect durable task board\"}");
        task.setFailureCount(0);
        task.setTraceId("trace-1");
        task.setCreatedAt(now);
        task.setUpdatedAt(now);
        return task;
    }

    private AgentTaskLease lease(UUID taskId, String workerId) {
        Instant now = Instant.now();
        AgentTaskLease lease = new AgentTaskLease();
        lease.setTaskId(taskId);
        lease.setWorkerId(workerId);
        lease.setClaimedAt(now);
        lease.setHeartbeatAt(now);
        lease.setExpiresAt(now.plusSeconds(30));
        return lease;
    }

    private PendingApproval approval(UUID approvalId, ApprovalStatus status) {
        Instant now = Instant.now();
        return PendingApproval.builder()
                .id(approvalId.toString())
                .actionToApprove("CALL_PIPELINE knowledge-ci-cd-pipeline")
                .context("{\"source\":\"agent-runtime\",\"sideEffectBlocked\":true}")
                .status(status)
                .createdAt(now)
                .expiresAt(now.plusSeconds(3600))
                .build();
    }

    private AgentRuntimeUpdateProposal proposal(
            UUID proposalId,
            AgentRuntimeUpdateProposalType type,
            AgentRuntimeUpdateProposalStatus status,
            UUID sessionId
    ) {
        Instant now = Instant.now();
        AgentRuntimeUpdateProposal proposal = new AgentRuntimeUpdateProposal();
        proposal.setId(proposalId);
        proposal.setProposalType(type.name());
        proposal.setStatus(status.name());
        proposal.setSessionId(sessionId);
        proposal.setSourceAgent("runtime-planner");
        proposal.setTargetRef("skill:api-e2e");
        proposal.setSummary("Add retry checklist");
        proposal.setRationale("Reusable procedure");
        proposal.setCreatedAt(now);
        proposal.setUpdatedAt(now);
        return proposal;
    }
}
