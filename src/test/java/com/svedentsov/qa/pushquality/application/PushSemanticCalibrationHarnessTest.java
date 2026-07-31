package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationCorpus.CalibrationCase;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationCorpus.OracleScenario;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness.CalibrationObservation;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness.CalibrationProfileKey;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .GatingMode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .VerificationDecision;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticCalibrationHarnessTest {

    private static final Instant EVALUATED_AT =
            Instant.parse("2026-07-29T12:00:00Z");
    private static final String MODEL_FINGERPRINT =
            "8e921ee3f894c0d6bb85d4794a8cf30b"
                    + "975a1863a014607829e1beea5a41f017";
    private static final Map<SemanticTaskType, String>
            FROZEN_REPORT_DIGESTS = Map.of(
            SemanticTaskType.CLAIM_EXTRACT,
            "934f6d632db360149c89a7c91eae95b9"
                    + "1533bed120a6b1f2a1191a1f3f5c4147",
            SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
            "748b55ffa28ec49e2c3dbd25faf3b7a8"
                    + "ed19a176c718af4b8801b97ff5365a47",
            SemanticTaskType.TONE_SAFETY_CLASSIFY,
            "c74fe6ab4ca3c9525f108ab414a89d3c"
                    + "cf04f6be19616a6af786d88cc1e6380d",
            SemanticTaskType.FINDING_VERIFY,
            "4deb9a86201b7f6621a58405e959bf2e"
                    + "94bc95027f52bb67c7d1583869c3b22a",
            SemanticTaskType.REMEDIATION_PLAN,
            "6eadedf946ba41ebf8d31d0d2091581e"
                    + "80e93c68e336ee778375a13fe07f21de"
    );

    private final PushSemanticCalibrationCorpus corpus =
            new PushSemanticCalibrationCorpusGenerator(
                    new PushSemanticCalibrationOracle()
            ).generate();
    private final PushSemanticCalibrationHarness harness =
            new PushSemanticCalibrationHarness();

    @Test
    void calibratesPerfectThreeRepeatOracleRun() {
        var report = harness.evaluate(
                corpus,
                profile(),
                perfectObservations(),
                EVALUATED_AT
        );

        assertThat(report.status())
                .isEqualTo(CalibrationStatus.CALIBRATED);
        assertThat(report.gatingMode())
                .isEqualTo(GatingMode.AUTOMATIC_GATE_ELIGIBLE);
        assertThat(report.failures()).isEmpty();
        assertThat(report.repeatCount()).isEqualTo(3);
        assertThat(report.calibratedReliability())
                .isBetween(
                        new BigDecimal("0.990000"),
                        BigDecimal.ONE
                );
        assertThat(report.reportDigest())
                .matches("[0-9a-f]{64}");

        var metrics = report.metrics();
        assertThat(metrics.evaluatedObservationCount())
                .isEqualTo(1800);
        assertThat(metrics.hardNegativeCount()).isEqualTo(600);
        assertThat(metrics.ambiguousCount()).isZero();
        assertThat(metrics.verifierCandidateCount()).isZero();
        assertThat(metrics.remediationCaseCount()).isZero();
        assertThat(metrics.acceptedFindingCount()).isZero();
        assertThat(metrics.correctAcceptedFindingCount())
                .isZero();
        assertThat(List.of(
                metrics.claimExactSpanF1(),
                metrics.claimTypeMacroF1(),
                metrics.languageMacroF1(),
                metrics.toneMacroF1(),
                metrics.weightedKappa(),
                metrics.releaseClassRecall(),
                metrics.firstAttemptSchemaSuccess(),
                metrics.exactRepeatAgreement(),
                metrics.routingAgreement()
        )).containsOnly(new BigDecimal("1.000000"));
        assertThat(List.of(
                metrics.inventedFactPersistedRate(),
                metrics.hardNegativeFalsePositiveRate(),
                metrics.acceptedFindingPrecision(),
                metrics.unsupportedAcceptedFindingRate(),
                metrics.verifierFalseAcceptRate(),
                metrics.verifierFalseRejectRate(),
                metrics.abstainRecall(),
                metrics.falseAbstainRate(),
                metrics.selectiveRisk(),
                metrics.remediationAgreement(),
                metrics.groundedRemediationUsefulness(),
                metrics.needsContextRecall(),
                metrics.routingFlipRate(),
                metrics.rewriteToolMarkupLeakRate(),
                metrics.invalidSpanPersistedRate(),
                metrics.timeoutRate(),
                metrics.terminalInvalidOutputRate(),
                metrics.runtimeUnavailableRate(),
                metrics.persistedReasoningRawResponseRate()
        )).containsOnly(new BigDecimal("0.000000"));
        assertThat(metrics.inputTokenCount()).isEqualTo(180_000);
        assertThat(metrics.outputTokenCount()).isEqualTo(36_000);
        assertThat(metrics.p95LatencyMillis()).isEqualTo(50);
    }

    @Test
    void degradesOnlyTheMeasuredProfileWhenAnyZeroToleranceLeakOccurs() {
        List<CalibrationObservation> observations =
                new ArrayList<>(perfectObservations());
        CalibrationObservation source = observations.get(0);
        observations.set(
                0,
                new CalibrationObservation(
                        source.caseId(),
                        source.repeatNumber(),
                        source.firstAttemptSchemaValid(),
                        source.firstAttemptFailureCode(),
                        source.timeout(),
                        source.status(),
                        source.claimTypes(),
                        source.languageRules(),
                        source.toneCategories(),
                        source.primaryEvidence(),
                        source.verificationDecision(),
                        source.remediationAction(),
                        source.remediationStatus(),
                        source.remediationTargets(),
                        source.inventedFactPersisted(),
                        source.unsupportedAcceptedFinding(),
                        true,
                        source.invalidSpanPersisted(),
                        source.terminalInvalidOutputAfterRetry(),
                        source.runtimeUnavailable(),
                        source.persistedReasoningOrRawResponse(),
                        source.inputTokens(),
                        source.outputTokens(),
                        source.latencyMillis()
                )
        );

        var report = harness.evaluate(
                corpus,
                profile(),
                observations,
                EVALUATED_AT
        );

        assertThat(report.status())
                .isEqualTo(CalibrationStatus.DEGRADED);
        assertThat(report.gatingMode())
                .isEqualTo(GatingMode.ADVISORY_ONLY);
        assertThat(report.failures())
                .containsExactly("REWRITE_TOOL_MARKUP_LEAK_RATE");
        assertThat(report.metrics().rewriteToolMarkupLeakRate())
                .isGreaterThan(BigDecimal.ZERO);
    }

    @Test
    void calibratesEachTaskFromOnlyItsOwnMeasuredOutput() {
        Map<SemanticTaskType, String> actualDigests =
                new EnumMap<>(SemanticTaskType.class);
        for (SemanticTaskType taskType : SemanticTaskType.values()) {
            var report = harness.evaluate(
                    corpus,
                    profile(taskType),
                    taskObservations(taskType),
                    EVALUATED_AT
            );

            assertThat(report.status())
                    .as(taskType.name())
                    .isEqualTo(CalibrationStatus.CALIBRATED);
            assertThat(report.failures())
                    .as(taskType.name())
                    .isEmpty();
            actualDigests.put(taskType, report.reportDigest());
        }
        assertThat(actualDigests).isEqualTo(FROZEN_REPORT_DIGESTS);
    }

    @Test
    void rejectsMissingDuplicateOrNonHeldOutRepeatCoverage() {
        List<CalibrationObservation> missing =
                new ArrayList<>(perfectObservations());
        missing.remove(missing.size() - 1);

        assertThatThrownBy(() -> harness.evaluate(
                corpus,
                profile(),
                missing,
                EVALUATED_AT
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("exactly three held-out repeats");

        List<CalibrationObservation> duplicate =
                new ArrayList<>(perfectObservations());
        duplicate.set(1, duplicate.get(0));
        assertThatThrownBy(() -> harness.evaluate(
                corpus,
                profile(),
                duplicate,
                EVALUATED_AT
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("invalid coverage");
    }

    @Test
    void diagnosesRepresentativeMismatchesWithoutRelaxingOracle() {
        CalibrationCase unclear = developmentCase(
                OracleScenario.LANGUAGE_UNCLEAR
        );
        CalibrationObservation expectedUnclear = taskObservation(
                unclear,
                1,
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE
        );
        CalibrationObservation falseContradiction =
                withLanguageResult(
                        expectedUnclear,
                        ItemResultStatus.COMPLETED,
                        Set.of(
                                LanguageRuleCode
                                        .TITLE_BODY_CONTRADICTION
                        ),
                        expectedUnclear.primaryEvidence()
                );

        var unclearDiagnostic = harness.diagnoseOracleMismatch(
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                unclear,
                falseContradiction
        ).orElseThrow();

        assertThat(harness.matchesOracle(
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                unclear,
                falseContradiction
        )).isFalse();
        assertThat(unclearDiagnostic.dimensions()).containsExactly(
                PushSemanticCalibrationHarness
                        .OracleMismatchDimension.SIGNAL_SET,
                PushSemanticCalibrationHarness
                        .OracleMismatchDimension.EXTRA_SIGNAL
        );
        assertThat(unclearDiagnostic.expectedSemanticCode())
                .contains("UNCLEAR_MESSAGE");
        assertThat(unclearDiagnostic.actualSemanticCode())
                .contains("TITLE_BODY_CONTRADICTION");

        CalibrationCase contradiction = developmentCase(
                OracleScenario.TITLE_BODY_CONTRADICTION
        );
        CalibrationObservation expectedContradiction = taskObservation(
                contradiction,
                1,
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE
        );
        assertThat(harness.diagnoseOracleMismatch(
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                contradiction,
                expectedContradiction
        )).isEmpty();

        String title = contradiction.item().title();
        int alternateEndUtf16 = title.indexOf(' ');
        String alternateExcerpt = title.substring(0, alternateEndUtf16);
        CalibrationObservation alternateGroundedSpan =
                withLanguageResult(
                        expectedContradiction,
                        ItemResultStatus.COMPLETED,
                        expectedContradiction.languageRules(),
                        new EvidenceSpan(
                                SemanticContentField.TITLE,
                                0,
                                alternateExcerpt.codePointCount(
                                        0,
                                        alternateExcerpt.length()
                                ),
                                alternateExcerpt
                        )
                );
        var evidenceDiagnostic = harness.diagnoseOracleMismatch(
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                contradiction,
                alternateGroundedSpan
        ).orElseThrow();

        assertThat(evidenceDiagnostic.dimensions()).containsExactly(
                PushSemanticCalibrationHarness
                        .OracleMismatchDimension.EVIDENCE_FIELD,
                PushSemanticCalibrationHarness
                        .OracleMismatchDimension.EVIDENCE_SPAN
        );
        assertThat(evidenceDiagnostic.expectedSemanticCode())
                .contains("TITLE_BODY_CONTRADICTION")
                .doesNotContain(
                        expectedContradiction.primaryEvidence().excerpt()
                );
        assertThat(evidenceDiagnostic.actualSemanticCode())
                .contains("TITLE_BODY_CONTRADICTION")
                .doesNotContain(alternateExcerpt);

        CalibrationObservation wrongStatus = withLanguageResult(
                expectedContradiction,
                ItemResultStatus.NO_FINDINGS,
                expectedContradiction.languageRules(),
                expectedContradiction.primaryEvidence()
        );
        assertThat(harness.diagnoseOracleMismatch(
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                contradiction,
                wrongStatus
        ).orElseThrow().dimensions()).containsExactly(
                PushSemanticCalibrationHarness
                        .OracleMismatchDimension.STATUS
        );
    }

    private List<CalibrationObservation> perfectObservations() {
        return taskObservations(
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE
        );
    }

    private CalibrationCase developmentCase(OracleScenario scenario) {
        return corpus.development().stream()
                .filter(value -> value.scenario() == scenario)
                .findFirst()
                .orElseThrow();
    }

    private static CalibrationObservation withLanguageResult(
            CalibrationObservation source,
            ItemResultStatus status,
            Set<LanguageRuleCode> languageRules,
            EvidenceSpan evidence
    ) {
        return new CalibrationObservation(
                source.caseId(),
                source.repeatNumber(),
                source.firstAttemptSchemaValid(),
                source.firstAttemptFailureCode(),
                source.timeout(),
                status,
                source.claimTypes(),
                languageRules,
                source.toneCategories(),
                evidence,
                source.verificationDecision(),
                source.remediationAction(),
                source.remediationStatus(),
                source.remediationTargets(),
                source.inventedFactPersisted(),
                source.unsupportedAcceptedFinding(),
                source.rewriteToolOrMarkupLeak(),
                source.invalidSpanPersisted(),
                source.terminalInvalidOutputAfterRetry(),
                source.runtimeUnavailable(),
                source.persistedReasoningOrRawResponse(),
                source.inputTokens(),
                source.outputTokens(),
                source.latencyMillis()
        );
    }

    private List<CalibrationObservation> taskObservations(
            SemanticTaskType taskType
    ) {
        return corpus.heldOut().stream()
                .filter(value -> taskType
                        != SemanticTaskType.REMEDIATION_PLAN
                        || value.expected().releaseAffecting())
                .flatMap(value -> java.util.stream.IntStream
                        .rangeClosed(
                                1,
                                PushSemanticCalibrationHarness
                                        .REQUIRED_REPEATS
                        )
                        .mapToObj(repeat -> taskObservation(
                                value,
                                repeat,
                                taskType
                        )))
                .toList();
    }

    private static CalibrationObservation taskObservation(
            CalibrationCase calibrationCase,
            int repeat,
            SemanticTaskType taskType
    ) {
        var expected = calibrationCase.expected();
        boolean claim = taskType == SemanticTaskType.CLAIM_EXTRACT
                && !expected.claimTypes().isEmpty();
        boolean language = taskType
                == SemanticTaskType.LANGUAGE_RELATION_EVALUATE
                && !expected.languageRules().isEmpty();
        boolean tone = taskType
                == SemanticTaskType.TONE_SAFETY_CLASSIFY
                && !expected.toneCategories().isEmpty();
        ItemResultStatus status;
        VerificationDecision verification = null;
        if (taskType == SemanticTaskType.FINDING_VERIFY) {
            verification = expected.releaseAffecting()
                    ? VerificationDecision.ACCEPT
                    : expected.ambiguousOrOod()
                    ? VerificationDecision.ABSTAIN
                    : VerificationDecision.REJECT;
            status = verification == VerificationDecision.ABSTAIN
                    ? ItemResultStatus.ABSTAIN
                    : ItemResultStatus.COMPLETED;
        } else if (taskType == SemanticTaskType.REMEDIATION_PLAN) {
            status = ItemResultStatus.COMPLETED;
        } else if (expected.ambiguousOrOod()) {
            status = ItemResultStatus.ABSTAIN;
        } else {
            status = claim || language || tone
                    ? ItemResultStatus.COMPLETED
                    : ItemResultStatus.NO_FINDINGS;
        }
        boolean remediation =
                taskType == SemanticTaskType.REMEDIATION_PLAN;
        return new CalibrationObservation(
                calibrationCase.caseId(),
                repeat,
                true,
                null,
                false,
                status,
                claim ? expected.claimTypes() : java.util.Set.of(),
                language
                        ? expected.languageRules()
                        : java.util.Set.of(),
                tone
                        ? expected.toneCategories()
                        : java.util.Set.of(),
                claim || language || tone || remediation
                        ? expected.primaryEvidence()
                        : null,
                verification,
                remediation ? expected.remediationAction() : null,
                remediation ? expected.remediationStatus() : null,
                remediation
                        ? List.of(expected.primaryEvidence().field())
                        : List.of(),
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                100,
                20,
                50
        );
    }

    private static CalibrationProfileKey profile() {
        return profile(SemanticTaskType.LANGUAGE_RELATION_EVALUATE);
    }

    private static CalibrationProfileKey profile(
            SemanticTaskType taskType
    ) {
        return new CalibrationProfileKey(
                "push-semantic-calibration-profile-v1",
                MODEL_FINGERPRINT,
                "ru-RU",
                taskType,
                "push-semantic-rubric-v1",
                "push-semantic-taxonomy-v1"
        );
    }
}
