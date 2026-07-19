package com.svedentsov.qa.assistant.contract;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AssistantContractRecordsBoundaryTest {

    @Test
    void artifactSummaryValidatesIdentityLengthAndNormalizesOptionalText() {
        AssistantArtifactSummary defaults = new AssistantArtifactSummary(
            "artifact", "report", null, null, 0, null, null);
        assertThat(defaults.mediaType()).isEqualTo("application/octet-stream");
        assertThat(defaults.checksum()).isEmpty();
        assertThat(defaults.verificationStatus()).isEqualTo("UNVERIFIED");

        AssistantArtifactSummary supplied = new AssistantArtifactSummary(
            "artifact", "report", " text/plain ", " hash ", 1, " verified ", UUID.randomUUID());
        assertThat(supplied.mediaType()).isEqualTo("text/plain");
        assertThat(supplied.checksum()).isEqualTo("hash");
        assertThat(supplied.verificationStatus()).isEqualTo("verified");

        assertThatThrownBy(() -> new AssistantArtifactSummary(null, "kind", null, null, 0, null, null))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AssistantArtifactSummary(" ", "kind", null, null, 0, null, null))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AssistantArtifactSummary("id", null, null, null, 0, null, null))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AssistantArtifactSummary("id", " ", null, null, 0, null, null))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AssistantArtifactSummary("id", "kind", null, null, -1, null, null))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("length");
    }

    @Test
    void resumeCommandRequiresAllIdsAndSnapshotsOptionalInput() {
        UUID command = UUID.randomUUID();
        UUID run = UUID.randomUUID();
        UUID checkpoint = UUID.randomUUID();
        ResumeTurnCommand defaults = new ResumeTurnCommand(command, run, checkpoint, null, null);
        assertThat(defaults.actorId()).isEmpty();
        assertThat(defaults.input()).isEmpty();

        Map<String, String> mutable = new LinkedHashMap<>();
        mutable.put("answer", "yes");
        ResumeTurnCommand supplied = new ResumeTurnCommand(command, run, checkpoint, " actor ", mutable);
        mutable.put("late", "ignored");
        assertThat(supplied.actorId()).isEqualTo("actor");
        assertThat(supplied.input()).containsOnlyKeys("answer").containsEntry("answer", "yes");

        assertThatThrownBy(() -> new ResumeTurnCommand(null, run, checkpoint, null, null))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("commandId");
        assertThatThrownBy(() -> new ResumeTurnCommand(command, null, checkpoint, null, null))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("runId");
        assertThatThrownBy(() -> new ResumeTurnCommand(command, run, null, null, null))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("checkpointId");
    }

    @Test
    void safePathDecisionExplainsEveryRejectionReasonAndAcceptsNullOriginal() {
        assertThatNoException().isThrownBy(() ->
            AssistantSafePathPolicy.SafePathDecision.accepted("field", "raw", "safe").requireAccepted());
        assertThat(AssistantSafePathPolicy.SafePathDecision.rejected("field", null, "blank").original())
            .isEmpty();
        assertThat(AssistantSafePathPolicy.SafePathDecision.rejected("field", "raw", "blank").original())
            .isEqualTo("raw");

        for (String reason : new String[]{
            "blank", "unsupported-characters", "dot-segment", "reserved-name", "path-syntax",
            "missing-root", "absolute-path", "outside-root", "invalid-path", "backslash", "other"
        }) {
            assertThatThrownBy(() ->
                AssistantSafePathPolicy.SafePathDecision.rejected("field", "raw", reason).requireAccepted())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("field");
        }
    }
}
