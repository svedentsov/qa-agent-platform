package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.scoring.PushSoftScoringPort;

import com.svedentsov.qa.pushquality.application.port.evaluation
        .PushEvaluationRepositoryPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
        .BatchRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
        .Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .BatchFacts;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.DisplayBand;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.DisplayRoundingMode;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.EvaluatorAggregation;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.EvaluatorWeight;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.GroupAggregation;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.GroupScore;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.MissingResultPolicy;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.Reducer;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.RoundingPolicy;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.RowScoreSnapshot;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.ScoreFormulaDefinition;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreFormulaSnapshot;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.ScoreGroup;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreState;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreDecisionPolicySnapshot;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
        .BatchDecisionProvenance;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts
        .ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts
        .StageFailure;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .ClusteringOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .ClusteringReceipt;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .ClusteringStatus;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.DECISION_POLICY_SNAPSHOT_VERSION;
import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.migratedCurrentBehaviorDecisionPolicy;

class PushBatchAggregationServiceTest {

    private static final UUID PROJECT_ID =
            UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID RUN_ID =
            UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final String CONFIG = "a".repeat(64);
    private static final String INPUT = "b".repeat(64);

    private final PushEvaluationRepositoryPort repository =
            mock(PushEvaluationRepositoryPort.class);
    private final PushSemanticClusteringService semanticClustering =
            mock(PushSemanticClusteringService.class);
    private final PushBatchAggregationService service =
            new PushBatchAggregationService(
                    repository,
                    new PushEvaluationAggregator(
                            mock(PushSoftScoringPort.class)
                    ),
                    semanticClustering
            );

    @Test
    void partialAndFailedClusteringForceBatchReview() {
        when(semanticClustering.ensureCompleted(job(
                RunStatus.AGGREGATING
        ))).thenReturn(
                Mono.just(outcome(
                        ClusteringStatus.PARTIAL,
                        "VECTOR_INDEX_UNAVAILABLE"
                )),
                Mono.just(outcome(
                        ClusteringStatus.FAILED,
                        "SEMANTIC_CLUSTERING_FAILED"
                ))
        );
        when(repository.loadBatchFacts(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(facts(0)));

        for (ClusteringStatus status : List.of(
                ClusteringStatus.PARTIAL,
                ClusteringStatus.FAILED
        )) {
            StepVerifier.create(service.process(job(
                            RunStatus.AGGREGATING
                    )))
                    .assertNext(result -> {
                        assertThat(result.verdict())
                                .isEqualTo("REVIEW");
                        assertThat(result.partialFailureCount())
                                .isEqualTo(1);
                        assertThat(result.metadata())
                                .containsEntry(
                                        "semanticClusteringStatus",
                                        status.name()
                                )
                                .containsEntry(
                                        "semanticClusteringProfile",
                                        "semantic-profile-v1"
                                )
                                .containsEntry(
                                        "semanticClusteringReason",
                                        status == ClusteringStatus.PARTIAL
                                                ? "VECTOR_INDEX_UNAVAILABLE"
                                                : "SEMANTIC_CLUSTERING_FAILED"
                                );
                    })
                    .verifyComplete();
        }
    }

    @Test
    void notConfiguredClusteringDoesNotPenalizeBatch() {
        when(semanticClustering.ensureCompleted(job(
                RunStatus.AGGREGATING
        ))).thenReturn(Mono.just(outcome(
                ClusteringStatus.NOT_CONFIGURED,
                null
        )));
        when(repository.loadBatchFacts(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(facts(0)));

        StepVerifier.create(service.process(job(
                        RunStatus.AGGREGATING
                )))
                .assertNext(result -> {
                    assertThat(result.verdict()).isEqualTo("PASS");
                    assertThat(result.partialFailureCount()).isZero();
                    assertThat(result.metadata())
                            .containsEntry(
                                    "semanticClusteringStatus",
                                    "NOT_CONFIGURED"
                            )
                            .containsEntry(
                                    "semanticClusteringProfile",
                                    "NONE"
                            )
                            .containsEntry(
                                    "semanticClusteringReason",
                                    "SEMANTIC_CLUSTERING_NOT_CONFIGURED"
                            );
                })
                .verifyComplete();
    }

    @Test
    void numericBatchPublishesTypedAuditScoreAndCellCoverage() {
        when(semanticClustering.ensureCompleted(job(
                RunStatus.AGGREGATING
        ))).thenReturn(Mono.just(outcome(
                ClusteringStatus.NOT_CONFIGURED,
                null
        )));
        ScoreFormulaSnapshot formula = formula();
        when(repository.loadBatchFacts(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(new BatchFacts(
                        List.of(
                                new BatchRow(
                                        UUID.randomUUID(),
                                        new BigDecimal("90"),
                                        Verdict.PASS,
                                        rowScore("0.9", "1", "0")
                                ),
                                new BatchRow(
                                        UUID.randomUUID(),
                                        new BigDecimal("80"),
                                        Verdict.PASS,
                                        rowScore("0.8", "0.5", "0.5")
                                )
                        ),
                        0,
                        0,
                        formula
                )));

        StepVerifier.create(service.process(job(RunStatus.AGGREGATING)))
                .assertNext(result -> {
                    assertThat(result.totalScore())
                            .isEqualTo(85.0);
                    assertThat(result.verdict()).isEqualTo("PASS");
                    assertThat(result.scoreSnapshot()).isNotNull();
                    assertThat(result.scoreSnapshot().score())
                            .isEqualByComparingTo("0.85");
                    assertThat(result.scoreSnapshot().coverage())
                            .isEqualByComparingTo("0.75");
                    assertThat(result.scoreSnapshot().failedWeight())
                            .isEqualByComparingTo("0.25");
                })
                .verifyComplete();
    }

    @Test
    void unavailableNumericRowCompletesAuditWithoutInventingAScore() {
        when(semanticClustering.ensureCompleted(job(
                RunStatus.AGGREGATING
        ))).thenReturn(Mono.just(outcome(
                ClusteringStatus.NOT_CONFIGURED,
                null
        )));
        when(repository.loadBatchFacts(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(new BatchFacts(
                        List.of(new BatchRow(
                                UUID.randomUUID(),
                                new BigDecimal("100"),
                                Verdict.REVIEW,
                                unavailableRowScore()
                        )),
                        1,
                        0,
                        formula()
                )));

        StepVerifier.create(service.process(job(RunStatus.AGGREGATING)))
                .assertNext(result -> {
                    assertThat(result.totalScore()).isNull();
                    assertThat(result.verdict()).isEqualTo("REVIEW");
                    assertThat(result.partialFailureCount()).isEqualTo(1);
                    assertThat(result.scoreSnapshot()).isNotNull();
                    assertThat(result.scoreSnapshot().state())
                            .isEqualTo(ScoreState.UNAVAILABLE);
                    assertThat(result.scoreSnapshot().score()).isNull();
                    assertThat(result.scoreSnapshot().coverage())
                            .isEqualByComparingTo(BigDecimal.ZERO);
                })
                .verifyComplete();
    }

    @Test
    void frozenBatchDecisionPolicyIsAppliedAndItsProvenanceIsDurableMetadata() {
        when(semanticClustering.ensureCompleted(job(
                RunStatus.AGGREGATING
        ))).thenReturn(Mono.just(outcome(
                ClusteringStatus.NOT_CONFIGURED,
                null
        )));
        ScoreDecisionPolicySnapshot policy = new ScoreDecisionPolicySnapshot(
                DECISION_POLICY_SNAPSHOT_VERSION,
                migratedCurrentBehaviorDecisionPolicy(),
                "d".repeat(64)
        );
        when(repository.loadBatchFacts(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(new BatchFacts(
                        List.of(new BatchRow(
                                UUID.randomUUID(),
                                new BigDecimal("80"),
                                Verdict.PASS,
                                rowScore("0.8", "1", "0")
                        )),
                        0,
                        99,
                        formula(),
                        policy
                )));

        StepVerifier.create(service.process(job(RunStatus.AGGREGATING)))
                .assertNext(result -> {
                    assertThat(result.verdict()).isEqualTo("PASS");
                    assertThat(result.metadata())
                            .containsEntry(
                                    "thresholdVersion",
                                    DECISION_POLICY_SNAPSHOT_VERSION
                            );
                    assertThat(result.metadata().get(
                            "decisionPolicyOutcome"
                    )).isInstanceOfSatisfying(
                            BatchDecisionProvenance.class,
                            provenance -> {
                                assertThat(provenance.policyDigest())
                                        .isEqualTo("d".repeat(64));
                                assertThat(provenance.policyVerdict())
                                        .isEqualTo(Verdict.PASS);
                            }
                    );
                })
                .verifyComplete();
    }

    @Test
    void clusteringFailureCountIsClampedToBatchSize() {
        when(semanticClustering.ensureCompleted(job(
                RunStatus.AGGREGATING
        ))).thenReturn(Mono.just(outcome(
                ClusteringStatus.PARTIAL,
                "VECTOR_INDEX_UNAVAILABLE"
        )));
        when(repository.loadBatchFacts(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(facts(2)));

        StepVerifier.create(service.process(job(
                        RunStatus.AGGREGATING
                )))
                .assertNext(result -> {
                    assertThat(result.partialFailureCount()).isEqualTo(2);
                    assertThat(result.processedRows()).isEqualTo(2);
                })
                .verifyComplete();
    }

    @Test
    void missingFactsRemainANonRetryableStageFailure() {
        when(semanticClustering.ensureCompleted(job(
                RunStatus.AGGREGATING
        ))).thenReturn(Mono.just(outcome(
                ClusteringStatus.COMPLETED,
                null
        )));
        when(repository.loadBatchFacts(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.process(job(
                        RunStatus.AGGREGATING
                )))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(StageFailure.class);
                    StageFailure failure = (StageFailure) error;
                    assertThat(failure.failureCode())
                            .isEqualTo("AGGREGATION_FACTS_NOT_FOUND");
                    assertThat(failure.retryable()).isFalse();
                })
                .verify();
    }

    @Test
    void clusteringExceptionMapsToRetryableAggregationFailure() {
        when(semanticClustering.ensureCompleted(job(
                RunStatus.AGGREGATING
        ))).thenReturn(Mono.error(new IllegalStateException(
                "VECTOR_INDEX_OFFLINE"
        )));

        StepVerifier.create(service.process(job(
                        RunStatus.AGGREGATING
                )))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(StageFailure.class);
                    StageFailure failure = (StageFailure) error;
                    assertThat(failure.failureCode())
                            .isEqualTo("BATCH_AGGREGATION_FAILED");
                    assertThat(failure.retryable()).isTrue();
                })
                .verify();

        verify(repository, never()).loadBatchFacts(PROJECT_ID, RUN_ID);
    }

    @Test
    void stageMismatchFailsBeforeAnyDependencyCall() {
        StepVerifier.create(service.process(job(RunStatus.EVALUATING)))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(StageFailure.class);
                    StageFailure failure = (StageFailure) error;
                    assertThat(failure.failureCode())
                            .isEqualTo("AGGREGATION_STAGE_MISMATCH");
                    assertThat(failure.retryable()).isFalse();
                })
                .verify();

        verifyNoInteractions(repository, semanticClustering);
    }

    private static BatchFacts facts(int partialFailureCount) {
        return new BatchFacts(
                List.of(
                        new BatchRow(
                                UUID.fromString(
                                        "30000000-0000-0000-0000"
                                                + "-000000000001"
                                ),
                                new BigDecimal("90.000"),
                                Verdict.PASS
                        ),
                        new BatchRow(
                                UUID.fromString(
                                        "30000000-0000-0000-0000"
                                                + "-000000000002"
                                ),
                                new BigDecimal("80.000"),
                                Verdict.PASS
                        )
                ),
                partialFailureCount
        );
    }

    private static ScoreFormulaSnapshot formula() {
        return new ScoreFormulaSnapshot(
                "push-profile-score-formula-snapshot-v1",
                "push-weighted-group-score-v1",
                new ScoreFormulaDefinition(
                        "push-profile-score-formula-v2",
                        Reducer.WEIGHTED_MEAN,
                        List.of(new ScoreGroup(
                                "QUALITY", "Quality", 100, 0, GroupAggregation.AVERAGE,
                                true,
                                null
                        )),
                        List.of(new EvaluatorWeight(
                                "CHECK_QUALITY",
                                UUID.fromString(
                                        "00000000-0000-0000-0000-000000000011"
                                ),
                                "QUALITY",
                                100,
                                EvaluatorAggregation.AVERAGE,
                                true,
                                null
                        )),
                        MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
                        new BigDecimal("0.5"),
                        List.of(new DisplayBand(
                                "GOOD", "Good", BigDecimal.ZERO,
                                BigDecimal.ONE, "quality-good"
                        )),
                        new RoundingPolicy(
                                DisplayRoundingMode.HALF_UP,
                                1
                        ),
                        List.of()
                ),
                "f".repeat(64)
        );
    }

    private static RowScoreSnapshot rowScore(
            String score,
            String coverage,
            String failed
    ) {
        BigDecimal completed = new BigDecimal(coverage);
        BigDecimal failedWeight = new BigDecimal(failed);
        return new RowScoreSnapshot(
                "push-row-score-formula-result-v1",
                "push-weighted-group-score-v1",
                "f".repeat(64),
                completed.compareTo(new BigDecimal("0.5")) >= 0
                        ? ScoreState.COMPLETE
                        : ScoreState.INCOMPLETE,
                new BigDecimal(score),
                completed,
                BigDecimal.ONE,
                BigDecimal.ONE,
                completed,
                failedWeight,
                BigDecimal.ZERO,
                BigDecimal.ONE,
                new BigDecimal(score).multiply(BigDecimal.valueOf(100)),
                "GOOD",
                List.of(new GroupScore(
                        "QUALITY",
                        100,
                        new BigDecimal(score),
                        completed,
                        BigDecimal.ONE,
                        completed,
                        failedWeight,
                        BigDecimal.ZERO
                )),
                List.of(),
                Map.of()
        );
    }

    private static RowScoreSnapshot unavailableRowScore() {
        return new RowScoreSnapshot(
                "push-row-score-formula-result-v1",
                "push-weighted-group-score-v1",
                "f".repeat(64),
                ScoreState.UNAVAILABLE,
                null,
                BigDecimal.ZERO,
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.ZERO,
                BigDecimal.ONE,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                null,
                null,
                List.of(new GroupScore(
                        "QUALITY",
                        100,
                        null,
                        BigDecimal.ZERO,
                        BigDecimal.ONE,
                        BigDecimal.ZERO,
                        BigDecimal.ONE,
                        BigDecimal.ZERO
                )),
                List.of(),
                Map.of()
        );
    }

    private static ClusteringOutcome outcome(
            ClusteringStatus status,
            String reason
    ) {
        boolean completed = status == ClusteringStatus.COMPLETED;
        String effectiveReason =
                status == ClusteringStatus.NOT_CONFIGURED
                        && reason == null
                        ? "SEMANTIC_CLUSTERING_NOT_CONFIGURED"
                        : reason;
        ClusteringReceipt receipt = new ClusteringReceipt(
                PROJECT_ID,
                RUN_ID,
                CONFIG,
                status,
                status == ClusteringStatus.NOT_CONFIGURED
                        ? null
                        : "semantic-profile-v1",
                INPUT,
                2,
                completed ? 2 : 0,
                completed ? 2 : 0,
                completed ? 2 : 0,
                0,
                completed ? 2.0 : null,
                effectiveReason,
                effectiveReason == null
                        ? Map.of()
                        : Map.of(effectiveReason, 1L)
        );
        return ClusteringOutcome.of(receipt);
    }

    private static ClaimedJob job(RunStatus status) {
        return new ClaimedJob(
                RUN_ID,
                PROJECT_ID,
                status,
                0,
                1,
                "worker-1",
                UUID.fromString(
                        "40000000-0000-0000-0000-000000000001"
                ),
                Instant.parse("2026-07-30T12:05:00Z")
        );
    }
}
