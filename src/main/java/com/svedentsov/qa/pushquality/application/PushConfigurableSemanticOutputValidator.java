package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.ExpectedReference;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.*;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.PushSemanticTaskOutput;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Component
public final class PushConfigurableSemanticOutputValidator {

    private final PushNumericSemanticOutputValidator numeric;

    public PushConfigurableSemanticOutputValidator() {
        this(new PushNumericSemanticOutputValidator());
    }

    @Autowired
    public PushConfigurableSemanticOutputValidator(
        PushNumericSemanticOutputValidator numeric
    ) {
        this.numeric = Objects.requireNonNull(numeric, "numeric");
    }

    List<ExpectedReference> references(
        ConfigurableEvaluatorTaskInput input,
        PushSemanticTaskOutput output
    ) {
        if (input.runtimeConfiguration().output().numeric()) {
            return numeric.references(input, output);
        }
        return categoricalReferences(input, output);
    }

    private static List<ExpectedReference> categoricalReferences(
        ConfigurableEvaluatorTaskInput input,
        PushSemanticTaskOutput output
    ) {
        ConfigurableEvaluatorOutput typed = PushSemanticReferenceValidator.requireType(
            output,
            ConfigurableEvaluatorOutput.class
        );
        if (!typed.evaluatorGroup().equals(input.evaluatorGroup())) {
            throw PushSemanticOutputValidator.rejected("CONFIGURABLE_EVALUATOR_GROUP_MISMATCH");
        }
        if (!typed.evaluatorVersion().equals(input.evaluatorVersion())) {
            throw PushSemanticOutputValidator.rejected("CONFIGURABLE_EVALUATOR_VERSION_MISMATCH");
        }
        if (typed.results().size() != input.items().size()) {
            throw PushSemanticOutputValidator.rejected("CONFIGURABLE_EVALUATOR_RESULT_COUNT_MISMATCH");
        }

        Map<String, com.svedentsov.qa.pushquality.domain
            .PushSemanticOutputContracts.ConfigurableEvaluatorResult> actual =
            new LinkedHashMap<>();
        typed.results().forEach(result -> {
            if (actual.put(result.itemRef(), result) != null) {
                throw PushSemanticOutputValidator.rejected("DUPLICATE_EVALUATOR_ITEM_REFERENCE");
            }
        });

        return input.items().stream()
            .map(item -> {
                var result = actual.get(item.itemRef());
                if (result == null) {
                    throw PushSemanticOutputValidator.rejected(
                        "EVALUATOR_ITEM_REFERENCE_MISMATCH"
                    );
                }
                if (!result.contentHash().equals(item.contentHash())) {
                    throw PushSemanticOutputValidator.rejected("EVALUATOR_CONTENT_HASH_MISMATCH");
                }
                if (!result.ruleCode().equals(item.ruleCode())) {
                    throw PushSemanticOutputValidator.rejected("CONFIGURABLE_EVALUATOR_CODE_MISMATCH");
                }
                if (!input.runtimeConfiguration().output()
                    .allowedOutcomes().contains(
                        result.outcome().name()
                    )) {
                    throw PushSemanticOutputValidator.rejected(
                        "CONFIGURABLE_EVALUATOR_OUTCOME_NOT_ALLOWED"
                    );
                }
                boolean negative = result.outcome()
                    == com.svedentsov.qa.pushquality.domain
                    .PushSemanticOutputContracts.EvaluatorOutcome
                    .MINOR_DEVIATION
                    || result.outcome()
                    == com.svedentsov.qa.pushquality.domain
                    .PushSemanticOutputContracts.EvaluatorOutcome
                    .MAJOR_DEVIATION
                    || result.outcome()
                    == com.svedentsov.qa.pushquality.domain
                    .PushSemanticOutputContracts.EvaluatorOutcome
                    .VIOLATION;
                if (negative && input.runtimeConfiguration().output()
                    .evidenceRequired() && result.evidence() == null) {
                    throw PushSemanticOutputValidator.rejected(
                        "CONFIGURABLE_EVALUATOR_EVIDENCE_REQUIRED"
                    );
                }
                if (result.evidence() != null
                    && !item.evidenceWindows().contains(
                    result.evidence())) {
                    throw PushSemanticOutputValidator.rejected(
                        "EVALUATOR_EVIDENCE_WINDOW_MISMATCH"
                    );
                }
                return new ExpectedReference(
                    item.itemRef(),
                    item.contentHash(),
                    null
                );
            })
            .toList();
    }


}
