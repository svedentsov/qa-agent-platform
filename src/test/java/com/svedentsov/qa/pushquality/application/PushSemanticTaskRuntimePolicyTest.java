package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.shared.llm.OllamaRuntimeOptions;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticTaskRuntimePolicyTest {

    @Test
    void givesConfigurableEvaluatorsBoundedLowReasoningRuntime() {
        assertThat(PushSemanticTaskRuntimePolicy.outputTokens(
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE
        )).isEqualTo(2_048);
        assertThat(PushSemanticTaskRuntimePolicy.contextTokens(
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE
        )).isEqualTo(8_192);
        assertThat(PushSemanticTaskRuntimePolicy.outputTokens(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        )).isEqualTo(8_192);
        assertThat(PushSemanticTaskRuntimePolicy.contextTokens(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        )).isEqualTo(24_576);
        assertThat(PushSemanticTaskRuntimePolicy.runtimeOptions(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        ).reasoningLevel()).isEqualTo(
                OllamaRuntimeOptions.ReasoningLevel.LOW
        );
        assertThat(PushSemanticTaskRuntimePolicy.runtimeOptions(
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE
        ).reasoningLevel()).isEqualTo(
                OllamaRuntimeOptions.ReasoningLevel.LOW
        );
        ModelConfiguration configured = new ModelConfiguration(
                new BigDecimal("0.2"),
                2_048
        );
        assertThat(PushSemanticTaskRuntimePolicy.outputTokens(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                configured
        )).isEqualTo(2_048);
        assertThat(PushSemanticTaskRuntimePolicy.runtimeOptions(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                configured
        ).reasoningLevel()).isEqualTo(
                OllamaRuntimeOptions.ReasoningLevel.LOW
        );
    }
}
