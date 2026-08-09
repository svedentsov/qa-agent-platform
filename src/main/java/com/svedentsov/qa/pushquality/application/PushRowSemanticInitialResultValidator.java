package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushEvidenceGroundingValidator.GroundedOutput;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.EvaluationCommand;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.Outcome;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.OutcomeState;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.StageReceipt;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.StageStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Backend trust boundary that re-opens initial private stage outputs and
 * applies exact reference validation plus Unicode evidence grounding.
 *
 * <p>The result remains untrusted candidate material. This component grants
 * no finding-write authority and performs no reduction.</p>
 */
@Component
public final class PushRowSemanticInitialResultValidator {

    private static final List<SemanticTaskType> INITIAL_ORDER = List.of(
            SemanticTaskType.CLAIM_EXTRACT,
            SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
            SemanticTaskType.TONE_SAFETY_CLASSIFY
    );

    private final PushSemanticStageResultReadPort results;
    private final PushSemanticOutputValidator outputValidator;
    private final PushEvidenceGroundingValidator evidenceValidator;

    public PushRowSemanticInitialResultValidator(
            PushSemanticStageResultReadPort results,
            PushSemanticOutputValidator outputValidator,
            PushEvidenceGroundingValidator evidenceValidator
    ) {
        this.results = Objects.requireNonNull(results, "results");
        this.outputValidator = Objects.requireNonNull(
                outputValidator,
                "outputValidator"
        );
        this.evidenceValidator = Objects.requireNonNull(
                evidenceValidator,
                "evidenceValidator"
        );
    }

    public Mono<ValidatedInitialStages> validate(
            EvaluationCommand command,
            Outcome outcome
    ) {
        EvaluationCommand requiredCommand = Objects.requireNonNull(
                command,
                "command"
        );
        Outcome requiredOutcome = Objects.requireNonNull(
                outcome,
                "outcome"
        );
        List<SemanticTaskType> expected = expectedInitialTasks(
                requiredCommand
        );
        List<StageReceipt> receipts = requireExactOutcome(
                requiredCommand,
                requiredOutcome,
                expected
        );
        return Flux.range(0, expected.size())
                .concatMap(index -> validateStage(
                        requiredCommand,
                        receipts.get(index),
                        expected.get(index)
                ))
                .collectList()
                .map(validated -> new ValidatedInitialStages(
                        validated,
                        expected
                ));
    }

    private Mono<GroundedInitialStage> validateStage(
            EvaluationCommand command,
            StageReceipt receipt,
            SemanticTaskType expectedTask
    ) {
        if (receipt.taskType() != expectedTask
                || receipt.status() != StageStatus.STORED) {
            return Mono.error(rejected());
        }
        ContentTaskInput input = new ContentTaskInput(
                expectedTask,
                List.of(command.item())
        );
        return results.read(
                        receipt.access(),
                        receipt.stageResultId(),
                        receipt.semanticExecutionId(),
                        receipt.semanticExecutionId(),
                        receipt.outputFingerprint()
                )
                .map(output -> outputValidator.validate(
                        receipt.access(),
                        input,
                        output
                ))
                .map(evidenceValidator::validate)
                .map(grounded -> new GroundedInitialStage(
                        receipt,
                        grounded
                ));
    }

    private static List<StageReceipt> requireExactOutcome(
            EvaluationCommand command,
            Outcome outcome,
            List<SemanticTaskType> expected
    ) {
        List<StageReceipt> receipts = outcome.provenance().stages();
        if (outcome.state() != OutcomeState.UNTRUSTED_CANDIDATES_READY
                || !outcome.projectId().equals(command.projectId())
                || !outcome.runId().equals(command.runId())
                || !outcome.rowEvaluationId().equals(
                command.rowEvaluationId()
        )
                || !outcome.itemRef().equals(command.item().itemRef())
                || !outcome.contentHash().equals(
                command.item().contentHash()
        )
                || outcome.acceptedFindingCount() != 0
                || !outcome.freshVerificationRequired()
                || !outcome.reviewRequired()
                || outcome.failureCode() != null
                || outcome.retryable()
                || receipts.size() != expected.size()) {
            throw rejected();
        }
        for (int index = 0; index < expected.size(); index++) {
            StageReceipt receipt = receipts.get(index);
            PushSemanticBatchAccess access = receipt.access();
            if (receipt.taskType() != expected.get(index)
                    || receipt.status() != StageStatus.STORED
                    || !access.projectId().equals(command.projectId())
                    || !access.runId().equals(command.runId())
                    || access.evaluationSubjectType()
                    != command.evaluationSubjectType()
                    || !access.evaluationSubjectId().equals(
                    command.evaluationSubjectId()
            )
                    || access.taskType() != receipt.taskType()
                    || !access.configFingerprint().equals(
                    command.configFingerprint()
            )
                    || !access.versions().equals(
                    command.taskVersions().get(receipt.taskType())
            )
                    || !access.retentionDeadline().equals(
                    command.retentionDeadline()
            )) {
                throw rejected();
            }
        }
        return receipts;
    }

    /**
     * A evaluator publication may select only a subset of the generic analyzer
     * tasks. The exact frozen plan, rather than the old fixed-three order,
     * is the only authority for which private outputs this validator accepts.
     */
    static List<SemanticTaskType> expectedInitialTasks(
            EvaluationCommand command
    ) {
        List<SemanticTaskType> expected = Objects.requireNonNull(
                        command,
                        "command"
                ).executionPlan()
                .taskTypes().stream()
                .filter(task -> task
                        != SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE)
                .filter(task -> task != SemanticTaskType.FINDING_VERIFY)
                .filter(task -> task != SemanticTaskType.REMEDIATION_PLAN)
                .toList();
        if (expected.stream().anyMatch(task -> !INITIAL_ORDER.contains(task))
                || Set.copyOf(expected).size() != expected.size()) {
            throw rejected();
        }
        return expected;
    }

    private static IllegalArgumentException rejected() {
        return new IllegalArgumentException(
                "initial semantic stage result binding mismatch"
        );
    }

    public static final class ValidatedInitialStages {

        private final Map<SemanticTaskType, GroundedInitialStage> stages;
        private final List<SemanticTaskType> expectedOrder;

        ValidatedInitialStages(
                List<GroundedInitialStage> validated
        ) {
            this(validated, INITIAL_ORDER);
        }

        ValidatedInitialStages(
                List<GroundedInitialStage> validated,
                List<SemanticTaskType> expectedOrder
        ) {
            this.expectedOrder = List.copyOf(Objects.requireNonNull(
                    expectedOrder,
                    "expectedOrder"
            ));
            if (this.expectedOrder.stream().anyMatch(task ->
                    !INITIAL_ORDER.contains(task))
                    || Set.copyOf(this.expectedOrder).size()
                    != this.expectedOrder.size()) {
                throw rejected();
            }
            EnumMap<SemanticTaskType, GroundedInitialStage> indexed =
                    new EnumMap<>(SemanticTaskType.class);
            for (GroundedInitialStage stage : validated) {
                if (indexed.put(
                        stage.receipt().taskType(),
                        stage
                ) != null) {
                    throw rejected();
                }
            }
            if (!indexed.keySet().equals(
                    Set.copyOf(this.expectedOrder)
            )) {
                throw rejected();
            }
            this.stages = Map.copyOf(indexed);
        }

        public GroundedInitialStage require(SemanticTaskType taskType) {
            GroundedInitialStage stage = stages.get(
                    Objects.requireNonNull(taskType, "taskType")
            );
            if (stage == null) {
                throw rejected();
            }
            return stage;
        }

        public boolean contains(SemanticTaskType taskType) {
            return stages.containsKey(Objects.requireNonNull(
                    taskType,
                    "taskType"
            ));
        }

        public List<GroundedInitialStage> stages() {
            return expectedOrder.stream().map(this::require).toList();
        }

        @Override
        public String toString() {
            return "ValidatedInitialStages[taskTypes="
                    + stages.keySet()
                    + ", privateOutputs=[REDACTED]]";
        }
    }

    public record GroundedInitialStage(
            StageReceipt receipt,
            GroundedOutput grounded
    ) {

        public GroundedInitialStage {
            Objects.requireNonNull(receipt, "receipt");
            Objects.requireNonNull(grounded, "grounded");
        }

        @Override
        public String toString() {
            return "GroundedInitialStage[semanticExecutionId="
                    + receipt.semanticExecutionId()
                    + ", semanticBatchId="
                    + receipt.semanticBatchId()
                    + ", taskType=" + receipt.taskType()
                    + ", privateOutput=[REDACTED]]";
        }
    }
}
