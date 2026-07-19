package com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExploratoryJourneyServiceTest {

    @Test
    void completesOnlyWithVerifiedSessionTraceAndThreeEvidenceKinds() {
        ExploratoryTestFixtures.FakeBrowser browser = new ExploratoryTestFixtures.FakeBrowser();
        ExploratoryTestFixtures.InMemoryRepository repository = new ExploratoryTestFixtures.InMemoryRepository();
        ExploratoryJourneyService service = service(browser, repository);
        ExplorationPlan plan = service.prepare(ExploratoryTestFixtures.prepareCommand(
            ExploratorySafetyPolicy.POLICY_VERSION)).block();

        ExplorationRun run = service.run(new RunCommand(
            UUID.fromString("50000000-0000-0000-0000-000000000001"), plan,
            List.of(ExploratoryTestFixtures.action(1)), ExploratoryTestFixtures.NOW)).block();

        assertEquals(JourneyState.COMPLETED, run.state());
        assertEquals(1, run.trace().size());
        assertEquals(1, browser.opens.get());
        assertEquals(1, browser.actions.get());
        assertEquals(1, browser.closes.get());
        assertEquals(run.traceHash(), run.closedSession().claim().traceHash());
        assertTrue(new ExploratoryIntegrity(ExploratoryTestFixtures.HASHING).hasRequiredEvidence(run.trace()));
    }

    @Test
    void unknownPolicyStopsBeforeBrowserIsOpened() {
        ExploratoryTestFixtures.FakeBrowser browser = new ExploratoryTestFixtures.FakeBrowser();
        ExploratoryJourneyService service = service(
            browser, new ExploratoryTestFixtures.InMemoryRepository());
        ExplorationPlan plan = service.prepare(ExploratoryTestFixtures.prepareCommand("future-policy")).block();

        ExplorationRun run = service.run(new RunCommand(
            UUID.fromString("50000000-0000-0000-0000-000000000002"), plan,
            List.of(ExploratoryTestFixtures.action(1)), ExploratoryTestFixtures.NOW)).block();

        assertEquals(JourneyState.POLICY_STOPPED, run.state());
        assertEquals(StopCode.UNKNOWN_POLICY, run.stop().code());
        assertEquals(0, browser.opens.get());
        assertEquals(0, browser.actions.get());
    }

    @Test
    void personalDataStopsTheWholeActionListBeforeBrowserIsOpened() {
        ExploratoryTestFixtures.FakeBrowser browser = new ExploratoryTestFixtures.FakeBrowser();
        ExploratoryJourneyService service = service(
            browser, new ExploratoryTestFixtures.InMemoryRepository());
        ExplorationPlan plan = service.prepare(ExploratoryTestFixtures.prepareCommand(
            ExploratorySafetyPolicy.POLICY_VERSION)).block();
        ActionIntent personal = ExploratoryTestFixtures.action(
            2, BrowserActionKind.TYPE, ActionEffect.EPHEMERAL_UI,
            "https://shop.test.example/form", InputDataClass.PERSONAL);

        ExplorationRun run = service.run(new RunCommand(
            UUID.fromString("50000000-0000-0000-0000-000000000003"), plan,
            List.of(ExploratoryTestFixtures.action(1), personal), ExploratoryTestFixtures.NOW)).block();

        assertEquals(JourneyState.PRIVACY_STOPPED, run.state());
        assertEquals(2, run.stop().actionSequence());
        assertEquals(0, browser.opens.get());
        assertTrue(run.trace().isEmpty());
    }

    @Test
    void unknownArtifactSafetyStopsFurtherActionsButStillRequiresVerifiedClose() {
        ExploratoryTestFixtures.FakeBrowser browser = new ExploratoryTestFixtures.FakeBrowser();
        browser.unsafeEvidence = true;
        ExploratoryJourneyService service = service(
            browser, new ExploratoryTestFixtures.InMemoryRepository());
        ExplorationPlan plan = service.prepare(ExploratoryTestFixtures.prepareCommand(
            ExploratorySafetyPolicy.POLICY_VERSION)).block();

        ExplorationRun run = service.run(new RunCommand(
            UUID.fromString("50000000-0000-0000-0000-000000000004"), plan,
            List.of(ExploratoryTestFixtures.action(1), ExploratoryTestFixtures.action(2)),
            ExploratoryTestFixtures.NOW)).block();

        assertEquals(JourneyState.PRIVACY_STOPPED, run.state());
        assertEquals(1, browser.actions.get());
        assertEquals(1, browser.closes.get());
        assertEquals(null, run.trace().getFirst().receipt().claim().artifacts().getFirst().safeStorageRef());
    }

    @Test
    void findingAndHumanConfirmationStayBoundToExactSafeEvidence() {
        ExploratoryTestFixtures.FakeBrowser browser = new ExploratoryTestFixtures.FakeBrowser();
        ExploratoryJourneyService service = service(
            browser, new ExploratoryTestFixtures.InMemoryRepository());
        ExplorationPlan plan = service.prepare(ExploratoryTestFixtures.prepareCommand(
            ExploratorySafetyPolicy.POLICY_VERSION)).block();
        ExplorationRun run = service.run(new RunCommand(
            UUID.fromString("50000000-0000-0000-0000-000000000005"), plan,
            List.of(ExploratoryTestFixtures.action(1)), ExploratoryTestFixtures.NOW)).block();
        FindingPackage findings = service.recordFindings(new FindingCommand(
            UUID.fromString("60000000-0000-0000-0000-000000000001"), run,
            List.of(ExploratoryTestFixtures.finding(run)), ExploratoryTestFixtures.NOW.plusSeconds(50))).block();

        VerifiedHumanReview review = service.reviewFindings(
            run, findings, ExploratoryTestFixtures.reviewClaim(findings)).block();

        assertEquals(findings.packageHash(), review.claim().packageHash());
        assertEquals(HumanVerdict.CONFIRMED, review.claim().items().getFirst().verdict());
        assertTrue(review.claim().items().getFirst().reproducedByHuman());
    }

    @Test
    void missingAuthoritativeBrowserVerificationFailsClosed() {
        ExploratoryTestFixtures.FakeBrowser browser = new ExploratoryTestFixtures.FakeBrowser();
        ExploratoryBrowserReceiptVerifier emptyVerifier = new ExploratoryBrowserReceiptVerifier() {
            @Override
            public Mono<VerifiedSessionReceipt> verifyOpen(OpenSessionRequest request, BrowserSessionClaim claim) {
                return Mono.empty();
            }

            @Override
            public Mono<VerifiedActionReceipt> verifyAction(PerformActionRequest request, BrowserActionClaim claim) {
                return Mono.empty();
            }

            @Override
            public Mono<VerifiedSessionClosedReceipt> verifyClose(
                CloseSessionRequest request,
                BrowserSessionClosedClaim claim
            ) {
                return Mono.empty();
            }
        };
        ExploratoryJourneyService service = new ExploratoryJourneyService(
            browser, emptyVerifier, new ExploratoryTestFixtures.FakeHumanVerifier(),
            new ExploratoryTestFixtures.InMemoryRepository(), ExploratoryTestFixtures.HASHING);
        ExplorationPlan plan = service.prepare(ExploratoryTestFixtures.prepareCommand(
            ExploratorySafetyPolicy.POLICY_VERSION)).block();

        ExploratoryJourneyException error = assertThrows(ExploratoryJourneyException.class, () -> service.run(
            new RunCommand(UUID.randomUUID(), plan, List.of(ExploratoryTestFixtures.action(1)),
                ExploratoryTestFixtures.NOW)).block());

        assertEquals(ExploratoryFailureCode.BROWSER_RECEIPT_MISSING, error.code());
        assertEquals(1, browser.closes.get());
    }

    @Test
    void browserOnlyCompositionCannotInventAHumanReview() {
        ExploratoryTestFixtures.FakeBrowser browser = new ExploratoryTestFixtures.FakeBrowser();
        ExploratoryJourneyService service = new ExploratoryJourneyService(
                browser, new ExploratoryTestFixtures.FakeBrowserVerifier(),
                new ExploratoryTestFixtures.InMemoryRepository(), ExploratoryTestFixtures.HASHING);
        ExplorationPlan plan = service.prepare(ExploratoryTestFixtures.prepareCommand(
                ExploratorySafetyPolicy.POLICY_VERSION)).block();
        ExplorationRun run = service.run(new RunCommand(
                UUID.randomUUID(), plan, List.of(ExploratoryTestFixtures.action(1)),
                ExploratoryTestFixtures.NOW)).block();
        FindingPackage findings = service.recordFindings(new FindingCommand(
                UUID.randomUUID(), run, List.of(ExploratoryTestFixtures.finding(run)),
                ExploratoryTestFixtures.NOW.plusSeconds(50))).block();

        ExploratoryJourneyException error = assertThrows(ExploratoryJourneyException.class,
                () -> service.reviewFindings(
                        run, findings, ExploratoryTestFixtures.reviewClaim(findings)).block());

        assertEquals(ExploratoryFailureCode.HUMAN_REVIEW_MISSING, error.code());
    }

    private ExploratoryJourneyService service(
        ExploratoryTestFixtures.FakeBrowser browser,
        ExploratoryJourneyRepository repository
    ) {
        return new ExploratoryJourneyService(
            browser, new ExploratoryTestFixtures.FakeBrowserVerifier(),
            new ExploratoryTestFixtures.FakeHumanVerifier(), repository,
            ExploratoryTestFixtures.HASHING);
    }
}
