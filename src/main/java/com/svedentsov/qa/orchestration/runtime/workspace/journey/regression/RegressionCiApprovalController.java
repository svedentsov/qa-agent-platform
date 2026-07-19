package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionCiApprovalCoordinator.ApprovalDecision;

/** Protected user boundary for an exact independent J2 CI approval. */
@RestController
@RequestMapping("/api/v1/orchestrator/j2/ci-pauses")
public final class RegressionCiApprovalController {

    private final RegressionCiApprovalCoordinator coordinator;
    private final OrchestrationResourceScopeAuthorizer scopeAuthorizer;

    public RegressionCiApprovalController(
            RegressionCiApprovalCoordinator coordinator,
            OrchestrationResourceScopeAuthorizer scopeAuthorizer
    ) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.scopeAuthorizer = Objects.requireNonNull(scopeAuthorizer, "scopeAuthorizer");
    }

    @GetMapping("/{pauseId}")
    public Mono<RegressionCiApprovalCoordinator.PauseView> find(
            @PathVariable UUID pauseId,
            @RequestParam UUID workspaceId,
            @RequestParam String tenantId,
            @RequestParam UUID projectId,
            @RequestParam UUID sessionId
    ) {
        return authorized(pauseId, new ScopeRequest(
                workspaceId, tenantId, projectId, sessionId));
    }

    @GetMapping("/by-assistant-runs/{assistantRunId}")
    public Mono<RegressionCiApprovalCoordinator.PauseView> findByAssistantRun(
            @PathVariable UUID assistantRunId,
            @RequestParam UUID workspaceId,
            @RequestParam String tenantId,
            @RequestParam UUID projectId,
            @RequestParam UUID sessionId
    ) {
        ScopeRequest scope = new ScopeRequest(workspaceId, tenantId, projectId, sessionId);
        return authorizeScope(scope)
                .then(Mono.defer(() -> coordinator.findByAssistantRun(
                        assistantRunId, scope.workspaceId(), scope.tenantId(),
                        scope.projectId(), scope.sessionId())))
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "J2_CI_APPROVAL_PAUSE_NOT_READY_FOR_ASSISTANT_RUN")))
                .flatMap(view -> matchesScope(view, scope)
                        ? Mono.just(view)
                        : Mono.error(new AccessDeniedException(
                        "J2_CI_APPROVAL_PAUSE_SCOPE_MISMATCH")));
    }

    @PostMapping("/{pauseId}/approvals/renew")
    public Mono<RegressionCiApprovalCoordinator.PauseView> renew(
            @PathVariable UUID pauseId,
            @RequestBody RenewRequest request
    ) {
        RenewRequest body = Objects.requireNonNull(request, "request");
        return authorized(pauseId, body.scope())
                .then(Mono.defer(() -> coordinator.renew(
                        pauseId, body.idempotencyKey())));
    }

    @PostMapping("/{pauseId}/approvals/{approvalId}/approve")
    public Mono<RegressionCiApprovalCoordinator.PauseView> approve(
            @PathVariable UUID pauseId,
            @PathVariable UUID approvalId,
            @RequestBody DecisionRequest request
    ) {
        return decide(pauseId, approvalId, request, ApprovalDecision.APPROVED);
    }

    @PostMapping("/{pauseId}/approvals/{approvalId}/reject")
    public Mono<RegressionCiApprovalCoordinator.PauseView> reject(
            @PathVariable UUID pauseId,
            @PathVariable UUID approvalId,
            @RequestBody DecisionRequest request
    ) {
        return decide(pauseId, approvalId, request, ApprovalDecision.REJECTED);
    }

    private Mono<RegressionCiApprovalCoordinator.PauseView> decide(
            UUID pauseId,
            UUID approvalId,
            DecisionRequest request,
            ApprovalDecision decision
    ) {
        DecisionRequest body = Objects.requireNonNull(request, "request");
        return authorized(pauseId, body.scope())
                .then(Mono.defer(() -> coordinator.decide(
                        new RegressionCiApprovalCoordinator.DecisionCommand(
                                pauseId, approvalId, decision,
                                body.reason(), body.idempotencyKey()))));
    }

    private Mono<RegressionCiApprovalCoordinator.PauseView> authorized(
            UUID pauseId,
            ScopeRequest scope
    ) {
        ScopeRequest exact = Objects.requireNonNull(scope, "scope");
        return authorizeScope(exact)
                .then(Mono.defer(() -> coordinator.belongsToScope(
                        pauseId, exact.workspaceId(), exact.tenantId(),
                        exact.projectId(), exact.sessionId())))
                .filter(Boolean.TRUE::equals)
                .switchIfEmpty(Mono.error(new AccessDeniedException(
                        "J2_CI_APPROVAL_PAUSE_SCOPE_MISMATCH")))
                .then(Mono.defer(() -> coordinator.find(pauseId)))
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "J2_CI_APPROVAL_PAUSE_NOT_FOUND")))
                .flatMap(view -> matchesScope(view, exact)
                        ? Mono.just(view)
                        : Mono.error(new AccessDeniedException(
                        "J2_CI_APPROVAL_PAUSE_SCOPE_MISMATCH")));
    }

    private Mono<Void> authorizeScope(ScopeRequest scope) {
        return scopeAuthorizer.verify(scope.tenantId(), scope.projectId(), scope.sessionId());
    }

    private boolean matchesScope(
            RegressionCiApprovalCoordinator.PauseView view,
            ScopeRequest scope
    ) {
        return view.workspaceId().equals(scope.workspaceId());
    }

    public record ScopeRequest(
            UUID workspaceId,
            String tenantId,
            UUID projectId,
            UUID sessionId
    ) {
        public ScopeRequest {
            Objects.requireNonNull(workspaceId, "workspaceId");
            tenantId = text(tenantId, "tenantId", 120);
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(sessionId, "sessionId");
        }
    }

    public record RenewRequest(
            UUID workspaceId,
            String tenantId,
            UUID projectId,
            UUID sessionId,
            String idempotencyKey
    ) {
        public RenewRequest {
            new ScopeRequest(workspaceId, tenantId, projectId, sessionId);
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 160);
        }

        ScopeRequest scope() {
            return new ScopeRequest(workspaceId, tenantId, projectId, sessionId);
        }
    }

    public record DecisionRequest(
            UUID workspaceId,
            String tenantId,
            UUID projectId,
            UUID sessionId,
            String reason,
            String idempotencyKey
    ) {
        public DecisionRequest {
            new ScopeRequest(workspaceId, tenantId, projectId, sessionId);
            reason = text(reason, "reason", 4_000);
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 160);
        }

        ScopeRequest scope() {
            return new ScopeRequest(workspaceId, tenantId, projectId, sessionId);
        }
    }

    private static String text(String value, String field, int maxLength) {
        String result = Objects.requireNonNull(value, field).trim();
        if (result.isEmpty() || result.length() > maxLength) {
            throw new IllegalArgumentException(field + " is empty or too long");
        }
        return result;
    }
}
