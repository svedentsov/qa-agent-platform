package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageFailure;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorExecutionStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.ClaimedTarget;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.Objects;

/** Resolves frozen rerun inputs and executes only the audit-pinned evaluator. */
@Service
public final class PushEvaluatorRerunProcessor {

    private final PushEvaluatorRerunPort operations;
    private final PushEvaluatorRerunExecutionContextReader contexts;
    private final PushEvaluatorRerunExecutor executor;
    private final Clock clock;

    @Autowired
    public PushEvaluatorRerunProcessor(
        PushEvaluatorRerunPort operations,
        PushEvaluatorRerunExecutionContextReader contexts,
        PushEvaluatorRerunExecutor executor
    ) {
        this(operations, contexts, executor, Clock.systemUTC());
    }

    PushEvaluatorRerunProcessor(
        PushEvaluatorRerunPort operations,
        PushEvaluatorRerunExecutionContextReader contexts,
        PushEvaluatorRerunExecutor executor,
        Clock clock
    ) {
        this.operations = Objects.requireNonNull(operations, "operations");
        this.contexts = Objects.requireNonNull(contexts, "contexts");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<EvaluatorResultEnvelope> process(ClaimedTarget target) {
        ClaimedTarget claimed = Objects.requireNonNull(target, "target");
        return Mono.defer(() -> {
            if (!claimed.retentionDeadline().isAfter(clock.instant())) {
                return Mono.error(new StageFailure(
                    "EVALUATOR_RERUN_SOURCE_EXPIRED", false
                ));
            }
            return operations.findPinnedEvaluator(
                    claimed.projectId(),
                    claimed.sourceRunId(),
                    claimed.operationId()
                )
                .switchIfEmpty(Mono.error(new StageFailure(
                    "EVALUATOR_RERUN_PINS_UNAVAILABLE", false
                )))
                .flatMap(pinned -> {
                    if (!claimed.evaluatorCode().equals(pinned.evaluatorCode())
                        || !claimed.evaluatorVersionId().equals(
                            pinned.evaluatorVersionId()
                        )
                        || claimed.evaluatorVersion()
                            != pinned.evaluatorVersion()
                        || !claimed.definitionDigest().equals(
                            pinned.definitionDigest()
                        )
                        || !claimed.configFingerprint().equals(
                            pinned.configFingerprint()
                        )
                        || !claimed.projectId().equals(pinned.projectId())) {
                        return Mono.error(new StageFailure(
                            "EVALUATOR_RERUN_PIN_MISMATCH", false
                        ));
                    }
                    return contexts.loadItem(claimed)
                        .switchIfEmpty(Mono.error(new StageFailure(
                            "EVALUATOR_RERUN_SOURCE_UNAVAILABLE", false
                        )))
                        .flatMap(item -> execute(claimed, pinned, item));
                });
        }).onErrorMap(error -> !(error instanceof StageFailure),
            PushEvaluatorRerunProcessor::stageFailure);
    }

    private Mono<EvaluatorResultEnvelope> execute(
        ClaimedTarget target,
        PushEvaluatorRerunPort.PinnedEvaluator pinned,
        SemanticContentItem item
    ) {
        if (!target.targetId().toString().equals(item.itemRef())
            || !target.contentHash().equals(item.contentHash())) {
            return Mono.error(new StageFailure(
                "EVALUATOR_RERUN_SOURCE_MISMATCH", false
            ));
        }
        PushEvaluatorRerunExecutor.Command command =
            new PushEvaluatorRerunExecutor.Command(
                target.operationId(),
                target.targetId(),
                target.projectId(),
                target.sourceRunId(),
                target.sourceRowId(),
                target.sourceRowEvaluationId(),
                target.approvalId(),
                target.configFingerprint(),
                target.evaluatorCode(),
                target.evaluatorVersionId(),
                target.evaluatorVersion(),
                target.definitionDigest(),
                target.contentHash(),
                pinned.material(),
                pinned.taskVersions(),
                target.retentionDeadline(),
                item
            );
        PushSemanticPlanningBudget budget =
            PushSemanticPlanningBudget.forProfileRun(clock.instant(), 1, 1);
        return Mono.defer(() -> executor.execute(command, budget))
            .switchIfEmpty(Mono.error(new StageFailure(
                "EVALUATOR_RERUN_RESULT_MISSING", false
            )))
            .flatMap(result -> validateResult(target, result));
    }

    private Mono<EvaluatorResultEnvelope> validateResult(
        ClaimedTarget target,
        EvaluatorResultEnvelope result
    ) {
        if (!target.evaluatorCode().equals(result.evaluatorCode())
            || !target.evaluatorVersionId().equals(result.evaluatorVersionId())
            || target.evaluatorVersion() != result.evaluatorVersion()
            || !target.definitionDigest().equals(result.definitionDigest())) {
            return Mono.error(new StageFailure(
                "EVALUATOR_RERUN_RESULT_PIN_MISMATCH", false
            ));
        }
        if (result.status() == EvaluatorResultStatus.FAILED
            || result.status() == EvaluatorResultStatus.UNAVAILABLE) {
            boolean retryable = result.executionStatus()
                == EvaluatorExecutionStatus.TIMED_OUT
                || result.executionStatus()
                    == EvaluatorExecutionStatus.MODEL_ERROR;
            return Mono.error(new StageFailure(
                result.safeSummaryCode(), retryable
            ));
        }
        return Mono.just(result);
    }

    private static StageFailure stageFailure(Throwable error) {
        if (error instanceof PushQualityFailure failure) {
            return new StageFailure(
                failure.code(), retryable(failure.kind())
            );
        }
        if (error instanceof IllegalArgumentException) {
            return new StageFailure(
                "EVALUATOR_RERUN_INVALID_WORK_ITEM", false
            );
        }
        return new StageFailure(
            "EVALUATOR_RERUN_EXECUTION_FAILED", true
        );
    }

    private static boolean retryable(PushQualityFailure.FailureKind kind) {
        return kind == PushQualityFailure.FailureKind.SERVICE_UNAVAILABLE
            || kind == PushQualityFailure.FailureKind.TOO_MANY_REQUESTS;
    }
}
