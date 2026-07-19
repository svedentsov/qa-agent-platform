package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReleaseGateServiceTest {

    @Test
    void requiresExactlyOneNeutralPortForEveryJourney() {
        List<ReleaseEvidencePort> incomplete = ReleaseTestFixtures.completePorts().subList(0, 5);

        ReleaseGateException error = assertThrows(ReleaseGateException.class, () ->
            ReleaseTestFixtures.service(incomplete, new ReleaseTestFixtures.InMemoryRepository()));

        assertEquals(ReleaseFailureCode.PORT_SET_INVALID, error.code());
    }

    @Test
    void connectorFailureBecomesExplicitNotEvaluatedInsteadOfFalseGo() {
        List<ReleaseEvidencePort> ports = new ArrayList<>(ReleaseTestFixtures.completePorts());
        for (int index = 0; index < ports.size(); index++) {
            ReleaseEvidencePort port = ports.get(index);
            if (port.source() == JourneySource.J5_SECURITY) {
                ports.set(index, new ReleaseTestFixtures.FixedPort(
                    JourneySource.J5_SECURITY, Mono.error(new IllegalStateException("connector down"))));
            }
        }

        ReleaseGateAssessment assessment = ReleaseTestFixtures.assessment(ports);

        assertEquals(ReleaseOutcome.NOT_EVALUATED, assessment.decision().outcome());
        assertTrue(assessment.decision().reasons().stream()
            .anyMatch(reason -> reason.code() == ReasonCode.SOURCE_UNAVAILABLE));
    }

    @Test
    void synchronousAndNullConnectorFailuresAlsoBecomeUnavailableEvidence() {
        List<ReleaseEvidencePort> ports = new ArrayList<>(ReleaseTestFixtures.completePorts());
        for (int index = 0; index < ports.size(); index++) {
            ReleaseEvidencePort port = ports.get(index);
            if (port.source() == JourneySource.J4_EXPLORATORY_UI) {
                ports.set(index, brokenPort(JourneySource.J4_EXPLORATORY_UI, true));
            } else if (port.source() == JourneySource.J5_SECURITY) {
                ports.set(index, brokenPort(JourneySource.J5_SECURITY, false));
            }
        }

        ReleaseGateAssessment assessment = ReleaseTestFixtures.assessment(ports);

        assertEquals(ReleaseOutcome.NOT_EVALUATED, assessment.decision().outcome());
        assertEquals(2, assessment.decision().reasons().stream()
            .filter(reason -> reason.code() == ReasonCode.SOURCE_UNAVAILABLE)
            .count());
    }

    @Test
    void qaLeadReviewIsStoredWithoutChangingTheDecision() {
        ReleaseTestFixtures.InMemoryRepository repository = new ReleaseTestFixtures.InMemoryRepository();
        ReleaseGateService service = ReleaseTestFixtures.service(
            ReleaseTestFixtures.completePorts(), repository);
        ReleaseGateAssessment assessment = service.assess(ReleaseTestFixtures.command()).block();

        VerifiedDecisionReview review = service.review(
            assessment, ReleaseTestFixtures.reviewClaim(assessment)).block();

        assertEquals(ReleaseOutcome.GO, assessment.decision().outcome());
        assertEquals(assessment.decision().outcome(), review.claim().reviewedOutcome());
        assertEquals(ReviewDisposition.ACKNOWLEDGED, review.claim().disposition());
    }

    @Test
    void validTemporaryPermissionRemainsSeparateFromOriginalNoGo() {
        EvidenceKind kind = EvidenceKind.J2_CI_RECEIPT;
        ReleaseTestFixtures.InMemoryRepository repository = new ReleaseTestFixtures.InMemoryRepository();
        ReleaseGateService service = ReleaseTestFixtures.service(ReleaseTestFixtures.ports(Map.of(
            kind, ReleaseTestFixtures.SignalOverride.of(kind, SignalState.FAIL, SignalSeverity.HIGH))),
            repository);
        ReleaseGateAssessment assessment = service.assess(ReleaseTestFixtures.command()).block();

        VerifiedReleaseException exception = service.authorizeException(
            assessment, ReleaseTestFixtures.exceptionClaim(assessment)).block();

        assertEquals(ReleaseOutcome.NO_GO, assessment.decision().outcome());
        assertEquals(ReleaseOutcome.NO_GO, exception.claim().request().originalOutcome());
        assertEquals(ExceptionDisposition.CONDITIONALLY_AUTHORIZED, exception.disposition());
    }

    @Test
    void criticalSecurityFailureCannotBeWaived() {
        EvidenceKind kind = EvidenceKind.J5_SECURITY_ASSESSMENT;
        ReleaseGateService service = ReleaseTestFixtures.service(ReleaseTestFixtures.ports(Map.of(
            kind,
            ReleaseTestFixtures.SignalOverride.of(kind, SignalState.FAIL, SignalSeverity.CRITICAL))),
            new ReleaseTestFixtures.InMemoryRepository());
        ReleaseGateAssessment assessment = service.assess(ReleaseTestFixtures.command()).block();
        ReleaseExceptionClaim claim = ReleaseTestFixtures.exceptionClaim(assessment);

        ReleaseGateException error = assertThrows(ReleaseGateException.class, () ->
            service.authorizeException(assessment, claim).block());

        assertEquals(ReleaseFailureCode.EXCEPTION_NOT_ALLOWED, error.code());
        assertTrue(assessment.decision().waivableBlockingSignalIds().isEmpty());
    }

    private ReleaseEvidencePort brokenPort(JourneySource source, boolean throwsSynchronously) {
        return new ReleaseEvidencePort() {
            @Override
            public JourneySource source() {
                return source;
            }

            @Override
            public Mono<EvidenceReadResult> read(EvidenceQuery query) {
                if (throwsSynchronously) {
                    throw new IllegalStateException("connector failed before returning Mono");
                }
                return null;
            }
        };
    }
}
