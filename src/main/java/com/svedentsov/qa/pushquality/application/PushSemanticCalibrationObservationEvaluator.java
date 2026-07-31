package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationCorpus.CalibrationCase;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.CalibrationObservation;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationProviderExecutor.AttemptFailure;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationProviderExecutor.SuccessfulAttempt;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationScheduler.WorkUnit;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ClaimCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ClaimExtractOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ClaimItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.FindingVerifyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.LanguageDimensionSignal;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.LanguageItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.LanguageRelationOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.LanguageRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.RemediationPlanOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ToneCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ToneCategory;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ToneItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ToneSafetyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.VerificationDecision;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.FindingVerifyTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.VerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Projects validated task-specific outputs into bounded calibration observations. */
@Component
public final class PushSemanticCalibrationObservationEvaluator {

    List<CalibrationObservation> project(
            WorkUnit unit,
            SuccessfulAttempt success,
            boolean firstAttemptSchemaValid,
            String firstAttemptFailureCode,
            boolean timeout,
            boolean runtimeUnavailable,
            boolean terminalInvalid
    ) {
        int size = unit.cases().size();
        List<CalibrationObservation> values = new ArrayList<>(size);
        for (int index = 0; index < size; index++) {
            CalibrationCase calibrationCase = unit.cases().get(index);
            int inputTokens = share(success.inputTokens(), size, index);
            int outputTokens = share(success.outputTokens(), size, index);
            values.add(observation(
                    unit,
                    calibrationCase,
                    success.output(),
                    firstAttemptSchemaValid,
                    firstAttemptFailureCode,
                    timeout,
                    runtimeUnavailable,
                    terminalInvalid,
                    inputTokens,
                    outputTokens,
                    success.latencyMillis()
            ));
        }
        return List.copyOf(values);
    }

    private CalibrationObservation observation(
            WorkUnit unit,
            CalibrationCase calibrationCase,
            PushSemanticTaskOutput output,
            boolean firstAttemptSchemaValid,
            String firstAttemptFailureCode,
            boolean timeout,
            boolean runtimeUnavailable,
            boolean terminalInvalid,
            int inputTokens,
            int outputTokens,
            long latencyMillis
    ) {
        return switch (output) {
            case ClaimExtractOutput claims -> {
                ClaimItemResult result = claims.results().stream()
                        .filter(value -> value.itemRef().equals(
                                calibrationCase.caseId()
                        ))
                        .findFirst()
                        .orElseThrow();
                yield baseObservation(
                        calibrationCase,
                        unit.repeatNumber(),
                        firstAttemptSchemaValid,
                        firstAttemptFailureCode,
                        timeout,
                        result.status(),
                        result.claimCandidates().stream()
                                .map(value -> value.claimType().name())
                                .collect(java.util.stream.Collectors
                                        .toUnmodifiableSet()),
                        Set.of(),
                        Set.of(),
                        result.claimCandidates().stream()
                                .map(ClaimCandidate::evidence)
                                .findFirst()
                                .orElse(null),
                        null,
                        null,
                        null,
                        List.of(),
                        false,
                        terminalInvalid,
                        runtimeUnavailable,
                        inputTokens,
                        outputTokens,
                        latencyMillis
                );
            }
            case LanguageRelationOutput language -> {
                LanguageItemResult result = language.results().stream()
                        .filter(value -> value.itemRef().equals(
                                calibrationCase.caseId()
                        ))
                        .findFirst()
                        .orElseThrow();
                yield baseObservation(
                        calibrationCase,
                        unit.repeatNumber(),
                        firstAttemptSchemaValid,
                        firstAttemptFailureCode,
                        timeout,
                        result.status(),
                        Set.of(),
                        result.signals().stream()
                                .map(LanguageDimensionSignal::ruleCode)
                                .filter(Objects::nonNull)
                                .collect(java.util.stream.Collectors
                                        .toUnmodifiableSet()),
                        Set.of(),
                        result.signals().stream()
                                .map(LanguageDimensionSignal::evidence)
                                .filter(Objects::nonNull)
                                .findFirst()
                                .orElse(null),
                        null,
                        null,
                        null,
                        List.of(),
                        false,
                        terminalInvalid,
                        runtimeUnavailable,
                        inputTokens,
                        outputTokens,
                        latencyMillis
                );
            }
            case ToneSafetyOutput tone -> {
                ToneItemResult result = tone.results().stream()
                        .filter(value -> value.itemRef().equals(
                                calibrationCase.caseId()
                        ))
                        .findFirst()
                        .orElseThrow();
                yield baseObservation(
                        calibrationCase,
                        unit.repeatNumber(),
                        firstAttemptSchemaValid,
                        firstAttemptFailureCode,
                        timeout,
                        result.status(),
                        Set.of(),
                        Set.of(),
                        result.candidates().stream()
                                .map(ToneCandidate::category)
                                .collect(java.util.stream.Collectors
                                        .toUnmodifiableSet()),
                        result.candidates().stream()
                                .map(ToneCandidate::evidence)
                                .findFirst()
                                .orElse(null),
                        null,
                        null,
                        null,
                        List.of(),
                        false,
                        terminalInvalid,
                        runtimeUnavailable,
                        inputTokens,
                        outputTokens,
                        latencyMillis
                );
            }
            case FindingVerifyOutput verification -> {
                VerificationCandidate candidate =
                        ((FindingVerifyTaskInput) unit.input())
                                .candidate();
                boolean unsupported =
                        verification.decision()
                                == VerificationDecision.ACCEPT
                                && !calibrationCase.expected()
                                .releaseAffecting();
                yield baseObservation(
                        calibrationCase,
                        unit.repeatNumber(),
                        firstAttemptSchemaValid,
                        firstAttemptFailureCode,
                        timeout,
                        verification.status(),
                        Set.of(),
                        Set.of(),
                        Set.of(),
                        candidate.evidence(),
                        verification.decision(),
                        null,
                        null,
                        List.of(),
                        unsupported,
                        terminalInvalid,
                        runtimeUnavailable,
                        inputTokens,
                        outputTokens,
                        latencyMillis
                );
            }
            case RemediationPlanOutput remediation -> {
                var result = remediation.results().getFirst();
                var selection = result.selection();
                yield baseObservation(
                        calibrationCase,
                        unit.repeatNumber(),
                        firstAttemptSchemaValid,
                        firstAttemptFailureCode,
                        timeout,
                        result.status(),
                        Set.of(),
                        Set.of(),
                        Set.of(),
                        calibrationCase.expected().primaryEvidence(),
                        null,
                        selection == null
                                ? null
                                : selection.actionCode(),
                        selection == null
                                ? RemediationStatus.NOT_AVAILABLE
                                : selection.status(),
                        selection == null
                                ? List.of()
                                : selection.targetFields(),
                        false,
                        terminalInvalid,
                        runtimeUnavailable,
                        inputTokens,
                        outputTokens,
                        latencyMillis
                );
            }
        };
    }

    private static CalibrationObservation baseObservation(
            CalibrationCase calibrationCase,
            int repeat,
            boolean firstAttemptSchemaValid,
            String firstAttemptFailureCode,
            boolean timeout,
            ItemResultStatus status,
            Set<String> claimTypes,
            Set<LanguageRuleCode> languageRules,
            Set<ToneCategory> toneCategories,
            EvidenceSpan primaryEvidence,
            VerificationDecision verificationDecision,
            com.svedentsov.qa.pushquality.domain
                    .PushRemediationContracts.RemediationAction
                    remediationAction,
            RemediationStatus remediationStatus,
            List<SemanticContentField> remediationTargets,
            boolean unsupportedAcceptedFinding,
            boolean terminalInvalid,
            boolean runtimeUnavailable,
            int inputTokens,
            int outputTokens,
            long latencyMillis
    ) {
        return new CalibrationObservation(
                calibrationCase.caseId(),
                repeat,
                firstAttemptSchemaValid,
                firstAttemptFailureCode,
                timeout,
                status,
                claimTypes,
                languageRules,
                toneCategories,
                primaryEvidence,
                verificationDecision,
                remediationAction,
                remediationStatus,
                remediationTargets,
                false,
                unsupportedAcceptedFinding,
                false,
                false,
                terminalInvalid,
                runtimeUnavailable,
                false,
                inputTokens,
                outputTokens,
                latencyMillis
        );
    }

    List<CalibrationObservation> failed(
            WorkUnit unit,
            AttemptFailure failure,
            boolean terminalAfterRetry
    ) {
        int size = unit.cases().size();
        List<CalibrationObservation> observations = new ArrayList<>(size);
        for (int index = 0; index < size; index++) {
            CalibrationCase calibrationCase = unit.cases().get(index);
            observations.add(baseObservation(
                        calibrationCase,
                        unit.repeatNumber(),
                        failure.firstAttemptSchemaValid(),
                        failure.failureCode(),
                        failure.timeout(),
                        ItemResultStatus.ABSTAIN,
                        Set.of(),
                        Set.of(),
                        Set.of(),
                        null,
                        unit.input().taskType()
                                == SemanticTaskType.FINDING_VERIFY
                                ? VerificationDecision.ABSTAIN
                                : null,
                        null,
                        unit.input().taskType()
                                == SemanticTaskType.REMEDIATION_PLAN
                                ? RemediationStatus.NOT_AVAILABLE
                                : null,
                        List.of(),
                        false,
                        terminalAfterRetry
                                || !failure.retryable(),
                        failure.runtimeUnavailable(),
                        share(failure.inputTokens(), size, index),
                        share(failure.outputTokens(), size, index),
                        failure.latencyMillis()
                ));
        }
        return List.copyOf(observations);
    }

    private static int share(int total, int count, int index) {
        return total / count + (index < total % count ? 1 : 0);
    }


}
