package com.svedentsov.qa.pushquality.domain;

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

import java.util.Arrays;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticDecisionContractsTest {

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
