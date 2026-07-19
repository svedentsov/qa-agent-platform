package com.svedentsov.qa.orchestration.memory;

import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidenceQueryPort;
import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.context.ContextView;

import java.util.Map;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Experience Memory Controller, используемый в контуре памяти опыта агентов.
 */
@RestController
@RequestMapping("/api/v1/agent-experience-memory")
@RequiredArgsConstructor
@Tag(name = "Agent Experience Memory", description = "Evidence-backed working memory records for agent runtime")
public class AgentExperienceMemoryController {

    private final AgentExperienceMemoryService memoryService;
    private final CompletedRunEvidenceQueryPort completedRunQuery;
    private final OrchestrationResourceScopeAuthorizer scopeAuthorizer;

    @GetMapping("/diagnostics")
    @Operation(summary = "Get experience memory diagnostics")
    public Mono<AgentExperienceMemoryDiagnostics> diagnostics() {
        return memoryService.diagnostics();
    }

    @PostMapping("/records")
    @Operation(summary = "Create experience memory record")
    public Mono<AgentExperienceMemoryApiDtos.RecordResponse> create(
        @RequestBody AgentExperienceMemoryApiDtos.CreateRecordRequest request
    ) {
        AgentExperienceCreateRequest serviceRequest = request.toServiceRequest();
        return scopeAuthorizer.verifyStringScopes(
                        serviceRequest.tenantId(),
                        serviceRequest.projectId(),
                        serviceRequest.sourceSessionId() == null ? null : serviceRequest.sourceSessionId().toString()
                )
                .then(Mono.defer(() -> scopeAuthorizer.verifyGlobalScopeAllowed(serviceRequest.globalScope())))
                .then(Mono.defer(() -> memoryService.create(serviceRequest)))
                .map(AgentExperienceMemoryApiDtos.RecordResponse::from);
    }

    @PostMapping("/extract/trajectory/{trajectoryId}")
    @Operation(summary = "Extract experience memory from runtime trajectory")
    public Mono<AgentExperienceMemoryApiDtos.RecordResponse> extractTrajectory(@PathVariable UUID trajectoryId) {
        return completedRunQuery.findById(trajectoryId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Trajectory not found: " + trajectoryId)))
                .flatMap(trajectory -> scopeAuthorizer.verifyRequiredSession(trajectory.sessionId())
                        .then(Mono.defer(() -> memoryService.extractFromCompletedRun(trajectory))))
                .map(AgentExperienceMemoryApiDtos.RecordResponse::from);
    }

    @GetMapping("/records")
    @Operation(summary = "List experience memory records")
    public Flux<AgentExperienceMemoryApiDtos.RecordResponse> records(
        @RequestParam(required = false) ExperienceStatus status,
        @RequestParam(defaultValue = "100") int limit
    ) {
        return memoryService.list(status, limit)
                .concatMap(record -> requireAccess(record)
                        .thenReturn(record)
                        .onErrorResume(AccessDeniedException.class, ignored -> Mono.empty()))
                .map(AgentExperienceMemoryApiDtos.RecordResponse::from);
    }

    @GetMapping("/records/{recordId}")
    @Operation(summary = "Get experience memory record")
    public Mono<AgentExperienceMemoryApiDtos.RecordResponse> get(@PathVariable UUID recordId) {
        return authorizedRecord(recordId).map(AgentExperienceMemoryApiDtos.RecordResponse::from);
    }

    @GetMapping("/records/{recordId}/events")
    @Operation(summary = "List experience memory audit events")
    public Flux<AgentExperienceMemoryApiDtos.AuditEventResponse> events(
        @PathVariable UUID recordId,
        @RequestParam(defaultValue = "100") int limit
    ) {
        return authorizedRecord(recordId)
                .thenMany(memoryService.events(recordId, limit))
                .map(AgentExperienceMemoryApiDtos.AuditEventResponse::from);
    }

    @PostMapping("/records/{recordId}/activate")
    @Operation(summary = "Activate reviewed experience memory")
    public Mono<AgentExperienceMemoryApiDtos.RecordResponse> activate(
        @PathVariable UUID recordId,
        @RequestBody(required = false) AgentExperienceMemoryApiDtos.ReviewRequest request
    ) {
        return Mono.deferContextual(contextView -> authorizedRecord(recordId)
                        .then(Mono.defer(() -> memoryService.activate(
                                recordId, authenticatedActor(contextView), request == null ? "" : request.reason()
                        ))))
                .map(AgentExperienceMemoryApiDtos.RecordResponse::from);
    }

    @PostMapping("/records/{recordId}/reject")
    @Operation(summary = "Reject experience memory")
    public Mono<AgentExperienceMemoryApiDtos.RecordResponse> reject(
        @PathVariable UUID recordId,
        @RequestBody(required = false) AgentExperienceMemoryApiDtos.ReviewRequest request
    ) {
        return Mono.deferContextual(contextView -> authorizedRecord(recordId)
                        .then(Mono.defer(() -> memoryService.reject(
                                recordId, authenticatedActor(contextView), request == null ? "" : request.reason()
                        ))))
                .map(AgentExperienceMemoryApiDtos.RecordResponse::from);
    }

    @PostMapping("/records/{recordId}/archive")
    @Operation(summary = "Archive experience memory")
    public Mono<AgentExperienceMemoryApiDtos.RecordResponse> archive(
        @PathVariable UUID recordId,
        @RequestBody(required = false) AgentExperienceMemoryApiDtos.ReviewRequest request
    ) {
        return Mono.deferContextual(contextView -> authorizedRecord(recordId)
                        .then(Mono.defer(() -> memoryService.archive(
                                recordId, authenticatedActor(contextView), request == null ? "" : request.reason()
                        ))))
                .map(AgentExperienceMemoryApiDtos.RecordResponse::from);
    }

    @PostMapping("/records/{recordId}/mark-stale")
    @Operation(summary = "Mark experience memory stale")
    public Mono<AgentExperienceMemoryApiDtos.RecordResponse> markStale(
        @PathVariable UUID recordId,
        @RequestBody(required = false) AgentExperienceMemoryApiDtos.ReviewRequest request
    ) {
        return Mono.deferContextual(contextView -> authorizedRecord(recordId)
                        .then(Mono.defer(() -> memoryService.markStale(
                                recordId, authenticatedActor(contextView), request == null ? "" : request.reason()
                        ))))
                .map(AgentExperienceMemoryApiDtos.RecordResponse::from);
    }

    @PostMapping("/retrieve")
    @Operation(summary = "Retrieve scoped experience memory for task context")
    public Mono<AgentExperienceRetrieveResponse> retrieve(@RequestBody AgentExperienceRetrieveRequest request) {
        return scopeAuthorizer.verifyStringScopes(request.tenantId(), request.projectId(), null)
                .then(Mono.defer(() -> memoryService.retrieve(request)));
    }

    @PostMapping("/records/{recordId}/feedback")
    @Operation(summary = "Record experience memory feedback")
    public Mono<Map<String, Object>> feedback(
        @PathVariable UUID recordId,
        @RequestBody AgentExperienceMemoryApiDtos.FeedbackRequest request
    ) {
        return Mono.deferContextual(contextView -> authorizedRecord(recordId)
                .then(Mono.defer(() -> memoryService.feedback(
                        recordId,
                        request.taskId(),
                        request.rating(),
                        request.comment(),
                        authenticatedActor(contextView)
                ))))
            .map(saved -> Map.of("feedbackId", saved.getId(), "rating", saved.getRating()));
    }

    @PostMapping("/curator/run")
    @Operation(summary = "Run experience memory curator")
    public Mono<Map<String, Object>> runCurator(@RequestBody(required = false) AgentExperienceMemoryApiDtos.ReviewRequest request) {
        return Mono.deferContextual(contextView -> Mono.defer(() -> memoryService.runCurator(
                authenticatedActor(contextView)
        )));
    }

    private Mono<AgentExperienceRecord> authorizedRecord(UUID recordId) {
        return memoryService.get(recordId)
                .flatMap(record -> requireAccess(record).thenReturn(record));
    }

    private Mono<Void> requireAccess(AgentExperienceRecord record) {
        return scopeAuthorizer.verifyStringScopes(record.getTenantId(), record.getProjectId(), null)
                .then(Mono.defer(() -> scopeAuthorizer.verifyGlobalScopeAllowed(record.isGlobalScope())));
    }

    private String authenticatedActor(ContextView contextView) {
        if (contextView == null || !contextView.hasKey(RequestIdentity.CONTEXT_KEY)) {
            throw new AccessDeniedException("Trusted experience-memory actor is required");
        }
        RequestIdentity identity = contextView.get(RequestIdentity.CONTEXT_KEY);
        if (!identity.trustedForWorkflow()) {
            throw new AccessDeniedException("Trusted experience-memory actor is required");
        }
        String actor = identity.userId() == null || identity.userId().isBlank()
                ? identity.username()
                : identity.userId();
        if (actor == null || actor.isBlank()) {
            throw new AccessDeniedException("Trusted experience-memory actor is required");
        }
        return actor;
    }
}
