package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationMetadata;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .SemanticReviewInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .VerificationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .AbstainReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .VerificationDecision;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .VerificationReason;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticDecisionContractsTest {

    @Test
    void couplesEveryCalibrationStatusToItsBackendMetadata() {
        var notApplicable = calibration(
                CalibrationStatus.NOT_APPLICABLE,
                null,
                null
        );
        var uncalibrated = calibration(
                CalibrationStatus.UNCALIBRATED,
                null,
                "profile-ru-v1"
        );
        var calibrated = calibration(
                CalibrationStatus.CALIBRATED,
                "0.812345",
                "profile-ru-v1"
        );
        var degradedWithoutNumber = calibration(
                CalibrationStatus.DEGRADED,
                null,
                "profile-ru-v1"
        );
        var degradedWithHistory = calibration(
                CalibrationStatus.DEGRADED,
                "0.750000",
                "profile-ru-v1"
        );

        assertThat(notApplicable.calibratedReliability()).isNull();
        assertThat(uncalibrated.calibratedReliability()).isNull();
        assertThat(calibrated.calibratedReliability())
                .isEqualByComparingTo("0.812345");
        assertThat(calibrated.calibratedReliability().scale()).isEqualTo(6);
        assertThat(degradedWithoutNumber.calibratedReliability()).isNull();
        assertThat(degradedWithHistory.calibratedReliability())
                .isEqualByComparingTo("0.750000");
    }

    @Test
    void rejectsContradictoryCalibrationMetadata() {
        assertThatThrownBy(() -> calibration(
                CalibrationStatus.NOT_APPLICABLE,
                "0.500000",
                null
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> calibration(
                CalibrationStatus.NOT_APPLICABLE,
                null,
                "profile-ru-v1"
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> calibration(
                CalibrationStatus.UNCALIBRATED,
                "0.500000",
                "profile-ru-v1"
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> calibration(
                CalibrationStatus.CALIBRATED,
                null,
                "profile-ru-v1"
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> calibration(
                CalibrationStatus.DEGRADED,
                null,
                null
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void boundsHistoricalReliabilityAndItsStoragePrecision() {
        assertThat(calibration(
                CalibrationStatus.CALIBRATED,
                "0.000000",
                "profile-ru-v1"
        ).calibratedReliability()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(calibration(
                CalibrationStatus.CALIBRATED,
                "1.000000",
                "profile-ru-v1"
        ).calibratedReliability()).isEqualByComparingTo(BigDecimal.ONE);

        for (String invalid : new String[]{
                "-0.000001",
                "1.000001",
                "0.1234567"
        }) {
            assertThatThrownBy(() -> calibration(
                    CalibrationStatus.CALIBRATED,
                    invalid,
                    "profile-ru-v1"
            )).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void mapsOnlyCanonicalVerifierDecisions() {
        assertThat(Arrays.stream(VerificationDecision.values())
                .map(VerificationStatus::fromModelDecision))
                .containsExactly(
                        VerificationStatus.ACCEPT,
                        VerificationStatus.REJECT,
                        VerificationStatus.ABSTAIN
                )
                .doesNotContain(VerificationStatus.NOT_REQUIRED);
    }

    @Test
    void validatesVerificationApplicabilityAndReasonMatrix() {
        assertThat(input(
                ItemResultStatus.COMPLETED,
                null,
                false,
                VerificationStatus.NOT_REQUIRED,
                null
        ).verificationRequired()).isFalse();
        assertThat(input(
                ItemResultStatus.COMPLETED,
                null,
                true,
                VerificationStatus.ACCEPT,
                VerificationReason.EVIDENCE_SUPPORTS_RULE
        ).verificationStatus()).isEqualTo(VerificationStatus.ACCEPT);
        assertThat(input(
                ItemResultStatus.COMPLETED,
                null,
                true,
                VerificationStatus.REJECT,
                VerificationReason.EVIDENCE_DOES_NOT_SUPPORT_RULE
        ).verificationStatus()).isEqualTo(VerificationStatus.REJECT);
        assertThat(input(
                ItemResultStatus.COMPLETED,
                null,
                true,
                VerificationStatus.REJECT,
                VerificationReason.CANDIDATE_OUT_OF_SCOPE
        ).verificationStatus()).isEqualTo(VerificationStatus.REJECT);
        assertThat(input(
                ItemResultStatus.COMPLETED,
                null,
                true,
                VerificationStatus.ABSTAIN,
                VerificationReason.INSUFFICIENT_CONTEXT
        ).verificationStatus()).isEqualTo(VerificationStatus.ABSTAIN);
    }

    @Test
    void rejectsCounterfeitVerificationAndTaskState() {
        assertThatThrownBy(() -> input(
                ItemResultStatus.NO_FINDINGS,
                null,
                true,
                VerificationStatus.ACCEPT,
                VerificationReason.EVIDENCE_SUPPORTS_RULE
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> input(
                ItemResultStatus.COMPLETED,
                null,
                false,
                VerificationStatus.ACCEPT,
                VerificationReason.EVIDENCE_SUPPORTS_RULE
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> input(
                ItemResultStatus.COMPLETED,
                null,
                true,
                VerificationStatus.ACCEPT,
                VerificationReason.EVIDENCE_DOES_NOT_SUPPORT_RULE
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> input(
                ItemResultStatus.COMPLETED,
                null,
                true,
                VerificationStatus.NOT_REQUIRED,
                null
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void acceptsEveryExplicitAbstainReasonAndNothingImplicit() {
        for (AbstainReason reason : AbstainReason.values()) {
            SemanticReviewInput value = input(
                    ItemResultStatus.ABSTAIN,
                    reason,
                    false,
                    VerificationStatus.NOT_REQUIRED,
                    null
            );
            assertThat(value.abstainReason()).isEqualTo(reason);
        }
        assertThatThrownBy(() -> input(
                ItemResultStatus.ABSTAIN,
                null,
                false,
                VerificationStatus.NOT_REQUIRED,
                null
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> input(
                ItemResultStatus.NO_FINDINGS,
                AbstainReason.AMBIGUOUS_INPUT,
                false,
                VerificationStatus.NOT_REQUIRED,
                null
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void trustContractsContainNoModelJudgeOrRawContentFields() {
        assertThat(componentNames(CalibrationMetadata.class))
                .containsExactly(
                        "calibrationstatus",
                        "calibratedreliability",
                        "calibrationprofileversion"
                )
                .noneMatch(PushSemanticDecisionContractsTest::isForbidden);
        assertThat(componentNames(SemanticReviewInput.class))
                .containsExactly(
                        "taskstatus",
                        "abstainreason",
                        "verificationrequired",
                        "verificationstatus",
                        "verificationreason"
                )
                .noneMatch(PushSemanticDecisionContractsTest::isForbidden);
    }

    private static CalibrationMetadata calibration(
            CalibrationStatus status,
            String reliability,
            String profile
    ) {
        return new CalibrationMetadata(
                status,
                reliability == null ? null : new BigDecimal(reliability),
                profile
        );
    }

    private static SemanticReviewInput input(
            ItemResultStatus taskStatus,
            AbstainReason abstainReason,
            boolean verificationRequired,
            VerificationStatus verificationStatus,
            VerificationReason verificationReason
    ) {
        return new SemanticReviewInput(
                taskStatus,
                abstainReason,
                verificationRequired,
                verificationStatus,
                verificationReason
        );
    }

    private static Iterable<String> componentNames(Class<?> type) {
        return Arrays.stream(type.getRecordComponents())
                .map(component -> component.getName().toLowerCase(Locale.ROOT))
                .toList();
    }

    private static boolean isForbidden(String name) {
        return name.contains("confidence")
                || name.contains("probability")
                || name.contains("score")
                || name.contains("severity")
                || name.contains("verdict")
                || name.contains("title")
                || name.contains("description")
                || name.contains("evidence");
    }
}
