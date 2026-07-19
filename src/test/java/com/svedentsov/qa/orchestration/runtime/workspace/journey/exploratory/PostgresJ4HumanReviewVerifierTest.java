package com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.ExplorationPlan;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.ExplorationRun;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.FindingCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.FindingPackage;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.HumanReviewClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.RunCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.VerifiedHumanReview;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PostgresJ4HumanReviewVerifierTest {

    @Test
    void verifiesOnlyAnExactlyRereadClaimAndProducesAStableReview() {
        FindingPackage findings = findings();
        HumanReviewClaim claim = ExploratoryTestFixtures.reviewClaim(findings);
        J4FindingReviewCoordinator coordinator = mock(J4FindingReviewCoordinator.class);
        when(coordinator.authoritativeClaim(findings)).thenReturn(Mono.just(claim));
        PostgresJ4HumanReviewVerifier verifier = new PostgresJ4HumanReviewVerifier(
                coordinator, ExploratoryTestFixtures.MAPPER);

        VerifiedHumanReview first = verifier.verify(findings, claim).block();
        VerifiedHumanReview replay = verifier.verify(findings, claim).block();

        assertThat(first).isNotNull().isEqualTo(replay);
        assertThat(first.verifierId()).isEqualTo(PostgresJ4HumanReviewVerifier.VERIFIER_ID);
        assertThat(first.reviewHash()).matches("[0-9a-f]{64}");
        assertThat(first.idempotencyKey()).isEqualTo(ExploratoryHashing.reviewKey(claim));
    }

    @Test
    void rejectsAClaimThatDiffersFromTheAuthoritativeRows() {
        FindingPackage findings = findings();
        HumanReviewClaim authoritative = ExploratoryTestFixtures.reviewClaim(findings);
        HumanReviewClaim substituted = new HumanReviewClaim(
                authoritative.reviewId(), authoritative.packageId(), authoritative.journeyId(),
                authoritative.runId(), authoritative.scope(), authoritative.packageHash(),
                authoritative.runHash(), "another-reviewer", authoritative.items(),
                authoritative.reviewedAt(), authoritative.serverReceiptId(),
                authoritative.serverReceiptHash());
        J4FindingReviewCoordinator coordinator = mock(J4FindingReviewCoordinator.class);
        when(coordinator.authoritativeClaim(findings)).thenReturn(Mono.just(authoritative));

        assertThat(new PostgresJ4HumanReviewVerifier(coordinator, ExploratoryTestFixtures.MAPPER)
                .verify(findings, substituted).blockOptional()).isEmpty();
    }

    private FindingPackage findings() {
        ExploratoryTestFixtures.InMemoryRepository repository =
                new ExploratoryTestFixtures.InMemoryRepository();
        ExploratoryJourneyService service = new ExploratoryJourneyService(
                new ExploratoryTestFixtures.FakeBrowser(),
                new ExploratoryTestFixtures.FakeBrowserVerifier(), repository,
                ExploratoryTestFixtures.HASHING);
        ExplorationPlan plan = service.prepare(ExploratoryTestFixtures.prepareCommand(
                ExploratorySafetyPolicy.POLICY_VERSION)).block();
        ExplorationRun run = service.run(new RunCommand(
                UUID.randomUUID(), plan, List.of(ExploratoryTestFixtures.action(1)),
                ExploratoryTestFixtures.NOW)).block();
        return service.recordFindings(new FindingCommand(UUID.randomUUID(), run,
                List.of(ExploratoryTestFixtures.finding(run)),
                ExploratoryTestFixtures.NOW.plusSeconds(50))).block();
    }
}
