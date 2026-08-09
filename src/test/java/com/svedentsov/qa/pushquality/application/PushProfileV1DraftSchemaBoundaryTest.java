package com.svedentsov.qa.pushquality.application;

import org.junit.jupiter.api.Test;

import static com.svedentsov.qa.pushquality.application
        .PushProfileV1DraftSchemaBoundary.SchemaDecision.UPGRADE_REQUIRED;
import static com.svedentsov.qa.pushquality.application
        .PushProfileV1DraftSchemaBoundary.SchemaDecision.V1_SUPPORTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushProfileV1DraftSchemaBoundaryTest {

    @Test
    void classifiesExactV1WithoutDeserializingNewerPayload() {
        assertThat(PushProfileV1DraftSchemaBoundary.classify(
                "push-profile-builder-form-v1"
        )).isEqualTo(V1_SUPPORTED);
        assertThat(PushProfileV1DraftSchemaBoundary.classify(
                "push-profile-builder-form-v3"
        )).isEqualTo(UPGRADE_REQUIRED);
    }

    @Test
    void exposesTypedUpgradeRequiredFailureForV3() {
        assertThatThrownBy(() ->
                PushProfileV1DraftSchemaBoundary.requireV1(
                        "push-profile-builder-form-v3"
                ))
                .isInstanceOfSatisfying(
                        PushQualityFailure.class,
                        failure -> assertThat(failure.kind())
                                .isEqualTo(
                                        PushQualityFailure.FailureKind.CONFLICT
                                )
                )
                .hasMessage("UPGRADE_REQUIRED");
    }
}
