package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptProtection;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PushEvaluatorPromptProtectionCompatibilityTest {

    @Test
    void readsHistoricalRubricThroughTheSameSafePromptCodec() {
        PromptProtection current = protection(
                "push-semantic-safety-envelope-v1",
                "a".repeat(64)
        );
        PromptProtection historical = protection(
                "push-semantic-safety-envelope-v1",
                "b".repeat(64)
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
                "a".repeat(64)
        );
        PromptProtection historical = protection(
                "push-semantic-safety-envelope-v1",
                "b".repeat(64)
        );

        assertThat(PushEvaluatorPromptProtectionCompatibility.canRead(
                historical,
                current
        )).isFalse();
    }

    private static PromptProtection protection(
            String safetyEnvelope,
            String rubricDigest
    ) {
        return new PromptProtection(
                safetyEnvelope,
                "tone-of-voice-rubric-v1",
                rubricDigest,
                "configurable-evaluator-v1",
                "c".repeat(64),
                "model-binding-v1",
                List.of("title", "description"),
                4_000,
                1_000,
                List.of("immutable")
        );
    }
}
