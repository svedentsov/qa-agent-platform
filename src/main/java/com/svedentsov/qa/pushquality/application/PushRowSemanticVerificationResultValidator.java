package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushEvidenceGroundingValidator.GroundedOutput;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.EvaluationCommand;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.StageReceipt;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.StageStatus;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.VerificationOutcome;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.VerificationOutcomeState;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .FindingVerifyTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .VerificationCandidate;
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
 * Re-opens fresh verifier outputs through the exact private-result capability
 * and turns them into grounded, reducer-consumable receipts.
 */
@Component
public final class PushRowSemanticVerificationResultValidator {

    private final PushSemanticStageResultReadPort results;
    private final PushSemanticOutputValidator outputValidator;
    private final PushEvidenceGroundingValidator evidenceValidator;

    public PushRowSemanticVerificationResultValidator(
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

    public Mono<ValidatedVerificationStages> validate(
            EvaluationCommand command,
            List<VerificationCandidate> candidates,
            VerificationOutcome outcome
    ) {
        EvaluationCommand requiredCommand = Objects.requireNonNull(
                command,
                "command"
        );
        List<VerificationCandidate> canonical =
                canonicalCandidates(candidates);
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
                .map(ValidatedVerificationStages::new);
    }

    private Mono<GroundedVerificationStage> validateStage(
            EvaluationCommand command,
            VerificationCandidate candidate,
            StageReceipt receipt
    ) {
        FindingVerifyTaskInput input = new FindingVerifyTaskInput(
                command.item(),
                candidate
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
                .map(grounded -> new GroundedVerificationStage(
                        candidate,
                        receipt,
                        grounded
                ));
    }

    private static List<StageReceipt> requireExactOutcome(
            EvaluationCommand command,
            List<VerificationCandidate> candidates,
            VerificationOutcome outcome
    ) {
        List<String> candidateRefs = candidates.stream()
                .map(VerificationCandidate::candidateRef)
                .toList();
        List<StageReceipt> receipts = outcome.provenance().stages();
        if (outcome.state()
                != VerificationOutcomeState.VERIFIED_OUTPUTS_READY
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
                || receipts.size() != candidates.size()) {
            throw rejected();
        }
        for (int index = 0; index < candidates.size(); index++) {
            VerificationCandidate candidate = candidates.get(index);
            StageReceipt receipt = receipts.get(index);
            PushSemanticBatchAccess access = receipt.access();
            if (receipt.taskType() != SemanticTaskType.FINDING_VERIFY
                    || receipt.status() != StageStatus.STORED
                    || !access.projectId().equals(command.projectId())
                    || !access.runId().equals(command.runId())
                    || access.evaluationSubjectType()
                    != command.evaluationSubjectType()
                    || !access.evaluationSubjectId().equals(
                    command.evaluationSubjectId()
            )
                    || access.taskType()
                    != SemanticTaskType.FINDING_VERIFY
                    || !access.configFingerprint().equals(
                    command.configFingerprint()
            )
                    || !access.versions().equals(
                    command.taskVersions().get(
                            SemanticTaskType.FINDING_VERIFY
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

    private static List<VerificationCandidate> canonicalCandidates(
            List<VerificationCandidate> candidates
    ) {
        List<VerificationCandidate> canonical = List.copyOf(
                        Objects.requireNonNull(candidates, "candidates")
                ).stream()
                .sorted(Comparator.comparing(
                        VerificationCandidate::candidateRef
                ))
                .toList();
        if (canonical.stream().anyMatch(Objects::isNull)
                || canonical.stream()
                .map(VerificationCandidate::candidateRef)
                .distinct()
                .count() != canonical.size()) {
            throw rejected();
        }
        return canonical;
    }

    private static IllegalArgumentException rejected() {
        return new IllegalArgumentException(
                "verification semantic stage result binding mismatch"
        );
    }

    public static final class ValidatedVerificationStages {

        private final Map<String, GroundedVerificationStage> stages;

        ValidatedVerificationStages(
                List<GroundedVerificationStage> validated
        ) {
            Map<String, GroundedVerificationStage> indexed =
                    new LinkedHashMap<>();
            for (GroundedVerificationStage stage : validated) {
                if (indexed.put(
                        stage.candidate().candidateRef(),
                        stage
                ) != null) {
                    throw rejected();
                }
            }
            this.stages = Map.copyOf(indexed);
        }

        public GroundedVerificationStage require(String candidateRef) {
            GroundedVerificationStage stage = stages.get(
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

        public List<GroundedVerificationStage> stages() {
            return stages.values().stream()
                    .sorted(Comparator.comparing(stage ->
                            stage.candidate().candidateRef()))
                    .toList();
        }

        @Override
        public String toString() {
            return "ValidatedVerificationStages[candidateRefs="
                    + stages.keySet()
                    + ", privateOutputs=[REDACTED]]";
        }
    }

    public record GroundedVerificationStage(
            VerificationCandidate candidate,
            StageReceipt receipt,
            GroundedOutput grounded
    ) {

        public GroundedVerificationStage {
            Objects.requireNonNull(candidate, "candidate");
            Objects.requireNonNull(receipt, "receipt");
            Objects.requireNonNull(grounded, "grounded");
        }

        @Override
        public String toString() {
            return "GroundedVerificationStage[candidateRef="
                    + candidate.candidateRef()
                    + ", semanticExecutionId="
                    + receipt.semanticExecutionId()
                    + ", semanticBatchId="
                    + receipt.semanticBatchId()
                    + ", privateOutput=[REDACTED]]";
        }
    }
}
