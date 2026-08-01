package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .BanditReadinessFacts;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .BanditReadinessStatus;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .Experiment;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ExperimentArm;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ExperimentPayload;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OfflinePolicyEvaluationRequest;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OutcomeSample;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OutcomeType;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ReportStatus;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .TargetPolicyWeight;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushPersonalizationAnalyticsEngineTest {

    private static final Instant NOW =
            Instant.parse("2026-07-01T00:00:00Z");

    private final PushPersonalizationAnalyticsEngine engine =
            new PushPersonalizationAnalyticsEngine();

    @Test
    void offlinePolicyUsesLoggedPropensityAndReportsIpsSnipsAndEss() {
        List<OutcomeSample> samples = new ArrayList<>();
        for (int index = 0; index < 1_000; index++) {
            boolean treatment = index % 2 == 0;
            samples.add(new OutcomeSample(
                    treatment ? "TREATMENT" : "HOLDOUT",
                    treatment ? "action.test" : "NO_SEND",
                    !treatment,
                    new BigDecimal("0.5"),
                    treatment ? BigDecimal.ONE : BigDecimal.ZERO
            ));
        }
        OfflinePolicyEvaluationRequest request =
                new OfflinePolicyEvaluationRequest(
                        experiment().id(),
                        OutcomeType.CONVERSION,
                        "target-policy-v1",
                        List.of(
                                new TargetPolicyWeight(
                                        "action.test",
                                        new BigDecimal("0.5")
                                ),
                                new TargetPolicyWeight(
                                        "NO_SEND",
                                        new BigDecimal("0.5")
                                )
                        ),
                        new BigDecimal("20")
                );

        var report = engine.evaluatePolicy(request, samples, NOW);

        assertThat(report.status()).isEqualTo(ReportStatus.READY);
        assertThat(report.ipsEstimate())
                .isEqualByComparingTo(new BigDecimal("0.5"));
        assertThat(report.snipsEstimate())
                .isEqualByComparingTo(new BigDecimal("0.5"));
        assertThat(report.effectiveSampleSize())
                .isEqualByComparingTo(new BigDecimal("1000"));
        assertThat(report.supportCoverage())
                .isEqualByComparingTo(BigDecimal.ONE);
        assertThat(report.outcomeCoverage())
                .isEqualByComparingTo(BigDecimal.ONE);
        assertThat(report.supportedSampleSize()).isEqualTo(1_000);
        assertThat(report.matchedSampleSize()).isEqualTo(1_000);
    }

    @Test
    void offlinePolicySeparatesPolicySupportFromMissingOutcomes() {
        List<OutcomeSample> samples = new ArrayList<>();
        for (int index = 0; index < 1_000; index++) {
            boolean treatment = index % 2 == 0;
            samples.add(new OutcomeSample(
                    treatment ? "TREATMENT" : "HOLDOUT",
                    treatment ? "action.test" : "NO_SEND",
                    !treatment,
                    new BigDecimal("0.5"),
                    index < 750 ? BigDecimal.ONE : null
            ));
        }
        OfflinePolicyEvaluationRequest request =
                new OfflinePolicyEvaluationRequest(
                        experiment().id(),
                        OutcomeType.CONVERSION,
                        "target-policy-v1",
                        List.of(
                                new TargetPolicyWeight(
                                        "action.test",
                                        new BigDecimal("0.5")
                                ),
                                new TargetPolicyWeight(
                                        "NO_SEND",
                                        new BigDecimal("0.5")
                                )
                        ),
                        new BigDecimal("20")
                );

        var report = engine.evaluatePolicy(request, samples, NOW);

        assertThat(report.status())
                .isEqualTo(ReportStatus.INSUFFICIENT_DATA);
        assertThat(report.supportCoverage())
                .isEqualByComparingTo(BigDecimal.ONE);
        assertThat(report.outcomeCoverage())
                .isEqualByComparingTo(new BigDecimal("0.75"));
        assertThat(report.supportedSampleSize()).isEqualTo(1_000);
        assertThat(report.matchedSampleSize()).isEqualTo(750);
        assertThat(report.reasonCodes()).contains(
                "MINIMUM_1000_OBSERVED_MATURE_DECISIONS_REQUIRED",
                "OUTCOME_COVERAGE_BELOW_80_PERCENT"
        );
    }

    @Test
    void banditRemainsBlockedUntilEveryReadinessGuardPasses() {
        var notReady = engine.readiness(
                experiment(),
                new BanditReadinessFacts(
                        9_999,
                        999,
                        7_999,
                        new BigDecimal("0.049"),
                        new BigDecimal("1000"),
                        new BigDecimal("2001"),
                        false
                ),
                NOW
        );
        var ready = engine.readiness(
                experiment(),
                new BanditReadinessFacts(
                        10_000,
                        1_000,
                        8_000,
                        new BigDecimal("0.05"),
                        new BigDecimal("1000"),
                        new BigDecimal("2000"),
                        false
                ),
                NOW
        );

        assertThat(notReady.status())
                .isEqualTo(BanditReadinessStatus.NOT_READY);
        assertThat(notReady.blockerCodes()).contains(
                "MINIMUM_10000_DECISIONS_REQUIRED",
                "MINIMUM_1000_DECISIONS_PER_ACTION_REQUIRED",
                "LOGGED_PROPENSITY_BELOW_5_PERCENT"
        );
        assertThat(ready.status())
                .isEqualTo(BanditReadinessStatus.READY);
        assertThat(ready.blockerCodes()).isEmpty();
    }

    private static Experiment experiment() {
        return new Experiment(
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                new ExperimentPayload(
                        "push-personalization-experiment-v1",
                        "TEST_HOLDOUT",
                        "Test holdout",
                        OutcomeType.CONVERSION,
                        50,
                        Instant.parse("2026-01-01T00:00:00Z"),
                        Instant.parse("2027-01-01T00:00:00Z"),
                        List.of(
                                new ExperimentArm(
                                        "TREATMENT",
                                        UUID.randomUUID(),
                                        false,
                                        5_000
                                ),
                                new ExperimentArm(
                                        "HOLDOUT",
                                        null,
                                        true,
                                        5_000
                                )
                        )
                ),
                "a".repeat(64),
                "test",
                NOW
        );
    }
}
