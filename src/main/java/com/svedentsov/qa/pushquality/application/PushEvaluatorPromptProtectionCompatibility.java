package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptProtection;

import java.util.Objects;

/** Rules for decoding a stored evaluator prompt with the current codec. */
final class PushEvaluatorPromptProtectionCompatibility {

    private PushEvaluatorPromptProtectionCompatibility() {
    }

    static boolean canRead(
            PromptProtection stored,
            PromptProtection current
    ) {
        Objects.requireNonNull(stored, "stored");
        Objects.requireNonNull(current, "current");
        return current.safetyEnvelopeVersion().equals(
                stored.safetyEnvelopeVersion()
        )
                && current.modelBindingVersion().equals(
                stored.modelBindingVersion()
        )
                && current.allowedVariables().equals(stored.allowedVariables())
                && current.maximumCharacters() == stored.maximumCharacters()
                && current.tokenBudget() == stored.tokenBudget();
    }
}
