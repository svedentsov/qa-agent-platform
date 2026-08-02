package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationProjectionReader;
import com.svedentsov.qa.pushquality.application.port.worker.PushEvaluationStageHandler;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.BatchInput;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageFailure;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageOutcome;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Map;

@Service
public final class PushBatchAggregationService
        implements PushEvaluationStageHandler {

    private final PushEvaluationProjectionReader repository;
    private final PushEvaluationAggregator aggregator;
    private final PushSemanticClusteringService semanticClustering;

    public PushBatchAggregationService(
            PushEvaluationProjectionReader repository,
            PushEvaluationAggregator aggregator,
            PushSemanticClusteringService semanticClustering
    ) {
        this.repository = repository;
        this.aggregator = aggregator;
        this.semanticClustering = semanticClustering;
    }

    @Override
    public RunStatus stage() {
        return RunStatus.AGGREGATING;
    }

    @Override
    public Mono<StageOutcome> process(ClaimedJob job) {
        if (job.runStatus() != RunStatus.AGGREGATING) {
            return Mono.error(new StageFailure("AGGREGATION_STAGE_MISMATCH", false));
        }
        return semanticClustering.ensureCompleted(job)
                .flatMap(clustering -> repository.loadBatchFacts(
                                job.projectId(),
                                job.runId()
                        )
                        .map(facts -> Map.entry(clustering, facts)))
                .switchIfEmpty(Mono.error(new StageFailure(
                        "AGGREGATION_FACTS_NOT_FOUND",
                        false
                )))
                .map(entry -> {
                    var clustering = entry.getKey();
                    var facts = entry.getValue();
                    int partialFailures = Math.min(
                            facts.rows().size(),
                            facts.partialFailureCount()
                                    + clustering.receipt()
                                    .batchPartialFailureCount()
                    );
                    var decision = aggregator.aggregateBatch(
                            new BatchInput(
                                    facts.rows(),
                                    partialFailures
                            ),
                            facts.batchThreshold()
                    );
                    return new StageOutcome(
                            decision.totalRows(),
                            decision.totalRows(),
                            decision.totalRows(),
                            decision.partialFailureCount(),
                            decision.totalScore().doubleValue(),
                            decision.verdict().name(),
                            "BATCH_AGGREGATED",
                            Map.ofEntries(
                                    Map.entry(
                                            "thresholdVersion",
                                            decision.thresholdVersion()
                                    ),
                                    Map.entry(
                                            "hardGatePolicyVersion",
                                            decision
                                                    .hardGatePolicyVersion()
                                    ),
                                    Map.entry(
                                            "blockedRows",
                                            decision.blockedRows()
                                    ),
                                    Map.entry(
                                            "reviewRows",
                                            decision.reviewRows()
                                    ),
                                    Map.entry(
                                            "warningRows",
                                            decision.warningRows()
                                    ),
                                    Map.entry(
                                            "passedRows",
                                            decision.passedRows()
                                    ),
                                    Map.entry(
                                            "semanticClusteringStatus",
                                            clustering.receipt()
                                                    .status()
                                                    .name()
                                    ),
                                    Map.entry(
                                            "semanticClusteringProfile",
                                            clustering.receipt()
                                                    .profileVersion()
                                                    == null
                                                    ? "NONE"
                                                    : clustering.receipt()
                                                    .profileVersion()
                                    ),
                                    Map.entry(
                                            "semanticClusteringReason",
                                            clustering.receipt()
                                                    .reasonCode()
                                                    == null
                                                    ? "NONE"
                                                    : clustering.receipt()
                                                    .reasonCode()
                                    )
                            )
                    );
                })
                .onErrorMap(
                        error -> !(error instanceof StageFailure),
                        error -> new StageFailure("BATCH_AGGREGATION_FAILED", true)
                );
    }
}
