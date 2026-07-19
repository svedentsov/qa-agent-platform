package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import org.junit.jupiter.api.Test;

import java.util.List;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.ClusterKind;
import static org.assertj.core.api.Assertions.assertThat;

class FailureClustererTest {

    @Test
    void producesTheSameClusterForAnyObservationOrder() {
        DefectJourneyProperties properties = new DefectJourneyProperties();
        FailureClusterer clusterer = new FailureClusterer(properties);
        var original = DefectJourneyTestFixtures.originalReceipt();
        var reversed = new DefectJourneyContracts.VerifiedRunReceipt(
            original.receiptId(), original.locator(), original.binding(), original.executedTestIds(),
            original.observations().reversed(), original.outcome(), original.exitCode(),
            original.resultDigest(), original.evidence(), original.startedAt(), original.finishedAt(),
            original.verifiedAt(), original.receiptHash()
        );

        var first = clusterer.cluster(
            DefectJourneyTestFixtures.SCOPE,
            original,
            List.of(DefectJourneyTestFixtures.profile(false))
        );
        var second = clusterer.cluster(
            DefectJourneyTestFixtures.SCOPE,
            reversed,
            List.of(DefectJourneyTestFixtures.profile(false))
        );

        assertThat(first.evaluated()).isTrue();
        assertThat(first.clusters()).hasSize(1);
        assertThat(first.clusters().getFirst().kind()).isEqualTo(ClusterKind.CONSISTENT_FAILURE);
        assertThat(first.clusters().getFirst().clusterHash())
            .isEqualTo(second.clusters().getFirst().clusterHash());
    }

    @Test
    void marksAClusterFlakyOnlyWithVerifiedHistory() {
        FailureClusterer clusterer = new FailureClusterer(new DefectJourneyProperties());

        var result = clusterer.cluster(
            DefectJourneyTestFixtures.SCOPE,
            DefectJourneyTestFixtures.originalReceipt(),
            List.of(DefectJourneyTestFixtures.profile(true))
        );

        assertThat(result.clusters()).singleElement()
            .extracting(DefectJourneyContracts.FailureCluster::kind)
            .isEqualTo(ClusterKind.FLAKY);
    }
}
