package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.*;

import static org.assertj.core.api.Assertions.assertThat;

class LocalRegressionImpactAnalyzerAdapterTest {

    @Test
    void classifiesSecurityChangeAndKeepsUnknownDependencyVisible() {
        RegressionContracts.DiffSnapshot diff = RegressionTestFixtures.diff(true);

        StepVerifier.create(new LocalRegressionImpactAnalyzerAdapter().analyze(diff))
                .assertNext(impact -> {
                    assertThat(impact.diffSnapshotHash()).isEqualTo(diff.snapshotHash());
                    assertThat(impact.targets()).isNotEmpty();
                    assertThat(impact.targets()).allSatisfy(target -> {
                        assertThat(target.changedPaths()).isNotEmpty();
                        assertThat(target.evidence()).allSatisfy(evidence ->
                                assertThat(evidence.verified()).isTrue());
                        assertThat(target.evidence()).allSatisfy(evidence ->
                                assertThat(evidence.kind()).isEqualTo(
                                        RegressionContracts.EvidenceKind.STATIC_ANALYSIS));
                    });
                    assertThat(impact.unknownAreas()).isNotEmpty();
                    assertThat(RegressionHashing.impactHash(impact)).isEqualTo(impact.impactHash());
                })
                .verifyComplete();
    }

    @Test
    void dataSchemaChangeKeepsUnknownRuntimePropagationVisible() {
        DiffSnapshot source = RegressionTestFixtures.diff(true);
        DiffSnapshot unhashed = new DiffSnapshot(
                source.snapshotId(), source.workspaceId(), source.repositoryId(), source.base(), source.head(),
                source.mergeBaseCommit(), source.diffHash(),
                List.of(new ChangedFile("src/main/resources/db/migration/V999__orders.sql", "",
                        ChangeKind.ADDED, RegressionTestFixtures.sha("sql-patch"), 8, 0)),
                source.evidence(), source.observedAt(), "0".repeat(64));
        DiffSnapshot diff = new DiffSnapshot(
                unhashed.snapshotId(), unhashed.workspaceId(), unhashed.repositoryId(), unhashed.base(),
                unhashed.head(), unhashed.mergeBaseCommit(), unhashed.diffHash(), unhashed.changedFiles(),
                unhashed.evidence(), unhashed.observedAt(), RegressionHashing.diffSnapshotHash(unhashed));

        StepVerifier.create(new LocalRegressionImpactAnalyzerAdapter().analyze(diff))
                .assertNext(impact -> {
                    assertThat(impact.targets()).singleElement().satisfies(target -> {
                        assertThat(target.kind()).isEqualTo(ImpactKind.DATA_SCHEMA);
                        assertThat(target.risk()).isEqualTo(RiskLevel.HIGH);
                    });
                    assertThat(impact.unknownAreas()).singleElement().satisfies(area ->
                            assertThat(area.changedPaths()).containsExactly(
                                    "src/main/resources/db/migration/V999__orders.sql"));
                })
                .verifyComplete();
    }
}
