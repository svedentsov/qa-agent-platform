package com.svedentsov.qa.pushquality.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluatorIdentityContractsTest {

    @Test
    void acceptsStableNonToneOfVoiceEvaluatorIdentity() {
        assertThat(PushEvaluatorDefinitionContracts.evaluatorCode(
                "CLAIM_EXTRACT"
        )).isEqualTo("CLAIM_EXTRACT");
        assertThat(PushEvaluatorDefinitionContracts.evaluatorCode(
                "TOV_FRIENDLY_TONE"
        )).isEqualTo("TOV_FRIENDLY_TONE");
    }

    @Test
    void continuesToRejectUnsafeOrAmbiguousIdentity() {
        assertThatThrownBy(() -> PushEvaluatorDefinitionContracts
                .evaluatorCode("claim-extract"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PushEvaluatorDefinitionContracts
                .evaluatorCode("A"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
