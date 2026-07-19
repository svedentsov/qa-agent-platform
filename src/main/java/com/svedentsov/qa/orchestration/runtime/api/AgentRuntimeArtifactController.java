package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifact;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifactContent;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifactResolutionStatus;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifactStore;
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

import java.time.Instant;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/orchestrator/agent-runtime/artifacts")
public class AgentRuntimeArtifactController {

    private final AgentRuntimeArtifactStore artifactStore;

    @GetMapping("/{artifactId}")
    @Operation(summary = "Read a durable runtime artifact after ACL and checksum verification")
    public Mono<ArtifactResponse> get(
            @PathVariable String artifactId,
            @RequestParam(required = false) String tenantId,
            @RequestParam(required = false) String projectId,
            @RequestParam(required = false) String sessionId
    ) {
        return Mono.fromSupplier(() -> artifactStore.resolve(artifactId, tenantId, projectId, sessionId))
                .map(this::requireResolved)
                .map(ArtifactResponse::from);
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
