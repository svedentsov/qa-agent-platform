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

import java.util.LinkedHashMap;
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
                var input = new BatchInput(
                    facts.rows(),
                    partialFailures,
                    facts.scoreFormula()
                );
                var profiled = facts.decisionPolicy() == null
                    ? null
                    : aggregator.aggregateBatchWithPolicy(
                    input,
                    facts.decisionPolicy()
                );
                var decision = profiled == null
                    ? aggregator.aggregateBatch(
                    input,
                    facts.batchThreshold()
                )
                    : profiled.decision();
                Map<String, Object> metadata = new LinkedHashMap<>();
                metadata.put(
                    "thresholdVersion",
                    decision.thresholdVersion()
                );
                metadata.put(
                    "hardGatePolicyVersion",
                    decision.hardGatePolicyVersion()
                );
                metadata.put("blockedRows", decision.blockedRows());
                metadata.put("reviewRows", decision.reviewRows());
                metadata.put("warningRows", decision.warningRows());
                metadata.put("passedRows", decision.passedRows());
                metadata.put(
                    "semanticClusteringStatus",
                    clustering.receipt().status().name()
                );
                metadata.put(
                    "semanticClusteringProfile",
                    clustering.receipt().profileVersion() == null
                        ? "NONE"
                        : clustering.receipt().profileVersion()
                );
                metadata.put(
                    "semanticClusteringReason",
                    clustering.receipt().reasonCode() == null
                        ? "NONE"
                        : clustering.receipt().reasonCode()
                );
                if (profiled != null) {
                    metadata.put(
                        "decisionPolicyOutcome",
                        profiled.provenance()
                    );
                }
                return new StageOutcome(
                    decision.totalRows(),
                    decision.totalRows(),
                    decision.totalRows(),
                    decision.partialFailureCount(),
                    decision.totalScore() == null
                        ? null
                        : decision.totalScore().doubleValue(),
                    decision.verdict().name(),
                    "BATCH_AGGREGATED",
                    metadata,
                    decision.scoreSnapshot()
                );
            })
            .onErrorMap(
                error -> !(error instanceof StageFailure),
                error -> new StageFailure("BATCH_AGGREGATION_FAILED", true)
            );
    }
}
