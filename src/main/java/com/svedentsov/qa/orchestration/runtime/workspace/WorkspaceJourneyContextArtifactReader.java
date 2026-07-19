package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Command;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ContextReference;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextKind;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;

/** Re-reads a context reference from the immutable artifact ledger before journey use. */
@Component
final class WorkspaceJourneyContextArtifactReader {

    private final WorkspaceExecutionArtifactStore artifactStore;
    private final WorkspaceJourneyContextArtifactValidator validator;

    WorkspaceJourneyContextArtifactReader(
            WorkspaceExecutionArtifactStore artifactStore,
            WorkspaceJourneyContextArtifactValidator validator
    ) {
        this.artifactStore = Objects.requireNonNull(artifactStore, "artifactStore");
        this.validator = Objects.requireNonNull(validator, "validator");
    }

    Mono<WorkspaceJourneyContextArtifactValidator.ValidatedArtifact> read(
            Command command,
            ContextReference reference
    ) {
        Command envelope = Objects.requireNonNull(command, "command");
        ContextReference claim = Objects.requireNonNull(reference, "reference");
        ContextKind kind;
        try {
            kind = ContextKind.valueOf(claim.kind());
        } catch (IllegalArgumentException error) {
            return Mono.error(new SecurityException(
                    "WORKSPACE_JOURNEY_CONTEXT_KIND_INVALID", error));
        }
        return artifactStore.find(claim.artifactId())
                .switchIfEmpty(Mono.error(new SecurityException(
                        "WORKSPACE_JOURNEY_CONTEXT_ARTIFACT_MISSING")))
                .map(stored -> {
                    if (!stored.artifactId().equals(claim.artifactId())
                            || !stored.workspaceId().equals(envelope.workspaceId())
                            || !stored.tenantId().equals(envelope.scope().tenantId())
                            || !stored.projectId().equals(envelope.scope().projectId())
                            || !stored.sessionId().equals(envelope.scope().sessionId())
                            || !stored.artifactType().equals(claim.artifactType())
                            || !stored.contentHash().equals(claim.contentHash())
                            || stored.createdAt().isAfter(claim.verifiedAt())) {
                        throw new SecurityException(
                                "WORKSPACE_JOURNEY_CONTEXT_PROVENANCE_INVALID");
                    }
                    return validator.validate(kind, claim.schemaVersion(), stored);
                });
    }
}
