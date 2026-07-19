package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.JsonNode;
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

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3RunContextContracts.CaptureView;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3RunContextContracts.OfficialRunOption;

@RestController
@RequestMapping("/api/v1/orchestrator/j3/run-contexts")
public final class J3RunContextController {

    private final QaAssistantWorkspaceScopeDirectory scopes;
    private final QaAssistantAccessGuard accessGuard;
    private final J3RunContextService service;

    public J3RunContextController(
            QaAssistantWorkspaceScopeDirectory scopes,
            QaAssistantAccessGuard accessGuard,
            J3RunContextService service
    ) {
        this.scopes = Objects.requireNonNull(scopes, "scopes");
        this.accessGuard = Objects.requireNonNull(accessGuard, "accessGuard");
        this.service = Objects.requireNonNull(service, "service");
    }

    @GetMapping("/workspace-scopes/{workspaceId}/official-runs")
    public Flux<OfficialRunOption> list(@PathVariable UUID workspaceId) {
        return authorized(workspaceId).flatMapMany(service::list);
    }

    @PostMapping("/workspace-scopes/{workspaceId}/captures")
    public Mono<CaptureView> create(
            @PathVariable UUID workspaceId,
            @RequestBody JsonNode request
    ) {
        return authorized(workspaceId)
                .flatMap(scope -> Mono.fromCallable(() -> J3RunContextApiDtos.create(request))
                        .flatMap(body -> service.create(
                                scope, body.runRef(), body.idempotencyKey())));
    }

    @GetMapping("/workspace-scopes/{workspaceId}/captures/{captureId}")
    public Mono<CaptureView> find(
            @PathVariable UUID workspaceId,
            @PathVariable UUID captureId
    ) {
        return authorized(workspaceId).flatMap(scope -> service.find(scope, captureId));
    }

    private Mono<QaAssistantContracts.AssistantScope> authorized(UUID workspaceId) {
        return scopes.resolve(Objects.requireNonNull(workspaceId, "workspaceId"))
                .flatMap(scope -> accessGuard.verify(scope).thenReturn(scope));
    }
}
