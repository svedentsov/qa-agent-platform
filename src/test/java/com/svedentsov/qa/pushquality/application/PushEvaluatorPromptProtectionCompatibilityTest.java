package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptProtection;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluatorPromptProtectionCompatibilityTest {

    @Test
    void readsHistoricalRubricThroughTheSameSafePromptCodec() {
        PromptProtection current = protection(
                "push-semantic-safety-envelope-v1",
                "a".repeat(64),
                2_000
        );
        PromptProtection historical = protection(
                "push-semantic-safety-envelope-v1",
                "b".repeat(64),
                1_000
        );

        assertThat(PushEvaluatorPromptProtectionCompatibility.canRead(
                historical,
                current
        )).isTrue();
    }

    @Test
    void rejectsAStoredPromptFromAnotherSafetyEnvelope() {
        PromptProtection current = protection(
                "push-semantic-safety-envelope-v2",
                "a".repeat(64),
                2_000
        );
        PromptProtection historical = protection(
                "push-semantic-safety-envelope-v1",
                "b".repeat(64),
                1_000
        );

        assertThat(PushEvaluatorPromptProtectionCompatibility.canRead(
                historical,
                current
        )).isFalse();
    }

    @Test
    void decodesBoundedHistoricalLimitsButRejectsLimitsAboveCurrentContract() {
        assertThat(protection(
                "push-semantic-safety-envelope-v1",
                "a".repeat(64),
                1_000
        ).tokenBudget()).isEqualTo(1_000);

        assertThatThrownBy(() -> new PromptProtection(
                "push-semantic-safety-envelope-v1",
                "tone-of-voice-rubric-v1",
                "a".repeat(64),
                "configurable-evaluator-v1",
                "c".repeat(64),
                "model-binding-v1",
                List.of("title", "description"),
                16_376,
                4_097,
                List.of("immutable")
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Prompt protection limits are invalid");
    }

    private static PromptProtection protection(
            String safetyEnvelope,
            String rubricDigest,
            int tokenBudget
    ) {
        return new PromptProtection(
                safetyEnvelope,
                "tone-of-voice-rubric-v1",
                rubricDigest,
                "configurable-evaluator-v1",
                "c".repeat(64),
                "model-binding-v1",
                List.of("title", "description"),
                16_375,
                tokenBudget,
                List.of("immutable")
        );
    }
}
