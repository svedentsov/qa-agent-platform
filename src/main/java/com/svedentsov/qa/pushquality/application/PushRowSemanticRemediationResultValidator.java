package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushEvidenceGroundingValidator.GroundedOutput;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.EvaluationCommand;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.RemediationOutcome;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService
        .RemediationOutcomeState;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.StageReceipt;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.StageStatus;
import com.svedentsov.qa.pushquality.application
        .PushSemanticResultReducer.AcceptedCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .RemediationTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Exact private-result validation boundary for remediation stage outputs.
 */
@Component
public final class PushRowSemanticRemediationResultValidator {

    private final PushSemanticStageResultReadPort results;
    private final PushSemanticOutputValidator outputValidator;
    private final PushEvidenceGroundingValidator evidenceValidator;

    public PushRowSemanticRemediationResultValidator(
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

    public Mono<ValidatedRemediationStages> validate(
            EvaluationCommand command,
            List<AcceptedCandidate> acceptedCandidates,
            RemediationOutcome outcome
    ) {
        EvaluationCommand requiredCommand = Objects.requireNonNull(
                command,
                "command"
        );
        List<AcceptedCandidate> canonical =
                canonicalAccepted(acceptedCandidates);
        List<StageReceipt> receipts = requireExactOutcome(
                requiredCommand,
                canonical,
                Objects.requireNonNull(outcome, "outcome")
        );
        return Flux.range(0, canonical.size())
                .concatMap(index -> validateStage(
                        requiredCommand,
                        canonical.get(index),
                        receipts.get(index)
                ))
                .collectList()
                .map(ValidatedRemediationStages::new);
    }

    private Mono<GroundedRemediationStage> validateStage(
            EvaluationCommand command,
            AcceptedCandidate accepted,
            StageReceipt receipt
    ) {
        RemediationTaskInput input = new RemediationTaskInput(
                command.item(),
                accepted.validatedFinding()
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
                .map(grounded -> new GroundedRemediationStage(
                        accepted,
                        receipt,
                        grounded
                ));
    }

    private static List<StageReceipt> requireExactOutcome(
            EvaluationCommand command,
            List<AcceptedCandidate> accepted,
            RemediationOutcome outcome
    ) {
        List<String> candidateRefs = accepted.stream()
                .map(AcceptedCandidate::candidateRef)
                .toList();
        List<StageReceipt> receipts = outcome.provenance().stages();
        if (outcome.state()
                != RemediationOutcomeState.REMEDIATION_OUTPUTS_READY
                || !outcome.projectId().equals(command.projectId())
                || !outcome.runId().equals(command.runId())
                || !outcome.rowEvaluationId().equals(
                command.rowEvaluationId()
        )
                || !outcome.itemRef().equals(command.item().itemRef())
                || !outcome.contentHash().equals(
                command.item().contentHash()
        )
                || !outcome.candidateRefs().equals(candidateRefs)
                || outcome.failureCode() != null
                || outcome.retryable()
                || receipts.size() != accepted.size()) {
            throw rejected();
        }
        for (int index = 0; index < accepted.size(); index++) {
            AcceptedCandidate candidate = accepted.get(index);
            StageReceipt receipt = receipts.get(index);
            PushSemanticBatchAccess access = receipt.access();
            if (receipt.taskType() != SemanticTaskType.REMEDIATION_PLAN
                    || receipt.status() != StageStatus.STORED
                    || !access.projectId().equals(command.projectId())
                    || !access.runId().equals(command.runId())
                    || access.evaluationSubjectType()
                    != command.evaluationSubjectType()
                    || !access.evaluationSubjectId().equals(
                    command.evaluationSubjectId()
            )
                    || access.taskType()
                    != SemanticTaskType.REMEDIATION_PLAN
                    || !access.configFingerprint().equals(
                    command.configFingerprint()
            )
                    || !access.versions().equals(
                    command.taskVersions().get(
                            SemanticTaskType.REMEDIATION_PLAN
                    )
            )
                    || !access.retentionDeadline().equals(
                    command.retentionDeadline()
            )
                    || access.expectedReferences().size() != 1
                    || !access.expectedReferences().getFirst()
                    .itemRef().equals(command.item().itemRef())
                    || !access.expectedReferences().getFirst()
                    .contentHash().equals(command.item().contentHash())
                    || !candidate.candidateRef().equals(
                    access.expectedReferences().getFirst().candidateRef()
            )) {
                throw rejected();
            }
        }
        return receipts;
    }

    private static List<AcceptedCandidate> canonicalAccepted(
            List<AcceptedCandidate> accepted
    ) {
        List<AcceptedCandidate> canonical = List.copyOf(
                        Objects.requireNonNull(accepted, "accepted")
                ).stream()
                .sorted(Comparator.comparing(
                        AcceptedCandidate::candidateRef
                ))
                .toList();
        if (canonical.stream()
                .map(AcceptedCandidate::candidateRef)
                .distinct()
                .count() != canonical.size()) {
            throw rejected();
        }
        return canonical;
    }

    private static IllegalArgumentException rejected() {
        return new IllegalArgumentException(
                "remediation semantic stage result binding mismatch"
        );
    }

    public static final class ValidatedRemediationStages {

        private final Map<String, GroundedRemediationStage> stages;

        ValidatedRemediationStages(
                List<GroundedRemediationStage> validated
        ) {
            Map<String, GroundedRemediationStage> indexed =
                    new LinkedHashMap<>();
            for (GroundedRemediationStage stage : validated) {
                if (indexed.put(
                        stage.accepted().candidateRef(),
                        stage
                ) != null) {
                    throw rejected();
                }
            }
            this.stages = Map.copyOf(indexed);
        }

        public GroundedRemediationStage require(
                String candidateRef
        ) {
            GroundedRemediationStage stage = stages.get(
                    Objects.requireNonNull(
                            candidateRef,
                            "candidateRef"
                    )
            );
            if (stage == null) {
                throw rejected();
            }
            return stage;
        }

        public List<GroundedRemediationStage> stages() {
            return stages.values().stream()
                    .sorted(Comparator.comparing(stage ->
                            stage.accepted().candidateRef()))
                    .toList();
        }

        @Override
        public String toString() {
            return "ValidatedRemediationStages[candidateRefs="
                    + stages.keySet()
                    + ", privateOutputs=[REDACTED]]";
        }
    }

    public record GroundedRemediationStage(
            AcceptedCandidate accepted,
            StageReceipt receipt,
            GroundedOutput grounded
    ) {

        public GroundedRemediationStage {
            Objects.requireNonNull(accepted, "accepted");
            Objects.requireNonNull(receipt, "receipt");
            Objects.requireNonNull(grounded, "grounded");
        }

        @Override
        public String toString() {
            return "GroundedRemediationStage[candidateRef="
                    + accepted.candidateRef()
                    + ", semanticExecutionId="
                    + receipt.semanticExecutionId()
                    + ", semanticBatchId="
                    + receipt.semanticBatchId()
                    + ", privateOutput=[REDACTED]]";
        }
    }
}
