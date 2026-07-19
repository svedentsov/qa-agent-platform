package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.SanitizedExploratoryArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserArtifactClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.EvidenceKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.HumanVerdict;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.J4FindingReviewCoordinator;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.Base64;
import java.util.Objects;
import java.util.UUID;

/** Protected API for viewing sanitized J4 evidence and deciding every exact finding. */
@RestController
@RequestMapping("/api/v1/orchestrator/j4/finding-reviews")
public final class J4FindingReviewController {

    private static final long MAX_INLINE_MATERIAL_BYTES = 8L * 1024L * 1024L;

    private final QaAssistantWorkspaceScopeDirectory scopes;
    private final QaAssistantAccessGuard accessGuard;
    private final J4FindingReviewCoordinator coordinator;
    private final ObjectProvider<SanitizedExploratoryArtifactStore> artifactStores;

    public J4FindingReviewController(
            QaAssistantWorkspaceScopeDirectory scopes,
            QaAssistantAccessGuard accessGuard,
            J4FindingReviewCoordinator coordinator,
            ObjectProvider<SanitizedExploratoryArtifactStore> artifactStores
    ) {
        this.scopes = Objects.requireNonNull(scopes, "scopes");
        this.accessGuard = Objects.requireNonNull(accessGuard, "accessGuard");
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.artifactStores = Objects.requireNonNull(artifactStores, "artifactStores");
    }

    @GetMapping("/workspace-scopes/{workspaceId}/by-assistant-runs/{assistantRunId}")
    public Mono<J4FindingReviewCoordinator.PauseView> findByAssistantRun(
            @PathVariable UUID workspaceId,
            @PathVariable UUID assistantRunId
    ) {
        return authorizedScope(workspaceId)
                .flatMap(scope -> coordinator.findByAssistantRun(
                        assistantRunId, scope.workspaceId(), scope.tenantId(),
                        scope.projectId(), scope.sessionId()))
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "J4_FINDING_REVIEW_NOT_READY_FOR_ASSISTANT_RUN")));
    }

    @PostMapping("/workspace-scopes/{workspaceId}/pauses/{pauseId}/findings/{findingId}/decisions/{decisionId}")
    public Mono<J4FindingReviewCoordinator.PauseView> decide(
            @PathVariable UUID workspaceId,
            @PathVariable UUID pauseId,
            @PathVariable UUID findingId,
            @PathVariable UUID decisionId,
            @RequestBody DecisionRequest request
    ) {
        DecisionRequest body = Objects.requireNonNull(request, "request");
        return authorizedPause(workspaceId, pauseId)
                .then(Mono.defer(() -> coordinator.decide(
                        new J4FindingReviewCoordinator.DecisionCommand(
                                decisionId, pauseId, findingId, body.verdict(),
                                body.reproducedByHuman(), body.note(), body.idempotencyKey()))));
    }

    @GetMapping("/workspace-scopes/{workspaceId}/pauses/{pauseId}/materials/{artifactId}")
    public Mono<MaterialContentView> material(
            @PathVariable UUID workspaceId,
            @PathVariable UUID pauseId,
            @PathVariable UUID artifactId
    ) {
        return authorizedPause(workspaceId, pauseId)
                .then(Mono.defer(() -> coordinator.materialClaim(pauseId, artifactId)))
                .map(this::materialContent);
    }

    private MaterialContentView materialContent(BrowserArtifactClaim claim) {
        SanitizedExploratoryArtifactStore store = artifactStores.getIfAvailable();
        if (store == null) throw new IllegalStateException("J4_SANITIZED_MATERIAL_STORE_UNAVAILABLE");
        if (claim.byteSize() > MAX_INLINE_MATERIAL_BYTES) {
            throw new IllegalStateException("J4_SANITIZED_MATERIAL_TOO_LARGE_FOR_REVIEW");
        }
        byte[] content = store.readVerified(claim);
        if (content.length != claim.byteSize() || content.length > MAX_INLINE_MATERIAL_BYTES) {
            throw new SecurityException("J4_SANITIZED_MATERIAL_SIZE_MISMATCH");
        }
        return new MaterialContentView(claim.artifactId(), claim.kind().name(),
                mediaType(claim.kind()), claim.safeContentHash(), content.length,
                Base64.getEncoder().encodeToString(content));
    }

    private String mediaType(EvidenceKind kind) {
        return kind == EvidenceKind.SCREENSHOT ? "image/png" : "application/json";
    }

    private Mono<QaAssistantContracts.AssistantScope> authorizedPause(UUID workspaceId, UUID pauseId) {
        return authorizedScope(workspaceId)
                .flatMap(scope -> coordinator.belongsToScope(
                                pauseId, scope.workspaceId(), scope.tenantId(),
                                scope.projectId(), scope.sessionId())
                        .filter(Boolean.TRUE::equals)
                        .switchIfEmpty(Mono.error(new AccessDeniedException(
                                "J4_FINDING_REVIEW_SCOPE_MISMATCH")))
                        .thenReturn(scope));
    }

    private Mono<QaAssistantContracts.AssistantScope> authorizedScope(UUID workspaceId) {
        return scopes.resolve(Objects.requireNonNull(workspaceId, "workspaceId"))
                .flatMap(scope -> accessGuard.verify(scope).thenReturn(scope));
    }

    public record DecisionRequest(
            HumanVerdict verdict,
            boolean reproducedByHuman,
            String note,
            String idempotencyKey
    ) {
        public DecisionRequest {
            Objects.requireNonNull(verdict, "verdict");
            note = text(note, "note", 4_000);
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 200);
            if (verdict == HumanVerdict.CONFIRMED && !reproducedByHuman) {
                throw new IllegalArgumentException("J4_CONFIRMED_FINDING_MUST_BE_REPRODUCED");
            }
        }
    }

    public record MaterialContentView(
            UUID artifactId,
            String kind,
            String mediaType,
            String contentHash,
            long byteSize,
            String base64Content
    ) { }

    private static String text(String value, String field, int maxLength) {
        String result = Objects.requireNonNull(value, field).trim();
        if (result.isEmpty() || result.length() > maxLength) {
            throw new IllegalArgumentException(field + " is empty or too long");
        }
        return result;
    }
}
