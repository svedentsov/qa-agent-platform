package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantAccessGuard;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantWorkspaceScopeDirectory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.J7ReleaseContextContracts.CaptureView;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.J7ReleaseContextContracts.SourceRunOption;

/** Protected API consumed by the future J7 release-readiness screen. */
@RestController
@RequestMapping("/api/v1/orchestrator/j7/release-contexts")
public final class J7ReleaseContextController {

    private final QaAssistantWorkspaceScopeDirectory scopes;
    private final QaAssistantAccessGuard accessGuard;
    private final J7ReleaseContextService service;

    public J7ReleaseContextController(
            QaAssistantWorkspaceScopeDirectory scopes,
            QaAssistantAccessGuard accessGuard,
            J7ReleaseContextService service
    ) {
        this.scopes = Objects.requireNonNull(scopes, "scopes");
        this.accessGuard = Objects.requireNonNull(accessGuard, "accessGuard");
        this.service = Objects.requireNonNull(service, "service");
    }

    @GetMapping("/workspace-scopes/{workspaceId}/eligible-runs")
    public Flux<SourceRunOption> eligibleRuns(@PathVariable UUID workspaceId) {
        return authorizedScope(workspaceId).flatMapMany(service::eligibleRuns);
    }

    @PostMapping("/workspace-scopes/{workspaceId}/captures")
    public Mono<CaptureView> create(
            @PathVariable UUID workspaceId,
            @RequestBody JsonNode request
    ) {
        return authorizedScope(workspaceId)
                .flatMap(scope -> Mono.fromCallable(
                                () -> J7ReleaseContextApiDtos.create(request))
                        .flatMap(body -> service.create(scope, body)));
    }

    @GetMapping("/workspace-scopes/{workspaceId}/captures/{captureId}")
    public Mono<CaptureView> find(
            @PathVariable UUID workspaceId,
            @PathVariable UUID captureId
    ) {
        return authorizedScope(workspaceId).flatMap(scope -> service.find(scope, captureId));
    }

    @GetMapping("/workspace-scopes/{workspaceId}/captures/by-assistant-runs/{assistantRunId}")
    public Mono<CaptureView> findByAssistantRun(
            @PathVariable UUID workspaceId,
            @PathVariable UUID assistantRunId
    ) {
        return authorizedScope(workspaceId)
                .flatMap(scope -> service.findByAssistantRun(scope, assistantRunId));
    }

    private Mono<AssistantScope> authorizedScope(UUID workspaceId) {
        return scopes.resolve(Objects.requireNonNull(workspaceId, "workspaceId"))
                .flatMap(scope -> accessGuard.verify(scope).thenReturn(scope));
    }
}
