package com.svedentsov.qa.pushquality.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluatorIdentityContractsTest {

    @Test
    void acceptsStableNonToneOfVoiceEvaluatorIdentity() {
        assertThat(PushGlobalEvaluatorContracts.evaluatorCode(
                "CLAIM_EXTRACT"
        )).isEqualTo("CLAIM_EXTRACT");
        assertThat(PushGlobalEvaluatorContracts.evaluatorCode(
                "TOV_FRIENDLY_TONE"
        )).isEqualTo("TOV_FRIENDLY_TONE");
    }

    @Test
    void continuesToRejectUnsafeOrAmbiguousIdentity() {
        assertThatThrownBy(() -> PushGlobalEvaluatorContracts
                .evaluatorCode("claim-extract"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PushGlobalEvaluatorContracts
                .evaluatorCode("A"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
