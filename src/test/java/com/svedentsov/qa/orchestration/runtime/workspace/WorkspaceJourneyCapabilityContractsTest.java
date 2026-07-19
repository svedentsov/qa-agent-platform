package com.svedentsov.qa.orchestration.runtime.workspace;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkspaceJourneyCapabilityContractsTest {

    @Test
    void parentArtifactSetBindsReceiptProvenanceAndRejectsHashSubstitution() {
        ParentArtifactReference reference = new ParentArtifactReference(
                UUID.randomUUID(), "j1.requirement-set", "a".repeat(64), 128,
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "b".repeat(64), "workspace-receipt-verifier-v1",
                "artifact-ledger-v1", "c".repeat(64),
                Instant.parse("2026-07-12T10:00:00Z"));

        ParentArtifactSet exact = ParentArtifactSet.exact(List.of(reference));

        assertThat(exact.references()).containsExactly(reference);
        assertThat(exact.setHash()).matches("[0-9a-f]{64}");
        assertThatThrownBy(() -> new ParentArtifactSet(
                List.of(reference), "d".repeat(64)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("parent artifact set hash is invalid");
    }

    @Test
    void verifiedContextReferenceRejectsArtifactAliasRebinding() {
        UUID artifactId = UUID.randomUUID();
        assertThatThrownBy(() -> new ContextReference(
                "REQUIREMENT_SNAPSHOT", UUID.randomUUID().toString(), artifactId,
                "qa.context.requirement-snapshot", 1, "a".repeat(64),
                UUID.randomUUID(), "workspace-evidence-receipt", Instant.now()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("artifactRef must be the exact artifactId");
    }
}
