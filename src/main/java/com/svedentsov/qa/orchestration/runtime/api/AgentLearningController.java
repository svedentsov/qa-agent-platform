package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateService;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidate;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateStatus;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateQuery;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateType;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningDiagnosticsService;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningDecisionRequest;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningEvaluationService;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningGateVerdict;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningPromotionRequest;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningPromotionService;
import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;

/**
 * Описывает вложенный компонент Agent Learning Controller, используемый в контуре HTTP API agent runtime.
 */
@RestController
@RequestMapping("/api/v1/orchestrator/agent-runtime/learning")
@RequiredArgsConstructor
@Tag(name = "Agent Learning", description = "Evidence-based learning candidates, evaluations, promotion and rollback")
public class AgentLearningController {

    private final AgentLearningCandidateService candidateService;
    private final AgentLearningEvaluationService evaluationService;
    private final AgentLearningPromotionService promotionService;
    private final AgentLearningDiagnosticsService diagnosticsService;
    private final OrchestrationResourceScopeAuthorizer scopeAuthorizer;

    @GetMapping("/diagnostics")
    @Operation(summary = "Get learning loop rollout flags, dashboard counters and alert hints")
    public Mono<AgentLearningApiDtos.Diagnostics> diagnostics() {
        return diagnosticsService.diagnostics().map(AgentLearningApiDtos.Diagnostics::from);
    }

    @GetMapping("/candidates")
    @Operation(summary = "List agent learning candidates")
    public Flux<AgentLearningApiDtos.Candidate> listCandidates(
            @RequestParam(required = false) AgentLearningCandidateStatus status,
            @RequestParam(required = false) AgentLearningCandidateType candidateType,
            @RequestParam(required = false) String runtimeModeId,
            @RequestParam(required = false) String targetRef,
            @RequestParam(required = false) AgentLearningGateVerdict gateVerdict,
            @RequestParam(required = false) String tenantId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String workspaceId,
            @RequestParam(required = false) UUID sourceTrajectoryId,
            @RequestParam(defaultValue = "100") int limit
    ) {
        return candidateService.list(new AgentLearningCandidateQuery(
                status,
                candidateType,
                runtimeModeId,
                targetRef,
                gateVerdict,
                tenantId,
                projectId,
                workspaceId,
                sourceTrajectoryId,
                limit
        )).concatMap(candidate -> requireAccess(candidate)
                        .thenReturn(candidate)
                        .onErrorResume(AccessDeniedException.class, ignored -> Mono.empty()))
                .map(AgentLearningApiDtos.Candidate::from);
    }

    @GetMapping("/candidates/{candidateId}")
    @Operation(summary = "Get agent learning candidate")
    public Mono<AgentLearningApiDtos.Candidate> getCandidate(@PathVariable UUID candidateId) {
        return authorizedCandidate(candidateId).map(AgentLearningApiDtos.Candidate::from);
    }

    @GetMapping("/candidates/{candidateId}/details")
    @Operation(summary = "Get redacted learning candidate details")
    public Mono<AgentLearningApiDtos.CandidateDetails> getCandidateDetails(@PathVariable UUID candidateId) {
        return authorizedCandidate(candidateId).map(AgentLearningApiDtos.CandidateDetails::from);
    }

    @GetMapping("/candidates/{candidateId}/events")
    @Operation(summary = "List candidate audit events")
    public Flux<AgentLearningApiDtos.Event> events(
            @PathVariable UUID candidateId,
            @RequestParam(defaultValue = "100") int limit
    ) {
        return authorizedCandidate(candidateId)
                .thenMany(candidateService.events(candidateId, limit))
                .map(AgentLearningApiDtos.Event::from);
    }

    @PostMapping("/candidates/{candidateId}/evaluate")
    @Operation(summary = "Evaluate a learning candidate against trajectory evidence")
    public Mono<AgentLearningApiDtos.EvaluationRun> evaluate(
            @PathVariable UUID candidateId,
            @RequestBody(required = false) AgentLearningApiDtos.EvaluationRequest request
    ) {
        AgentLearningApiDtos.EvaluationRequest safe = request == null
                ? new AgentLearningApiDtos.EvaluationRequest(null, null, null, null)
                : request;
        return authorizedCandidate(candidateId)
                .then(Mono.defer(() -> evaluationService.evaluate(candidateId, safe.toServiceRequest())))
                .map(AgentLearningApiDtos.EvaluationRun::from);
    }

    @GetMapping("/candidates/{candidateId}/evaluations")
    @Operation(summary = "List candidate evaluation runs")
    public Flux<AgentLearningApiDtos.EvaluationRun> evaluations(
            @PathVariable UUID candidateId,
            @RequestParam(defaultValue = "100") int limit
    ) {
        return authorizedCandidate(candidateId)
                .thenMany(evaluationService.list(candidateId, limit))
                .map(AgentLearningApiDtos.EvaluationRun::from);
    }

    @PostMapping("/candidates/{candidateId}/promote")
    @Operation(summary = "Promote a learning candidate")
    public Mono<AgentLearningApiDtos.PromotionResponse> promote(
            @PathVariable UUID candidateId,
            @RequestBody(required = false) AgentLearningApiDtos.PromotionRequest request
    ) {
        return Mono.deferContextual(contextView -> {
            AgentLearningPromotionRequest serviceRequest = new AgentLearningPromotionRequest(
                    AgentRuntimeApiSupport.authenticatedActor(contextView),
                    request == null ? "" : request.reason(),
                    request == null ? null : request.promotionMode()
            );
            return authorizedCandidate(candidateId)
                    .then(Mono.defer(() -> promotionService.promote(candidateId, serviceRequest)));
        })
                .map(AgentLearningApiDtos.PromotionResponse::from);
    }

    @PostMapping("/candidates/{candidateId}/rollback")
    @Operation(summary = "Roll back a promoted/canary learning candidate")
    public Mono<AgentLearningApiDtos.PromotionResponse> rollback(
            @PathVariable UUID candidateId,
            @RequestBody(required = false) AgentLearningApiDtos.PromotionRequest request
    ) {
        return Mono.deferContextual(contextView -> {
            AgentLearningPromotionRequest serviceRequest = new AgentLearningPromotionRequest(
                    AgentRuntimeApiSupport.authenticatedActor(contextView),
                    request == null ? "" : request.reason(),
                    request == null ? null : request.promotionMode()
            );
            return authorizedCandidate(candidateId)
                    .then(Mono.defer(() -> promotionService.rollback(candidateId, serviceRequest)));
        })
                .map(AgentLearningApiDtos.PromotionResponse::from);
    }

    @PostMapping("/candidates/{candidateId}/reject")
    @Operation(summary = "Reject a learning candidate with audit reason")
    public Mono<AgentLearningApiDtos.Candidate> reject(
            @PathVariable UUID candidateId,
            @RequestBody(required = false) AgentLearningApiDtos.DecisionRequest request
    ) {
        return Mono.deferContextual(contextView -> {
            AgentLearningDecisionRequest serviceRequest = new AgentLearningDecisionRequest(
                    AgentRuntimeApiSupport.authenticatedActor(contextView),
                    request == null ? null : request.reason()
            );
            return authorizedCandidate(candidateId)
                    .then(Mono.defer(() -> candidateService.reject(candidateId, serviceRequest)));
        })
                .map(AgentLearningApiDtos.Candidate::from);
    }

    @PostMapping("/canary/approvals/sign")
    @Operation(summary = "Issue one server-verified signature for a reviewed canary")
    public Mono<ApprovalSignature> signCanaryApproval(
            @RequestBody PromotionApprovalClaim claim
    ) {
        return authorizedCandidate(claim.candidateId())
                .then(Mono.defer(() -> promotionService.signCanaryApproval(claim)));
    }

    @PostMapping("/canary/plans")
    @Operation(summary = "Start a reviewed canary from server-owned candidate and evaluation data")
    public Mono<CanaryPlan> startCanary(@RequestBody StartCanaryCommand command) {
        return authorizedCandidate(command.candidate().candidateId())
                .then(Mono.defer(() -> promotionService.startCanary(command)));
    }

    @PostMapping("/canary/plans/{planId}/admissions/{exposureId}")
    @Operation(summary = "Route the current trusted subject through a reviewed canary plan")
    public Mono<ExposureReceipt> admitCanary(
            @PathVariable UUID planId,
            @PathVariable UUID exposureId
    ) {
        return authorizedPlan(planId)
                .then(Mono.defer(() -> promotionService.admitCanary(planId, exposureId)));
    }

    @PostMapping("/canary/plans/{planId}/monitor/{monitoringId}")
    @Operation(summary = "Evaluate recorded canary calls and automatically roll back on regression")
    public Mono<MonitoringResult> monitorCanary(
            @PathVariable UUID planId,
            @PathVariable UUID monitoringId
    ) {
        return authorizedPlan(planId)
                .then(Mono.defer(() -> promotionService.monitorCanary(planId, monitoringId)));
    }

    @PostMapping("/canary/emergency-stop")
    @Operation(summary = "Persist an administrator emergency stop and roll back matching plans")
    public Mono<EmergencyStopResult> emergencyStopCanary(
            @Valid @RequestBody AgentLearningApiDtos.CanaryEmergencyStopRequest requested
    ) {
        Mono<Void> access = requested.target().scope() == EmergencyScope.GLOBAL
                ? scopeAuthorizer.verifyGlobalScopeAllowed(true)
                : scopeAuthorizer.verify(
                        requested.target().tenantId(), requested.target().projectId(), null);
        return access.then(Mono.defer(() -> promotionService.emergencyStopCanary(
                requested.stopId(), requested.target(), requested.reason())));
    }

    private Mono<AgentLearningCandidate> authorizedCandidate(UUID candidateId) {
        return candidateService.get(candidateId)
                .flatMap(candidate -> requireAccess(candidate).thenReturn(candidate));
    }

    private Mono<CanaryPlan> authorizedPlan(UUID planId) {
        return promotionService.canaryPlan(planId)
                .flatMap(plan -> scopeAuthorizer
                        .verify(plan.scope().tenantId(), plan.scope().projectId(), null)
                        .thenReturn(plan));
    }

    private Mono<Void> requireAccess(AgentLearningCandidate candidate) {
        return scopeAuthorizer.verify(candidate.getTenantId(), candidate.getProjectId(), candidate.getSessionId());
    }
}
