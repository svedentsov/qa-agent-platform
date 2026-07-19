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

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J1RequirementContextContracts.ApprovedRequirementOption;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J1RequirementContextContracts.CaptureView;

/** Отдельный защищённый вход карточки «Спроектировать тестирование». */
@RestController
@RequestMapping("/api/v1/orchestrator/j1/requirement-contexts")
public final class J1RequirementContextController {

    private final QaAssistantWorkspaceScopeDirectory scopes;
    private final QaAssistantAccessGuard accessGuard;
    private final J1RequirementContextService service;

    public J1RequirementContextController(
            QaAssistantWorkspaceScopeDirectory scopes,
            QaAssistantAccessGuard accessGuard,
            J1RequirementContextService service
    ) {
        this.scopes = Objects.requireNonNull(scopes, "scopes");
        this.accessGuard = Objects.requireNonNull(accessGuard, "accessGuard");
        this.service = Objects.requireNonNull(service, "service");
    }

    @GetMapping("/workspace-scopes/{workspaceId}/approved-requirements")
    public Flux<ApprovedRequirementOption> approvedRequirements(
            @PathVariable UUID workspaceId
    ) {
        return authorizedScope(workspaceId).flatMapMany(service::approvedRequirements);
    }

    @PostMapping("/workspace-scopes/{workspaceId}/captures")
    public Mono<CaptureView> create(
            @PathVariable UUID workspaceId,
            @RequestBody JsonNode request
    ) {
        return authorizedScope(workspaceId)
                .flatMap(scope -> Mono.fromCallable(() -> J1RequirementContextApiDtos.create(request))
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
