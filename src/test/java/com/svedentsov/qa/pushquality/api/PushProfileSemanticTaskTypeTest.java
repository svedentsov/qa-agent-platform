package com.svedentsov.qa.pushquality.api;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushProfileSemanticTaskTypeTest {

    @Test
    void transportEnumRemainsTheFrozenFiveTaskV1Contract() {
        assertThat(PushProfileSemanticTaskType.values()).containsExactly(
                PushProfileSemanticTaskType.CLAIM_EXTRACT,
                PushProfileSemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                PushProfileSemanticTaskType.TONE_SAFETY_CLASSIFY,
                PushProfileSemanticTaskType.FINDING_VERIFY,
                PushProfileSemanticTaskType.REMEDIATION_PLAN
        );
        assertThatThrownBy(() -> PushProfileSemanticTaskType.valueOf(
                "CONFIGURABLE_EVALUATOR_EXECUTE"
        )).isInstanceOf(IllegalArgumentException.class);
    }
}
