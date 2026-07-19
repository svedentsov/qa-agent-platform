package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.grounding.AssessmentOrigin;
import com.svedentsov.qa.orchestration.runtime.grounding.ContradictionAssessment;
import com.svedentsov.qa.orchestration.runtime.grounding.ContradictionReason;
import com.svedentsov.qa.orchestration.runtime.grounding.ContradictionStatus;
import com.svedentsov.qa.orchestration.runtime.grounding.FreshnessAssessment;
import com.svedentsov.qa.orchestration.runtime.grounding.FreshnessStatus;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingAssessment;
import com.svedentsov.qa.orchestration.runtime.grounding.TrustAssessment;
import com.svedentsov.qa.orchestration.runtime.grounding.TrustBasis;
import com.svedentsov.qa.orchestration.runtime.grounding.TrustStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentRuntimeGroundedAssessmentGateTest {

    private static final Instant NOW = Instant.parse("2026-07-11T10:00:00Z");

    @Mock
    private EvidenceQueryPort evidenceQuery;

    private AgentRuntimeGroundedFinalGate gate;

    @BeforeEach
    void setUp() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setGroundedFinalGateEnabled(true);
        gate = new AgentRuntimeGroundedFinalGate(
                properties,
                evidenceQuery,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void currentAndExactPinnedSnapshotBothPassButRemainDistinct() {
        AgentRuntimeCorrelationIds correlation = correlation();
        AgentRuntimeEvidenceRecord current = record(
                correlation,
                assessment(
                        allowedTrust(),
                        new FreshnessAssessment(FreshnessStatus.CURRENT, NOW.minusSeconds(5), null),
                        noConflict()
                ),
                Map.of()
        );
        AgentRuntimeEvidenceRecord pinned = record(
                correlation,
                assessment(
                        allowedTrust(),
                        new FreshnessAssessment(
                                FreshnessStatus.PINNED_SNAPSHOT,
                                NOW.minusSeconds(10),
                                null
                        ),
                        noConflict()
                ),
                Map.of()
        );
        when(evidenceQuery.evidenceForSelection(correlation, List.of(current.evidenceId())))
                .thenReturn(Mono.just(List.of(current)));
        when(evidenceQuery.evidenceForSelection(correlation, List.of(pinned.evidenceId())))
                .thenReturn(Mono.just(List.of(pinned)));

        StepVerifier.create(gate.evaluate(state(correlation), List.of(current.evidenceId())))
                .assertNext(verdict -> {
                    assertThat(verdict.allowsCompletion()).isTrue();
                    assertThat(verdict.assessment().freshness().status())
                            .isEqualTo(FreshnessStatus.CURRENT);
                })
                .verifyComplete();
        StepVerifier.create(gate.evaluate(state(correlation), List.of(pinned.evidenceId())))
                .assertNext(verdict -> {
                    assertThat(verdict.allowsCompletion()).isTrue();
                    assertThat(verdict.assessment().freshness().status())
                            .isEqualTo(FreshnessStatus.PINNED_SNAPSHOT);
                })
                .verifyComplete();
    }

    @Test
    void untrustedAndToolSuppliedFakeTrustAreBlocked() {
        AgentRuntimeCorrelationIds correlation = correlation();
        TrustAssessment authorizationOnly = new TrustAssessment(
                Set.of(TrustBasis.AUTHORIZATION_ONLY),
                TrustStatus.UNVERIFIED,
                true,
                true
        );
        AgentRuntimeEvidenceRecord evidence = record(
                correlation,
                assessment(
                        authorizationOnly,
                        new FreshnessAssessment(FreshnessStatus.CURRENT, NOW, null),
                        noConflict()
                ),
                Map.of(
                        "trustBasis", "CONTENT_AUTHORITY",
                        "trustStatus", "TRUSTED",
                        "freshnessStatus", "CURRENT"
                )
        );
        assertBlocked(correlation, evidence, "UNACCEPTABLE_EVIDENCE_TRUST");
    }

    @Test
    void staleExpiredUnknownAndLegacyAssessmentsFailClosed() {
        AgentRuntimeCorrelationIds correlation = correlation();
        assertBlocked(
                correlation,
                record(correlation, assessment(
                        allowedTrust(),
                        new FreshnessAssessment(FreshnessStatus.STALE, NOW.minusSeconds(20), null),
                        noConflict()
                ), Map.of()),
                "STALE_EVIDENCE"
        );
        assertBlocked(
                correlation,
                record(correlation, assessment(
                        allowedTrust(),
                        new FreshnessAssessment(
                                FreshnessStatus.CURRENT,
                                NOW.minusSeconds(20),
                                NOW.minusSeconds(1)
                        ),
                        noConflict()
                ), Map.of()),
                "EXPIRED_EVIDENCE"
        );
        assertBlocked(
                correlation,
                record(correlation, assessment(
                        allowedTrust(),
                        new FreshnessAssessment(FreshnessStatus.UNKNOWN, null, null),
                        noConflict()
                ), Map.of()),
                "UNKNOWN_EVIDENCE_FRESHNESS"
        );
        assertBlocked(
                correlation,
                record(correlation, GroundingAssessment.legacyUnknown(NOW), Map.of()),
                "MISSING_GROUNDING_ASSESSMENT"
        );
    }

    @Test
    void structuredConflictAndUnknownContradictionAreBlocked() {
        AgentRuntimeCorrelationIds correlation = correlation();
        FreshnessAssessment current = new FreshnessAssessment(FreshnessStatus.CURRENT, NOW, null);
        assertBlocked(
                correlation,
                record(correlation, assessment(
                        allowedTrust(),
                        current,
                        new ContradictionAssessment(
                                ContradictionStatus.CONFLICT,
                                ContradictionReason.CLAIM_VALUE_CONFLICT
                        )
                ), Map.of()),
                "EVIDENCE_CONTRADICTION"
        );
        assertBlocked(
                correlation,
                record(correlation, assessment(
                        allowedTrust(),
                        current,
                        ContradictionAssessment.unknown()
                ), Map.of()),
                "UNKNOWN_CONTRADICTION_ASSESSMENT"
        );
    }

    @Test
    void explicitGroundingRequirementCannotBeDisabledByRolloutFlag() {
        AgentWorkflowProperties disabled = new AgentWorkflowProperties();
        disabled.setGroundedFinalGateEnabled(false);
        AgentRuntimeGroundedFinalGate disabledGate = new AgentRuntimeGroundedFinalGate(
                disabled,
                evidenceQuery,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        AgentRuntimeCorrelationIds correlation = correlation();

        StepVerifier.create(disabledGate.evaluate(state(correlation), List.of()))
                .assertNext(verdict -> {
                    assertThat(verdict.allowsCompletion()).isFalse();
                    assertThat(verdict.reasonCode()).isEqualTo("NO_USED_EVIDENCE_IDS");
                })
                .verifyComplete();
    }

    @Test
    void corruptedStoredAssessmentIsNotReportedAsBadUserManifest() {
        AgentRuntimeCorrelationIds correlation = correlation();
        UUID evidenceId = UUID.randomUUID();
        when(evidenceQuery.evidenceForSelection(correlation, List.of(evidenceId)))
                .thenReturn(Mono.error(new IllegalArgumentException("corrupt assessment")));

        StepVerifier.create(gate.evaluate(state(correlation), List.of(evidenceId)))
                .assertNext(verdict -> assertThat(verdict.reasonCode())
                        .isEqualTo("EVIDENCE_LEDGER_UNAVAILABLE"))
                .verifyComplete();
    }

    private void assertBlocked(
            AgentRuntimeCorrelationIds correlation,
            AgentRuntimeEvidenceRecord evidence,
            String reasonCode
    ) {
        when(evidenceQuery.evidenceForSelection(correlation, List.of(evidence.evidenceId())))
                .thenReturn(Mono.just(List.of(evidence)));
        StepVerifier.create(gate.evaluate(state(correlation), List.of(evidence.evidenceId())))
                .assertNext(verdict -> {
                    assertThat(verdict.allowsCompletion()).isFalse();
                    assertThat(verdict.reasonCode()).isEqualTo(reasonCode);
                    assertThat(verdict.assessment().evidenceCount()).isEqualTo(1);
                })
                .verifyComplete();
    }

    private GroundingAssessment assessment(
            TrustAssessment trust,
            FreshnessAssessment freshness,
            ContradictionAssessment contradiction
    ) {
        return new GroundingAssessment(
                trust,
                freshness,
                contradiction,
                1,
                NOW,
                AssessmentOrigin.SERVER_DERIVED
        );
    }

    private TrustAssessment allowedTrust() {
        return new TrustAssessment(
                Set.of(TrustBasis.USER_BOUND),
                TrustStatus.POLICY_ALLOWED,
                true,
                true
        );
    }

    private ContradictionAssessment noConflict() {
        return new ContradictionAssessment(
                ContradictionStatus.NOT_APPLICABLE,
                ContradictionReason.SINGLE_SOURCE
        );
    }

    private AgentRuntimeEvidenceRecord record(
            AgentRuntimeCorrelationIds correlation,
            GroundingAssessment assessment,
            Map<String, Object> metadata
    ) {
        return new AgentRuntimeEvidenceRecord(
                UUID.randomUUID(),
                correlation.runId(),
                correlation.sessionId(),
                correlation.branchId(),
                correlation.turnId(),
                UUID.randomUUID(),
                0,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "chunk",
                "a".repeat(64),
                "excerpt",
                "b".repeat(64),
                EvidenceRetrievalMethod.FTS,
                1.0d,
                metadata,
                NOW,
                assessment
        );
    }

    private AgentRuntimeState state(AgentRuntimeCorrelationIds correlation) {
        return new AgentRuntimeState(
                null,
                new AgentContext(
                        correlation.sessionId(),
                        "trace",
                        Map.of(
                                AgentRuntimeCorrelationIds.CONTEXT_KEY,
                                correlation,
                                AgentRuntimeGroundedFinalGate.CONTEXT_GROUNDING_REQUIRED,
                                true
                        )
                ),
                null,
                List.of(),
                0
        );
    }

    private AgentRuntimeCorrelationIds correlation() {
        UUID sessionId = UUID.randomUUID();
        return AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(sessionId),
                        new AgentRuntimeCorrelationIds.BranchId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.TurnId(UUID.randomUUID())
                ),
                new AgentRuntimeCorrelationIds.TaskId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                null,
                null
        );
    }
}
