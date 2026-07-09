package com.svedentsov.qa.orchestration.memory;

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
        return memoryService.create(request.toServiceRequest()).map(AgentExperienceMemoryApiDtos.RecordResponse::from);
    }

    @PostMapping("/extract/trajectory/{trajectoryId}")
    @Operation(summary = "Extract experience memory from runtime trajectory")
    public Mono<AgentExperienceMemoryApiDtos.RecordResponse> extractTrajectory(@PathVariable UUID trajectoryId) {
        return memoryService.extractFromTrajectory(trajectoryId).map(AgentExperienceMemoryApiDtos.RecordResponse::from);
    }

    @GetMapping("/records")
    @Operation(summary = "List experience memory records")
    public Flux<AgentExperienceMemoryApiDtos.RecordResponse> records(
            @RequestParam(required = false) ExperienceStatus status,
            @RequestParam(defaultValue = "100") int limit
    ) {
        return memoryService.list(status, limit).map(AgentExperienceMemoryApiDtos.RecordResponse::from);
    }

    @GetMapping("/records/{recordId}")
    @Operation(summary = "Get experience memory record")
    public Mono<AgentExperienceMemoryApiDtos.RecordResponse> get(@PathVariable UUID recordId) {
        return memoryService.get(recordId).map(AgentExperienceMemoryApiDtos.RecordResponse::from);
    }

    @GetMapping("/records/{recordId}/events")
    @Operation(summary = "List experience memory audit events")
    public Flux<AgentExperienceMemoryApiDtos.AuditEventResponse> events(
            @PathVariable UUID recordId,
            @RequestParam(defaultValue = "100") int limit
    ) {
        return memoryService.events(recordId, limit).map(AgentExperienceMemoryApiDtos.AuditEventResponse::from);
    }

    @PostMapping("/records/{recordId}/activate")
    @Operation(summary = "Activate reviewed experience memory")
    public Mono<AgentExperienceMemoryApiDtos.RecordResponse> activate(
            @PathVariable UUID recordId,
            @RequestBody(required = false) AgentExperienceMemoryApiDtos.ReviewRequest request
    ) {
        AgentExperienceMemoryApiDtos.ReviewRequest safe = request == null ? new AgentExperienceMemoryApiDtos.ReviewRequest("ui-reviewer", "") : request;
        return memoryService.activate(recordId, safe.actor(), safe.reason()).map(AgentExperienceMemoryApiDtos.RecordResponse::from);
    }

    @PostMapping("/records/{recordId}/reject")
    @Operation(summary = "Reject experience memory")
    public Mono<AgentExperienceMemoryApiDtos.RecordResponse> reject(
            @PathVariable UUID recordId,
            @RequestBody(required = false) AgentExperienceMemoryApiDtos.ReviewRequest request
    ) {
        AgentExperienceMemoryApiDtos.ReviewRequest safe = request == null ? new AgentExperienceMemoryApiDtos.ReviewRequest("ui-reviewer", "") : request;
        return memoryService.reject(recordId, safe.actor(), safe.reason()).map(AgentExperienceMemoryApiDtos.RecordResponse::from);
    }

    @PostMapping("/records/{recordId}/archive")
    @Operation(summary = "Archive experience memory")
    public Mono<AgentExperienceMemoryApiDtos.RecordResponse> archive(
            @PathVariable UUID recordId,
            @RequestBody(required = false) AgentExperienceMemoryApiDtos.ReviewRequest request
    ) {
        AgentExperienceMemoryApiDtos.ReviewRequest safe = request == null ? new AgentExperienceMemoryApiDtos.ReviewRequest("ui-reviewer", "") : request;
        return memoryService.archive(recordId, safe.actor(), safe.reason()).map(AgentExperienceMemoryApiDtos.RecordResponse::from);
    }

    @PostMapping("/records/{recordId}/mark-stale")
    @Operation(summary = "Mark experience memory stale")
    public Mono<AgentExperienceMemoryApiDtos.RecordResponse> markStale(
            @PathVariable UUID recordId,
            @RequestBody(required = false) AgentExperienceMemoryApiDtos.ReviewRequest request
    ) {
        AgentExperienceMemoryApiDtos.ReviewRequest safe = request == null ? new AgentExperienceMemoryApiDtos.ReviewRequest("ui-reviewer", "") : request;
        return memoryService.markStale(recordId, safe.actor(), safe.reason()).map(AgentExperienceMemoryApiDtos.RecordResponse::from);
    }

    @PostMapping("/retrieve")
    @Operation(summary = "Retrieve scoped experience memory for task context")
    public Mono<AgentExperienceRetrieveResponse> retrieve(@RequestBody AgentExperienceRetrieveRequest request) {
        return memoryService.retrieve(request);
    }

    @PostMapping("/records/{recordId}/feedback")
    @Operation(summary = "Record experience memory feedback")
    public Mono<Map<String, Object>> feedback(
            @PathVariable UUID recordId,
            @RequestBody AgentExperienceMemoryApiDtos.FeedbackRequest request
    ) {
        return memoryService.feedback(recordId, request.taskId(), request.rating(), request.comment(), request.actor())
                .map(saved -> Map.of("feedbackId", saved.getId(), "rating", saved.getRating()));
    }

    @PostMapping("/curator/run")
    @Operation(summary = "Run experience memory curator")
    public Mono<Map<String, Object>> runCurator(@RequestBody(required = false) AgentExperienceMemoryApiDtos.ReviewRequest request) {
        AgentExperienceMemoryApiDtos.ReviewRequest safe = request == null ? new AgentExperienceMemoryApiDtos.ReviewRequest("ui-reviewer", "") : request;
        return memoryService.runCurator(safe.actor());
    }
}
