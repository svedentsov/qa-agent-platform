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

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentRuntimeGroundedFinalGateTest {

    @Mock
    private AgentRuntimeEvidenceLedgerService ledger;

    private AgentRuntimeGroundedFinalGate gate;

    @BeforeEach
    void setUp() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setGroundedFinalGateEnabled(true);
        gate = new AgentRuntimeGroundedFinalGate(properties, ledger);
    }

    @Test
    void validatesOnlyTheOrderedManifestAgainstExactCoordinates() {
        AgentRuntimeCorrelationIds correlation = correlation();
        UUID selectedId = UUID.randomUUID();
        UUID unselectedDecoyId = UUID.randomUUID();
        AgentRuntimeEvidenceRecord selected = record(selectedId, correlation);
        List<UUID> manifest = List.of(selectedId);
        when(ledger.evidenceForSelection(correlation, manifest))
                .thenReturn(Mono.just(List.of(selected)));

        StepVerifier.create(gate.evaluate(state(correlation), manifest))
                .assertNext(verdict -> {
                    assertThat(verdict.status())
                            .isEqualTo(AgentRuntimeGroundedFinalGate.Status.PASSED);
                    assertThat(verdict.allowsCompletion()).isTrue();
                })
                .verifyComplete();

        verify(ledger).evidenceForSelection(correlation, List.of(selectedId));
        verify(ledger, never()).evidenceForSelection(
                correlation,
                List.of(selectedId, unselectedDecoyId)
        );
        verify(ledger, never()).hasEvidenceForRun(any(AgentRuntimeCorrelationIds.class));
    }

    @Test
    void rejectsMissingWrongLineageAndWrongOrderInsteadOfFallingBackToRunEvidence() {
        AgentRuntimeCorrelationIds correlation = correlation();
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        List<UUID> manifest = List.of(firstId, secondId);
        AgentRuntimeEvidenceRecord first = record(firstId, correlation);
        AgentRuntimeEvidenceRecord wrongTurn = record(
                secondId,
                correlation,
                UUID.randomUUID()
        );
        when(ledger.evidenceForSelection(correlation, manifest))
                .thenReturn(Mono.just(List.of(wrongTurn, first)));

        StepVerifier.create(gate.evaluate(state(correlation), manifest))
                .assertNext(verdict -> {
                    assertThat(verdict.status())
                            .isEqualTo(AgentRuntimeGroundedFinalGate.Status.BLOCKED);
                    assertThat(verdict.reasonCode())
                            .isEqualTo("INVALID_USED_EVIDENCE_SELECTION");
                })
                .verifyComplete();
    }

    @Test
    void groundedCompletionWithoutAnExplicitManifestFailsBeforeLedgerLookup() {
        AgentRuntimeCorrelationIds correlation = correlation();

        StepVerifier.create(gate.evaluate(state(correlation), List.of()))
                .assertNext(verdict -> assertThat(verdict.reasonCode())
                        .isEqualTo("NO_USED_EVIDENCE_IDS"))
                .verifyComplete();

        verify(ledger, never()).evidenceForSelection(any(), anyList());
    }

    @Test
    void nonEmptyManifestStillRequiresExactValidationWhenGroundingFlagIsDisabled() {
        AgentWorkflowProperties disabled = new AgentWorkflowProperties();
        disabled.setGroundedFinalGateEnabled(false);
        AgentRuntimeGroundedFinalGate disabledGate = new AgentRuntimeGroundedFinalGate(disabled, ledger);
        AgentRuntimeCorrelationIds correlation = correlation();
        UUID evidenceId = UUID.randomUUID();
        List<UUID> manifest = List.of(evidenceId);
        when(ledger.evidenceForSelection(correlation, manifest)).thenReturn(Mono.just(List.of(
                record(evidenceId, correlation, UUID.randomUUID())
        )));

        StepVerifier.create(disabledGate.evaluate(state(correlation), manifest))
                .assertNext(verdict -> assertThat(verdict.reasonCode())
                        .isEqualTo("INVALID_USED_EVIDENCE_SELECTION"))
                .verifyComplete();

        verify(ledger).evidenceForSelection(correlation, manifest);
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

    private AgentRuntimeEvidenceRecord record(
            UUID evidenceId,
            AgentRuntimeCorrelationIds correlation
    ) {
        return record(evidenceId, correlation, correlation.turnId());
    }

    private AgentRuntimeEvidenceRecord record(
            UUID evidenceId,
            AgentRuntimeCorrelationIds correlation,
            UUID turnId
    ) {
        return new AgentRuntimeEvidenceRecord(
                evidenceId,
                correlation.runId(),
                correlation.sessionId(),
                correlation.branchId(),
                turnId,
                UUID.randomUUID(),
                0,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "chunk",
                "a".repeat(64),
                "excerpt",
                "b".repeat(64),
                EvidenceRetrievalMethod.FTS,
                0.9d,
                Map.of(),
                Instant.now(),
                acceptedAssessment(FreshnessStatus.CURRENT)
        );
    }

    private static GroundingAssessment acceptedAssessment(FreshnessStatus freshnessStatus) {
        Instant now = Instant.now();
        return new GroundingAssessment(
                new TrustAssessment(
                        Set.of(TrustBasis.USER_BOUND),
                        TrustStatus.POLICY_ALLOWED,
                        true,
                        true
                ),
                new FreshnessAssessment(freshnessStatus, now, null),
                new ContradictionAssessment(
                        ContradictionStatus.NOT_APPLICABLE,
                        ContradictionReason.SINGLE_SOURCE
                ),
                1,
                now,
                AssessmentOrigin.SERVER_DERIVED
        );
    }
}
