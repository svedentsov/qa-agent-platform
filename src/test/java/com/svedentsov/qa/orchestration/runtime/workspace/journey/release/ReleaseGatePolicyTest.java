package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReleaseGatePolicyTest {

    @Test
    void completeCurrentPassingEvidenceProducesGo() {
        ReleaseGateAssessment assessment = ReleaseTestFixtures.assessment(
            ReleaseTestFixtures.completePorts());

        assertEquals(ReleaseOutcome.GO, assessment.decision().outcome());
        assertTrue(assessment.snapshot().issues().isEmpty());
        assertTrue(assessment.snapshot().contradictions().isEmpty());
        assertEquals(QualityDimension.values().length, assessment.decision().dimensions().size());
    }

    @Test
    void currentJ7ContractUsesFiveSourcesTenArtifactsAndSevenDimensions() {
        assertEquals(5, JourneySource.values().length);
        assertEquals(10, EvidenceKind.values().length);
        assertEquals(7, QualityDimension.values().length);
        assertEquals(Set.of(
            JourneySource.J1_REQUIREMENTS,
            JourneySource.J2_REGRESSION,
            JourneySource.J3_DEFECT_RETEST,
            JourneySource.J5_SECURITY,
            JourneySource.J6_TEST_DATA),
            Set.of(JourneySource.values()));
        assertEquals(Set.of(
            EvidenceKind.J1_REQUIREMENT_COVERAGE,
            EvidenceKind.J1_TMS_PUBLICATION,
            EvidenceKind.J2_REGRESSION_ASSESSMENT,
            EvidenceKind.J2_CI_RECEIPT,
            EvidenceKind.J3_FAILURE_TRIAGE,
            EvidenceKind.J3_DEFECT_RETEST_STATUS,
            EvidenceKind.J5_SECURITY_ASSESSMENT,
            EvidenceKind.J5_SANDBOX_RECEIPT,
            EvidenceKind.J6_PRIVACY_VALIDATION,
            EvidenceKind.J6_RETENTION_CLEANUP),
            Set.of(EvidenceKind.values()));
        assertEquals(Set.of(
            QualityDimension.REQUIREMENTS,
            QualityDimension.COVERAGE,
            QualityDimension.REGRESSION,
            QualityDimension.DEFECTS,
            QualityDimension.SECURITY,
            QualityDimension.PERFORMANCE,
            QualityDimension.PRIVACY),
            Set.of(QualityDimension.values()));
    }

    @Test
    void knownHighFailureProducesNoGoAndKeepsWaivabilityExplicit() {
        EvidenceKind kind = EvidenceKind.J2_CI_RECEIPT;
        ReleaseGateAssessment assessment = ReleaseTestFixtures.assessment(ReleaseTestFixtures.ports(Map.of(
            kind, ReleaseTestFixtures.SignalOverride.of(kind, SignalState.FAIL, SignalSeverity.HIGH))));

        assertEquals(ReleaseOutcome.NO_GO, assessment.decision().outcome());
        assertEquals(List.of("signal-j2_ci_receipt"), assessment.decision().blockingSignalIds());
        assertEquals(assessment.decision().blockingSignalIds(),
            assessment.decision().waivableBlockingSignalIds());
    }

    @Test
    void missingOrUnknownEvidenceNeverProducesGo() {
        List<ReleaseEvidencePort> ports = ReleaseTestFixtures.completePorts().stream()
            .map(port -> port.source() == JourneySource.J6_TEST_DATA
                ? new ReleaseTestFixtures.FixedPort(port.source(), reactor.core.publisher.Mono.empty())
                : port)
            .map(ReleaseEvidencePort.class::cast)
            .toList();
        ReleaseGateAssessment missing = ReleaseTestFixtures.assessment(ports);
        EvidenceKind unknownKind = EvidenceKind.J1_REQUIREMENT_COVERAGE;
        ReleaseGateAssessment unknown = ReleaseTestFixtures.assessment(ReleaseTestFixtures.ports(Map.of(
            unknownKind,
            ReleaseTestFixtures.SignalOverride.of(
                unknownKind, SignalState.UNKNOWN, SignalSeverity.HIGH))));

        assertEquals(ReleaseOutcome.NOT_EVALUATED, missing.decision().outcome());
        assertEquals(ReleaseOutcome.NOT_EVALUATED, unknown.decision().outcome());
        assertTrue(missing.decision().reasons().stream()
            .anyMatch(reason -> reason.code() == ReasonCode.SOURCE_MISSING));
        assertTrue(unknown.decision().reasons().stream()
            .anyMatch(reason -> reason.code() == ReasonCode.SIGNAL_UNKNOWN));
    }

    @Test
    void conflictingImmutableFactsProduceNotEvaluated() {
        Map<EvidenceKind, ReleaseTestFixtures.SignalOverride> overrides = new HashMap<>();
        overrides.put(EvidenceKind.J1_REQUIREMENT_COVERAGE, new ReleaseTestFixtures.SignalOverride(
            SignalState.PASS, SignalSeverity.INFO, "shared-release-fact", ReleaseTestFixtures.sha("left")));
        overrides.put(EvidenceKind.J2_REGRESSION_ASSESSMENT, new ReleaseTestFixtures.SignalOverride(
            SignalState.PASS, SignalSeverity.INFO, "shared-release-fact", ReleaseTestFixtures.sha("right")));

        ReleaseGateAssessment assessment = ReleaseTestFixtures.assessment(
            ReleaseTestFixtures.ports(overrides));

        assertEquals(ReleaseOutcome.NOT_EVALUATED, assessment.decision().outcome());
        assertFalse(assessment.snapshot().contradictions().isEmpty());
    }

}
