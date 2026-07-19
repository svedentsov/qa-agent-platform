package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.*;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.DeterministicJ3ReproductionPlanner;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DeterministicJ3ReproductionPlannerTest {

    @Test
    void buildsOneHashBoundRecipeForTheEstablishedCauseAndExactFailedTests() {
        VerifiedRunReceipt original = DefectJourneyTestFixtures.originalReceipt();
        FlakinessProfile history = DefectJourneyTestFixtures.profile(false);
        List<FailureCluster> clusters = new FailureClusterer(new DefectJourneyProperties())
                .cluster(DefectJourneyTestFixtures.SCOPE, original, List.of(history)).clusters();
        RootCauseAssessment cause = DefectJourneyTestFixtures.rootCause(original, clusters);
        DeterministicJ3ReproductionPlanner planner = new DeterministicJ3ReproductionPlanner(
                () -> cause.assessedAt().plusSeconds(1));

        ReproductionRecipe recipe = planner.plan(
                DefectJourneyTestFixtures.SCOPE, original, clusters, cause)
                .blockOptional().orElseThrow().orElseThrow();

        assertThat(recipe.targetTestIds()).containsExactly(DefectJourneyTestFixtures.ORDERS_TEST);
        assertThat(recipe.runnerProfile()).isEqualTo("platform-tms:exact-manual-run");
        assertThat(recipe.originalRunReceiptHash()).isEqualTo(original.receiptHash());
        assertThat(recipe.rootCauseAssessmentHash()).isEqualTo(cause.assessmentHash());
        assertThat(recipe.recipeHash()).isEqualTo(DefectJourneyHashing.reproductionRecipeHash(recipe));
        assertThat(recipe.evidence()).singleElement().satisfies(evidence -> {
            assertThat(evidence.integrity()).isEqualTo(EvidenceIntegrity.VERIFIED);
            assertThat(evidence.kind()).isEqualTo(EvidenceKind.REPRODUCTION_PLAN);
        });
    }

    @Test
    void doesNotInventARecipeWhenTheCauseWasNotEstablished() {
        VerifiedRunReceipt original = DefectJourneyTestFixtures.originalReceipt();
        FlakinessProfile history = DefectJourneyTestFixtures.profile(false);
        List<FailureCluster> clusters = new FailureClusterer(new DefectJourneyProperties())
                .cluster(DefectJourneyTestFixtures.SCOPE, original, List.of(history)).clusters();
        RootCauseAssessment unhashed = new RootCauseAssessment(
                DefectJourneyTestFixtures.SCOPE.scopeHash(), original.receiptHash(),
                clusters.stream().map(FailureCluster::clusterHash).sorted().toList(),
                CauseStatus.NOT_EVALUATED, "INSUFFICIENT_EVIDENCE", CauseKind.UNKNOWN, 0,
                List.of(), List.of(), original.verifiedAt(), DefectJourneyContracts.NO_HASH);
        RootCauseAssessment unknown = new RootCauseAssessment(
                unhashed.scopeHash(), unhashed.originalRunReceiptHash(), unhashed.clusterHashes(),
                unhashed.status(), unhashed.reasonCode(), unhashed.cause(),
                unhashed.confidenceBasisPoints(), unhashed.suspectedArtifactHashes(),
                unhashed.evidence(), unhashed.assessedAt(), DefectJourneyHashing.rootCauseHash(unhashed));

        var result = new DeterministicJ3ReproductionPlanner(() -> original.verifiedAt())
                .plan(DefectJourneyTestFixtures.SCOPE, original, clusters, unknown).block();

        assertThat(result).isEmpty();
    }
}
