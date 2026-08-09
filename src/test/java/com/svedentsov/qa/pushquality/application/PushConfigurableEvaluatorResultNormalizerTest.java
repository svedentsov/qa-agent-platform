package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorReasonCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PushConfigurableEvaluatorResultNormalizerTest {

    @Test
    void keepsTheExactModelResultForAnOpenEvaluatorCode() {
        EvaluatorRuleGroup group = EvaluatorRuleGroup.valueOf("COPY_STYLE");
        EvaluatorRuleCode code = EvaluatorRuleCode.of(
                "CUSTOM_PLAIN_LANGUAGE",
                group
        );
        String hash = "a".repeat(64);
        SemanticContentItem content = new SemanticContentItem(
                "content-1", hash, "ru-RU", "PROMO", "android-v1",
                "Заголовок", "Текст сообщения", List.of()
        );
        ConfigurableEvaluatorTaskInput input =
                new ConfigurableEvaluatorTaskInput(
                        group,
                        "evaluator-version:1",
                        List.of(new ConfigurableEvaluatorItem(
                                "item-1",
                                hash,
                                code,
                                content,
                                List.of(new EvidenceSpan(
                                        SemanticContentField.TITLE,
                                        0,
                                        1,
                                        content.title().substring(0, 1)
                                ))
                        )),
                        null
                );
        ConfigurableEvaluatorOutput source = new ConfigurableEvaluatorOutput(
                "configurable-evaluator-v1",
                group,
                input.evaluatorVersion(),
                List.of(new ConfigurableEvaluatorResult(
                        "item-1",
                        hash,
                        code,
                        EvaluatorOutcome.REVIEW,
                        EvaluatorReasonCode.MANUAL_REVIEW_REQUIRED,
                        null,
                        null,
                        null
                ))
        );

        assertThat(PushConfigurableEvaluatorResultNormalizer.normalize(
                input,
                source
        )).isSameAs(source);
    }
}
