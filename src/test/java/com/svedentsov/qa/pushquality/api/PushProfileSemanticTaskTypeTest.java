package com.svedentsov.qa.pushquality.api;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushProfileSemanticTaskTypeTest {

    @Test
    void transportEnumContainsOnlyRetainedTaskSlots() {
        assertThat(PushProfileSemanticTaskType.values()).containsExactly(
                PushProfileSemanticTaskType.CLAIM_EXTRACT,
                PushProfileSemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                PushProfileSemanticTaskType.TONE_SAFETY_CLASSIFY,
                PushProfileSemanticTaskType.FINDING_VERIFY
        );
        assertThatThrownBy(() -> PushProfileSemanticTaskType.valueOf(
                "CONFIGURABLE_EVALUATOR_EXECUTE"
        )).isInstanceOf(IllegalArgumentException.class);
    }
}
