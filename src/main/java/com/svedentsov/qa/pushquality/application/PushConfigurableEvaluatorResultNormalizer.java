package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorTaskInput;

import java.util.Objects;

/**
 * Keeps a validated model result unchanged.
 *
 * <p>Evaluator-specific corrections used to be hard-coded here. They hid
 * weak prompts by silently replacing the model decision after the call. A
 * configurable evaluator must instead expose its real result so its visible
 * prompt can be corrected and retested independently.</p>
 */
final class PushConfigurableEvaluatorResultNormalizer {

    private PushConfigurableEvaluatorResultNormalizer() {
    }

    static ConfigurableEvaluatorOutput normalize(
            ConfigurableEvaluatorTaskInput input,
            ConfigurableEvaluatorOutput output
    ) {
        Objects.requireNonNull(input, "input");
        return Objects.requireNonNull(output, "output");
    }
}
