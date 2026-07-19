package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantAccessGuard;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantWorkspaceScopeDirectory;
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

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.ReviewDisposition;

/** Protected UI/API boundary for one exact J7 QA-lead decision review. */
@RestController
@RequestMapping("/api/v1/orchestrator/j7/review-pauses")
public final class ReleaseGateApprovalController {

    private final ReleaseGateApprovalCoordinator coordinator;
    private final OrchestrationResourceScopeAuthorizer scopeAuthorizer;
    private final QaAssistantWorkspaceScopeDirectory workspaceScopes;
    private final QaAssistantAccessGuard accessGuard;

    public ReleaseGateApprovalController(
        ReleaseGateApprovalCoordinator coordinator,
        OrchestrationResourceScopeAuthorizer scopeAuthorizer,
        QaAssistantWorkspaceScopeDirectory workspaceScopes,
        QaAssistantAccessGuard accessGuard
    ) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.scopeAuthorizer = Objects.requireNonNull(scopeAuthorizer, "scopeAuthorizer");
        this.workspaceScopes = Objects.requireNonNull(workspaceScopes, "workspaceScopes");
        this.accessGuard = Objects.requireNonNull(accessGuard, "accessGuard");
    }

    @GetMapping("/{requestId}")
    public Mono<ReleaseGateApprovalCoordinator.ReviewView> find(
        @PathVariable UUID requestId,
        @RequestParam UUID workspaceId,
        @RequestParam String tenantId,
        @RequestParam UUID projectId,
        @RequestParam UUID sessionId
    ) {
        ScopeRequest scope = new ScopeRequest(workspaceId, tenantId, projectId, sessionId);
        return authorized(requestId, scope);
    }

    @GetMapping("/workspace-scopes/{workspaceId}/by-assistant-runs/{assistantRunId}")
    public Mono<ReleaseGateApprovalCoordinator.ReviewView> findByAssistantRun(
        @PathVariable UUID workspaceId,
        @PathVariable UUID assistantRunId
    ) {
        UUID exactWorkspaceId = Objects.requireNonNull(workspaceId, "workspaceId");
        UUID exactRunId = Objects.requireNonNull(assistantRunId, "assistantRunId");
        return workspaceScopes.resolve(exactWorkspaceId)
            .switchIfEmpty(Mono.error(new AccessDeniedException(
                "J7_REVIEW_WORKSPACE_NOT_FOUND")))
            .flatMap(scope -> accessGuard.verify(scope)
                .then(Mono.defer(() -> coordinator.findByAssistantRun(exactRunId)))
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                    "J7_REVIEW_FOR_ASSISTANT_RUN_NOT_FOUND")))
                .flatMap(view -> {
                    boolean exactScope = view.request().workspaceId().equals(exactWorkspaceId)
                        && view.tenantId().equals(scope.tenantId())
                        && view.projectId().equals(scope.projectId())
                        && view.sessionId().equals(scope.sessionId());
                    return exactScope
                        ? Mono.just(view)
                        : Mono.error(new AccessDeniedException("J7_REVIEW_SCOPE_MISMATCH"));
                }));
    }

    @PostMapping("/{requestId}/approvals/acknowledge")
    public Mono<ReleaseGateApprovalCoordinator.ReviewView> acknowledge(
        @PathVariable UUID requestId,
        @RequestBody DecisionRequest request
    ) {
        return decide(requestId, request, ReviewDisposition.ACKNOWLEDGED);
    }

    @PostMapping("/{requestId}/approvals/reject")
    public Mono<ReleaseGateApprovalCoordinator.ReviewView> reject(
        @PathVariable UUID requestId,
        @RequestBody DecisionRequest request
    ) {
        return decide(requestId, request, ReviewDisposition.REJECTED);
    }

    private Mono<ReleaseGateApprovalCoordinator.ReviewView> decide(
        UUID requestId,
        DecisionRequest request,
        ReviewDisposition disposition
    ) {
        DecisionRequest body = Objects.requireNonNull(request, "request");
        return authorized(requestId, body.scope())
            .then(Mono.defer(() -> coordinator.decide(
                new ReleaseGateApprovalCoordinator.ReviewDecisionCommand(
                    requestId, disposition, body.reason(), body.idempotencyKey()))));
    }

    private Mono<ReleaseGateApprovalCoordinator.ReviewView> authorized(
        UUID requestId,
        ScopeRequest scope
    ) {
        ScopeRequest exact = Objects.requireNonNull(scope, "scope");
        return scopeAuthorizer.verify(exact.tenantId(), exact.projectId(), exact.sessionId())
            .then(Mono.defer(() -> coordinator.find(requestId)))
            .switchIfEmpty(Mono.error(new IllegalArgumentException(
                "J7_REVIEW_REQUEST_NOT_FOUND")))
            .flatMap(view -> {
                boolean exactScope = view.request().workspaceId().equals(exact.workspaceId())
                    && view.tenantId().equals(exact.tenantId())
                    && view.projectId().equals(exact.projectId())
                    && view.sessionId().equals(exact.sessionId());
                if (!exactScope) {
                    return Mono.error(new AccessDeniedException("J7_REVIEW_SCOPE_MISMATCH"));
                }
                return Mono.just(view);
            });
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

    private static String text(String value, String field, int maximum) {
        String result = Objects.requireNonNull(value, field).trim();
        if (result.isEmpty() || result.length() > maximum) {
            throw new IllegalArgumentException(field + " is empty or too long");
        }
        return result;
    }
}
