package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.ExpectedReference;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Component
public final class PushNumericSemanticOutputValidator {

    private final PushSemanticLanguageOutputValidator languageValidator;

    public PushNumericSemanticOutputValidator() {
        this(new PushSemanticLanguageOutputValidator());
    }

    @Autowired
    public PushNumericSemanticOutputValidator(
        PushSemanticLanguageOutputValidator languageValidator
    ) {
        this.languageValidator = Objects.requireNonNull(
            languageValidator,
            "languageValidator"
        );
    }

    List<ExpectedReference> references(
        ConfigurableEvaluatorTaskInput input,
        PushSemanticTaskOutput output
    ) {
        ConfigurableEvaluatorScoreOutput typed = PushSemanticReferenceValidator.requireType(
            output,
            ConfigurableEvaluatorScoreOutput.class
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

        Map<String, ConfigurableEvaluatorScoreResult> actual =
            new LinkedHashMap<>();
        typed.results().forEach(result -> {
            if (actual.put(result.itemRef(), result) != null) {
                throw PushSemanticOutputValidator.rejected("DUPLICATE_EVALUATOR_ITEM_REFERENCE");
            }
        });

        var scale = input.runtimeConfiguration().output().scoreScale();
        return input.items().stream()
            .map(item -> {
                var result = actual.get(item.itemRef());
                if (result == null) {
                    throw PushSemanticOutputValidator.rejected("EVALUATOR_ITEM_REFERENCE_MISMATCH");
                }
                if (!result.contentHash().equals(item.contentHash())) {
                    throw PushSemanticOutputValidator.rejected("EVALUATOR_CONTENT_HASH_MISMATCH");
                }
                if (!result.ruleCode().equals(item.ruleCode())) {
                    throw PushSemanticOutputValidator.rejected("CONFIGURABLE_EVALUATOR_CODE_MISMATCH");
                }
                if (!scale.permits(result.score())) {
                    throw PushSemanticOutputValidator.rejected("CONFIGURABLE_EVALUATOR_SCORE_NOT_ALLOWED");
                }
                String specificityViolation =
                    PushMessageSpecificityDecisionTableInvariant.violation(
                        item,
                        result
                    );
                if (specificityViolation != null) {
                    throw PushSemanticOutputValidator.rejected(specificityViolation);
                }
                String partCoherenceViolation =
                    PushPartCoherenceOutputInvariant.violation(result);
                if (partCoherenceViolation != null) {
                    throw PushSemanticOutputValidator.rejected(partCoherenceViolation);
                }
                String productScenarioViolation =
                    PushProductScenarioOutputInvariant.violation(item, result);
                if (productScenarioViolation != null) {
                    throw PushSemanticOutputValidator.rejected(productScenarioViolation);
                }
                languageValidator.validate(item, result);
                if (input.runtimeConfiguration().output()
                    .evidenceRequired()
                    && result.score().compareTo(BigDecimal.ONE) < 0
                    && result.evidence().isEmpty()) {
                    throw PushSemanticOutputValidator.rejected(
                        "CONFIGURABLE_EVALUATOR_EVIDENCE_REQUIRED"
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
