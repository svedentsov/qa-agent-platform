package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.orchestration.runtime.workspace.contextcapture.WorkspaceChangeSetCaptureContracts.CaptureView;
import com.svedentsov.qa.orchestration.runtime.workspace.contextcapture.WorkspaceChangeSetCaptureService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/orchestrator/qa-assistant")
public final class QaAssistantChangeSetCaptureController {

    private final QaAssistantWorkspaceScopeDirectory scopeDirectory;
    private final QaAssistantAccessGuard accessGuard;
    private final WorkspaceChangeSetCaptureService captures;

    public QaAssistantChangeSetCaptureController(
            QaAssistantWorkspaceScopeDirectory scopeDirectory,
            QaAssistantAccessGuard accessGuard,
            WorkspaceChangeSetCaptureService captures
    ) {
        this.scopeDirectory = Objects.requireNonNull(scopeDirectory, "scopeDirectory");
        this.accessGuard = Objects.requireNonNull(accessGuard, "accessGuard");
        this.captures = Objects.requireNonNull(captures, "captures");
    }

    @PostMapping("/workspace-scopes/{workspaceId}/change-set-captures")
    public Mono<CaptureView> create(
            @PathVariable UUID workspaceId,
            @RequestBody JsonNode request
    ) {
        QaAssistantChangeSetCaptureApiDtos.CreateRequest body =
                QaAssistantChangeSetCaptureApiDtos.create(request);
        return authorizedScope(workspaceId)
                .flatMap(scope -> captures.create(
                        scope, body.baseRef(), body.headRef(), body.idempotencyKey()));
    }

    @GetMapping("/workspace-scopes/{workspaceId}/change-set-captures/{captureId}")
    public Mono<CaptureView> find(
            @PathVariable UUID workspaceId,
            @PathVariable UUID captureId
    ) {
        return authorizedScope(workspaceId)
                .flatMap(scope -> captures.find(scope, captureId));
    }

    private Mono<QaAssistantContracts.AssistantScope> authorizedScope(UUID workspaceId) {
        return scopeDirectory.resolve(Objects.requireNonNull(workspaceId, "workspaceId"))
                .flatMap(scope -> accessGuard.verify(scope).thenReturn(scope));
    }
}
