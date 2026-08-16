package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorExecutionContext.EvaluationCommand;
import com.svedentsov.qa.pushquality.application.PushSemanticStageReceipt.Status;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner.MaterializedStagePlan;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner.PlannedCall;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner.StagePlan;
import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorSelector.FamilyExpectation;
import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorSelector.Selection;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreResult;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.ArrayList;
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

    private static final Logger LOGGER = LoggerFactory.getLogger(
        PushConfigurableEvaluatorExecutionService.class
    );

    private final PushSemanticStagePlanner planner;
    private final PushSemanticStageAttemptExecutor attempts;
    private final PushSemanticStageResultReadPort results;
    private final PushSemanticOutputValidator outputs;
    private final PushEvidenceGroundingValidator grounding;
    private final PushConfigurableEvaluatorDeterministicEngine deterministic;
    private final Clock clock;

    @Autowired
    public PushConfigurableEvaluatorExecutionService(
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
        StagePlan plan = planner.planConfigurableEvaluatorStages(
            PushConfigurableEvaluatorExecutionContext.planningContext(
                evaluation
            ),
            evaluation.item(),
            modelCalls,
            requiredBudget,
            clock.instant()
        );
        if (plan.calls().isEmpty()) {
            return result(
                selected,
                plan,
                List.of(),
                null,
                deterministicOutputs,
                exactAuthority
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
                exactAuthority
            )))
            .onErrorResume(error -> {
                LOGGER.warn(
                    "Configurable evaluator execution failed",
                    error
                );
                return result(
                    selected,
                    plan,
                    List.of(),
                    SemanticFamilyStatus.FAILED,
                    deterministicOutputs,
                    exactAuthority
                );
            });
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
        SemanticAuthority authority
    ) {
        Map<com.svedentsov.qa.pushquality.domain
            .PushSemanticOutputContracts.EvaluatorRuleCode,
            PlannedCall> planned = new LinkedHashMap<>();
        plan.calls().forEach(call -> planned.put(
            ((ConfigurableEvaluatorTaskInput) call.batchCommand().taskInput())
                .items().getFirst().ruleCode(),
            call
        ));
        Map<com.svedentsov.qa.pushquality.domain
            .PushSemanticOutputContracts.EvaluatorRuleCode,
            PushSemanticStageReceipt> receiptsByRule =
            new LinkedHashMap<>();
        for (int index = 0;
             index < Math.min(plan.calls().size(), receipts.size());
             index++) {
            ConfigurableEvaluatorTaskInput input = (ConfigurableEvaluatorTaskInput)
                plan.calls().get(index).batchCommand().taskInput();
            receiptsByRule.put(
                input.items().getFirst().ruleCode(),
                receipts.get(index)
            );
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
                materializationFailure,
                deterministicOutputs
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
        SemanticFamilyStatus materializationFailure,
        Map<com.svedentsov.qa.pushquality.domain
            .PushSemanticOutputContracts.EvaluatorRuleCode,
            ConfigurableEvaluatorTaskOutput> deterministicOutputs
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
                materializationFailure,
                deterministicOutputs.get(ruleCode)
            ))
            .collectList()
            .map(results -> combine(expectation, results));
    }

    private Mono<RuleResult> ruleResult(
        com.svedentsov.qa.pushquality.domain
            .PushSemanticOutputContracts.EvaluatorRuleCode ruleCode,
        PlannedCall call,
        PushSemanticStageReceipt receipt,
        SemanticFamilyStatus materializationFailure,
        ConfigurableEvaluatorTaskOutput deterministicOutput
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
        ConfigurableEvaluatorTaskInput input = (ConfigurableEvaluatorTaskInput)
            call.batchCommand().taskInput();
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
        return validate(input, receipt)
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
                grounded.validated().output())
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
        ConfigurableEvaluatorTaskOutput first = completed.getFirst();
        ConfigurableEvaluatorTaskOutput combined;
        if (first instanceof ConfigurableEvaluatorOutput) {
            List<com.svedentsov.qa.pushquality.domain
                .PushSemanticOutputContracts.ConfigurableEvaluatorResult>
                combinedResults = new ArrayList<>();
            completed.forEach(output -> {
                if (!(output instanceof ConfigurableEvaluatorOutput categorical)) {
                    throw new IllegalArgumentException(
                        "Evaluator family cannot mix output contracts"
                    );
                }
                combinedResults.addAll(categorical.results());
            });
            combined = new ConfigurableEvaluatorOutput(
                first.schemaVersion(),
                expectation.family(),
                first.evaluatorVersion(),
                combinedResults
            );
        } else if (first instanceof ConfigurableEvaluatorScoreOutput) {
            List<ConfigurableEvaluatorScoreResult> combinedResults =
                new ArrayList<>();
            completed.forEach(output -> {
                if (!(output instanceof ConfigurableEvaluatorScoreOutput numeric)) {
                    throw new IllegalArgumentException(
                        "Evaluator family cannot mix output contracts"
                    );
                }
                combinedResults.addAll(numeric.results());
            });
            combined = new ConfigurableEvaluatorScoreOutput(
                first.schemaVersion(),
                expectation.family(),
                first.evaluatorVersion(),
                combinedResults
            );
        } else {
            throw new IllegalArgumentException(
                "Unsupported configurable evaluator output contract"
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
            combined,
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
