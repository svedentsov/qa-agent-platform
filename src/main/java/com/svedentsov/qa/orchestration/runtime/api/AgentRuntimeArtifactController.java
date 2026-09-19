package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifact;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifactContent;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifactResolutionStatus;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifactStore;
import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.time.Instant;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/orchestrator/agent-runtime/artifacts")
public class AgentRuntimeArtifactController {

    private final AgentRuntimeArtifactStore artifactStore;
    private final OrchestrationResourceScopeAuthorizer scopeAuthorizer;

    @GetMapping("/{artifactId}")
    @Operation(summary = "Read a durable runtime artifact after ACL and checksum verification")
    public Mono<ArtifactResponse> get(
            @PathVariable String artifactId,
            @RequestParam(required = false) String tenantId,
            @RequestParam(required = false) String projectId,
            @RequestParam(required = false) String sessionId
    ) {
        return verifyClientScopeAsAdditionalGuard(tenantId, projectId, sessionId)
                .then(Mono.fromCallable(() -> artifactStore.inspect(artifactId))
                        .subscribeOn(Schedulers.boundedElastic()))
                .map(this::requireInspectable)
                .flatMap(this::authorizeResourceScope)
                .flatMap(scope -> Mono.fromCallable(() -> artifactStore.resolve(
                                artifactId, scope.tenantId(), scope.projectId(), scope.sessionId()))
                        .subscribeOn(Schedulers.boundedElastic()))
                .map(this::requireResolved)
                .map(ArtifactResponse::from);
    }

    private Mono<Void> verifyClientScopeAsAdditionalGuard(
            String tenantId,
            String projectId,
            String sessionId
    ) {
        return scopeAuthorizer.verifyStringScopes(tenantId, projectId, sessionId);
    }

    private AgentRuntimeArtifact requireInspectable(AgentRuntimeArtifactContent resolution) {
        if (resolution.artifact() == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Artifact metadata is unavailable");
        }
        if (resolution.status() == AgentRuntimeArtifactResolutionStatus.EXPIRED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Artifact resolution failed: EXPIRED");
        }
        if (resolution.status() != AgentRuntimeArtifactResolutionStatus.RESOLVED) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "Artifact metadata resolution failed: " + resolution.status());
        }
        return resolution.artifact();
    }

    private Mono<ArtifactScope> authorizeResourceScope(AgentRuntimeArtifact artifact) {
        ArtifactScope scope = ArtifactScope.from(artifact);
        if (scope.unscoped()) {
            return scopeAuthorizer.verifyGlobalScopeAllowed(true).thenReturn(scope);
        }
        return scopeAuthorizer.verifyStringScopes(scope.tenantId(), scope.projectId(), scope.sessionId())
                .thenReturn(scope);
    }

    private AgentRuntimeArtifactContent requireResolved(AgentRuntimeArtifactContent resolution) {
        if (resolution.resolved()) {
            return resolution;
        }
        HttpStatus status = switch (resolution.status()) {
            case ACCESS_DENIED -> HttpStatus.FORBIDDEN;
            case CHECKSUM_MISMATCH, EXPIRED -> HttpStatus.CONFLICT;
            case NOT_FOUND, UNRESOLVABLE_LEGACY_REFERENCE -> HttpStatus.NOT_FOUND;
            case RESOLVED -> HttpStatus.OK;
        };
        throw new ResponseStatusException(status, "Artifact resolution failed: " + resolution.status());
    }

    private record ArtifactScope(String tenantId, String projectId, String sessionId) {
        private static ArtifactScope from(AgentRuntimeArtifact artifact) {
            Map<String, Object> metadata = artifact.metadata();
            return new ArtifactScope(
                    coordinate(metadata, "tenantId"),
                    coordinate(metadata, "projectId"),
                    coordinate(metadata, "sessionId")
            );
        }

        private boolean unscoped() {
            return tenantId == null && projectId == null && sessionId == null;
        }

        private static String coordinate(Map<String, Object> metadata, String key) {
            Object value = metadata == null ? null : metadata.get(key);
            if (value == null || String.valueOf(value).isBlank()) {
                return null;
            }
            return String.valueOf(value).trim();
        }
    }

    public record ArtifactResponse(
            String artifactId,
            String kind,
            String mediaType,
            String schemaVersion,
            String checksum,
            int size,
            String preview,
            String content,
            Instant createdAt,
            Instant expiresAt,
            AgentRuntimeArtifactResolutionStatus verificationStatus,
            Map<String, Object> metadata
    ) {
        static ArtifactResponse from(AgentRuntimeArtifactContent content) {
            AgentRuntimeArtifact artifact = content.artifact();
            return new ArtifactResponse(
                    artifact.artifactId(), artifact.kind(), artifact.mediaType(), artifact.schemaVersion(),
                    artifact.contentHash(), artifact.originalLength(), artifact.preview(), content.content(),
                    artifact.createdAt(), artifact.expiresAt(), content.status(), artifact.metadata()
            );
        }
    }
}
