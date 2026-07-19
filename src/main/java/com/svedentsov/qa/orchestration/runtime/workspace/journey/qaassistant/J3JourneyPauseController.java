package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3JourneyPauseContracts.*;

/** Protected UI boundary for the three exact J3 decisions. */
@RestController
@RequestMapping("/api/v1/orchestrator/j3/pauses")
public final class J3JourneyPauseController {

    private final J3JourneyPauseCoordinator coordinator;
    private final OrchestrationResourceScopeAuthorizer authorizer;

    public J3JourneyPauseController(
            J3JourneyPauseCoordinator coordinator,
            OrchestrationResourceScopeAuthorizer authorizer
    ) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.authorizer = Objects.requireNonNull(authorizer, "authorizer");
    }

    @GetMapping("/by-assistant-runs/{assistantRunId}")
    public Mono<PauseView> findByAssistantRun(
            @PathVariable UUID assistantRunId,
            @RequestParam UUID workspaceId,
            @RequestParam String tenantId,
            @RequestParam UUID projectId,
            @RequestParam UUID sessionId
    ) {
        ScopeRequest scope = new ScopeRequest(workspaceId, tenantId, projectId, sessionId);
        return authorize(scope)
                .then(Mono.defer(() -> coordinator.findByAssistantRun(
                        assistantRunId, scope.workspaceId(), scope.tenantId(),
                        scope.projectId(), scope.sessionId())))
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "J3_PAUSE_NOT_READY_FOR_ASSISTANT_RUN")));
    }

    @GetMapping("/{pauseId}")
    public Mono<PauseView> find(
            @PathVariable UUID pauseId,
            @RequestParam UUID workspaceId,
            @RequestParam String tenantId,
            @RequestParam UUID projectId,
            @RequestParam UUID sessionId
    ) {
        return authorized(pauseId, new ScopeRequest(
                workspaceId, tenantId, projectId, sessionId));
    }

    @GetMapping("/{pauseId}/candidate-runs")
    public Flux<CandidateRun> candidates(
            @PathVariable UUID pauseId,
            @RequestParam UUID workspaceId,
            @RequestParam String tenantId,
            @RequestParam UUID projectId,
            @RequestParam UUID sessionId
    ) {
        ScopeRequest scope = new ScopeRequest(workspaceId, tenantId, projectId, sessionId);
        return authorized(pauseId, scope)
                .thenMany(Flux.defer(() -> coordinator.candidates(pauseId)));
    }

    @PostMapping("/{pauseId}/approvals/{approvalId}/approve")
    public Mono<PauseView> approve(
            @PathVariable UUID pauseId,
            @PathVariable UUID approvalId,
            @RequestBody DecisionRequest request
    ) {
        return decide(pauseId, approvalId, request, UserDecision.APPROVED);
    }

    @PostMapping("/{pauseId}/approvals/{approvalId}/reject")
    public Mono<PauseView> reject(
            @PathVariable UUID pauseId,
            @PathVariable UUID approvalId,
            @RequestBody DecisionRequest request
    ) {
        return decide(pauseId, approvalId, request, UserDecision.REJECTED);
    }

    private Mono<PauseView> decide(
            UUID pauseId,
            UUID approvalId,
            DecisionRequest request,
            UserDecision decision
    ) {
        DecisionRequest body = Objects.requireNonNull(request, "request");
        return authorized(pauseId, body.scope())
                .then(Mono.defer(() -> coordinator.decide(new DecisionCommand(
                        pauseId, approvalId, decision, body.selectedRunRef(),
                        body.reason(), body.idempotencyKey()))));
    }

    private Mono<PauseView> authorized(UUID pauseId, ScopeRequest scope) {
        return authorize(scope)
                .then(Mono.defer(() -> coordinator.belongsToScope(
                        pauseId, scope.workspaceId(), scope.tenantId(),
                        scope.projectId(), scope.sessionId())))
                .filter(Boolean.TRUE::equals)
                .switchIfEmpty(Mono.error(new AccessDeniedException("J3_PAUSE_SCOPE_MISMATCH")))
                .then(Mono.defer(() -> coordinator.find(pauseId)))
                .switchIfEmpty(Mono.error(new IllegalArgumentException("J3_PAUSE_NOT_FOUND")));
    }

    private Mono<Void> authorize(ScopeRequest scope) {
        return authorizer.verify(scope.tenantId(), scope.projectId(), scope.sessionId());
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
            String selectedRunRef,
            String reason,
            String idempotencyKey
    ) {
        public DecisionRequest {
            new ScopeRequest(workspaceId, tenantId, projectId, sessionId);
            selectedRunRef = selectedRunRef == null ? "" : selectedRunRef.strip();
            if (selectedRunRef.length() > 256) {
                throw new IllegalArgumentException("selectedRunRef is too long");
            }
            reason = text(reason, "reason", 4_000);
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 160);
        }

        ScopeRequest scope() {
            return new ScopeRequest(workspaceId, tenantId, projectId, sessionId);
        }
    }

    private static String text(String value, String field, int maximum) {
        String result = Objects.requireNonNull(value, field).strip();
        if (result.isEmpty() || result.length() > maximum || result.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(field + " is empty or too long");
        }
        return result;
    }
}
