package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.DataScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.EvidenceIntegrity;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.EvidenceKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.EvidenceRef;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.ProtectedArtifactRef;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectProtectedArtifactContentPort;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

/** Re-reads only server-generated, hash-bound J3 title and description artifacts. */
@Component
public final class PostgresJ3ProtectedArtifactContentAdapter
        implements DefectProtectedArtifactContentPort {

    private final J3JourneyPauseCoordinator coordinator;

    public PostgresJ3ProtectedArtifactContentAdapter(J3JourneyPauseCoordinator coordinator) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
    }

    @Override
    public Mono<ResolvedTextArtifact> readSanitizedText(
            DataScope scope,
            ProtectedArtifactRef reference,
            ContentRole role
    ) {
        DataScope exactScope = Objects.requireNonNull(scope, "scope");
        ProtectedArtifactRef exactReference = Objects.requireNonNull(reference, "reference");
        ContentRole exactRole = Objects.requireNonNull(role, "role");
        UUID artifactId;
        try {
            artifactId = UUID.fromString(exactReference.artifactId());
        } catch (IllegalArgumentException error) {
            return Mono.error(new SecurityException("J3_PROTECTED_ARTIFACT_ID_INVALID", error));
        }
        return coordinator.readProtected(artifactId)
                .switchIfEmpty(Mono.error(new SecurityException("J3_PROTECTED_ARTIFACT_NOT_FOUND")))
                .map(stored -> {
                    String expectedRole = exactRole.name();
                    if (!stored.workspaceId().equals(exactScope.workspaceId())
                            || !stored.scopeHash().equals(exactScope.scopeHash())
                            || !stored.role().equals(expectedRole)
                            || !stored.contentHash().equals(exactReference.contentHash())
                            || !stored.mediaType().equals(exactReference.mediaType())
                            || !J3JourneyEvidenceHashing.sha256(stored.content())
                            .equals(stored.contentHash())) {
                        throw new SecurityException("J3_PROTECTED_ARTIFACT_BINDING_INVALID");
                    }
                    EvidenceRef evidence = new EvidenceRef(
                            UUID.nameUUIDFromBytes(("j3-protected-evidence:" + artifactId)
                                    .getBytes(StandardCharsets.UTF_8)),
                            exactScope.scopeHash(), EvidenceKind.ARTIFACT,
                            stored.contentHash(), EvidenceIntegrity.VERIFIED,
                            "postgres:j3-protected-artifact", artifactId.toString(),
                            stored.createdAt());
                    return new ResolvedTextArtifact(
                            artifactId.toString(), stored.contentHash(), stored.mediaType(),
                            stored.content(), evidence);
                });
    }
}
