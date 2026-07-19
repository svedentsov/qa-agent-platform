package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;

@RestController
@RequestMapping("/api/v1/orchestrator/qa-assistant")
public final class QaAssistantController {

    private final QaAssistantUseCases useCases;
    private final QaAssistantAccessGuard accessGuard;
    private final QaIntentCatalog catalog;
    private final QaAssistantApprovalWorkflow approvals;
    private final QaAssistantWorkspaceScopeDirectory scopeDirectory;

    public QaAssistantController(
        QaAssistantUseCases useCases,
        QaAssistantAccessGuard accessGuard,
        QaIntentCatalog catalog,
        QaAssistantApprovalWorkflow approvals,
        QaAssistantWorkspaceScopeDirectory scopeDirectory
    ) {
        this.useCases = Objects.requireNonNull(useCases, "useCases");
        this.accessGuard = Objects.requireNonNull(accessGuard, "accessGuard");
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.approvals = Objects.requireNonNull(approvals, "approvals");
        this.scopeDirectory = Objects.requireNonNull(scopeDirectory, "scopeDirectory");
    }

    @GetMapping("/intents")
    public List<IntentOption> intents() {
        return catalog.options();
    }

    @GetMapping("/workspace-scopes/{workspaceId}")
    public Mono<AssistantScope> workspaceScope(@PathVariable UUID workspaceId) {
        return scopeDirectory.resolve(workspaceId)
            .flatMap(scope -> accessGuard.verify(scope).thenReturn(scope))
            .onErrorMap(
                error -> error instanceof AccessDeniedException
                    || error instanceof ResourceNotFoundException,
                ignored -> unavailableWorkspace()
            );
    }

    @GetMapping("/workspace-scopes")
    public Flux<QaAssistantWorkspaceScopeDirectory.WorkspaceScopeOption> workspaceScopes() {
        return scopeDirectory.list()
            .concatMap(option -> accessGuard.verify(option.scope())
                .thenReturn(option)
                .onErrorResume(AccessDeniedException.class, ignored -> Mono.empty()))
            .take(200);
    }

    private ResourceNotFoundException unavailableWorkspace() {
        return new ResourceNotFoundException("QA_ASSISTANT_WORKSPACE_UNAVAILABLE");
    }

    @PostMapping("/sessions")
    public Mono<AssistantSessionSnapshot> createSession(
        @RequestBody QaAssistantApiDtos.CreateSessionRequest request
    ) {
        CreateSessionCommand command = Objects.requireNonNull(request, "request").toCommand();
        return authorize(command.scope(), command.scope().sessionId())
            .then(Mono.defer(() -> useCases.createSession(command)));
    }

    @PostMapping("/sessions/{sessionId}/plan")
    public Mono<AssistantSessionSnapshot> showPlan(
        @PathVariable UUID sessionId,
        @RequestBody QaAssistantApiDtos.ShowPlanRequest request
    ) {
        ShowPlanCommand command = Objects.requireNonNull(request, "request").toCommand();
        return authorize(command.scope(), sessionId)
            .then(Mono.defer(() -> useCases.showPlan(command)));
    }

    @PostMapping("/sessions/{sessionId}/clarifications")
    public Mono<AssistantSessionSnapshot> answerClarifications(
        @PathVariable UUID sessionId,
        @RequestBody QaAssistantApiDtos.AnswerClarificationsRequest request
    ) {
        AnswerClarificationsCommand command = Objects.requireNonNull(request, "request").toCommand();
        return authorize(command.scope(), sessionId)
            .then(Mono.defer(() -> useCases.answerClarifications(command)));
    }

    @PostMapping("/sessions/{sessionId}/run")
    public Mono<AssistantSessionSnapshot> startRun(
        @PathVariable UUID sessionId,
        @RequestBody QaAssistantApiDtos.StartRunRequest request
    ) {
        StartRunCommand command = Objects.requireNonNull(request, "request").toCommand();
        return authorize(command.scope(), sessionId)
            .then(Mono.defer(() -> useCases.startRun(command)));
    }

    @PostMapping("/sessions/{sessionId}/synchronize")
    public Mono<AssistantSessionSnapshot> synchronizeRun(
        @PathVariable UUID sessionId,
        @RequestBody QaAssistantApiDtos.SynchronizeRunRequest request
    ) {
        SynchronizeRunCommand command = Objects.requireNonNull(request, "request").toCommand();
        return authorize(command.scope(), sessionId)
            .then(Mono.defer(() -> useCases.synchronizeRun(command)));
    }

    @GetMapping("/sessions/{sessionId}")
    public Mono<AssistantSessionSnapshot> reconnect(
        @PathVariable UUID sessionId,
        @RequestParam String tenantId,
        @RequestParam UUID projectId,
        @RequestParam UUID workspaceId
    ) {
        AssistantScope scope = new AssistantScope(
            tenantId, projectId, sessionId, workspaceId
        );
        return authorize(scope, sessionId)
            .then(Mono.defer(() -> useCases.reconnect(scope)));
    }

    @PostMapping("/sessions/{sessionId}/approvals")
    public Mono<QaAssistantApprovalWorkflow.ApprovalView> requestApproval(
        @PathVariable UUID sessionId,
        @RequestBody QaAssistantApiDtos.ApprovalRequestRequest request
    ) {
        QaAssistantApprovalWorkflow.ApprovalRequestCommand command =
            Objects.requireNonNull(request, "request").toCommand();
        return authorize(command.scope(), sessionId)
            .then(requireDangerousPlan(command.scope(), command.planHash()))
            .then(Mono.defer(() -> approvals.request(command)));
    }

    @GetMapping("/sessions/{sessionId}/approvals/{approvalId}")
    public Mono<QaAssistantApprovalWorkflow.ApprovalView> findApproval(
        @PathVariable UUID sessionId,
        @PathVariable UUID approvalId,
        @RequestParam String tenantId,
        @RequestParam UUID projectId,
        @RequestParam UUID workspaceId
    ) {
        AssistantScope scope = new AssistantScope(
            tenantId, projectId, sessionId, workspaceId
        );
        return authorize(scope, sessionId)
            .then(Mono.defer(() -> approvals.find(approvalId)))
            .flatMap(view -> view.scope().equals(scope)
                ? Mono.just(view)
                : Mono.error(new SecurityException(
                    "QA_ASSISTANT_APPROVAL_SCOPE_MISMATCH")));
    }

    @PostMapping("/sessions/{sessionId}/approvals/{approvalId}/approve")
    public Mono<QaAssistantApprovalWorkflow.ApprovalView> approve(
        @PathVariable UUID sessionId,
        @PathVariable UUID approvalId,
        @RequestBody QaAssistantApiDtos.ApprovalDecisionRequest request
    ) {
        return decideApproval(
            sessionId, approvalId, request,
            QaAssistantApprovalWorkflow.ApprovalDecision.APPROVED
        );
    }

    @PostMapping("/sessions/{sessionId}/approvals/{approvalId}/reject")
    public Mono<QaAssistantApprovalWorkflow.ApprovalView> reject(
        @PathVariable UUID sessionId,
        @PathVariable UUID approvalId,
        @RequestBody QaAssistantApiDtos.ApprovalDecisionRequest request
    ) {
        return decideApproval(
            sessionId, approvalId, request,
            QaAssistantApprovalWorkflow.ApprovalDecision.REJECTED
        );
    }

    private Mono<QaAssistantApprovalWorkflow.ApprovalView> decideApproval(
        UUID sessionId,
        UUID approvalId,
        QaAssistantApiDtos.ApprovalDecisionRequest request,
        QaAssistantApprovalWorkflow.ApprovalDecision decision
    ) {
        QaAssistantApprovalWorkflow.ApprovalDecisionCommand command =
            Objects.requireNonNull(request, "request").toCommand(approvalId, decision);
        return authorize(command.scope(), sessionId)
            .then(requireDangerousPlan(command.scope(), command.planHash()))
            .then(Mono.defer(() -> approvals.decide(command)));
    }

    private Mono<AssistantPlan> requireDangerousPlan(
        AssistantScope scope,
        String planHash
    ) {
        return useCases.reconnect(scope)
            .flatMap(snapshot -> snapshot.state() == SessionState.READY_TO_RUN
                && snapshot.activeRun().isEmpty()
                ? snapshot.latestPlan()
                .filter(plan -> plan.planHash().equals(planHash)
                    && plan.status() == PlanStatus.READY
                    && plan.risk() == ActionRisk.DANGEROUS)
                .map(Mono::just)
                .orElseGet(() -> Mono.error(new IllegalStateException(
                    "QA_ASSISTANT_DANGEROUS_PLAN_NOT_READY")))
                : Mono.error(new IllegalStateException(
                    "QA_ASSISTANT_DANGEROUS_PLAN_NOT_READY")));
    }

    private Mono<Void> authorize(AssistantScope scope, UUID pathSessionId) {
        if (!scope.sessionId().equals(pathSessionId)) {
            return Mono.error(new SecurityException(
                "QA_ASSISTANT_PATH_SESSION_SCOPE_MISMATCH"
            ));
        }
        return accessGuard.verify(scope);
    }
}
