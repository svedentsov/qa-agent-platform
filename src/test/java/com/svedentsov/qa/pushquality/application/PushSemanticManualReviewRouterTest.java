package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.pushquality.application
        .PushSemanticManualReviewRouter.SemanticReviewRouting;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationMetadata;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .GatingMode;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .ManualReviewReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .SemanticReviewInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .VerificationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .AbstainReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .VerificationReason;
import org.junit.jupiter.api.Test;
import org.springframework.stereotype.Component;

import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static com.svedentsov.qa.pushquality.domain
        .PushSemanticDecisionContracts.REVIEW_ROUTING_POLICY_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticManualReviewRouterTest {

    private final PushSemanticManualReviewRouter router =
            new PushSemanticManualReviewRouter();

    @Test
    void calibratedTerminalResultsDoNotInventAReviewReason() {
        SemanticReviewRouting accepted = route(
                verified(VerificationStatus.ACCEPT),
                CalibrationStatus.CALIBRATED
        );
        SemanticReviewRouting rejected = route(
                verified(VerificationStatus.REJECT),
                CalibrationStatus.CALIBRATED
        );
        SemanticReviewRouting noFindings = route(
                noFindings(),
                CalibrationStatus.CALIBRATED
        );

        assertAutomatic(accepted);
        assertAutomatic(rejected);
        assertAutomatic(noFindings);
    }

    @Test
    void routesTaskAndVerifierAbstentionsFailClosed() {
        SemanticReviewRouting taskAbstain = route(
                taskAbstain(),
                CalibrationStatus.CALIBRATED
        );
        SemanticReviewRouting verifierAbstain = route(
                verified(VerificationStatus.ABSTAIN),
                CalibrationStatus.CALIBRATED
        );

        assertReview(
                taskAbstain,
                ManualReviewReason.TASK_ABSTAINED
        );
        assertReview(
                verifierAbstain,
                ManualReviewReason.VERIFIER_ABSTAINED
        );
    }

    @Test
    void everyUntrustedCalibrationStateIsAdvisoryOnly() {
        assertReview(
                route(noFindings(), CalibrationStatus.UNCALIBRATED),
                ManualReviewReason.UNCALIBRATED_PROFILE
        );
        assertReview(
                route(
                        verified(VerificationStatus.ACCEPT),
                        CalibrationStatus.DEGRADED
                ),
                ManualReviewReason.DEGRADED_PROFILE
        );
    }

    @Test
    void composesReasonsInStableUniqueOrder() {
        SemanticReviewRouting first = route(
                taskAbstain(),
                CalibrationStatus.UNCALIBRATED
        );
        SemanticReviewRouting second = route(
                taskAbstain(),
                CalibrationStatus.UNCALIBRATED
        );

        assertThat(first.reasonCodes()).containsExactly(
                ManualReviewReason.TASK_ABSTAINED,
                ManualReviewReason.UNCALIBRATED_PROFILE
        );
        assertThat(first).isEqualTo(second);
        assertThat(first.hashCode()).isEqualTo(second.hashCode());
        assertThatThrownBy(() -> first.reasonCodes().add(
                ManualReviewReason.DEGRADED_PROFILE
        )).isInstanceOf(UnsupportedOperationException.class);

        SemanticReviewRouting verifierAndDegraded = route(
                verified(VerificationStatus.ABSTAIN),
                CalibrationStatus.DEGRADED
        );
        assertThat(verifierAndDegraded.reasonCodes()).containsExactly(
                ManualReviewReason.VERIFIER_ABSTAINED,
                ManualReviewReason.DEGRADED_PROFILE
        );
    }

    @Test
    void refusesNonModelCalibrationAtTheSemanticBoundary() {
        var receipt = new PushSemanticCalibrationReceipt(
                new CalibrationMetadata(
                        CalibrationStatus.NOT_APPLICABLE,
                        null,
                        null
                )
        );

        assertThatThrownBy(() -> router.route(noFindings(), receipt))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("semantic model");
    }

    @Test
    void onlyBackendRouterCanMintTrustCapabilitiesAndRoutingResults() {
        assertThat(PushSemanticCalibrationReceipt.class
                .getDeclaredConstructors())
                .allSatisfy(constructor -> {
                    assertThat(Modifier.isPublic(constructor.getModifiers()))
                            .isFalse();
                    assertThat(Modifier.isProtected(
                            constructor.getModifiers()
                    )).isFalse();
                });
        assertThat(SemanticReviewRouting.class.getDeclaredConstructors())
                .allSatisfy(constructor -> assertThat(
                        Modifier.isPrivate(constructor.getModifiers())
                ).isTrue());
    }

    @Test
    void routingResultIsAdditiveAndContainsNoVerdictOrManualAction() {
        List<String> fields = Arrays.stream(
                        SemanticReviewRouting.class.getDeclaredFields()
                )
                .filter(field -> !field.isSynthetic())
                .map(field -> field.getName().toLowerCase(Locale.ROOT))
                .toList();

        assertThat(fields).containsExactly(
                "requiresmanualreview",
                "gatingmode",
                "reasoncodes",
                "policyversion"
        );
        assertThat(fields).noneMatch(name ->
                name.contains("verdict")
                        || name.contains("score")
                        || name.contains("severity")
                        || name.contains("finding")
                        || name.contains("action")
                        || name.contains("confidence")
                        || name.contains("probability")
        );
    }

    @Test
    void remainsAStatelessBackendPolicyAndNotAnAgent() {
        Class<?> type = PushSemanticManualReviewRouter.class;

        assertThat(QaAgent.class.isAssignableFrom(type)).isFalse();
        assertThat(type.isAnnotationPresent(AgentMetadata.class)).isFalse();
        assertThat(type.isAnnotationPresent(Component.class)).isTrue();
        assertThat(type.getDeclaredFields()).isEmpty();
    }

    private SemanticReviewRouting route(
            SemanticReviewInput input,
            CalibrationStatus status
    ) {
        BigDecimal reliability = status == CalibrationStatus.CALIBRATED
                ? new BigDecimal("0.900000")
                : null;
        return router.route(
                input,
                new PushSemanticCalibrationReceipt(
                        new CalibrationMetadata(
                                status,
                                reliability,
                                "profile-ru-v1"
                        )
                )
        );
    }

    private static SemanticReviewInput noFindings() {
        return new SemanticReviewInput(
                ItemResultStatus.NO_FINDINGS,
                null,
                false,
                VerificationStatus.NOT_REQUIRED,
                null
        );
    }

    private static SemanticReviewInput taskAbstain() {
        return new SemanticReviewInput(
                ItemResultStatus.ABSTAIN,
                AbstainReason.INSUFFICIENT_CONTEXT,
                false,
                VerificationStatus.NOT_REQUIRED,
                null
        );
    }

    private static SemanticReviewInput verified(
            VerificationStatus status
    ) {
        VerificationReason reason = switch (status) {
            case ACCEPT -> VerificationReason.EVIDENCE_SUPPORTS_RULE;
            case REJECT ->
                    VerificationReason.EVIDENCE_DOES_NOT_SUPPORT_RULE;
            case ABSTAIN -> VerificationReason.INSUFFICIENT_CONTEXT;
            case NOT_REQUIRED -> throw new IllegalArgumentException(
                    "verification status is required"
            );
        };
        return new SemanticReviewInput(
                ItemResultStatus.COMPLETED,
                null,
                true,
                status,
                reason
        );
    }

    private static void assertAutomatic(SemanticReviewRouting routing) {
        assertThat(routing.requiresManualReview()).isFalse();
        assertThat(routing.semanticIncomplete()).isFalse();
        assertThat(routing.gatingMode())
                .isEqualTo(GatingMode.AUTOMATIC_GATE_ELIGIBLE);
        assertThat(routing.reasonCodes()).isEmpty();
        assertThat(routing.policyVersion())
                .isEqualTo(REVIEW_ROUTING_POLICY_VERSION);
    }

    private static void assertReview(
            SemanticReviewRouting routing,
            ManualReviewReason... reasons
    ) {
        assertThat(routing.requiresManualReview()).isTrue();
        assertThat(routing.semanticIncomplete()).isTrue();
        assertThat(routing.gatingMode()).isEqualTo(GatingMode.ADVISORY_ONLY);
        assertThat(routing.reasonCodes()).containsExactly(reasons);
        assertThat(routing.policyVersion())
                .isEqualTo(REVIEW_ROUTING_POLICY_VERSION);
    }
}
