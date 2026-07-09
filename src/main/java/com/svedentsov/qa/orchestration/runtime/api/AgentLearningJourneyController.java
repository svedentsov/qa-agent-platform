package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningJourneyDtos;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningJourneyQuery;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningJourneyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Instant;

/**
 * Описывает вложенный компонент Agent Learning Journey Controller, используемый в контуре HTTP API agent runtime.
 */
@RestController
@RequestMapping("/api/v1/orchestrator/agent-runtime/learning/journey")
@RequiredArgsConstructor
@Tag(name = "Agent Learning Journey", description = "Operator read model for evidence-backed agent learning")
public class AgentLearningJourneyController {

    private final AgentLearningJourneyService journeyService;

    @GetMapping("/events")
    @Operation(summary = "List Learning Journey events")
    public Mono<AgentLearningJourneyDtos.EventPage> events(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(required = false) String runtimeModeId,
            @RequestParam(required = false) String artifactType,
            @RequestParam(required = false) String artifactStatus,
            @RequestParam(required = false) String gateVerdict,
            @RequestParam(required = false) String sourceAgent,
            @RequestParam(required = false) String targetRef,
            @RequestParam(required = false) String actor,
            @RequestParam(required = false) Boolean hasWarnings,
            @RequestParam(required = false) String projectId,
            @RequestParam(required = false) String workspaceId,
            @RequestParam(required = false) Boolean hasRollback,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "100") int limit,
            @RequestParam(required = false) String cursor
    ) {
        return journeyService.events(new AgentLearningJourneyQuery(
                from,
                to,
                runtimeModeId,
                artifactType,
                artifactStatus,
                gateVerdict,
                sourceAgent,
                targetRef,
                actor,
                hasWarnings,
                projectId,
                workspaceId,
                hasRollback,
                q,
                limit,
                cursor
        ));
    }

    @GetMapping("/diagnostics")
    @Operation(summary = "Get Learning Journey health counters")
    public Mono<AgentLearningJourneyDtos.Diagnostics> diagnostics() {
        return journeyService.diagnostics();
    }

    @GetMapping("/artifacts/{artifactRef}/details")
    @Operation(summary = "Get redacted Learning Journey artifact details")
    public Mono<AgentLearningJourneyDtos.ArtifactDetails> details(@PathVariable String artifactRef) {
        return journeyService.details(artifactRef);
    }

    @GetMapping("/artifacts/{artifactRef}/diff")
    @Operation(summary = "Get safe redacted artifact diff")
    public Mono<AgentLearningJourneyDtos.DiffResponse> diff(@PathVariable String artifactRef) {
        return journeyService.diff(artifactRef);
    }

    @PostMapping("/artifacts/{artifactRef}/archive")
    @Operation(summary = "Archive a journey artifact through existing services")
    public Mono<AgentLearningJourneyDtos.ActionResponse> archive(
            @PathVariable String artifactRef,
            @RequestBody(required = false) AgentLearningJourneyDtos.ActionRequest request
    ) {
        return journeyService.archive(artifactRef, request);
    }

    @PostMapping("/artifacts/{artifactRef}/rollback")
    @Operation(summary = "Roll back a journey artifact through existing learning rollback")
    public Mono<AgentLearningJourneyDtos.ActionResponse> rollback(
            @PathVariable String artifactRef,
            @RequestBody(required = false) AgentLearningJourneyDtos.ActionRequest request
    ) {
        return journeyService.rollback(artifactRef, request);
    }

    @PostMapping("/artifacts/{artifactRef}/follow-up")
    @Operation(summary = "Create a task-board follow-up for a journey artifact")
    public Mono<AgentLearningJourneyDtos.ActionResponse> followUp(
            @PathVariable String artifactRef,
            @RequestBody(required = false) AgentLearningJourneyDtos.ActionRequest request
    ) {
        return journeyService.followUp(artifactRef, request);
    }
}
