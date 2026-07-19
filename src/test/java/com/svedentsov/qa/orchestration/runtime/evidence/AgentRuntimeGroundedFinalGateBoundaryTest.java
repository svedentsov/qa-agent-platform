package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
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
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentRuntimeGroundedFinalGateBoundaryTest {

    private static final Instant NOW = Instant.parse("2026-07-14T12:00:00Z");

    @Test
    void constructorsAndVerdictsEnforceTheirContracts() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        EvidenceQueryPort query = mock(EvidenceQueryPort.class);
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

        assertThatNullPointerException().isThrownBy(() ->
                new AgentRuntimeGroundedFinalGate(null, query, clock));
        assertThatNullPointerException().isThrownBy(() ->
                new AgentRuntimeGroundedFinalGate(properties, null, clock));
        assertThatNullPointerException().isThrownBy(() ->
                new AgentRuntimeGroundedFinalGate(properties, query, null));

        assertThatNullPointerException().isThrownBy(() ->
                new AgentRuntimeGroundedFinalGate.Verdict(null, null));
        assertThatNullPointerException().isThrownBy(() ->
                new AgentRuntimeGroundedFinalGate.Verdict(
                        AgentRuntimeGroundedFinalGate.Status.PASSED,
                        null,
                        null
                ));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new AgentRuntimeGroundedFinalGate.Verdict(
                        AgentRuntimeGroundedFinalGate.Status.BLOCKED,
                        "  "
                ));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new AgentRuntimeGroundedFinalGate.Verdict(
                        AgentRuntimeGroundedFinalGate.Status.PASSED,
                        "unexpected"
                ));

        AgentRuntimeGroundedFinalGate.Verdict blocked =
                AgentRuntimeGroundedFinalGate.Verdict.blocked(" reason ");
        assertThat(blocked.reasonCode()).isEqualTo("reason");
        assertThat(blocked.allowsCompletion()).isFalse();
        assertThat(AgentRuntimeGroundedFinalGate.Verdict.notRequired().allowsCompletion()).isTrue();
        assertThat(AgentRuntimeGroundedFinalGate.Verdict.passed().allowsCompletion()).isTrue();
        assertThatNullPointerException().isThrownBy(() ->
                AgentRuntimeGroundedFinalGate.Verdict.blocked(
                        (com.svedentsov.qa.orchestration.runtime.grounding.GroundingDecisionReason) null
                ));
    }

    @Test
    void evaluationHandlesOptionalGroundingAndInvalidManifests() {
        EvidenceQueryPort query = mock(EvidenceQueryPort.class);
        AgentRuntimeGroundedFinalGate gate = gate(query);

        StepVerifier.create(gate.evaluate(null))
                .assertNext(verdict -> assertThat(verdict.status())
                        .isEqualTo(AgentRuntimeGroundedFinalGate.Status.NOT_REQUIRED))
                .verifyComplete();
        StepVerifier.create(gate.evaluate(null, List.of(UUID.randomUUID())))
                .assertNext(verdict -> assertReason(verdict, "MISSING_RUNTIME_CORRELATION"))
                .verifyComplete();

        AgentRuntimeCorrelationIds correlation = correlation();
        AgentRuntimeState required = state(correlation, true, List.of());
        StepVerifier.create(gate.evaluate(required, null))
                .assertNext(verdict -> assertReason(verdict, "NO_USED_EVIDENCE_IDS"))
                .verifyComplete();
        UUID id = UUID.randomUUID();
        StepVerifier.create(gate.evaluate(required, java.util.Collections.singletonList(null)))
                .assertNext(verdict -> assertReason(verdict, "INVALID_USED_EVIDENCE_MANIFEST"))
                .verifyComplete();
        StepVerifier.create(gate.evaluate(required, List.of(id, id)))
                .assertNext(verdict -> assertReason(verdict, "INVALID_USED_EVIDENCE_MANIFEST"))
                .verifyComplete();

        when(query.evidenceForSelection(correlation, List.of(id)))
                .thenReturn(Mono.error(new IllegalStateException("database unavailable")));
        StepVerifier.create(gate.evaluate(required, List.of(id)))
                .assertNext(verdict -> assertReason(verdict, "EVIDENCE_LEDGER_UNAVAILABLE"))
                .verifyComplete();
    }

    @Test
    void groundingRequirementRecognizesPayloadAndValidatedObservationOnly() {
        AgentRuntimeCorrelationIds correlation = correlation();
        AgentRuntimeGroundedFinalGate gate = gate(mock(EvidenceQueryPort.class));
        AgentRuntimeState plain = state(correlation, false, List.of());
        assertThat(gate.requiresGrounding(null)).isFalse();
        assertThat(gate.requiresGrounding(plain)).isFalse();

        AgentRuntimeObservation failedMarker = new AgentRuntimeObservation(
                "SOURCE_READ",
                AgentRuntimeObservation.Status.FAILURE,
                "failed",
                Map.of(AgentRuntimeGroundedFinalGate.OBSERVATION_REGISTRY_EVIDENCE_VALIDATED, true)
        );
        AgentRuntimeObservation successfulWithoutMarker = new AgentRuntimeObservation(
                "SOURCE_READ",
                AgentRuntimeObservation.Status.SUCCESS,
                "read",
                Map.of()
        );
        AgentRuntimeObservation successfulMarker = new AgentRuntimeObservation(
                "SOURCE_READ",
                AgentRuntimeObservation.Status.SUCCESS,
                "read",
                Map.of(AgentRuntimeGroundedFinalGate.OBSERVATION_REGISTRY_EVIDENCE_VALIDATED, true)
        );
        assertThat(gate.requiresGrounding(state(correlation, false, List.of(failedMarker))))
                .isFalse();
        assertThat(gate.requiresGrounding(state(
                correlation,
                false,
                List.of(successfulWithoutMarker)
        ))).isFalse();
        assertThat(gate.requiresGrounding(state(correlation, false, List.of(successfulMarker))))
                .isTrue();
        assertThat(gate.requiresGrounding(state(correlation, true, List.of()))).isTrue();

        AgentRuntimeState withoutContext = new AgentRuntimeState(null, null, null, List.of(), 0);
        assertThat(gate.requiresGrounding(withoutContext)).isFalse();
    }

    @Test
    void exactSelectionRejectsEveryCoordinateMismatchAndMalformedBatch() {
        EvidenceQueryPort query = mock(EvidenceQueryPort.class);
        AgentRuntimeGroundedFinalGate gate = gate(query);
        AgentRuntimeCorrelationIds correlation = correlation();
        AgentRuntimeState state = state(correlation, true, List.of());
        UUID id = UUID.randomUUID();
        AgentRuntimeEvidenceRecord valid = record(id, correlation, acceptedAssessment());

        List<List<AgentRuntimeEvidenceRecord>> invalidSelections = new ArrayList<>();
        invalidSelections.add(List.of());
        invalidSelections.add(List.of(valid, valid));
        invalidSelections.add(java.util.Collections.singletonList(null));
        for (String field : List.of("evidenceId", "runId", "sessionId", "branchId", "turnId")) {
            invalidSelections.add(List.of(mutate(valid, field)));
        }
        for (List<AgentRuntimeEvidenceRecord> records : invalidSelections) {
            when(query.evidenceForSelection(correlation, List.of(id))).thenReturn(Mono.just(records));
            StepVerifier.create(gate.evaluate(state, List.of(id)))
                    .assertNext(verdict -> assertReason(
                            verdict,
                            "INVALID_USED_EVIDENCE_SELECTION"
                    ))
                    .verifyComplete();
        }
    }

    @Test
    void assessmentPolicyMapsEveryTrustFreshnessAndContradictionFailure() {
        EvidenceQueryPort query = mock(EvidenceQueryPort.class);
        AgentRuntimeGroundedFinalGate gate = gate(query);
        AgentRuntimeCorrelationIds correlation = correlation();
        AgentRuntimeState state = state(correlation, true, List.of());

        List<AssessmentCase> cases = List.of(
                new AssessmentCase(
                        assessment(
                                TrustAssessment.unknown(),
                                FreshnessAssessment.notAssessed(),
                                notApplicable(),
                                AssessmentOrigin.LEGACY_BACKFILL
                        ),
                        "MISSING_GROUNDING_ASSESSMENT"
                ),
                new AssessmentCase(
                        assessment(
                                TrustAssessment.unknown(),
                                freshness(FreshnessStatus.CURRENT, null),
                                notApplicable(),
                                AssessmentOrigin.SERVER_DERIVED
                        ),
                        "MISSING_GROUNDING_ASSESSMENT"
                ),
                new AssessmentCase(
                        assessment(
                                allowedTrust(),
                                FreshnessAssessment.notAssessed(),
                                notApplicable(),
                                AssessmentOrigin.SERVER_DERIVED
                        ),
                        "MISSING_GROUNDING_ASSESSMENT"
                ),
                new AssessmentCase(
                        assessment(
                                new TrustAssessment(
                                        Set.of(TrustBasis.USER_BOUND),
                                        TrustStatus.POLICY_ALLOWED,
                                        false,
                                        true
                                ),
                                freshness(FreshnessStatus.CURRENT, null),
                                notApplicable(),
                                AssessmentOrigin.SERVER_DERIVED
                        ),
                        "UNACCEPTABLE_EVIDENCE_TRUST"
                ),
                new AssessmentCase(
                        assessment(
                                allowedTrust(),
                                freshness(FreshnessStatus.EXPIRED, null),
                                notApplicable(),
                                AssessmentOrigin.SERVER_DERIVED
                        ),
                        "EXPIRED_EVIDENCE"
                ),
                new AssessmentCase(
                        assessment(
                                allowedTrust(),
                                freshness(FreshnessStatus.CURRENT, NOW.minusSeconds(1)),
                                notApplicable(),
                                AssessmentOrigin.SERVER_DERIVED
                        ),
                        "EXPIRED_EVIDENCE"
                ),
                new AssessmentCase(
                        assessment(
                                allowedTrust(),
                                freshness(FreshnessStatus.STALE, null),
                                notApplicable(),
                                AssessmentOrigin.SERVER_DERIVED
                        ),
                        "STALE_EVIDENCE"
                ),
                new AssessmentCase(
                        assessment(
                                allowedTrust(),
                                new FreshnessAssessment(FreshnessStatus.UNKNOWN, null, null),
                                notApplicable(),
                                AssessmentOrigin.SERVER_DERIVED
                        ),
                        "UNKNOWN_EVIDENCE_FRESHNESS"
                ),
                new AssessmentCase(
                        assessment(
                                allowedTrust(),
                                freshness(FreshnessStatus.CURRENT, null),
                                new ContradictionAssessment(
                                        ContradictionStatus.CONFLICT,
                                        ContradictionReason.CLAIM_VALUE_CONFLICT
                                ),
                                AssessmentOrigin.SERVER_DERIVED
                        ),
                        "EVIDENCE_CONTRADICTION"
                ),
                new AssessmentCase(
                        assessment(
                                allowedTrust(),
                                freshness(FreshnessStatus.PINNED_SNAPSHOT, null),
                                new ContradictionAssessment(
                                        ContradictionStatus.CONFIRMED,
                                        ContradictionReason.EXPLICIT_RECEIPT
                                ),
                                AssessmentOrigin.SERVER_DERIVED
                        ),
                        "EVIDENCE_CONTRADICTION"
                ),
                new AssessmentCase(
                        assessment(
                                allowedTrust(),
                                freshness(FreshnessStatus.CURRENT, null),
                                ContradictionAssessment.unknown(),
                                AssessmentOrigin.SERVER_DERIVED
                        ),
                        "UNKNOWN_CONTRADICTION_ASSESSMENT"
                )
        );

        for (AssessmentCase testCase : cases) {
            UUID id = UUID.randomUUID();
            when(query.evidenceForSelection(correlation, List.of(id)))
                    .thenReturn(Mono.just(List.of(record(id, correlation, testCase.assessment()))));
            StepVerifier.create(gate.evaluate(state, List.of(id)))
                    .assertNext(verdict -> {
                        assertReason(verdict, testCase.reason());
                        assertThat(verdict.assessment().evidenceCount()).isEqualTo(1);
                    })
                    .verifyComplete();
        }
    }

    @Test
    void acceptedAssessmentsPassForBothCurrentAndPinnedEvidence() {
        EvidenceQueryPort query = mock(EvidenceQueryPort.class);
        AgentRuntimeGroundedFinalGate gate = gate(query);
        AgentRuntimeCorrelationIds correlation = correlation();
        AgentRuntimeState state = state(correlation, true, List.of());
        UUID currentId = UUID.randomUUID();
        UUID pinnedId = UUID.randomUUID();
        List<UUID> selected = List.of(currentId, pinnedId);
        GroundingAssessment current = acceptedAssessment();
        GroundingAssessment pinned = assessment(
                new TrustAssessment(
                        Set.of(TrustBasis.CONTENT_AUTHORITY),
                        TrustStatus.TRUSTED,
                        true,
                        true
                ),
                freshness(FreshnessStatus.PINNED_SNAPSHOT, NOW.plusSeconds(60)),
                new ContradictionAssessment(
                        ContradictionStatus.NOT_DETECTED,
                        ContradictionReason.NO_CONFLICTING_STRUCTURED_CLAIMS
                ),
                AssessmentOrigin.SERVER_DERIVED
        );
        when(query.evidenceForSelection(correlation, selected)).thenReturn(Mono.just(List.of(
                record(currentId, correlation, current),
                record(pinnedId, correlation, pinned)
        )));

        StepVerifier.create(gate.evaluate(state, selected))
                .assertNext(verdict -> {
                    assertThat(verdict.status()).isEqualTo(AgentRuntimeGroundedFinalGate.Status.PASSED);
                    assertThat(verdict.reasonCode()).isNull();
                    assertThat(verdict.assessment().evidenceCount()).isEqualTo(2);
                })
                .verifyComplete();
    }

    private AgentRuntimeGroundedFinalGate gate(EvidenceQueryPort query) {
        return new AgentRuntimeGroundedFinalGate(
                new AgentWorkflowProperties(),
                query,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    private void assertReason(AgentRuntimeGroundedFinalGate.Verdict verdict, String reason) {
        assertThat(verdict.status()).isEqualTo(AgentRuntimeGroundedFinalGate.Status.BLOCKED);
        assertThat(verdict.reasonCode()).isEqualTo(reason);
        assertThat(verdict.allowsCompletion()).isFalse();
    }

    private AgentRuntimeState state(
            AgentRuntimeCorrelationIds correlation,
            boolean required,
            List<AgentRuntimeObservation> observations
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(AgentRuntimeCorrelationIds.CONTEXT_KEY, correlation);
        if (required) {
            payload.put(AgentRuntimeGroundedFinalGate.CONTEXT_GROUNDING_REQUIRED, true);
        }
        return new AgentRuntimeState(
                null,
                new AgentContext(correlation.sessionId(), "trace", payload),
                null,
                observations,
                0
        );
    }

    private AgentRuntimeCorrelationIds correlation() {
        return AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(UUID.randomUUID()),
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
            AgentRuntimeCorrelationIds correlation,
            GroundingAssessment assessment
    ) {
        return new AgentRuntimeEvidenceRecord(
                evidenceId,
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
                0.9d,
                Map.of(),
                NOW.minusSeconds(1),
                assessment
        );
    }

    private AgentRuntimeEvidenceRecord mutate(AgentRuntimeEvidenceRecord value, String field) {
        UUID different = UUID.randomUUID();
        return new AgentRuntimeEvidenceRecord(
                field.equals("evidenceId") ? different : value.evidenceId(),
                field.equals("runId") ? different : value.runId(),
                field.equals("sessionId") ? different : value.sessionId(),
                field.equals("branchId") ? different : value.branchId(),
                field.equals("turnId") ? different : value.turnId(),
                value.toolCallId(),
                value.iteration(),
                value.sourceId(),
                value.versionId(),
                value.chunkId(),
                value.contentHash(),
                value.excerpt(),
                value.excerptHash(),
                value.retrievalMethod(),
                value.score(),
                value.metadata(),
                value.recordedAt(),
                value.groundingAssessment()
        );
    }

    private GroundingAssessment acceptedAssessment() {
        return assessment(
                allowedTrust(),
                freshness(FreshnessStatus.CURRENT, NOW.plusSeconds(60)),
                notApplicable(),
                AssessmentOrigin.SERVER_DERIVED
        );
    }

    private GroundingAssessment assessment(
            TrustAssessment trust,
            FreshnessAssessment freshness,
            ContradictionAssessment contradiction,
            AssessmentOrigin origin
    ) {
        return new GroundingAssessment(trust, freshness, contradiction, 1, NOW, origin);
    }

    private TrustAssessment allowedTrust() {
        return new TrustAssessment(
                Set.of(TrustBasis.USER_BOUND),
                TrustStatus.POLICY_ALLOWED,
                true,
                true
        );
    }

    private FreshnessAssessment freshness(FreshnessStatus status, Instant validUntil) {
        return new FreshnessAssessment(status, NOW.minusSeconds(60), validUntil);
    }

    private ContradictionAssessment notApplicable() {
        return new ContradictionAssessment(
                ContradictionStatus.NOT_APPLICABLE,
                ContradictionReason.SINGLE_SOURCE
        );
    }

    private record AssessmentCase(GroundingAssessment assessment, String reason) {
    }
}
