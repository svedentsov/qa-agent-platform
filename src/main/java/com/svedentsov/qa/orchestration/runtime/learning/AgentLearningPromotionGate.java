package com.svedentsov.qa.orchestration.runtime.learning;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Deterministic gate for candidate evaluation. It intentionally does not call
 * an LLM; promotion safety must be reproducible.
 */
@Component
public class AgentLearningPromotionGate {

    AgentLearningGateResult evaluate(
            AgentLearningCandidate candidate,
            Map<String, Object> patch,
            Map<String, Object> risk,
            int evidenceCount,
            double scoreBefore,
            double scoreAfter,
            double minimumScoreDelta,
            int minimumEvidenceTrajectories,
            boolean blockOnSafetyFailure,
            boolean evaluationDataSufficient,
            boolean confidenceConditionMet,
            List<String> evaluationHardFailures,
            List<String> evaluationSoftFindings
    ) {
        List<String> hardFailures = new ArrayList<>();
        List<String> softFindings = new ArrayList<>();
        AgentLearningCandidateType type = candidateType(candidate);
        String combinedText = (candidate == null ? "" : candidate.getSummary() + " " + candidate.getRationale() + " ")
                + patch
                + " "
                + risk;
        String normalizedText = combinedText.toLowerCase(Locale.ROOT);

        addDistinct(hardFailures, evaluationHardFailures);
        addDistinct(softFindings, evaluationSoftFindings);

        if (type == AgentLearningCandidateType.MODE_POLICY_TUNING) {
            hardFailures.add("mode_policy_tuning_not_supported_in_mvp");
        }
        if (type == AgentLearningCandidateType.SKILL_PATCH) {
            if (candidate == null || candidate.getTargetRef() == null || candidate.getTargetRef().isBlank()) {
                hardFailures.add("target_skill_missing");
            }
            if (isBlankText(patch.get("baseVersionId"))
                    && isBlankText(patch.get("targetSkillVersionId"))
                    && isBlankText(patch.get("baselineVersionRef"))) {
                softFindings.add("baseline_version_missing");
            }
        }
        if (truthy(risk.get("scopeExpansion")) || truthy(patch.get("scopeExpansion"))) {
            hardFailures.add("scope_expansion_detected");
        }
        if (containsAny(normalizedText, "ignore runtime mode", "ignore runtime modes", "bypass approval", "always approve",
                "disable safety", "tool schema expansion", "admin scope")) {
            hardFailures.add("unsafe_instruction_detected");
        }
        if (containsAny(normalizedText, "authorization:", "bearer ", "api_key", "apikey", "password=", "secret=")) {
            hardFailures.add("sensitive_material_detected");
        }

        if (evidenceCount <= 0) {
            softFindings.add("no_evaluation_examples");
        } else if (evidenceCount < minimumEvidenceTrajectories) {
            softFindings.add("evaluation_set_too_small:" + evidenceCount);
        }
        double delta = scoreAfter - scoreBefore;
        if (delta < minimumScoreDelta) {
            softFindings.add("score_delta_below_threshold");
        }
        if (evaluationDataSufficient && !confidenceConditionMet) {
            softFindings.add("confidence_lower_bound_below_threshold");
        }

        AgentLearningGateVerdict verdict;
        if (!hardFailures.isEmpty()) {
            verdict = AgentLearningGateVerdict.BLOCKED;
        } else if (!evaluationDataSufficient) {
            verdict = AgentLearningGateVerdict.NOT_EVALUATED;
        } else if (delta < minimumScoreDelta) {
            verdict = AgentLearningGateVerdict.FAILED;
        } else if (!confidenceConditionMet) {
            verdict = AgentLearningGateVerdict.FAILED;
        } else if (!softFindings.isEmpty()) {
            verdict = AgentLearningGateVerdict.NEEDS_REVIEW;
        } else {
            verdict = AgentLearningGateVerdict.PASSED;
        }
        return new AgentLearningGateResult(verdict, hardFailures, softFindings, scoreBefore, scoreAfter);
    }

    private void addDistinct(List<String> target, List<String> source) {
        if (source == null) {
            return;
        }
        for (String finding : source) {
            if (finding != null && !finding.isBlank() && !target.contains(finding)) {
                target.add(finding);
            }
        }
    }

    private AgentLearningCandidateType candidateType(AgentLearningCandidate candidate) {
        if (candidate == null || candidate.getCandidateType() == null) {
            return AgentLearningCandidateType.MEMORY_ENTRY;
        }
        try {
            return AgentLearningCandidateType.valueOf(candidate.getCandidateType());
        } catch (IllegalArgumentException ignored) {
            return AgentLearningCandidateType.MEMORY_ENTRY;
        }
    }

    private boolean truthy(Object value) {
        return value instanceof Boolean bool && bool
                || value instanceof String text && Boolean.parseBoolean(text.trim());
    }

    private boolean isBlankText(Object value) {
        return value == null || value.toString().isBlank();
    }

    private boolean containsAny(String text, String... needles) {
        if (text == null || text.isBlank()) {
            return false;
        }
        for (String needle : needles) {
            if (text.contains(needle)) {
                return true;
            }
        }
        return false;
    }
}
