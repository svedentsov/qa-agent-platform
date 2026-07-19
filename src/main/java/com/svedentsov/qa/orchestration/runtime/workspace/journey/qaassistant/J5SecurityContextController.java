package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.CaptureView;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.SourceView;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.J5SecurityContextProfileCatalog.ProfileView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Protected user entry for the four exact J5 context claims. */
@RestController
@RequestMapping("/api/v1/orchestrator/j5/security-contexts")
public final class J5SecurityContextController {

    private final QaAssistantWorkspaceScopeDirectory scopes;
    private final QaAssistantAccessGuard accessGuard;
    private final J5SecurityContextService service;

    public J5SecurityContextController(
            QaAssistantWorkspaceScopeDirectory scopes,
            QaAssistantAccessGuard accessGuard,
            J5SecurityContextService service
    ) {
        this.scopes = Objects.requireNonNull(scopes, "scopes");
        this.accessGuard = Objects.requireNonNull(accessGuard, "accessGuard");
        this.service = Objects.requireNonNull(service, "service");
    }

    @GetMapping("/workspace-scopes/{workspaceId}/profiles")
    public Mono<List<ProfileView>> profiles(@PathVariable UUID workspaceId) {
        return authorizedScope(workspaceId).flatMap(service::profiles);
    }

    @GetMapping("/workspace-scopes/{workspaceId}/sources")
    public Mono<List<SourceView>> sources(@PathVariable UUID workspaceId) {
        return authorizedScope(workspaceId).flatMap(service::sources);
    }

    @PostMapping("/workspace-scopes/{workspaceId}/captures")
    public Mono<CaptureView> create(
            @PathVariable UUID workspaceId,
            @RequestBody JsonNode request
    ) {
        return authorizedScope(workspaceId)
                .flatMap(scope -> Mono.fromCallable(
                                () -> J5SecurityContextApiDtos.create(request))
                        .flatMap(body -> service.create(scope, body)));
    }

    @GetMapping("/workspace-scopes/{workspaceId}/captures/{captureId}")
    public Mono<CaptureView> find(
            @PathVariable UUID workspaceId,
            @PathVariable UUID captureId
    ) {
        return authorizedScope(workspaceId).flatMap(scope -> service.find(scope, captureId));
    }

    private Mono<QaAssistantContracts.AssistantScope> authorizedScope(UUID workspaceId) {
        return scopes.resolve(Objects.requireNonNull(workspaceId, "workspaceId"))
                .flatMap(scope -> accessGuard.verify(scope).thenReturn(scope));
    }
}
