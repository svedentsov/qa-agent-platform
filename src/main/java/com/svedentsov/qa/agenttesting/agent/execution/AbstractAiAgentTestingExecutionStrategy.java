package com.svedentsov.qa.agenttesting.agent.execution;

import com.svedentsov.qa.agenttesting.agent.core.AiAgentTestingExecutionReport;
import com.svedentsov.qa.agenttesting.agent.core.AiAgentTestingContext;
import com.svedentsov.qa.agenttesting.agent.skills.AiAgentTestingSkillResult;
import com.svedentsov.qa.agenttesting.agent.skills.BaselineRegressionSkill;
import com.svedentsov.qa.agenttesting.agent.skills.OutputQualityAssessmentSkill;
import com.svedentsov.qa.agenttesting.agent.skills.PolicyComplianceSkill;
import com.svedentsov.qa.agenttesting.agent.skills.RiskSignalSynthesisSkill;
import com.svedentsov.qa.agenttesting.agent.skills.ScenarioOracleValidationSkill;
import org.springframework.util.StringUtils;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

public abstract class AbstractAiAgentTestingExecutionStrategy implements AiAgentTestingExecutionStrategy {

    protected List<String> defaultSkillNames(boolean includeBaseline) {
        List<String> defaultSkills = new java.util.ArrayList<>(List.of(
                ScenarioOracleValidationSkill.NAME,
                PolicyComplianceSkill.NAME,
                OutputQualityAssessmentSkill.NAME
        ));
        if (includeBaseline) {
            defaultSkills.add(BaselineRegressionSkill.NAME);
        }
        defaultSkills.add(RiskSignalSynthesisSkill.NAME);
        return defaultSkills;
    }

    protected List<String> candidateSkills(
            AiAgentTestingContext context,
            List<String> requestedSkills,
            List<String> fallbackSkills
    ) {
        return candidateSkills(context, requestedSkills, fallbackSkills, Integer.MAX_VALUE);
    }

    protected List<String> candidateSkills(
            AiAgentTestingContext context,
            List<String> requestedSkills,
            List<String> fallbackSkills,
            int maxCandidates
    ) {
        List<String> prepared = normalizeCandidates(
                (requestedSkills == null || requestedSkills.isEmpty()) ? fallbackSkills : requestedSkills
        );
        if (prepared.isEmpty() && context != null) {
            prepared = normalizeCandidates(fallbackSkills);
        }
        if (maxCandidates <= 0 || prepared.size() <= maxCandidates) {
            return prepared;
        }
        return prepared.subList(0, maxCandidates);
    }

    protected List<String> executableCandidates(List<String> candidates, AiAgentTestingSkillExecutor skillExecutor) {
        return safeList(candidates).stream()
                .filter(skillExecutor::findPresent)
                .filter(skillExecutor::canExecute)
                .distinct()
                .toList();
    }

    protected String queryHint(Map<String, Object> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return "";
        }

        Object[] values = {
                metadata.get("query"),
                metadata.get("searchQuery"),
                metadata.get("analysisQuery"),
                metadata.get("skillHint"),
                metadata.get("agentHint")
        };

        for (Object value : values) {
            String text = toPlainText(value);
            if (StringUtils.hasText(text)) {
                return text;
            }
        }
        return "";
    }

    protected String inputHint(Object value) {
        return toPlainText(value);
    }

    protected boolean hasQualitySignals(Map<String, Object> qualityProfile) {
        if (qualityProfile == null || qualityProfile.isEmpty()) {
            return false;
        }

        return qualityProfile.keySet().stream()
                .map(String::toLowerCase)
                .anyMatch(key ->
                        key.contains("quality") ||
                                key.contains("risk") ||
                                key.contains("policy") ||
                                key.contains("determin")
                );
    }

    protected boolean hasQualityHints(List<String> skillNames) {
        return safeList(skillNames).stream().anyMatch(name ->
                name.toLowerCase(Locale.ROOT).contains("quality") ||
                        name.toLowerCase(Locale.ROOT).contains("risk") ||
                        name.toLowerCase(Locale.ROOT).contains("policy")
        );
    }

    protected AiAgentTestingExecutionReport report(
            AiAgentTestingExecutionMode mode,
            List<AiAgentTestingSkillResult> results
    ) {
        List<AiAgentTestingSkillResult> safeResults = safeList(results);
        int successCount = 0;
        int failureCount = 0;
        double scoreSum = 0.0;
        int scoredCount = 0;

        List<String> executedSkills = new ArrayList<>();
        for (AiAgentTestingSkillResult result : safeResults) {
            if (result == null || result.skillName() == null) {
                continue;
            }
            executedSkills.add(result.skillName());
            if (result.success()) {
                successCount++;
                scoreSum += result.score();
                scoredCount++;
            } else {
                failureCount++;
            }
        }

        double compositeScore = scoredCount == 0 ? 0.0 : scoreSum / scoredCount;
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("executedSkills", executedSkills);
        metadata.put("candidateCount", safeResults.size());
        metadata.put("generatedAt", OffsetDateTime.now().toString());

        return new AiAgentTestingExecutionReport(
                mode == null ? AiAgentTestingExecutionMode.ADAPTIVE : mode,
                safeResults,
                successCount,
                failureCount,
                compositeScore,
                OffsetDateTime.now(),
                metadata
        );
    }

    protected AiAgentTestingExecutionReport noExecutableReport(
            AiAgentTestingExecutionMode mode,
            String reason,
            List<String> requestedSkills
    ) {
        String text = StringUtils.hasText(reason) ? reason : "Нет исполняемых навыков";
        List<String> safeRequested = safeList(requestedSkills);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("reason", text);
        details.put("requestedSkills", safeRequested);
        return new AiAgentTestingExecutionReport(
                mode == null ? AiAgentTestingExecutionMode.ADAPTIVE : mode,
                List.of(AiAgentTestingSkillResult.failure("execution", text)),
                0,
                1,
                0.0,
                OffsetDateTime.now(),
                details
        );
    }

    private List<String> normalizeCandidates(List<String> candidates) {
        return safeList(candidates).stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(StringUtils::hasText)
                .map(String::toLowerCase)
                .map(String::strip)
                .filter(StringUtils::hasText)
                .distinct()
                .toList();
    }

    private String toPlainText(Object value) {
        return value == null ? "" : value.toString().strip();
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }
}
