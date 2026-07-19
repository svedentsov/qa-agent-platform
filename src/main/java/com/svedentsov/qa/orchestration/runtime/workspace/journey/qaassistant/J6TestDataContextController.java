package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J6TestDataContextContracts.CaptureView;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J6TestDataContextContracts.PolicyView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/** Защищённый пользовательский вход J6; область всегда восстанавливается сервером. */
@RestController
@RequestMapping("/api/v1/orchestrator/j6/test-data-contexts")
public final class J6TestDataContextController {

    private final QaAssistantWorkspaceScopeDirectory scopes;
    private final QaAssistantAccessGuard accessGuard;
    private final J6TestDataContextService service;

    public J6TestDataContextController(
            QaAssistantWorkspaceScopeDirectory scopes,
            QaAssistantAccessGuard accessGuard,
            J6TestDataContextService service
    ) {
        this.scopes = Objects.requireNonNull(scopes, "scopes");
        this.accessGuard = Objects.requireNonNull(accessGuard, "accessGuard");
        this.service = Objects.requireNonNull(service, "service");
    }

    @GetMapping("/workspace-scopes/{workspaceId}/policy")
    public Mono<PolicyView> policy(@PathVariable UUID workspaceId) {
        return authorizedScope(workspaceId).flatMap(service::policy);
    }

    @PostMapping("/workspace-scopes/{workspaceId}/captures")
    public Mono<CaptureView> create(
            @PathVariable UUID workspaceId,
            @RequestBody JsonNode request
    ) {
        return authorizedScope(workspaceId)
                .flatMap(scope -> Mono.fromCallable(
                                () -> J6TestDataContextApiDtos.create(request))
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
