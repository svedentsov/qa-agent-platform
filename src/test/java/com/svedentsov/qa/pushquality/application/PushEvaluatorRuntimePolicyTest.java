package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ApplicabilityCondition;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ApplicabilityOperator;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ApplicabilityPolicy;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .RuntimeConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluatorRuntimePolicyTest {

    private static final List<String> ALWAYS_CALLED_LLM_CODES = List.of(
        "TOV_AUDIENCE_ASSUMPTION_GROUNDING",
        "TOV_DARKSTORE_TERMINOLOGY",
        "TOV_POSITIONING_CLAIM",
        "TOV_PRODUCT_PROPERTY_GROUNDING",
        "TOV_PRODUCT_SCENARIO_FIT",
        "TOV_SITUATIONAL_FACT_GROUNDING"
    );

    @Test
    void acceptsExactTextLlmRuntimeForEveryProtectedEvaluator() {
        for (String code : ALWAYS_CALLED_LLM_CODES) {
            assertThatCode(() -> PushEvaluatorRuntimePolicy
                .requirePublishable(code, RuntimeConfiguration.DEFAULT_LLM))
                .as(code)
                .doesNotThrowAnyException();
        }
    }

    @Test
    void rejectsPreLlmApplicabilityForEveryProtectedEvaluator() {
        RuntimeConfiguration base = RuntimeConfiguration.DEFAULT_LLM;
        RuntimeConfiguration filtered = new RuntimeConfiguration(
            base.configurationVersion(),
            ExecutionMechanism.LLM,
            base.inputs(),
            base.output(),
            base.failureAction(),
            new ApplicabilityPolicy(
                ApplicabilityPolicy.VERSION,
                List.of(new ApplicabilityCondition(
                    "title",
                    ApplicabilityOperator.PRESENT,
                    List.of()
                ))
            )
        );

        for (String code : ALWAYS_CALLED_LLM_CODES) {
            assertThatThrownBy(() -> PushEvaluatorRuntimePolicy
                .requirePublishable(code, filtered))
                .as(code)
                .isInstanceOf(PushQualityFailure.class)
                .hasMessage(
                    "PUSH_EVALUATOR_PRE_LLM_APPLICABILITY_RETIRED"
                );
        }
    }

    @Test
    void rejectsDeterministicExecutionForEveryProtectedEvaluator() {
        for (String code : ALWAYS_CALLED_LLM_CODES) {
            assertThatThrownBy(() -> PushEvaluatorRuntimePolicy
                .requirePublishable(
                    code,
                    RuntimeConfiguration.DEFAULT_DETERMINISTIC
                ))
                .as(code)
                .isInstanceOf(PushQualityFailure.class)
                .hasMessage("PUSH_EVALUATOR_LLM_EXECUTION_REQUIRED");
        }
    }

    @Test
    void leavesUnrelatedEvaluatorRuntimePolicyUnchanged() {
        assertThatCode(() -> PushEvaluatorRuntimePolicy.requirePublishable(
            "TOV_QUESTION_MARK",
            RuntimeConfiguration.DEFAULT_DETERMINISTIC
        )).doesNotThrowAnyException();
    }
}
