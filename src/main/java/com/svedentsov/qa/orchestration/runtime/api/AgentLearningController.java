package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateService;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateStatus;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateQuery;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateType;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningDiagnosticsService;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningEvaluationService;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningGateVerdict;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningPromotionRequest;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningPromotionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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
        )).map(AgentLearningApiDtos.Candidate::from);
    }

    @GetMapping("/candidates/{candidateId}")
    @Operation(summary = "Get agent learning candidate")
    public Mono<AgentLearningApiDtos.Candidate> getCandidate(@PathVariable UUID candidateId) {
        return candidateService.get(candidateId).map(AgentLearningApiDtos.Candidate::from);
    }

    @GetMapping("/candidates/{candidateId}/details")
    @Operation(summary = "Get redacted learning candidate details")
    public Mono<AgentLearningApiDtos.CandidateDetails> getCandidateDetails(@PathVariable UUID candidateId) {
        return candidateService.get(candidateId).map(AgentLearningApiDtos.CandidateDetails::from);
    }

    @GetMapping("/candidates/{candidateId}/events")
    @Operation(summary = "List candidate audit events")
    public Flux<AgentLearningApiDtos.Event> events(
            @PathVariable UUID candidateId,
            @RequestParam(defaultValue = "100") int limit
    ) {
        return candidateService.events(candidateId, limit).map(AgentLearningApiDtos.Event::from);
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
        return evaluationService.evaluate(candidateId, safe.toServiceRequest())
                .map(AgentLearningApiDtos.EvaluationRun::from);
    }

    @GetMapping("/candidates/{candidateId}/evaluations")
    @Operation(summary = "List candidate evaluation runs")
    public Flux<AgentLearningApiDtos.EvaluationRun> evaluations(
            @PathVariable UUID candidateId,
            @RequestParam(defaultValue = "100") int limit
    ) {
        return evaluationService.list(candidateId, limit).map(AgentLearningApiDtos.EvaluationRun::from);
    }

    @PostMapping("/candidates/{candidateId}/promote")
    @Operation(summary = "Promote a learning candidate")
    public Mono<AgentLearningApiDtos.PromotionResponse> promote(
            @PathVariable UUID candidateId,
            @RequestBody(required = false) AgentLearningApiDtos.PromotionRequest request
    ) {
        AgentLearningPromotionRequest serviceRequest = request == null
                ? new AgentLearningPromotionRequest("agent-learning", "", null)
                : request.toServiceRequest();
        return promotionService.promote(candidateId, serviceRequest)
                .map(AgentLearningApiDtos.PromotionResponse::from);
    }

    @PostMapping("/candidates/{candidateId}/rollback")
    @Operation(summary = "Roll back a promoted/canary learning candidate")
    public Mono<AgentLearningApiDtos.PromotionResponse> rollback(
            @PathVariable UUID candidateId,
            @RequestBody(required = false) AgentLearningApiDtos.PromotionRequest request
    ) {
        AgentLearningPromotionRequest serviceRequest = request == null
                ? new AgentLearningPromotionRequest("agent-learning", "", null)
                : request.toServiceRequest();
        return promotionService.rollback(candidateId, serviceRequest)
                .map(AgentLearningApiDtos.PromotionResponse::from);
    }

    @PostMapping("/candidates/{candidateId}/reject")
    @Operation(summary = "Reject a learning candidate with audit reason")
    public Mono<AgentLearningApiDtos.Candidate> reject(
            @PathVariable UUID candidateId,
            @RequestBody(required = false) AgentLearningApiDtos.DecisionRequest request
    ) {
        AgentLearningApiDtos.DecisionRequest safe = request == null
                ? new AgentLearningApiDtos.DecisionRequest(null, null)
                : request;
        return candidateService.reject(candidateId, safe.toServiceRequest())
                .map(AgentLearningApiDtos.Candidate::from);
    }
}
