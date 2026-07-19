package com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

class ExploratoryIntegrityBoundaryTest {
    private static final String OTHER_HASH = "f".repeat(64);

    @Test
    void planOpenActionAndCloseReceiptsRejectEveryIndependentBindingAndSafetyViolation() {
        Fixture fixture = fixture();
        ExploratoryIntegrity integrity = permissiveIntegrity(fixture);

        assertThatCode(() -> integrity.requirePlan(fixture.plan())).doesNotThrowAnyException();
        assertThatThrownBy(() -> integrity.requirePlan(null)).isInstanceOf(NullPointerException.class);
        assertRejected(() -> integrity.requirePlan(planMutation(fixture.plan(),
            changed -> doReturn(OTHER_HASH).when(changed).planHash())));
        assertRejected(() -> integrity.requirePlan(planMutation(fixture.plan(),
            changed -> doReturn("wrong-key").when(changed).idempotencyKey())));

        assertThat(integrity.requireOpenReceipt(
            fixture.plan(), fixture.verifier().openRequest,
            fixture.verifier().openClaim, fixture.verifier().openReceipt))
            .isSameAs(fixture.verifier().openReceipt);
        assertOpenRejected(integrity, fixture, openRequest(fixture,
            changed -> doReturn(OTHER_HASH).when(changed).requestHash()),
            fixture.verifier().openClaim, fixture.verifier().openReceipt);
        VerifiedSessionReceipt foreignOpen = spy(fixture.verifier().openReceipt);
        doReturn(mock(BrowserSessionClaim.class)).when(foreignOpen).claim();
        assertOpenRejected(integrity, fixture, fixture.verifier().openRequest,
            fixture.verifier().openClaim, foreignOpen);
        VerifiedSessionReceipt badOpenHash = spy(fixture.verifier().openReceipt);
        doReturn(OTHER_HASH).when(badOpenHash).receiptHash();
        assertOpenRejected(integrity, fixture, fixture.verifier().openRequest,
            fixture.verifier().openClaim, badOpenHash);
        assertOpenClaimRejected(integrity, fixture,
            changed -> doReturn(OTHER_HASH).when(changed).requestHash());
        assertOpenClaimRejected(integrity, fixture,
            changed -> doReturn(OTHER_HASH).when(changed).planHash());
        assertOpenClaimRejected(integrity, fixture,
            changed -> doReturn(changed.expiresAt().minusSeconds(1)).when(changed).expiresAt());
        assertOpenClaimRejected(integrity, fixture,
            changed -> doReturn(fixture.verifier().openRequest.requestedAt().minusSeconds(1))
                .when(changed).openedAt());
        assertOpenClaimRejected(integrity, fixture,
            changed -> doReturn(false).when(changed).freshProfile());
        assertOpenClaimRejected(integrity, fixture,
            changed -> doReturn(false).when(changed).isolatedStorage());
        assertOpenClaimRejected(integrity, fixture,
            changed -> doReturn(false).when(changed).networkMutationsBlocked());
        assertOpenClaimRejected(integrity, fixture,
            changed -> doReturn(false).when(changed).downloadsBlocked());

        assertThat(integrity.requireActionReceipt(
            fixture.plan(), fixture.verifier().actionRequest,
            fixture.verifier().actionClaim, fixture.verifier().actionReceipt))
            .isSameAs(fixture.verifier().actionReceipt);
        assertActionRejected(integrity, fixture, actionRequest(fixture,
            changed -> doReturn(OTHER_HASH).when(changed).requestHash()),
            fixture.verifier().actionClaim, fixture.verifier().actionReceipt);
        VerifiedActionReceipt foreignAction = spy(fixture.verifier().actionReceipt);
        doReturn(mock(BrowserActionClaim.class)).when(foreignAction).claim();
        assertActionRejected(integrity, fixture, fixture.verifier().actionRequest,
            fixture.verifier().actionClaim, foreignAction);
        VerifiedActionReceipt badActionHash = spy(fixture.verifier().actionReceipt);
        doReturn(OTHER_HASH).when(badActionHash).receiptHash();
        assertActionRejected(integrity, fixture, fixture.verifier().actionRequest,
            fixture.verifier().actionClaim, badActionHash);
        assertActionClaimRejected(integrity, fixture,
            changed -> doReturn(UUID.randomUUID()).when(changed).sessionId());
        assertActionClaimRejected(integrity, fixture,
            changed -> doReturn(UUID.randomUUID()).when(changed).actionId());
        assertActionClaimRejected(integrity, fixture,
            changed -> doReturn(changed.sequence() + 1).when(changed).sequence());
        assertActionClaimRejected(integrity, fixture,
            changed -> doReturn(OTHER_HASH).when(changed).requestHash());
        assertActionClaimRejected(integrity, fixture,
            changed -> doReturn(OTHER_HASH).when(changed).policyDecisionHash());
        assertActionRejected(integrity, fixture, actionRequest(fixture,
            changed -> doReturn(OTHER_HASH).when(changed).planHash()),
            fixture.verifier().actionClaim, fixture.verifier().actionReceipt);
        assertActionClaimRejected(integrity, fixture, changed -> {
            doReturn(true).when(changed).networkMutationAttempted();
            doReturn(false).when(changed).networkMutationBlocked();
        });
        assertActionClaimRejected(integrity, fixture, changed -> {
            doReturn(true).when(changed).externalNavigationAttempted();
            doReturn(false).when(changed).externalNavigationBlocked();
        });
        assertActionClaimRejected(integrity, fixture,
            changed -> doReturn(ActionEffect.REMOTE_MUTATION).when(changed).observedEffect());
        assertActionClaimRejected(integrity, fixture,
            changed -> doReturn("https://outside.invalid/path").when(changed).resultingUri());

        assertThat(integrity.requireCloseReceipt(
            fixture.verifier().closeRequest, fixture.verifier().closeClaim,
            fixture.verifier().closeReceipt)).isSameAs(fixture.verifier().closeReceipt);
        assertCloseRejected(integrity, fixture, closeRequest(fixture,
            changed -> doReturn(OTHER_HASH).when(changed).requestHash()),
            fixture.verifier().closeClaim, fixture.verifier().closeReceipt);
        VerifiedSessionClosedReceipt foreignClose = spy(fixture.verifier().closeReceipt);
        doReturn(mock(BrowserSessionClosedClaim.class)).when(foreignClose).claim();
        assertCloseRejected(integrity, fixture, fixture.verifier().closeRequest,
            fixture.verifier().closeClaim, foreignClose);
        VerifiedSessionClosedReceipt badCloseHash = spy(fixture.verifier().closeReceipt);
        doReturn(OTHER_HASH).when(badCloseHash).receiptHash();
        assertCloseRejected(integrity, fixture, fixture.verifier().closeRequest,
            fixture.verifier().closeClaim, badCloseHash);
        assertCloseClaimRejected(integrity, fixture,
            changed -> doReturn(UUID.randomUUID()).when(changed).sessionId());
        assertCloseClaimRejected(integrity, fixture,
            changed -> doReturn(OTHER_HASH).when(changed).requestHash());
        assertCloseClaimRejected(integrity, fixture,
            changed -> doReturn(OTHER_HASH).when(changed).traceHash());
        assertCloseClaimRejected(integrity, fixture,
            changed -> doReturn(changed.recordedActions() + 1).when(changed).recordedActions());
        assertCloseClaimRejected(integrity, fixture,
            changed -> doReturn(fixture.verifier().closeRequest.requestedAt().minusSeconds(1))
                .when(changed).closedAt());
        assertCloseClaimRejected(integrity, fixture,
            changed -> doReturn(false).when(changed).profileDestroyed());
        assertCloseClaimRejected(integrity, fixture,
            changed -> doReturn(false).when(changed).storageDestroyed());
    }

    @Test
    void runFindingsAndHumanReviewRejectEveryHashChainAndReferenceViolation() {
        Fixture fixture = fixture();
        ExploratoryIntegrity integrity = permissiveIntegrity(fixture);
        assertThatCode(() -> integrity.requireRun(fixture.run())).doesNotThrowAnyException();
        assertThatThrownBy(() -> integrity.requireRun(null)).isInstanceOf(NullPointerException.class);

        assertRunRejected(integrity, runEntry(fixture.run(),
            entry -> doReturn(entry.sequence() + 1).when(entry).sequence()));
        assertRunRejected(integrity, runEntry(fixture.run(),
            entry -> doReturn(OTHER_HASH).when(entry).previousEntryHash()));
        assertRunRejected(integrity, runEntry(fixture.run(), entry -> {
            PolicyDecision decision = spy(entry.policyDecision());
            doReturn(OTHER_HASH).when(decision).decisionHash();
            doReturn(decision).when(entry).policyDecision();
        }));
        assertRunRejected(integrity, runEntry(fixture.run(), entry -> {
            VerifiedActionReceipt receipt = spy(entry.receipt());
            doReturn(OTHER_HASH).when(receipt).receiptHash();
            doReturn(receipt).when(entry).receipt();
        }));
        assertRunRejected(integrity, runEntry(fixture.run(),
            entry -> doReturn(OTHER_HASH).when(entry).entryHash()));
        assertRunRejected(integrity, runMutation(fixture.run(),
            changed -> doReturn(OTHER_HASH).when(changed).traceHash()));
        assertRunRejected(integrity, runMutation(fixture.run(),
            changed -> doReturn(OTHER_HASH).when(changed).runHash()));
        assertRunRejected(integrity, runMutation(fixture.run(),
            changed -> doReturn("wrong-key").when(changed).idempotencyKey()));
        assertRunRejected(integrity, runMutation(fixture.run(), changed -> {
            VerifiedSessionReceipt opened = spy(changed.openedSession());
            doReturn(OTHER_HASH).when(opened).receiptHash();
            doReturn(opened).when(changed).openedSession();
        }));
        assertRunRejected(integrity, runMutation(fixture.run(), changed -> {
            VerifiedSessionClosedReceipt closed = spy(changed.closedSession());
            doReturn(OTHER_HASH).when(closed).receiptHash();
            doReturn(closed).when(changed).closedSession();
        }));
        assertRunRejected(integrity, runClosedClaim(fixture.run(),
            claim -> doReturn(OTHER_HASH).when(claim).traceHash()));
        assertRunRejected(integrity, runClosedClaim(fixture.run(),
            claim -> doReturn(claim.recordedActions() + 1).when(claim).recordedActions()));
        assertRunRejected(integrity, runMutation(fixture.run(),
            changed -> doReturn(null).when(changed).openedSession()));
        assertRunRejected(integrity, runClosedClaim(fixture.run(),
            claim -> doReturn(UUID.randomUUID()).when(claim).sessionId()));
        assertRunRejected(integrity, runMutation(fixture.run(), changed -> {
            doReturn(List.of()).when(changed).trace();
            doReturn(null).when(changed).closedSession();
        }));

        assertThatCode(() -> integrity.requireFindings(fixture.findings(), fixture.run()))
            .doesNotThrowAnyException();
        assertFindingRejected(integrity, fixture, findingsMutation(fixture.findings(),
            changed -> doReturn(UUID.randomUUID()).when(changed).journeyId()));
        assertFindingRejected(integrity, fixture, findingsMutation(fixture.findings(),
            changed -> doReturn(UUID.randomUUID()).when(changed).runId()));
        assertFindingRejected(integrity, fixture, findingsMutation(fixture.findings(),
            changed -> doReturn(mock(Scope.class)).when(changed).scope()));
        assertFindingRejected(integrity, fixture, findingsMutation(fixture.findings(),
            changed -> doReturn(OTHER_HASH).when(changed).runHash()));
        assertFindingRejected(integrity, fixture, findingsMutation(fixture.findings(),
            changed -> doReturn(OTHER_HASH).when(changed).traceHash()));
        assertFindingRejected(integrity, fixture, findingsMutation(fixture.findings(),
            changed -> doReturn(OTHER_HASH).when(changed).packageHash()));
        assertFindingRejected(integrity, fixture, findingsMutation(fixture.findings(),
            changed -> doReturn("wrong-key").when(changed).idempotencyKey()));
        assertFindingRejected(integrity, fixture, findingReference(fixture.findings(), finding ->
            doReturn(List.of(UUID.randomUUID())).when(finding).reproductionActionIds()));
        assertFindingRejected(integrity, fixture, findingReference(fixture.findings(), finding ->
            doReturn(List.of(UUID.randomUUID())).when(finding).evidenceArtifactIds()));

        assertThatCode(() -> integrity.requireHumanReview(
            fixture.findings(), fixture.review().claim(), fixture.review()))
            .doesNotThrowAnyException();
        VerifiedHumanReview foreign = spy(fixture.review());
        doReturn(mock(HumanReviewClaim.class)).when(foreign).claim();
        assertReviewRejected(integrity, fixture, fixture.review().claim(), foreign);
        assertReviewClaimRejected(integrity, fixture,
            changed -> doReturn(UUID.randomUUID()).when(changed).packageId());
        assertReviewClaimRejected(integrity, fixture,
            changed -> doReturn(UUID.randomUUID()).when(changed).journeyId());
        assertReviewClaimRejected(integrity, fixture,
            changed -> doReturn(UUID.randomUUID()).when(changed).runId());
        assertReviewClaimRejected(integrity, fixture,
            changed -> doReturn(mock(Scope.class)).when(changed).scope());
        assertReviewClaimRejected(integrity, fixture,
            changed -> doReturn(OTHER_HASH).when(changed).packageHash());
        assertReviewClaimRejected(integrity, fixture,
            changed -> doReturn(OTHER_HASH).when(changed).runHash());
        VerifiedHumanReview badReviewHash = spy(fixture.review());
        doReturn(OTHER_HASH).when(badReviewHash).reviewHash();
        assertReviewRejected(integrity, fixture, fixture.review().claim(), badReviewHash);
        VerifiedHumanReview badReviewKey = spy(fixture.review());
        doReturn("wrong-key").when(badReviewKey).idempotencyKey();
        assertReviewRejected(integrity, fixture, fixture.review().claim(), badReviewKey);
        assertReviewClaimRejected(integrity, fixture,
            changed -> doReturn(List.of()).when(changed).items());
    }

    private ExploratoryIntegrity permissiveIntegrity(Fixture fixture) {
        ExploratoryHashing hashing = mock(ExploratoryHashing.class);
        when(hashing.planHash(any())).thenReturn(fixture.plan().planHash());
        when(hashing.openRequestHash(any())).thenReturn(fixture.verifier().openRequest.requestHash());
        when(hashing.sessionReceiptHash(any())).thenReturn(fixture.verifier().openReceipt.receiptHash());
        when(hashing.actionRequestHash(any())).thenReturn(fixture.verifier().actionRequest.requestHash());
        when(hashing.actionReceiptHash(any())).thenReturn(fixture.verifier().actionReceipt.receiptHash());
        when(hashing.closeRequestHash(any())).thenReturn(fixture.verifier().closeRequest.requestHash());
        when(hashing.closedReceiptHash(any())).thenReturn(fixture.verifier().closeReceipt.receiptHash());
        ActionTraceEntry entry = fixture.run().trace().getFirst();
        when(hashing.policyDecisionHash(any())).thenReturn(entry.policyDecision().decisionHash());
        when(hashing.traceEntryHash(any())).thenReturn(entry.entryHash());
        when(hashing.traceHash(any())).thenReturn(fixture.run().traceHash());
        when(hashing.runHash(any())).thenReturn(fixture.run().runHash());
        when(hashing.findingPackageHash(any())).thenReturn(fixture.findings().packageHash());
        when(hashing.humanReviewHash(any())).thenReturn(fixture.review().reviewHash());
        return new ExploratoryIntegrity(hashing);
    }

    private Fixture fixture() {
        ExploratoryTestFixtures.FakeBrowser browser = new ExploratoryTestFixtures.FakeBrowser();
        CapturingVerifier verifier = new CapturingVerifier();
        ExploratoryJourneyService service = new ExploratoryJourneyService(
            browser, verifier, new ExploratoryTestFixtures.FakeHumanVerifier(),
            new ExploratoryTestFixtures.InMemoryRepository(), ExploratoryTestFixtures.HASHING);
        ExplorationPlan plan = service.prepare(ExploratoryTestFixtures.prepareCommand(
            ExploratorySafetyPolicy.POLICY_VERSION)).block();
        ExplorationRun run = service.run(new RunCommand(
            UUID.randomUUID(), plan, List.of(ExploratoryTestFixtures.action(1)),
            ExploratoryTestFixtures.NOW)).block();
        FindingPackage findings = service.recordFindings(new FindingCommand(
            UUID.randomUUID(), run, List.of(ExploratoryTestFixtures.finding(run)),
            ExploratoryTestFixtures.NOW.plusSeconds(50))).block();
        VerifiedHumanReview review = service.reviewFindings(
            run, findings, ExploratoryTestFixtures.reviewClaim(findings)).block();
        return new Fixture(plan, run, findings, review, verifier);
    }

    private ExplorationPlan planMutation(ExplorationPlan base, Consumer<ExplorationPlan> mutation) {
        ExplorationPlan changed = spy(base);
        mutation.accept(changed);
        return changed;
    }

    private OpenSessionRequest openRequest(Fixture fixture, Consumer<OpenSessionRequest> mutation) {
        OpenSessionRequest changed = spy(fixture.verifier().openRequest);
        mutation.accept(changed);
        return changed;
    }

    private PerformActionRequest actionRequest(Fixture fixture, Consumer<PerformActionRequest> mutation) {
        PerformActionRequest changed = spy(fixture.verifier().actionRequest);
        mutation.accept(changed);
        return changed;
    }

    private CloseSessionRequest closeRequest(Fixture fixture, Consumer<CloseSessionRequest> mutation) {
        CloseSessionRequest changed = spy(fixture.verifier().closeRequest);
        mutation.accept(changed);
        return changed;
    }

    private ExplorationRun runMutation(ExplorationRun base, Consumer<ExplorationRun> mutation) {
        ExplorationRun changed = spy(base);
        mutation.accept(changed);
        return changed;
    }

    private ExplorationRun runEntry(ExplorationRun base, Consumer<ActionTraceEntry> mutation) {
        return runMutation(base, changed -> {
            ActionTraceEntry entry = spy(changed.trace().getFirst());
            mutation.accept(entry);
            doReturn(List.of(entry)).when(changed).trace();
        });
    }

    private ExplorationRun runClosedClaim(
        ExplorationRun base,
        Consumer<BrowserSessionClosedClaim> mutation
    ) {
        return runMutation(base, changed -> {
            VerifiedSessionClosedReceipt closed = spy(changed.closedSession());
            BrowserSessionClosedClaim claim = spy(closed.claim());
            mutation.accept(claim);
            doReturn(claim).when(closed).claim();
            doReturn(closed).when(changed).closedSession();
        });
    }

    private FindingPackage findingsMutation(FindingPackage base, Consumer<FindingPackage> mutation) {
        FindingPackage changed = spy(base);
        mutation.accept(changed);
        return changed;
    }

    private FindingPackage findingReference(FindingPackage base, Consumer<Finding> mutation) {
        return findingsMutation(base, changed -> {
            Finding finding = spy(changed.findings().getFirst());
            mutation.accept(finding);
            doReturn(List.of(finding)).when(changed).findings();
        });
    }

    private void assertOpenClaimRejected(
        ExploratoryIntegrity integrity,
        Fixture fixture,
        Consumer<BrowserSessionClaim> mutation
    ) {
        BrowserSessionClaim claim = spy(fixture.verifier().openClaim);
        mutation.accept(claim);
        VerifiedSessionReceipt receipt = spy(fixture.verifier().openReceipt);
        doReturn(claim).when(receipt).claim();
        assertOpenRejected(integrity, fixture, fixture.verifier().openRequest, claim, receipt);
    }

    private void assertOpenRejected(
        ExploratoryIntegrity integrity,
        Fixture fixture,
        OpenSessionRequest request,
        BrowserSessionClaim claim,
        VerifiedSessionReceipt receipt
    ) {
        assertRejected(() -> integrity.requireOpenReceipt(fixture.plan(), request, claim, receipt));
    }

    private void assertActionClaimRejected(
        ExploratoryIntegrity integrity,
        Fixture fixture,
        Consumer<BrowserActionClaim> mutation
    ) {
        BrowserActionClaim claim = spy(fixture.verifier().actionClaim);
        mutation.accept(claim);
        VerifiedActionReceipt receipt = spy(fixture.verifier().actionReceipt);
        doReturn(claim).when(receipt).claim();
        assertActionRejected(integrity, fixture, fixture.verifier().actionRequest, claim, receipt);
    }

    private void assertActionRejected(
        ExploratoryIntegrity integrity,
        Fixture fixture,
        PerformActionRequest request,
        BrowserActionClaim claim,
        VerifiedActionReceipt receipt
    ) {
        assertRejected(() -> integrity.requireActionReceipt(fixture.plan(), request, claim, receipt));
    }

    private void assertCloseClaimRejected(
        ExploratoryIntegrity integrity,
        Fixture fixture,
        Consumer<BrowserSessionClosedClaim> mutation
    ) {
        BrowserSessionClosedClaim claim = spy(fixture.verifier().closeClaim);
        mutation.accept(claim);
        VerifiedSessionClosedReceipt receipt = spy(fixture.verifier().closeReceipt);
        doReturn(claim).when(receipt).claim();
        assertCloseRejected(integrity, fixture, fixture.verifier().closeRequest, claim, receipt);
    }

    private void assertCloseRejected(
        ExploratoryIntegrity integrity,
        Fixture fixture,
        CloseSessionRequest request,
        BrowserSessionClosedClaim claim,
        VerifiedSessionClosedReceipt receipt
    ) {
        assertRejected(() -> integrity.requireCloseReceipt(request, claim, receipt));
    }

    private void assertRunRejected(ExploratoryIntegrity integrity, ExplorationRun run) {
        assertRejected(() -> integrity.requireRun(run));
    }

    private void assertFindingRejected(
        ExploratoryIntegrity integrity,
        Fixture fixture,
        FindingPackage findings
    ) {
        assertRejected(() -> integrity.requireFindings(findings, fixture.run()));
    }

    private void assertReviewClaimRejected(
        ExploratoryIntegrity integrity,
        Fixture fixture,
        Consumer<HumanReviewClaim> mutation
    ) {
        HumanReviewClaim claim = spy(fixture.review().claim());
        mutation.accept(claim);
        VerifiedHumanReview review = spy(fixture.review());
        doReturn(claim).when(review).claim();
        doReturn(ExploratoryHashing.reviewKey(claim)).when(review).idempotencyKey();
        assertReviewRejected(integrity, fixture, claim, review);
    }

    private void assertReviewRejected(
        ExploratoryIntegrity integrity,
        Fixture fixture,
        HumanReviewClaim claim,
        VerifiedHumanReview review
    ) {
        assertRejected(() -> integrity.requireHumanReview(fixture.findings(), claim, review));
    }

    private void assertRejected(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOf(ExploratoryJourneyException.class);
    }

    private record Fixture(
        ExplorationPlan plan,
        ExplorationRun run,
        FindingPackage findings,
        VerifiedHumanReview review,
        CapturingVerifier verifier
    ) {
    }

    private static final class CapturingVerifier implements ExploratoryBrowserReceiptVerifier {
        private final ExploratoryTestFixtures.FakeBrowserVerifier delegate =
            new ExploratoryTestFixtures.FakeBrowserVerifier();
        private OpenSessionRequest openRequest;
        private BrowserSessionClaim openClaim;
        private VerifiedSessionReceipt openReceipt;
        private PerformActionRequest actionRequest;
        private BrowserActionClaim actionClaim;
        private VerifiedActionReceipt actionReceipt;
        private CloseSessionRequest closeRequest;
        private BrowserSessionClosedClaim closeClaim;
        private VerifiedSessionClosedReceipt closeReceipt;

        @Override
        public Mono<VerifiedSessionReceipt> verifyOpen(OpenSessionRequest request, BrowserSessionClaim claim) {
            openRequest = request;
            openClaim = claim;
            return delegate.verifyOpen(request, claim).doOnNext(value -> openReceipt = value);
        }

        @Override
        public Mono<VerifiedActionReceipt> verifyAction(
            PerformActionRequest request,
            BrowserActionClaim claim
        ) {
            actionRequest = request;
            actionClaim = claim;
            return delegate.verifyAction(request, claim).doOnNext(value -> actionReceipt = value);
        }

        @Override
        public Mono<VerifiedSessionClosedReceipt> verifyClose(
            CloseSessionRequest request,
            BrowserSessionClosedClaim claim
        ) {
            closeRequest = request;
            closeClaim = claim;
            return delegate.verifyClose(request, claim).doOnNext(value -> closeReceipt = value);
        }
    }
}
