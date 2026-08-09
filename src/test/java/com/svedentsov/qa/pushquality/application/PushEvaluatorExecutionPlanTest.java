package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluatorExecutionPlanTest {

    @Test
    void preservesExactStoredEvaluatorOrder() {
        var plan = PushEvaluatorExecutionPlan.compileBindings(List.of(
                binding("TOV_TITLE_LENGTH", 1),
                binding("TOV_POLITE_YOU", 2)
        ));

        assertThat(plan.evaluatorCodes()).containsExactly(
                "TOV_TITLE_LENGTH",
                "TOV_POLITE_YOU"
        );
        assertThat(plan.taskTypes()).containsExactly(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        );
        assertThat(plan.digest()).matches("[0-9a-f]{64}");
    }

    @Test
    void rejectsLegacyFixedStageBindings() {
        EvaluatorBinding legacy = new EvaluatorBinding(
                "CLAIM_EXTRACT",
                "CONTENT_CLAIMS",
                SemanticTaskType.CLAIM_EXTRACT,
                UUID.fromString("10000000-0000-0000-0000-000000000003"),
                1,
                "c".repeat(64)
        );

        assertThatThrownBy(() ->
                PushEvaluatorExecutionPlan.compileBindings(List.of(legacy)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Only configurable evaluator");
    }

    private static EvaluatorBinding binding(String code, int suffix) {
        return new EvaluatorBinding(
                code,
                "TONE_OF_VOICE",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                UUID.fromString(
                        "10000000-0000-0000-0000-%012d".formatted(suffix)
                ),
                1,
                Integer.toHexString(suffix).repeat(64).substring(0, 64)
        );
    }
}
