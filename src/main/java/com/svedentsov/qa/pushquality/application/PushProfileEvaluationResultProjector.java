package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.EvaluationCommand;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialResultValidator.ValidatedInitialStages;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticReductionService.ReductionBatch;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticRemediationResultValidator
        .ValidatedRemediationStages;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticVerificationResultValidator
        .ValidatedVerificationStages;
import com.svedentsov.qa.pushquality.application
        .PushSemanticResultReducer.AcceptedCandidate;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .Severity;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfilePromptRunLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileScorePolicy;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationStatus;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .ProfileEvaluationResult;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .ProfileEvaluationStatus;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .PromptBindingStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimExtractOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRelationOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationPlanOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneSafetyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ClaimVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .LanguageVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ToneVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .VerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Converts validated semantic outputs into five transparent profile checks. */
final class PushProfileEvaluationResultProjector {

    static final String SCORE_DEFINITION_VERSION =
            "push-profile-soft-score-v1";

    private PushProfileEvaluationResultProjector() {
    }

    static List<ProfileEvaluationResult> project(
            ProfileRuntimeSnapshot profile,
            EvaluationCommand command,
            ValidatedInitialStages initial,
            ValidatedVerificationStages verification,
            ReductionBatch reduction,
            ValidatedRemediationStages remediation
    ) {
        if (profile == null || !profile.managed()
                || profile.scorePolicy() == null) {
            return List.of();
        }
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(initial, "initial");
        Objects.requireNonNull(verification, "verification");
        Objects.requireNonNull(reduction, "reduction");
        Objects.requireNonNull(remediation, "remediation");

        Map<SemanticTaskType, Integer> candidateCounts =
                candidateCounts(verification);
        Map<SemanticTaskType, List<AcceptedCandidate>> accepted =
                acceptedBySource(reduction.accepted());
        List<Draft> drafts = new ArrayList<>(5);
        drafts.add(primary(
                SemanticTaskType.CLAIM_EXTRACT,
                initialStatus(initial, SemanticTaskType.CLAIM_EXTRACT),
                candidateCounts,
                accepted,
                profile,
                command
        ));
        drafts.add(primary(
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                initialStatus(
                        initial,
                        SemanticTaskType.LANGUAGE_RELATION_EVALUATE
                ),
                candidateCounts,
                accepted,
                profile,
                command
        ));
        drafts.add(primary(
                SemanticTaskType.TONE_SAFETY_CLASSIFY,
                initialStatus(
                        initial,
                        SemanticTaskType.TONE_SAFETY_CLASSIFY
                ),
                candidateCounts,
                accepted,
                profile,
                command
        ));
        drafts.add(verification(
                verification,
                reduction,
                profile,
                command
        ));
        drafts.add(remediation(remediation, profile, command));

        int availableWeight = drafts.stream()
                .filter(draft -> draft.status()
                        == ProfileEvaluationStatus.CALCULATED)
                .mapToInt(Draft::configuredWeight)
                .sum();
        return drafts.stream()
                .map(draft -> result(draft, availableWeight))
                .toList();
    }

    private static Draft primary(
            SemanticTaskType taskType,
            ItemResultStatus itemStatus,
            Map<SemanticTaskType, Integer> candidateCounts,
            Map<SemanticTaskType, List<AcceptedCandidate>> accepted,
            ProfileRuntimeSnapshot profile,
            EvaluationCommand command
    ) {
        PromptComparison prompt = prompt(profile, command, taskType);
        List<AcceptedCandidate> findings = accepted.getOrDefault(
                taskType,
                List.of()
        );
        int candidateCount = candidateCounts.getOrDefault(taskType, 0);
        if (prompt.status() != PromptBindingStatus.MATCH
                || itemStatus == ItemResultStatus.ABSTAIN) {
            return draft(
                    taskType,
                    ProfileEvaluationStatus.UNAVAILABLE,
                    null,
                    findings.size(),
                    candidateCount,
                    "VERIFIED_FINDING_PENALTY_V1",
                    prompt.status() == PromptBindingStatus.MATCH
                            ? "MODEL_ABSTAINED"
                            : "PROMPT_BINDING_MISMATCH",
                    profile,
                    prompt
            );
        }
        int penalty = findings.stream()
                .map(AcceptedCandidate::finding)
                .mapToInt(finding -> severityPenalty(finding.severity()))
                .sum();
        return draft(
                taskType,
                ProfileEvaluationStatus.CALCULATED,
                score(100 - Math.min(100, penalty)),
                findings.size(),
                candidateCount,
                "VERIFIED_FINDING_PENALTY_V1",
                findings.isEmpty()
                        ? "NO_VERIFIED_DEFECTS"
                        : "VERIFIED_DEFECTS_REDUCED_SCORE",
                profile,
                prompt
        );
    }

    private static Draft verification(
            ValidatedVerificationStages verification,
            ReductionBatch reduction,
            ProfileRuntimeSnapshot profile,
            EvaluationCommand command
    ) {
        SemanticTaskType taskType = SemanticTaskType.FINDING_VERIFY;
        PromptComparison prompt = prompt(profile, command, taskType);
        int candidates = verification.stages().size();
        if (candidates == 0) {
            return draft(
                    taskType,
                    ProfileEvaluationStatus.NOT_APPLICABLE,
                    null,
                    0,
                    0,
                    "VERIFIER_TERMINAL_COVERAGE_V1",
                    "NO_CANDIDATES_TO_VERIFY",
                    profile,
                    prompt
            );
        }
        if (prompt.status() != PromptBindingStatus.MATCH) {
            return draft(
                    taskType,
                    ProfileEvaluationStatus.UNAVAILABLE,
                    null,
                    reduction.accepted().size(),
                    candidates,
                    "VERIFIER_TERMINAL_COVERAGE_V1",
                    "PROMPT_BINDING_MISMATCH",
                    profile,
                    prompt
            );
        }
        long abstained = reduction.rejected().stream()
                .filter(rejected -> rejected.reason()
                        == PushSemanticResultReducer.RejectionReason
                        .VERIFIER_ABSTAINED)
                .count();
        BigDecimal value = BigDecimal.valueOf(
                        candidates - abstained
                )
                .multiply(BigDecimal.valueOf(100))
                .divide(
                        BigDecimal.valueOf(candidates),
                        3,
                        RoundingMode.HALF_UP
                );
        return draft(
                taskType,
                ProfileEvaluationStatus.CALCULATED,
                value,
                reduction.accepted().size(),
                candidates,
                "VERIFIER_TERMINAL_COVERAGE_V1",
                abstained == 0
                        ? "ALL_CANDIDATES_VERIFIED"
                        : "VERIFIER_ABSTAINED_FOR_SOME_CANDIDATES",
                profile,
                prompt
        );
    }

    private static Draft remediation(
            ValidatedRemediationStages remediation,
            ProfileRuntimeSnapshot profile,
            EvaluationCommand command
    ) {
        SemanticTaskType taskType = SemanticTaskType.REMEDIATION_PLAN;
        PromptComparison prompt = prompt(profile, command, taskType);
        var stages = remediation.stages();
        if (stages.isEmpty()) {
            return draft(
                    taskType,
                    ProfileEvaluationStatus.NOT_APPLICABLE,
                    null,
                    0,
                    0,
                    "SAFE_REMEDIATION_COVERAGE_V1",
                    "NO_ACCEPTED_FINDINGS_TO_REMEDIATE",
                    profile,
                    prompt
            );
        }
        if (prompt.status() != PromptBindingStatus.MATCH) {
            return draft(
                    taskType,
                    ProfileEvaluationStatus.UNAVAILABLE,
                    null,
                    0,
                    stages.size(),
                    "SAFE_REMEDIATION_COVERAGE_V1",
                    "PROMPT_BINDING_MISMATCH",
                    profile,
                    prompt
            );
        }
        BigDecimal points = BigDecimal.ZERO;
        int available = 0;
        for (var stage : stages) {
            RemediationPlanOutput output = (RemediationPlanOutput)
                    stage.grounded().validated().output();
            var item = output.results().getFirst();
            if (item.status() == ItemResultStatus.COMPLETED) {
                RemediationStatus status = item.selection().status();
                if (status == RemediationStatus.AVAILABLE
                        || status == RemediationStatus.NOT_APPLICABLE) {
                    points = points.add(BigDecimal.valueOf(100));
                    available++;
                } else if (status == RemediationStatus.NEEDS_CONTEXT) {
                    points = points.add(BigDecimal.valueOf(75));
                    available++;
                }
            }
        }
        BigDecimal value = points.divide(
                BigDecimal.valueOf(stages.size()),
                3,
                RoundingMode.HALF_UP
        );
        return draft(
                taskType,
                ProfileEvaluationStatus.CALCULATED,
                value,
                available,
                stages.size(),
                "SAFE_REMEDIATION_COVERAGE_V1",
                available == stages.size()
                        ? "SAFE_REMEDIATION_AVAILABLE"
                        : "REMEDIATION_PARTIALLY_UNAVAILABLE",
                profile,
                prompt
        );
    }

    private static ProfileEvaluationResult result(
            Draft draft,
            int availableWeight
    ) {
        BigDecimal effective = null;
        BigDecimal contribution = null;
        if (draft.status() == ProfileEvaluationStatus.CALCULATED) {
            if (availableWeight <= 0) {
                throw new IllegalStateException(
                        "calculated profile evaluations have no weight"
                );
            }
            effective = BigDecimal.valueOf(draft.configuredWeight())
                    .multiply(BigDecimal.valueOf(100))
                    .divide(
                            BigDecimal.valueOf(availableWeight),
                            3,
                            RoundingMode.HALF_UP
                    );
            contribution = draft.score()
                    .multiply(BigDecimal.valueOf(draft.configuredWeight()))
                    .divide(
                            BigDecimal.valueOf(availableWeight),
                            3,
                            RoundingMode.HALF_UP
                    );
        }
        return new ProfileEvaluationResult(
                code(draft.taskType()),
                draft.taskType(),
                draft.status(),
                draft.score(),
                draft.configuredWeight(),
                effective,
                contribution,
                draft.acceptedFindingCount(),
                draft.candidateCount(),
                draft.formulaCode(),
                draft.explanationCode(),
                draft.prompt().expectedVersion(),
                draft.prompt().expectedDigest(),
                draft.prompt().actualVersion(),
                draft.prompt().actualDigest(),
                draft.prompt().status()
        );
    }

    private static Draft draft(
            SemanticTaskType taskType,
            ProfileEvaluationStatus status,
            BigDecimal score,
            int acceptedFindings,
            int candidates,
            String formula,
            String explanation,
            ProfileRuntimeSnapshot profile,
            PromptComparison prompt
    ) {
        ProfileScorePolicy policy = Objects.requireNonNull(
                profile.scorePolicy(),
                "scorePolicy"
        );
        return new Draft(
                taskType,
                status,
                score,
                policy.weights().get(taskType),
                acceptedFindings,
                Math.max(candidates, acceptedFindings),
                formula,
                explanation,
                prompt
        );
    }

    private static PromptComparison prompt(
            ProfileRuntimeSnapshot profile,
            EvaluationCommand command,
            SemanticTaskType taskType
    ) {
        ProfilePromptRunLineage expected = profile.prompts().stream()
                .filter(lineage -> lineage.prompt().taskType() == taskType)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "profile prompt binding is missing"
                ));
        PushSemanticBatchVersions actual = command.taskVersions().get(
                taskType
        );
        if (actual == null) {
            return new PromptComparison(
                    expected.prompt().versionBinding(),
                    expected.prompt().promptDigest(),
                    null,
                    null,
                    PromptBindingStatus.NOT_CALLED
            );
        }
        boolean matches = expected.prompt().versionBinding().equals(
                actual.promptVersion()
        ) && expected.prompt().promptDigest().equals(actual.promptDigest());
        return new PromptComparison(
                expected.prompt().versionBinding(),
                expected.prompt().promptDigest(),
                actual.promptVersion(),
                actual.promptDigest(),
                matches
                        ? PromptBindingStatus.MATCH
                        : PromptBindingStatus.MISMATCH
        );
    }

    private static Map<SemanticTaskType, Integer> candidateCounts(
            ValidatedVerificationStages verification
    ) {
        EnumMap<SemanticTaskType, Integer> counts =
                new EnumMap<>(SemanticTaskType.class);
        verification.stages().forEach(stage -> counts.merge(
                sourceTask(stage.candidate()),
                1,
                Integer::sum
        ));
        return Map.copyOf(counts);
    }

    private static Map<SemanticTaskType, List<AcceptedCandidate>>
    acceptedBySource(List<AcceptedCandidate> accepted) {
        EnumMap<SemanticTaskType, List<AcceptedCandidate>> values =
                new EnumMap<>(SemanticTaskType.class);
        accepted.forEach(candidate -> values
                .computeIfAbsent(
                        sourceTask(candidate),
                        ignored -> new ArrayList<>()
                )
                .add(candidate));
        values.replaceAll((ignored, candidates) -> List.copyOf(candidates));
        return Map.copyOf(values);
    }

    private static SemanticTaskType sourceTask(
            VerificationCandidate candidate
    ) {
        return switch (candidate) {
            case ClaimVerificationCandidate ignored ->
                    SemanticTaskType.CLAIM_EXTRACT;
            case LanguageVerificationCandidate ignored ->
                    SemanticTaskType.LANGUAGE_RELATION_EVALUATE;
            case ToneVerificationCandidate ignored ->
                    SemanticTaskType.TONE_SAFETY_CLASSIFY;
        };
    }

    private static SemanticTaskType sourceTask(
            AcceptedCandidate candidate
    ) {
        return switch (candidate.finding().ruleCode()) {
            case "REQUIRES_FACT_CHECK" ->
                    SemanticTaskType.CLAIM_EXTRACT;
            case "UNCLEAR_MESSAGE", "UNNATURAL_LANGUAGE",
                 "AMBIGUOUS_MESSAGE", "TITLE_BODY_CONTRADICTION",
                 "TITLE_BODY_REDUNDANCY" ->
                    SemanticTaskType.LANGUAGE_RELATION_EVALUATE;
            case "ARTIFICIAL_URGENCY", "MANIPULATIVE_PRESSURE",
                 "INTRUSIVE_PERSONALIZATION",
                 "AMBIGUOUS_SEMANTIC_SAFETY_RISK" ->
                    SemanticTaskType.TONE_SAFETY_CLASSIFY;
            default -> throw new IllegalStateException(
                    "semantic finding cannot be mapped to a profile check"
            );
        };
    }

    private static ItemResultStatus initialStatus(
            ValidatedInitialStages initial,
            SemanticTaskType taskType
    ) {
        Object output = initial.require(taskType)
                .grounded().validated().output();
        return switch (output) {
            case ClaimExtractOutput value ->
                    value.results().getFirst().status();
            case LanguageRelationOutput value ->
                    value.results().getFirst().status();
            case ToneSafetyOutput value ->
                    value.results().getFirst().status();
            default -> throw new IllegalStateException(
                    "profile initial output type is unsupported"
            );
        };
    }

    private static int severityPenalty(Severity severity) {
        return switch (severity) {
            case CRITICAL -> 100;
            case HIGH -> 45;
            case MEDIUM -> 25;
            case LOW -> 10;
            case INFO -> 5;
        };
    }

    private static BigDecimal score(int value) {
        return BigDecimal.valueOf(Math.max(0, Math.min(100, value)))
                .setScale(3, RoundingMode.HALF_UP);
    }

    private static String code(SemanticTaskType taskType) {
        return switch (taskType) {
            case CLAIM_EXTRACT -> "claims";
            case LANGUAGE_RELATION_EVALUATE -> "language";
            case TONE_SAFETY_CLASSIFY -> "tone";
            case FINDING_VERIFY -> "verification";
            case REMEDIATION_PLAN -> "remediation";
        };
    }

    private record Draft(
            SemanticTaskType taskType,
            ProfileEvaluationStatus status,
            BigDecimal score,
            int configuredWeight,
            int acceptedFindingCount,
            int candidateCount,
            String formulaCode,
            String explanationCode,
            PromptComparison prompt
    ) {
    }

    private record PromptComparison(
            String expectedVersion,
            String expectedDigest,
            String actualVersion,
            String actualDigest,
            PromptBindingStatus status
    ) {
    }
}
