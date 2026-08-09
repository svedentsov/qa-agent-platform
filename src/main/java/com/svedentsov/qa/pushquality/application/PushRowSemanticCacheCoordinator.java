package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushEvidenceGroundingValidator.GroundedOutput;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.EvaluationCommand;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.StageReceipt;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialResultValidator.GroundedInitialStage;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialResultValidator.ValidatedInitialStages;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticRemediationResultValidator
        .GroundedRemediationStage;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticRemediationResultValidator
        .ValidatedRemediationStages;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticVerificationResultValidator
        .GroundedVerificationStage;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticVerificationResultValidator
        .ValidatedVerificationStages;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts
        .FullEvaluationFingerprint;
import com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts
        .SemanticTerminalOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimExtractOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .FindingVerifyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRelationOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationPlanOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneSafetyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .FindingVerifyTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .RemediationTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorTaskInput;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Admits task outputs only after the complete backend trust path succeeds.
 */
@Component
public final class PushRowSemanticCacheCoordinator {

    private final PushSemanticCacheService cache;
    private final PushSemanticEvaluationFingerprintFactory fingerprints;

    public PushRowSemanticCacheCoordinator(
            PushSemanticCacheService cache,
            PushSemanticEvaluationFingerprintFactory fingerprints
    ) {
        this.cache = Objects.requireNonNull(cache, "cache");
        this.fingerprints = Objects.requireNonNull(
                fingerprints,
                "fingerprints"
        );
    }

    public CacheCompletion admitCompleted(
            EvaluationCommand command,
            ValidatedInitialStages initial,
            ValidatedVerificationStages verification,
            ValidatedRemediationStages remediation
    ) {
        EvaluationCommand requiredCommand = Objects.requireNonNull(
                command,
                "command"
        );
        List<ValidatedStage> stages = new ArrayList<>();
        for (GroundedInitialStage stage :
                Objects.requireNonNull(initial, "initial").stages()) {
            stages.add(new ValidatedStage(
                    stage.receipt(),
                    stage.grounded()
            ));
        }
        for (GroundedVerificationStage stage :
                Objects.requireNonNull(
                        verification,
                        "verification"
                ).stages()) {
            stages.add(new ValidatedStage(
                    stage.receipt(),
                    stage.grounded()
            ));
        }
        for (GroundedRemediationStage stage :
                Objects.requireNonNull(
                        remediation,
                        "remediation"
                ).stages()) {
            stages.add(new ValidatedStage(
                    stage.receipt(),
                    stage.grounded()
            ));
        }
        if (stages.isEmpty()) {
            // A plan may intentionally contain only configurable evaluators.
            // That lane has no cache-admission policy;
            // it must complete as a cache miss rather than look like a
            // malformed legacy three-analyzer execution.
            return new CacheCompletion(
                    requiredCommand.semanticCachePolicy()
                            == SemanticCachePolicy.BYPASS
                            ? CacheStatus.BYPASSED
                            : CacheStatus.MISS,
                    0,
                    0
            );
        }

        int admitted = 0;
        boolean everyStageReused = true;
        for (ValidatedStage stage : stages) {
            StageReceipt receipt = stage.receipt();
            GroundedOutput grounded = stage.grounded();
            SemanticTaskInput input = grounded.validated().input();
            PushSemanticTaskOutput output =
                    grounded.validated().output();
            FullEvaluationFingerprint fingerprint =
                    fingerprints.create(receipt.access(), input);
            if (!fingerprint.digest().equals(
                    receipt.evaluationFingerprint()
            )
                    || !receipt.outputFingerprint().equals(
                    PushSemanticOutputFingerprint.digest(output)
            )) {
                throw new IllegalArgumentException(
                        "semantic cache validation binding is invalid"
                );
            }
            everyStageReused &= receipt.cacheStatus()
                    == CacheStatus.REUSED;
            if (input instanceof ConfigurableEvaluatorTaskInput) {
                // A configurable evaluator result has no generic cache
                // admission contract. Keep evaluation valid, but deny cache
                // admission until that policy is independently versioned.
                everyStageReused = false;
                continue;
            }
            String expectedReference = expectedReference(input);
            UUID sourceExecution = receipt.cacheStatus()
                    == CacheStatus.REUSED
                    ? receipt.cacheSourceExecutionId()
                    : receipt.semanticExecutionId();
            UUID sourceAttempt = receipt.cacheStatus()
                    == CacheStatus.REUSED
                    ? receipt.cacheSourceStageAttemptId()
                    : receipt.semanticExecutionId();
            PushSemanticValidationReceipt validation =
                    new PushSemanticValidationReceipt(
                            fingerprint.digest(),
                            receipt.access().taskInputFingerprint(),
                            receipt.outputFingerprint(),
                            sourceExecution,
                            sourceAttempt,
                            receipt.sourceSecuredRequestDigest(),
                            receipt.providerOutputDigest(),
                            receipt.providerReasoningDiscarded(),
                            terminalOutcome(output),
                            List.of(expectedReference),
                            List.of(expectedReference),
                            true,
                            true,
                            true,
                            true,
                            true,
                            true,
                            true,
                            true,
                            true
                    );
            PushSemanticCacheService.CacheAdmission admission =
                    cache.admit(
                            requiredCommand.semanticCachePolicy(),
                            fingerprint,
                            output,
                            validation,
                            requiredCommand.retentionDeadline()
                    );
            if (admission.status()
                    == PushSemanticCacheService.AdmissionStatus.STORED
                    || admission.status()
                    == PushSemanticCacheService.AdmissionStatus
                    .ALREADY_PRESENT) {
                admitted++;
            }
        }
        CacheStatus status =
                requiredCommand.semanticCachePolicy()
                        == SemanticCachePolicy.BYPASS
                        ? CacheStatus.BYPASSED
                        : everyStageReused
                        ? CacheStatus.REUSED
                        : CacheStatus.MISS;
        return new CacheCompletion(status, stages.size(), admitted);
    }

    private static String expectedReference(SemanticTaskInput input) {
        return switch (input) {
            case ContentTaskInput content -> {
                if (content.items().size() != 1) {
                    throw new IllegalArgumentException(
                            "row semantic cache requires one item"
                    );
                }
                yield content.items().getFirst().itemRef();
            }
            case ConfigurableEvaluatorTaskInput ignored -> throw new IllegalArgumentException(
                    "Configurable evaluator cache admission is not supported"
            );
            case FindingVerifyTaskInput verification ->
                    verification.candidate().candidateRef();
            case RemediationTaskInput remediation ->
                    remediation.validatedFinding().candidateRef();
        };
    }

    private static SemanticTerminalOutcome terminalOutcome(
            PushSemanticTaskOutput output
    ) {
        List<ItemResultStatus> statuses = switch (output) {
            case ClaimExtractOutput value -> value.results().stream()
                    .map(result -> result.status())
                    .toList();
            case LanguageRelationOutput value -> value.results().stream()
                    .map(result -> result.status())
                    .toList();
            case ToneSafetyOutput value -> value.results().stream()
                    .map(result -> result.status())
                    .toList();
            case ConfigurableEvaluatorOutput ignored ->
                    throw new IllegalArgumentException(
                            "Configurable evaluator cache outcome is undefined"
                    );
            case FindingVerifyOutput value -> List.of(value.status());
            case RemediationPlanOutput value -> value.results().stream()
                    .map(result -> result.status())
                    .toList();
        };
        if (statuses.size() != 1
                || statuses.getFirst() == ItemResultStatus.ABSTAIN) {
            throw new IllegalArgumentException(
                    "non-terminal semantic output cannot enter cache"
            );
        }
        return statuses.getFirst() == ItemResultStatus.NO_FINDINGS
                ? SemanticTerminalOutcome.NO_FINDINGS
                : SemanticTerminalOutcome.COMPLETED;
    }

    private record ValidatedStage(
            StageReceipt receipt,
            GroundedOutput grounded
    ) {

        private ValidatedStage {
            Objects.requireNonNull(receipt, "receipt");
            Objects.requireNonNull(grounded, "grounded");
        }
    }

    public record CacheCompletion(
            CacheStatus cacheStatus,
            int validatedStageCount,
            int admittedStageCount
    ) {

        public CacheCompletion {
            Objects.requireNonNull(cacheStatus, "cacheStatus");
            if (validatedStageCount < 0
                    || admittedStageCount < 0
                    || admittedStageCount > validatedStageCount) {
                throw new IllegalArgumentException(
                        "semantic cache completion counters are invalid"
                );
            }
        }
    }
}
