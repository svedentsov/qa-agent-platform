package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorExecutionContext.EvaluationCommand;
import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorSharedCallPlanner.SharedCallPlan;
import com.svedentsov.qa.pushquality.application.PushSemanticStageReceipt.Status;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner.MaterializedStagePlan;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner.PlannedCall;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner.StagePlan;
import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorSelector.FamilyExpectation;
import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorSelector.Selection;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.AbstainReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorReasonCode;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.FailureAction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.SemanticAuthority;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.SemanticEvaluation;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.SemanticFamilyObservation;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.SemanticFamilyStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Executes every configured check independently through the shared boundary.
 */
@Component
public final class PushConfigurableEvaluatorExecutionService {

    private final PushSemanticStagePlanner planner;
    private final PushSemanticStageAttemptExecutor attempts;
    private final PushSemanticStageResultReadPort results;
    private final PushSemanticOutputValidator outputs;
    private final PushEvidenceGroundingValidator grounding;
    private final PushConfigurableEvaluatorDeterministicEngine deterministic;
    private final PushConfigurableEvaluatorSharedCallPlanner sharedCalls;
    private final PushEvaluatorProgressProjectionPort progress;
    private final Clock clock;

    public PushConfigurableEvaluatorExecutionService(
        PushSemanticStagePlanner planner,
        PushSemanticStageAttemptExecutor attempts,
        PushSemanticStageResultReadPort results,
        PushSemanticOutputValidator outputs,
        PushEvidenceGroundingValidator grounding,
        PushConfigurableEvaluatorDeterministicEngine deterministic,
        PushEvaluatorProgressProjectionPort progress
    ) {
        this(
            planner,
            attempts,
            results,
            outputs,
            grounding,
            deterministic,
            PushConfigurableEvaluatorSharedCallPlanner.disabled(),
            progress,
            Clock.systemUTC()
        );
    }

    @Autowired
    public PushConfigurableEvaluatorExecutionService(
        PushSemanticStagePlanner planner,
        PushSemanticStageAttemptExecutor attempts,
        PushSemanticStageResultReadPort results,
        PushSemanticOutputValidator outputs,
        PushEvidenceGroundingValidator grounding,
        PushConfigurableEvaluatorDeterministicEngine deterministic,
        PushConfigurableEvaluatorSharedCallPlanner sharedCalls,
        PushEvaluatorProgressProjectionPort progress
    ) {
        this(
            planner,
            attempts,
            results,
            outputs,
            grounding,
            deterministic,
            sharedCalls,
            progress,
            Clock.systemUTC()
        );
    }

    PushConfigurableEvaluatorExecutionService(
        PushSemanticStagePlanner planner,
        PushSemanticStageAttemptExecutor attempts,
        PushSemanticStageResultReadPort results,
        PushSemanticOutputValidator outputs,
        PushEvidenceGroundingValidator grounding,
        PushConfigurableEvaluatorDeterministicEngine deterministic
    ) {
        this(
            planner,
            attempts,
            results,
            outputs,
            grounding,
            deterministic,
            PushConfigurableEvaluatorSharedCallPlanner.disabled(),
            PushEvaluatorProgressProjectionPort.noOp(),
            Clock.systemUTC()
        );
    }

    PushConfigurableEvaluatorExecutionService(
        PushSemanticStagePlanner planner,
        PushSemanticStageAttemptExecutor attempts,
        PushSemanticStageResultReadPort results,
        PushSemanticOutputValidator outputs,
        PushEvidenceGroundingValidator grounding,
        PushConfigurableEvaluatorDeterministicEngine deterministic,
        PushEvaluatorProgressProjectionPort progress,
        Clock clock
    ) {
        this(
            planner,
            attempts,
            results,
            outputs,
            grounding,
            deterministic,
            PushConfigurableEvaluatorSharedCallPlanner.disabled(),
            progress,
            clock
        );
    }

    PushConfigurableEvaluatorExecutionService(
        PushSemanticStagePlanner planner,
        PushSemanticStageAttemptExecutor attempts,
        PushSemanticStageResultReadPort results,
        PushSemanticOutputValidator outputs,
        PushEvidenceGroundingValidator grounding,
        PushConfigurableEvaluatorDeterministicEngine deterministic,
        PushConfigurableEvaluatorSharedCallPlanner sharedCalls,
        PushEvaluatorProgressProjectionPort progress,
        Clock clock
    ) {
        this.planner = Objects.requireNonNull(planner, "planner");
        this.attempts = Objects.requireNonNull(attempts, "attempts");
        this.results = Objects.requireNonNull(results, "results");
        this.outputs = Objects.requireNonNull(outputs, "outputs");
        this.grounding = Objects.requireNonNull(grounding, "grounding");
        this.deterministic = Objects.requireNonNull(
            deterministic,
            "deterministic"
        );
        this.sharedCalls = Objects.requireNonNull(
            sharedCalls,
            "sharedCalls"
        );
        this.progress = Objects.requireNonNull(progress, "progress");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<EvaluationResult> evaluate(
        EvaluationCommand command,
        Selection selection,
        PushSemanticPlanningBudget budget
    ) {
        return evaluate(
            command,
            selection,
            budget,
            SemanticAuthority.DECISION_ELIGIBLE
        );
    }

    public Mono<EvaluationResult> evaluate(
        EvaluationCommand command,
        Selection selection,
        PushSemanticPlanningBudget budget,
        SemanticAuthority authority
    ) {
        EvaluationCommand evaluation = Objects.requireNonNull(
            command,
            "command"
        );
        Selection selected = Objects.requireNonNull(
            selection,
            "selection"
        );
        PushSemanticPlanningBudget requiredBudget = Objects.requireNonNull(
            budget,
            "budget"
        );
        SemanticAuthority exactAuthority = Objects.requireNonNull(
            authority,
            "authority"
        );
        if (selected.expectations().isEmpty()) {
            return Mono.just(new EvaluationResult(
                SemanticEvaluation.notRequested(),
                null,
                List.of()
            ));
        }

        List<ConfigurableEvaluatorTaskInput> modelCalls = selected.calls()
            .stream()
            .filter(call -> call.runtimeConfiguration().mechanism()
                == ExecutionMechanism.LLM)
            .toList();
        Map<com.svedentsov.qa.pushquality.domain
            .PushSemanticOutputContracts.EvaluatorRuleCode,
            ConfigurableEvaluatorTaskOutput> deterministicOutputs =
            selected.calls().stream()
                .filter(call -> call.runtimeConfiguration().mechanism()
                    == ExecutionMechanism.DETERMINISTIC)
                .collect(Collectors.toUnmodifiableMap(
                    call -> call.items().getFirst().ruleCode(),
                    deterministic::evaluate
                ));
        return sharedCalls.plan(evaluation, modelCalls)
            .flatMap(sharedPlan -> {
                StagePlan plan = planner.planConfigurableEvaluatorStages(
                    PushConfigurableEvaluatorExecutionContext.planningContext(
                        evaluation
                    ),
                    evaluation.item(),
                    sharedPlan.calls(),
                    requiredBudget,
                    clock.instant()
                );
                return projectDeterministic(evaluation, deterministicOutputs)
                    .then(Mono.defer(() -> {
                if (plan.calls().isEmpty()) {
                    return result(
                        selected,
                        plan,
                        List.of(),
                        null,
                        deterministicOutputs,
                        exactAuthority,
                        sharedPlan
                    );
                }
                return planner.materialize(plan)
                    .flatMap(materialized -> execute(
                        evaluation,
                        materialized
                    ).flatMap(receipts -> result(
                        selected,
                        plan,
                        receipts,
                        null,
                        deterministicOutputs,
                        exactAuthority,
                        sharedPlan
                    )));
                    }));
            });
    }

    private Mono<Void> projectDeterministic(
        EvaluationCommand command,
        Map<com.svedentsov.qa.pushquality.domain
            .PushSemanticOutputContracts.EvaluatorRuleCode,
            ConfigurableEvaluatorTaskOutput> deterministicOutputs
    ) {
        return Flux.fromIterable(deterministicOutputs.values())
            .concatMap(output -> progress.project(
                command.projectId(),
                command.runId(),
                command.rowEvaluationId(),
                output
            ))
            .then();
    }

    private Mono<List<PushSemanticStageReceipt>> execute(
        EvaluationCommand command,
        MaterializedStagePlan materialized
    ) {
        return Flux.range(0, materialized.stagePlan().calls().size())
            .concatMap(index -> attempts.execute(
                command,
                materialized.stagePlan().calls().get(index),
                materialized.batches().get(index)
            ))
            .collectList();
    }

    private Mono<EvaluationResult> result(
        Selection selection,
        StagePlan plan,
        List<PushSemanticStageReceipt> receipts,
        SemanticFamilyStatus materializationFailure,
        Map<com.svedentsov.qa.pushquality.domain
            .PushSemanticOutputContracts.EvaluatorRuleCode,
            ConfigurableEvaluatorTaskOutput> deterministicOutputs,
        SemanticAuthority authority,
        SharedCallPlan sharedPlan
    ) {
        Map<com.svedentsov.qa.pushquality.domain
            .PushSemanticOutputContracts.EvaluatorRuleCode,
            PlannedCall> planned = new LinkedHashMap<>();
        plan.calls().forEach(call -> {
            ConfigurableEvaluatorTaskInput input =
                (ConfigurableEvaluatorTaskInput)
                    call.batchCommand().taskInput();
            input.items().forEach(item -> {
                if (planned.put(item.ruleCode(), call) != null) {
                    throw new IllegalStateException(
                        "Evaluator rule was planned more than once"
                    );
                }
            });
        });
        Map<com.svedentsov.qa.pushquality.domain
            .PushSemanticOutputContracts.EvaluatorRuleCode,
            PushSemanticStageReceipt> receiptsByRule =
            new LinkedHashMap<>();
        Map<com.svedentsov.qa.pushquality.domain
            .PushSemanticOutputContracts.EvaluatorRuleCode,
            Mono<ConfigurableEvaluatorTaskOutput>> validatedByRule =
            new LinkedHashMap<>();
        for (int index = 0;
             index < Math.min(plan.calls().size(), receipts.size());
             index++) {
            ConfigurableEvaluatorTaskInput input = (ConfigurableEvaluatorTaskInput)
                plan.calls().get(index).batchCommand().taskInput();
            PushSemanticStageReceipt receipt = receipts.get(index);
            Mono<Map<com.svedentsov.qa.pushquality.domain
                .PushSemanticOutputContracts.EvaluatorRuleCode,
                ConfigurableEvaluatorTaskOutput>> validated =
                receipt.status() == Status.STORED
                    || receipt.status() == Status.REPLAYED
                    ? validate(input, receipt)
                        .map(output -> sharedPlan.split(input, output))
                        .cache()
                    : null;
            input.items().forEach(item -> {
                receiptsByRule.put(item.ruleCode(), receipt);
                if (validated != null) {
                    validatedByRule.put(
                        item.ruleCode(),
                        validated.map(split -> {
                            ConfigurableEvaluatorTaskOutput output =
                                split.get(item.ruleCode());
                            if (output == null) {
                                throw new IllegalStateException(
                                    "Exact evaluator result is unavailable"
                                );
                            }
                            return output;
                        })
                    );
                }
            });
        }
        List<FamilyExpectation> canonical = selection.expectations().stream()
            .sorted(Comparator.comparing(value ->
                value.family().name()))
            .toList();
        return Flux.fromIterable(canonical)
            .concatMap(expectation -> observation(
                expectation,
                planned,
                receiptsByRule,
                validatedByRule,
                materializationFailure,
                deterministicOutputs,
                sharedPlan
            ))
            .collectList()
            .map(observations -> new EvaluationResult(
                new SemanticEvaluation(
                    authority,
                    observations
                ),
                plan,
                receipts
            ));
    }

    private Mono<SemanticFamilyObservation> observation(
        FamilyExpectation expectation,
        Map<com.svedentsov.qa.pushquality.domain
            .PushSemanticOutputContracts.EvaluatorRuleCode,
            PlannedCall> planned,
        Map<com.svedentsov.qa.pushquality.domain
            .PushSemanticOutputContracts.EvaluatorRuleCode,
            PushSemanticStageReceipt> receiptsByFamily,
        Map<com.svedentsov.qa.pushquality.domain
            .PushSemanticOutputContracts.EvaluatorRuleCode,
            Mono<ConfigurableEvaluatorTaskOutput>> validatedByRule,
        SemanticFamilyStatus materializationFailure,
        Map<com.svedentsov.qa.pushquality.domain
            .PushSemanticOutputContracts.EvaluatorRuleCode,
            ConfigurableEvaluatorTaskOutput> deterministicOutputs,
        SharedCallPlan sharedPlan
    ) {
        if (!expectation.callable()) {
            return Mono.just(incomplete(
                expectation,
                SemanticFamilyStatus.NOT_CALLED
            ));
        }
        return Flux.fromIterable(expectation.ruleCodes())
            .concatMap(ruleCode -> ruleResult(
                ruleCode,
                planned.get(ruleCode),
                receiptsByFamily.get(ruleCode),
                validatedByRule.get(ruleCode),
                materializationFailure,
                deterministicOutputs.get(ruleCode),
                sharedPlan
            ))
            .collectList()
            .map(results -> combine(expectation, results));
    }

    private Mono<RuleResult> ruleResult(
        com.svedentsov.qa.pushquality.domain
            .PushSemanticOutputContracts.EvaluatorRuleCode ruleCode,
        PlannedCall call,
        PushSemanticStageReceipt receipt,
        Mono<ConfigurableEvaluatorTaskOutput> validatedOutput,
        SemanticFamilyStatus materializationFailure,
        ConfigurableEvaluatorTaskOutput deterministicOutput,
        SharedCallPlan sharedPlan
    ) {
        if (deterministicOutput != null) {
            return Mono.just(new RuleResult(
                ruleCode,
                SemanticFamilyStatus.COMPLETED,
                deterministicOutput
            ));
        }
        if (call == null) {
            return Mono.just(new RuleResult(
                ruleCode,
                SemanticFamilyStatus.NOT_CALLED,
                null
            ));
        }
        ConfigurableEvaluatorTaskInput input = sharedPlan.sourceCall(ruleCode);
        if (materializationFailure != null) {
            return Mono.just(failedRuleResult(
                input,
                materializationFailure
            ));
        }
        if (receipt == null) {
            return Mono.just(failedRuleResult(
                input,
                SemanticFamilyStatus.FAILED
            ));
        }
        if (receipt.status() != Status.STORED
            && receipt.status() != Status.REPLAYED) {
            return Mono.just(failedRuleResult(
                input,
                failureStatus(receipt.failureCode())
            ));
        }
        if (validatedOutput == null) {
            return Mono.just(failedRuleResult(
                input,
                SemanticFamilyStatus.INVALID_OUTPUT
            ));
        }
        return validatedOutput
            .map(output -> new RuleResult(
                ruleCode,
                SemanticFamilyStatus.COMPLETED,
                output
            ))
            .onErrorReturn(failedRuleResult(
                input,
                SemanticFamilyStatus.INVALID_OUTPUT
            ));
    }

    private static RuleResult failedRuleResult(
        ConfigurableEvaluatorTaskInput input,
        SemanticFamilyStatus failureStatus
    ) {
        var item = input.items().getFirst();
        FailureAction action = input.runtimeConfiguration().failureAction();
        if (action == FailureAction.MARK_FAILED) {
            return new RuleResult(item.ruleCode(), failureStatus, null);
        }
        EvaluatorOutcome outcome = action == FailureAction.REVIEW
            ? EvaluatorOutcome.REVIEW
            : EvaluatorOutcome.ABSTAIN;
        ConfigurableEvaluatorResult result = new ConfigurableEvaluatorResult(
            item.itemRef(),
            item.contentHash(),
            item.ruleCode(),
            outcome,
            action == FailureAction.REVIEW
                ? EvaluatorReasonCode.MANUAL_REVIEW_REQUIRED
                : null,
            null,
            null,
            action == FailureAction.ABSTAIN
                ? AbstainReason.INSUFFICIENT_CONTEXT
                : null
        );
        return new RuleResult(
            item.ruleCode(),
            SemanticFamilyStatus.COMPLETED,
            new ConfigurableEvaluatorOutput(
                input.runtimeConfiguration().output().schemaVersion(),
                input.evaluatorGroup(),
                input.evaluatorVersion(),
                List.of(result)
            )
        );
    }

    private Mono<ConfigurableEvaluatorTaskOutput> validate(
        ConfigurableEvaluatorTaskInput input,
        PushSemanticStageReceipt receipt
    ) {
        return results.read(
                receipt.access(),
                receipt.stageResultId(),
                receipt.semanticExecutionId(),
                receipt.semanticExecutionId(),
                receipt.outputFingerprint()
            )
            .map(output -> outputs.validate(
                receipt.access(),
                input,
                output
            ))
            .map(grounding::validate)
            .map(grounded -> (ConfigurableEvaluatorTaskOutput)
                grounded.output())
            .map(output -> output instanceof ConfigurableEvaluatorOutput categorical
                ? PushConfigurableEvaluatorResultNormalizer.normalize(
                    input,
                    categorical
                )
                : output);
    }

    private static SemanticFamilyObservation combine(
        FamilyExpectation expectation,
        List<RuleResult> ruleResults
    ) {
        List<ConfigurableEvaluatorTaskOutput> completed = ruleResults.stream()
            .filter(result -> result.status()
                == SemanticFamilyStatus.COMPLETED)
            .map(RuleResult::output)
            .toList();
        if (completed.isEmpty()) {
            return incomplete(
                expectation,
                representativeFailure(ruleResults)
            );
        }
        Map<com.svedentsov.qa.pushquality.domain
            .PushSemanticOutputContracts.EvaluatorRuleCode,
            SemanticFamilyStatus> ruleStatuses = ruleResults.stream()
            .collect(Collectors.toUnmodifiableMap(
                RuleResult::ruleCode,
                RuleResult::status
            ));
        return new SemanticFamilyObservation(
            expectation.family(),
            expectation.ruleCodes(),
            SemanticFamilyStatus.COMPLETED,
            completed,
            ruleStatuses
        );
    }

    private static SemanticFamilyStatus representativeFailure(
        List<RuleResult> results
    ) {
        if (results.stream().anyMatch(result -> result.status()
            == SemanticFamilyStatus.INVALID_OUTPUT)) {
            return SemanticFamilyStatus.INVALID_OUTPUT;
        }
        if (results.stream().anyMatch(result -> result.status()
            == SemanticFamilyStatus.TIMED_OUT)) {
            return SemanticFamilyStatus.TIMED_OUT;
        }
        if (results.stream().anyMatch(result -> result.status()
            == SemanticFamilyStatus.FAILED)) {
            return SemanticFamilyStatus.FAILED;
        }
        return SemanticFamilyStatus.NOT_CALLED;
    }

    private static SemanticFamilyObservation incomplete(
        FamilyExpectation expectation,
        SemanticFamilyStatus status
    ) {
        return new SemanticFamilyObservation(
            expectation.family(),
            expectation.ruleCodes(),
            status,
            null
        );
    }

    private static SemanticFamilyStatus failureStatus(String failureCode) {
        String code = Objects.toString(failureCode, "");
        if (code.contains("TIMEOUT")) {
            return SemanticFamilyStatus.TIMED_OUT;
        }
        if (code.contains("INVALID")
            || code.contains("REJECTED")
            || code.contains("SCHEMA")
            || code.contains("RESULT")) {
            return SemanticFamilyStatus.INVALID_OUTPUT;
        }
        return SemanticFamilyStatus.FAILED;
    }

    private record RuleResult(
        com.svedentsov.qa.pushquality.domain
            .PushSemanticOutputContracts.EvaluatorRuleCode ruleCode,
        SemanticFamilyStatus status,
        ConfigurableEvaluatorTaskOutput output
    ) {

        private RuleResult {
            Objects.requireNonNull(ruleCode, "ruleCode");
            Objects.requireNonNull(status, "status");
            if ((status == SemanticFamilyStatus.COMPLETED) != (output != null)) {
                throw new IllegalArgumentException(
                    "Completed evaluator check requires one output"
                );
            }
        }
    }

    public record EvaluationResult(
        SemanticEvaluation semantic,
        StagePlan plan,
        List<PushSemanticStageReceipt> receipts
    ) {

        public EvaluationResult {
            semantic = Objects.requireNonNull(semantic, "semantic");
            receipts = List.copyOf(receipts);
            if (plan == null && !receipts.isEmpty()) {
                throw new IllegalArgumentException(
                    "Evaluator receipts require a plan"
                );
            }
        }
    }
}
