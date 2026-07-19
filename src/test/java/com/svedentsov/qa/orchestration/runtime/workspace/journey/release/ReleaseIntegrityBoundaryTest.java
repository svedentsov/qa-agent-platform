package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.*;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

class ReleaseIntegrityBoundaryTest {

    private static final String OTHER_HASH = "f".repeat(64);

    @Test
    void decisionRejectsEveryBindingAndOutcomeSemanticMismatch() {
        ReleaseGateAssessment assessment = ReleaseTestFixtures.assessment(ReleaseTestFixtures.completePorts());
        ReleaseEvidenceSnapshot snapshot = assessment.snapshot();
        ReleaseGateDecision decision = assessment.decision();
        ReleaseHashing hashing = mock(ReleaseHashing.class);
        when(hashing.decisionHash(any())).thenAnswer(invocation ->
                ((ReleaseGateDecision) invocation.getArgument(0)).decisionHash());
        ReleaseIntegrity integrity = spy(new ReleaseIntegrity(hashing));
        doNothing().when(integrity).requireSnapshot(any());

        assertThatCode(() -> integrity.requireDecision(snapshot, decision)).doesNotThrowAnyException();
        assertDecisionMismatch(integrity, snapshot, changedDecision(decision,
                changed -> doReturn(UUID.randomUUID()).when(changed).snapshotId()));
        assertDecisionMismatch(integrity, snapshot, changedDecision(decision,
                changed -> doReturn(OTHER_HASH).when(changed).snapshotHash()));
        assertDecisionMismatch(integrity, snapshot, changedDecision(decision,
                changed -> doReturn(mock(ReleaseScope.class)).when(changed).scope()));
        assertDecisionMismatch(integrity, snapshot, changedDecision(decision,
                changed -> doReturn("other-policy").when(changed).policyVersion()));
        assertDecisionMismatch(integrity, snapshot, changedDecision(decision,
                changed -> doReturn(snapshot.asOf().plusSeconds(1)).when(changed).decidedAt()));
        ReleaseGateDecision badHash = changedDecision(decision, ignored -> { });
        when(hashing.decisionHash(badHash)).thenReturn(OTHER_HASH);
        assertDecisionMismatch(integrity, snapshot, badHash);
        assertDecisionMismatch(integrity, snapshot, changedDecision(decision,
                changed -> doReturn("other-key").when(changed).idempotencyKey()));

        ReleaseEvidenceSnapshot trustGap = spy(snapshot);
        doReturn(List.of(mock(SnapshotIssue.class))).when(trustGap).issues();
        assertDecisionMismatch(integrity, trustGap, decision);
        assertDecisionMismatch(integrity, snapshot, changedDecision(decision,
                changed -> doReturn(List.of("blocking")).when(changed).blockingSignalIds()));
        assertDecisionMismatch(integrity, snapshot, changedDecision(decision,
                changed -> doReturn(List.of()).when(changed).dimensions()));
        DimensionSummary incomplete = spy(decision.dimensions().getFirst());
        doReturn(1).when(incomplete).warned();
        List<DimensionSummary> incompleteDimensions = new ArrayList<>(decision.dimensions());
        incompleteDimensions.set(0, incomplete);
        assertDecisionMismatch(integrity, snapshot, changedDecision(decision,
                changed -> doReturn(incompleteDimensions).when(changed).dimensions()));
        assertDecisionMismatch(integrity, snapshot, changedDecision(decision,
                changed -> doReturn(List.of(reason(ReasonCode.NON_BLOCKING_CONCERN))).when(changed).reasons()));

        ReleaseGateDecision noGo = outcomeDecision(
                decision, ReleaseOutcome.NO_GO, List.of(reason(ReasonCode.BLOCKING_FAILURE)), List.of("blocking"));
        assertThatCode(() -> integrity.requireDecision(snapshot, noGo)).doesNotThrowAnyException();
        assertDecisionMismatch(integrity, snapshot, changedDecision(noGo,
                changed -> doReturn(List.of()).when(changed).blockingSignalIds()));
        assertDecisionMismatch(integrity, snapshot, changedDecision(noGo,
                changed -> doReturn(decision.reasons()).when(changed).reasons()));

        ReleaseGateDecision conditional = outcomeDecision(
                decision, ReleaseOutcome.CONDITIONAL,
                List.of(reason(ReasonCode.NON_BLOCKING_CONCERN)), List.of());
        assertThatCode(() -> integrity.requireDecision(snapshot, conditional)).doesNotThrowAnyException();
        assertDecisionMismatch(integrity, trustGap, conditional);
        assertDecisionMismatch(integrity, snapshot, changedDecision(conditional,
                changed -> doReturn(List.of("blocking")).when(changed).blockingSignalIds()));
        assertDecisionMismatch(integrity, snapshot, changedDecision(conditional,
                changed -> doReturn(List.of(reason(ReasonCode.BLOCKING_FAILURE))).when(changed).reasons()));
        assertDecisionMismatch(integrity, snapshot, changedDecision(conditional,
                changed -> doReturn(decision.reasons()).when(changed).reasons()));

        ReleaseGateDecision notEvaluated = outcomeDecision(
                decision, ReleaseOutcome.NOT_EVALUATED,
                List.of(reason(ReasonCode.SOURCE_UNAVAILABLE)), List.of());
        assertThatCode(() -> integrity.requireDecision(trustGap, notEvaluated)).doesNotThrowAnyException();
        assertDecisionMismatch(integrity, snapshot, notEvaluated);
        assertDecisionMismatch(integrity, trustGap, changedDecision(notEvaluated,
                changed -> doReturn(List.of("blocking")).when(changed).blockingSignalIds()));
        assertDecisionMismatch(integrity, trustGap, changedDecision(notEvaluated,
                changed -> doReturn(decision.reasons()).when(changed).reasons()));
    }

    @Test
    void reviewRejectsEveryIndependentClaimAndVerificationMismatch() {
        ReleaseGateAssessment assessment = ReleaseTestFixtures.assessment(ReleaseTestFixtures.completePorts());
        ReleaseGateDecision decision = assessment.decision();
        DecisionReviewClaim claim = ReleaseTestFixtures.reviewClaim(assessment);
        VerifiedDecisionReview verified = new ReleaseTestFixtures.FakeReviewVerifier()
                .verify(decision, claim).block();
        ReleaseHashing hashing = mock(ReleaseHashing.class);
        when(hashing.reviewHash(any())).thenAnswer(invocation ->
                ((VerifiedDecisionReview) invocation.getArgument(0)).reviewHash());
        ReleaseIntegrity integrity = new ReleaseIntegrity(hashing);
        assertThatCode(() -> integrity.requireReview(decision, claim, verified)).doesNotThrowAnyException();

        VerifiedDecisionReview otherClaim = spy(verified);
        doReturn(mock(DecisionReviewClaim.class)).when(otherClaim).claim();
        assertReviewMismatch(integrity, decision, claim, otherClaim);
        assertReviewClaimMismatch(integrity, decision, claim, verified,
                changed -> doReturn(UUID.randomUUID()).when(changed).decisionId());
        assertReviewClaimMismatch(integrity, decision, claim, verified,
                changed -> doReturn(OTHER_HASH).when(changed).decisionHash());
        assertReviewClaimMismatch(integrity, decision, claim, verified,
                changed -> doReturn(OTHER_HASH).when(changed).snapshotHash());
        assertReviewClaimMismatch(integrity, decision, claim, verified,
                changed -> doReturn(mock(ReleaseScope.class)).when(changed).scope());
        assertReviewClaimMismatch(integrity, decision, claim, verified,
                changed -> doReturn(ReleaseOutcome.NO_GO).when(changed).reviewedOutcome());
        when(hashing.reviewHash(verified)).thenReturn(OTHER_HASH);
        assertReviewMismatch(integrity, decision, claim, verified);
        when(hashing.reviewHash(verified)).thenReturn(verified.reviewHash());
        VerifiedDecisionReview wrongKey = spy(verified);
        doReturn("other-key").when(wrongKey).idempotencyKey();
        assertReviewMismatch(integrity, decision, claim, wrongKey);
    }

    @Test
    void exceptionRejectsEveryIndependentBindingHashSignatureAndRoleMismatch() {
        EvidenceKind kind = EvidenceKind.J2_CI_RECEIPT;
        ReleaseGateAssessment assessment = ReleaseTestFixtures.assessment(ReleaseTestFixtures.ports(Map.of(
                kind, ReleaseTestFixtures.SignalOverride.of(kind, SignalState.FAIL, SignalSeverity.HIGH))));
        ReleaseEvidenceSnapshot snapshot = assessment.snapshot();
        ReleaseGateDecision decision = assessment.decision();
        ReleaseExceptionClaim claim = ReleaseTestFixtures.exceptionClaim(assessment);
        VerifiedReleaseException verified = new ReleaseTestFixtures.FakeExceptionVerifier()
                .verify(snapshot, decision, claim).block();
        ReleaseHashing hashing = mock(ReleaseHashing.class);
        when(hashing.exceptionPayloadHash(any())).thenAnswer(invocation ->
                ((ReleaseExceptionRequest) invocation.getArgument(0)).payloadHash());
        when(hashing.exceptionVerificationHash(any())).thenAnswer(invocation ->
                ((VerifiedReleaseException) invocation.getArgument(0)).verificationHash());
        ReleaseIntegrity integrity = new ReleaseIntegrity(hashing);
        assertThatCode(() -> integrity.requireException(snapshot, decision, claim, verified))
                .doesNotThrowAnyException();

        VerifiedReleaseException otherClaim = spy(verified);
        doReturn(mock(ReleaseExceptionClaim.class)).when(otherClaim).claim();
        assertExceptionMismatch(integrity, snapshot, decision, claim, otherClaim);
        VerifiedReleaseException wrongDisposition = spy(verified);
        doReturn(null).when(wrongDisposition).disposition();
        assertExceptionMismatch(integrity, snapshot, decision, claim, wrongDisposition);
        assertExceptionRequestMismatch(integrity, snapshot, decision, claim, verified,
                changed -> doReturn(UUID.randomUUID()).when(changed).decisionId());
        assertExceptionRequestMismatch(integrity, snapshot, decision, claim, verified,
                changed -> doReturn(UUID.randomUUID()).when(changed).snapshotId());
        assertExceptionRequestMismatch(integrity, snapshot, decision, claim, verified,
                changed -> doReturn(OTHER_HASH).when(changed).decisionHash());
        assertExceptionRequestMismatch(integrity, snapshot, decision, claim, verified,
                changed -> doReturn(OTHER_HASH).when(changed).snapshotHash());
        assertExceptionRequestMismatch(integrity, snapshot, decision, claim, verified,
                changed -> doReturn(mock(ReleaseScope.class)).when(changed).scope());
        assertExceptionRequestMismatch(integrity, snapshot, decision, claim, verified,
                changed -> doReturn(ReleaseOutcome.GO).when(changed).originalOutcome());

        when(hashing.exceptionPayloadHash(claim.request())).thenReturn(OTHER_HASH);
        assertExceptionMismatch(integrity, snapshot, decision, claim, verified);
        when(hashing.exceptionPayloadHash(claim.request())).thenReturn(claim.request().payloadHash());
        when(hashing.exceptionVerificationHash(verified)).thenReturn(OTHER_HASH);
        assertExceptionMismatch(integrity, snapshot, decision, claim, verified);
        when(hashing.exceptionVerificationHash(verified)).thenReturn(verified.verificationHash());
        VerifiedReleaseException wrongKey = spy(verified);
        doReturn("other-key").when(wrongKey).idempotencyKey();
        assertExceptionMismatch(integrity, snapshot, decision, claim, wrongKey);

        ReleaseExceptionClaim missingRole = spy(claim);
        doReturn(List.of()).when(missingRole).signatures();
        VerifiedReleaseException missingRoleVerified = spy(verified);
        doReturn(missingRole).when(missingRoleVerified).claim();
        assertExceptionSignatureMismatch(integrity, snapshot, decision, missingRole, missingRoleVerified);

        List<ApprovalSignature> badPayloads = new ArrayList<>(claim.signatures());
        ApprovalSignature changedSignature = spy(badPayloads.getFirst());
        doReturn(OTHER_HASH).when(changedSignature).payloadHash();
        badPayloads.set(0, changedSignature);
        ReleaseExceptionClaim badPayloadClaim = spy(claim);
        doReturn(badPayloads).when(badPayloadClaim).signatures();
        VerifiedReleaseException badPayloadVerified = spy(verified);
        doReturn(badPayloadClaim).when(badPayloadVerified).claim();
        assertExceptionSignatureMismatch(integrity, snapshot, decision, badPayloadClaim, badPayloadVerified);
    }

    @Test
    void queryAndSnapshotRejectMissingSourcesBindingBundleVersionHashAndKeyMutations() {
        ReleaseGateAssessment assessment = ReleaseTestFixtures.assessment(ReleaseTestFixtures.completePorts());
        ReleaseEvidenceSnapshot snapshot = assessment.snapshot();
        ReleaseHashing hashing = mock(ReleaseHashing.class);
        when(hashing.scopeBindingHash(any())).thenReturn(ReleaseTestFixtures.HASHING.scopeBindingHash(snapshot.scope()));
        when(hashing.bundleHash(any())).thenAnswer(invocation ->
                ((JourneyEvidenceBundle) invocation.getArgument(0)).bundleHash());
        when(hashing.versionHash(any())).thenAnswer(invocation ->
                ((EvidenceVersion) invocation.getArgument(0)).versionHash());
        when(hashing.snapshotHash(any())).thenAnswer(invocation ->
                ((ReleaseEvidenceSnapshot) invocation.getArgument(0)).snapshotHash());
        ReleaseIntegrity integrity = new ReleaseIntegrity(hashing);

        EvidenceQuery query = mock(EvidenceQuery.class);
        doReturn(OTHER_HASH).when(query).queryHash();
        when(hashing.queryHash(query)).thenReturn(OTHER_HASH);
        assertThatCode(() -> integrity.requireQuery(query)).doesNotThrowAnyException();
        when(hashing.queryHash(query)).thenReturn("e".repeat(64));
        assertThatThrownBy(() -> integrity.requireQuery(query))
                .isInstanceOf(ReleaseGateException.class);

        assertThatCode(() -> integrity.requireSnapshot(snapshot)).doesNotThrowAnyException();
        ReleaseEvidenceSnapshot missingSource = spy(snapshot);
        doReturn(snapshot.reads().subList(1, snapshot.reads().size())).when(missingSource).reads();
        assertSnapshotMismatch(integrity, missingSource);

        EvidenceReadResult sourceRead = snapshot.reads().stream()
                .filter(read -> read.status() == ReadStatus.PRESENT).findFirst().orElseThrow();
        JourneyEvidenceBundle sourceBundle = sourceRead.bundle();
        JourneyEvidenceBundle wrongSourceBundle = spy(sourceBundle);
        JourneySource otherSource = java.util.Arrays.stream(JourneySource.values())
                .filter(value -> value != sourceRead.source()).findFirst().orElseThrow();
        doReturn(otherSource).when(wrongSourceBundle).source();
        assertSnapshotMismatch(integrity, snapshotWithBundle(snapshot, sourceRead, wrongSourceBundle, List.of()));

        JourneyEvidenceBundle wrongBinding = spy(sourceBundle);
        doReturn(OTHER_HASH).when(wrongBinding).releaseBindingHash();
        assertSnapshotMismatch(integrity, snapshotWithBundle(snapshot, sourceRead, wrongBinding, List.of()));

        when(hashing.bundleHash(sourceBundle)).thenReturn(OTHER_HASH);
        assertSnapshotMismatch(integrity, snapshot);
        when(hashing.bundleHash(sourceBundle)).thenReturn(sourceBundle.bundleHash());

        EvidenceArtifact artifact = sourceBundle.artifacts().getFirst();
        EvidenceVersion wrongVersion = spy(artifact.version());
        doReturn(OTHER_HASH).when(wrongVersion).versionHash();
        when(hashing.versionHash(wrongVersion)).thenReturn(artifact.version().versionHash());
        EvidenceArtifact changedArtifact = spy(artifact);
        doReturn(wrongVersion).when(changedArtifact).version();
        JourneyEvidenceBundle changedBundle = spy(sourceBundle);
        List<EvidenceArtifact> changedArtifacts = new ArrayList<>(sourceBundle.artifacts());
        changedArtifacts.set(0, changedArtifact);
        doReturn(changedArtifacts).when(changedBundle).artifacts();
        assertSnapshotMismatch(integrity, snapshotWithBundle(snapshot, sourceRead, changedBundle, List.of()));

        ReleaseEvidenceSnapshot wrongSnapshotHash = spy(snapshot);
        when(hashing.snapshotHash(wrongSnapshotHash)).thenReturn(OTHER_HASH);
        assertSnapshotMismatch(integrity, wrongSnapshotHash);
        ReleaseEvidenceSnapshot wrongKey = spy(snapshot);
        doReturn("other-key").when(wrongKey).idempotencyKey();
        assertSnapshotMismatch(integrity, wrongKey);
    }

    @Test
    void issueLookupRequiresExactCodeSourceAndArtifactCoordinates() throws Exception {
        ReleaseIntegrity integrity = new ReleaseIntegrity(mock(ReleaseHashing.class));
        Method method = ReleaseIntegrity.class.getDeclaredMethod(
                "hasIssue", ReleaseEvidenceSnapshot.class, ReasonCode.class, JourneySource.class, UUID.class);
        method.setAccessible(true);
        ReleaseEvidenceSnapshot snapshot = mock(ReleaseEvidenceSnapshot.class);
        SnapshotIssue issue = mock(SnapshotIssue.class);
        JourneySource source = JourneySource.J5_SECURITY;
        UUID artifactId = UUID.randomUUID();
        when(snapshot.issues()).thenReturn(List.of(issue));

        doReturn(ReasonCode.BUNDLE_HASH_INVALID).when(issue).code();
        doReturn(source).when(issue).source();
        doReturn(artifactId).when(issue).artifactId();
        assertThatCode(() -> {
            if ((boolean) method.invoke(integrity, snapshot,
                    ReasonCode.VERSION_HASH_INVALID, source, artifactId)) {
                throw new AssertionError("wrong code matched");
            }
        }).doesNotThrowAnyException();
        doReturn(ReasonCode.VERSION_HASH_INVALID).when(issue).code();
        assertThatCode(() -> {
            if ((boolean) method.invoke(integrity, snapshot,
                    ReasonCode.VERSION_HASH_INVALID, JourneySource.J1_REQUIREMENTS, artifactId)) {
                throw new AssertionError("wrong source matched");
            }
        }).doesNotThrowAnyException();
        assertThatCode(() -> {
            if ((boolean) method.invoke(integrity, snapshot,
                    ReasonCode.VERSION_HASH_INVALID, source, UUID.randomUUID())) {
                throw new AssertionError("wrong artifact matched");
            }
        }).doesNotThrowAnyException();
        assertThatCode(() -> {
            if (!(boolean) method.invoke(integrity, snapshot,
                    ReasonCode.VERSION_HASH_INVALID, source, artifactId)) {
                throw new AssertionError("exact issue not found");
            }
        }).doesNotThrowAnyException();
    }

    private ReleaseGateDecision changedDecision(
            ReleaseGateDecision source,
            Consumer<ReleaseGateDecision> mutation
    ) {
        ReleaseGateDecision copy = new ReleaseGateDecision(
                source.decisionId(), source.snapshotId(), source.snapshotHash(), source.scope(),
                source.policyVersion(), source.outcome(), source.reasons(), source.dimensions(),
                source.blockingSignalIds(), source.waivableBlockingSignalIds(), source.decidedAt(),
                source.decisionHash(), source.idempotencyKey());
        ReleaseGateDecision changed = spy(copy);
        mutation.accept(changed);
        return changed;
    }

    private ReleaseEvidenceSnapshot snapshotWithBundle(
            ReleaseEvidenceSnapshot source,
            EvidenceReadResult selected,
            JourneyEvidenceBundle bundle,
            List<SnapshotIssue> issues
    ) {
        EvidenceReadResult changedRead = spy(selected);
        doReturn(bundle).when(changedRead).bundle();
        List<EvidenceReadResult> reads = new ArrayList<>(source.reads());
        reads.set(reads.indexOf(selected), changedRead);
        ReleaseEvidenceSnapshot changed = spy(source);
        doReturn(reads).when(changed).reads();
        doReturn(issues).when(changed).issues();
        return changed;
    }

    private ReleaseGateDecision outcomeDecision(
            ReleaseGateDecision source,
            ReleaseOutcome outcome,
            List<DecisionReason> reasons,
            List<String> blockers
    ) {
        return changedDecision(source, changed -> {
            doReturn(outcome).when(changed).outcome();
            doReturn(reasons).when(changed).reasons();
            doReturn(blockers).when(changed).blockingSignalIds();
        });
    }

    private DecisionReason reason(ReasonCode code) {
        return new DecisionReason(code, null, null, null);
    }

    private void assertDecisionMismatch(
            ReleaseIntegrity integrity,
            ReleaseEvidenceSnapshot snapshot,
            ReleaseGateDecision decision
    ) {
        assertThatThrownBy(() -> integrity.requireDecision(snapshot, decision))
                .isInstanceOf(ReleaseGateException.class)
                .extracting(error -> ((ReleaseGateException) error).code())
                .isEqualTo(ReleaseFailureCode.DECISION_INTEGRITY_MISMATCH);
    }

    private void assertSnapshotMismatch(ReleaseIntegrity integrity, ReleaseEvidenceSnapshot snapshot) {
        assertThatThrownBy(() -> integrity.requireSnapshot(snapshot))
                .isInstanceOf(ReleaseGateException.class)
                .extracting(error -> ((ReleaseGateException) error).code())
                .isEqualTo(ReleaseFailureCode.SNAPSHOT_INTEGRITY_MISMATCH);
    }

    private void assertReviewClaimMismatch(
            ReleaseIntegrity integrity,
            ReleaseGateDecision decision,
            DecisionReviewClaim claim,
            VerifiedDecisionReview verified,
            Consumer<DecisionReviewClaim> mutation
    ) {
        DecisionReviewClaim changed = spy(claim);
        mutation.accept(changed);
        VerifiedDecisionReview rebound = spy(verified);
        doReturn(changed).when(rebound).claim();
        assertReviewMismatch(integrity, decision, changed, rebound);
    }

    private void assertReviewMismatch(
            ReleaseIntegrity integrity,
            ReleaseGateDecision decision,
            DecisionReviewClaim claim,
            VerifiedDecisionReview verified
    ) {
        assertThatThrownBy(() -> integrity.requireReview(decision, claim, verified))
                .isInstanceOf(ReleaseGateException.class)
                .extracting(error -> ((ReleaseGateException) error).code())
                .isEqualTo(ReleaseFailureCode.REVIEW_MISMATCH);
    }

    private void assertExceptionRequestMismatch(
            ReleaseIntegrity integrity,
            ReleaseEvidenceSnapshot snapshot,
            ReleaseGateDecision decision,
            ReleaseExceptionClaim claim,
            VerifiedReleaseException verified,
            Consumer<ReleaseExceptionRequest> mutation
    ) {
        ReleaseExceptionRequest changed = spy(claim.request());
        mutation.accept(changed);
        ReleaseExceptionClaim reboundClaim = spy(claim);
        doReturn(changed).when(reboundClaim).request();
        VerifiedReleaseException reboundVerified = spy(verified);
        doReturn(reboundClaim).when(reboundVerified).claim();
        assertExceptionMismatch(integrity, snapshot, decision, reboundClaim, reboundVerified);
    }

    private void assertExceptionMismatch(
            ReleaseIntegrity integrity,
            ReleaseEvidenceSnapshot snapshot,
            ReleaseGateDecision decision,
            ReleaseExceptionClaim claim,
            VerifiedReleaseException verified
    ) {
        assertThatThrownBy(() -> integrity.requireException(snapshot, decision, claim, verified))
                .isInstanceOf(ReleaseGateException.class)
                .extracting(error -> ((ReleaseGateException) error).code())
                .isEqualTo(ReleaseFailureCode.EXCEPTION_MISMATCH);
    }

    private void assertExceptionSignatureMismatch(
            ReleaseIntegrity integrity,
            ReleaseEvidenceSnapshot snapshot,
            ReleaseGateDecision decision,
            ReleaseExceptionClaim claim,
            VerifiedReleaseException verified
    ) {
        assertThatThrownBy(() -> integrity.requireException(snapshot, decision, claim, verified))
                .isInstanceOf(ReleaseGateException.class)
                .extracting(error -> ((ReleaseGateException) error).code())
                .isEqualTo(ReleaseFailureCode.EXCEPTION_SIGNATURE_MISSING);
    }
}
