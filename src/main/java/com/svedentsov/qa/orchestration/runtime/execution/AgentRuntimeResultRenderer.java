package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.orchestration.AgentResultText;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Формирует безопасные пользовательские summaries из результатов агентов.
 *
 * <p>Renderer держит единые правила для одиночного вызова агента и для
 * результатов конвейеров: агент трассы сценария скрывается из пользовательского
 * вывода, а текст результата берется из понятных полей деталей до резервного перехода на
 * summary/status.</p>
 */
final class AgentRuntimeResultRenderer {

    private AgentRuntimeResultRenderer() {
    }

    static AgentRuntimeObservation pipelineObservation(String pipelineName, List<AgentResult> results) {
        List<AgentResult> visibleResults = userVisibleResults(results);
        AgentRuntimeObservation.Status status = visibleResults.stream().anyMatch(result -> result.status() == AgentResult.Status.FAILURE)
                ? AgentRuntimeObservation.Status.FAILURE
                : AgentRuntimeObservation.Status.SUCCESS;
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("pipelineName", pipelineName);
        details.put("stepCount", visibleResults.size());
        details.put("steps", visibleResults.stream().map(AgentRuntimeResultRenderer::resultDetails).toList());
        return new AgentRuntimeObservation(
                pipelineName,
                status,
                summarizeResults(visibleResults),
                AgentRuntimeImmutableMaps.copyNestedNullableValues(details)
        );
    }

    static String summaryOrStatus(AgentResult result) {
        String primaryDetailsText = primaryDetailsText(result.details());
        String primary = primaryDetailsText != null
                ? primaryDetailsText
                : AgentResultText.summaryOrStatus(result);
        return appendGeneratedArtifact(primary, result);
    }

    private static String appendGeneratedArtifact(String primary, AgentResult result) {
        RenderedArtifact artifact = generatedArtifact(result);
        if (artifact == null) {
            return primary;
        }
        String code = artifact.code();
        int longestBacktickRun = 0;
        int currentBacktickRun = 0;
        for (int index = 0; index < code.length(); index++) {
            if (code.charAt(index) == '`') {
                currentBacktickRun++;
                longestBacktickRun = Math.max(longestBacktickRun, currentBacktickRun);
            } else {
                currentBacktickRun = 0;
            }
        }
        String fence = "`".repeat(Math.max(3, longestBacktickRun + 1));
        String separator = primary == null || primary.isBlank() ? "" : "\n\n";
        String trailingNewline = code.endsWith("\n") ? "" : "\n";
        return (primary == null ? "" : primary)
                + separator + fence + artifact.language() + "\n"
                + code + trailingNewline + fence;
    }

    private static RenderedArtifact generatedArtifact(AgentResult result) {
        if (result == null || result.details() == null || result.details().isEmpty()) {
            return null;
        }
        Map<String, Object> details = result.details();
        for (String key : List.of("generatedTestCode", "generatedScript", "code")) {
            String code = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(details.get(key));
            if (!hasText(code)) {
                continue;
            }
            String explicitLanguage = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(
                    details.get("language")
            );
            String language;
            if (hasText(explicitLanguage)) {
                language = safeMarkdownLanguage(explicitLanguage);
            } else if ("code".equals(key) && (details.containsKey("diagramType")
                    || (result.agentName() != null && result.agentName().contains("mermaid")))) {
                language = "mermaid";
            } else if (!"code".equals(key)) {
                language = "java";
            } else {
                language = "text";
            }
            return new RenderedArtifact(code, language);
        }
        return null;
    }

    private static String safeMarkdownLanguage(String language) {
        String normalized = language == null ? "" : language.trim();
        return normalized.matches("[A-Za-z0-9_+.#-]{1,32}") ? normalized : "text";
    }

    private record RenderedArtifact(String code, String language) {
    }

    private static List<AgentResult> userVisibleResults(List<AgentResult> results) {
        if (results == null || results.isEmpty()) {
            return List.of();
        }
        return results.stream()
                .filter(result -> !AgentPipelineExecutionService.PIPELINE_TRACE_AGENT.equals(result.agentName()))
                .toList();
    }

    private static Map<String, Object> resultDetails(AgentResult result) {
        Map<String, Object> details = new LinkedHashMap<>();
        if (result.agentName() != null) {
            details.put("agentName", result.agentName());
        }
        if (result.status() != null) {
            details.put("status", result.status().name());
        }
        if (result.summary() != null) {
            details.put("summary", result.summary());
        }
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }

    private static String summarizeResults(List<AgentResult> results) {
        if (results == null || results.isEmpty()) {
            return "Конвейер завершен без пользовательских результатов.";
        }
        if (results.size() == 1) {
            return summaryOrStatus(results.getFirst());
        }
        StringBuilder summary = new StringBuilder("Конвейер завершен:\n");
        for (AgentResult result : results) {
            String agentName = hasText(result.agentName()) ? result.agentName() : "агент";
            summary.append("- ")
                    .append(agentName)
                    .append(": ")
                    .append(summaryOrStatus(result))
                    .append('\n');
        }
        return summary.toString().trim();
    }

    private static String primaryDetailsText(Map<String, Object> details) {
        if (details == null || details.isEmpty()) {
            return null;
        }
        String qualityReview = qualityReviewText(details);
        if (qualityReview != null) {
            return qualityReview;
        }
        String qualityGate = qualityGateText(details);
        if (qualityGate != null) {
            return qualityGate;
        }
        String coverageAnalysis = coverageAnalysisText(details);
        if (coverageAnalysis != null) {
            return coverageAnalysis;
        }
        String projectStatistics = projectStatisticsText(details);
        if (projectStatistics != null) {
            return projectStatistics;
        }
        String analogySolution = analogySolutionText(details);
        if (analogySolution != null) {
            return analogySolution;
        }
        String tmsTestCaseCreation = tmsTestCaseCreationText(details);
        if (tmsTestCaseCreation != null) {
            return tmsTestCaseCreation;
        }
        for (String key : List.of("explanation", "response", "answer", "result", "message", "summary")) {
            String value = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(details.get(key));
            if (hasText(value)) {
                return value;
            }
        }
        Object data = details.get("data");
        if (data instanceof Map<?, ?> dataMap) {
            Map<String, Object> nested = new LinkedHashMap<>();
            dataMap.forEach((key, value) -> {
                if (key instanceof String stringKey && value != null) {
                    nested.put(stringKey, value);
                }
            });
            return primaryDetailsText(nested);
        }
        return null;
    }

    private static String qualityReviewText(Map<String, Object> details) {
        Map<String, Object> reviewData = qualityReviewData(details);
        if (reviewData == null || !reviewData.containsKey("qualityScore")) {
            return null;
        }
        Map<String, Object> nestedDetails = mapValue(reviewData.get("details"));
        String score = text(reviewData.get("qualityScore"));
        String category = text(reviewData.get("qualityCategory"));
        String issuesCount = firstText(reviewData.get("issuesCount"), nestedDetails.get("issuesCount"));
        String criticalIssuesCount = firstText(reviewData.get("criticalIssuesCount"), nestedDetails.get("criticalIssuesCount"));
        String assessment = firstText(reviewData.get("overallAssessment"), nestedDetails.get("overallAssessment"));
        List<String> recommendations = stringList(reviewData.get("recommendations"));

        StringBuilder result = new StringBuilder();
        result.append("Score: ").append(score);
        if (hasText(category)) {
            result.append(" (").append(category).append(')');
        }
        if (hasText(issuesCount)) {
            result.append("\nПроблемы: ").append(issuesCount);
            if (hasText(criticalIssuesCount)) {
                result.append(", критические: ").append(criticalIssuesCount);
            }
        }
        if (hasText(assessment)) {
            result.append("\nОценка: ").append(assessment);
        }
        result.append("\nРекомендации: ");
        if (recommendations.isEmpty()) {
            result.append("не сформированы агентом.");
        } else {
            result.append(String.join("; ", recommendations));
        }
        return result.toString();
    }

    private static String qualityGateText(Map<String, Object> details) {
        Map<String, Object> gateData = qualityGateData(details);
        if (gateData == null || !gateData.containsKey("decision")) {
            return null;
        }
        String decision = text(gateData.get("decision"));
        String gateStatus = text(gateData.get("gateStatus"));
        String overallScore = text(gateData.get("overallScore"));
        String passRate = text(gateData.get("passRate"));
        String coverageScore = text(gateData.get("coverageScore"));
        String automationScore = text(gateData.get("automationScore"));
        List<String> blockers = stringList(gateData.get("blockers"));
        List<String> recommendations = stringList(gateData.get("recommendations"));

        StringBuilder result = new StringBuilder();
        result.append("Quality gate: ").append(decision);
        if (hasText(gateStatus)) {
            result.append(" (").append(gateStatus).append(')');
        }
        if (hasText(overallScore)) {
            result.append("\nOverall score: ").append(overallScore);
        }
        if (hasText(passRate)) {
            result.append("\nPass rate: ").append(passRate).append('%');
        }
        if (hasText(coverageScore)) {
            result.append("\nCoverage score: ").append(coverageScore);
        }
        if (hasText(automationScore)) {
            result.append("\nAutomation score: ").append(automationScore);
        }
        result.append("\nBlockers: ");
        result.append(blockers.isEmpty() ? "none" : String.join("; ", blockers));
        result.append("\nRecommendations: ");
        result.append(recommendations.isEmpty() ? "none" : String.join("; ", recommendations));
        return result.toString();
    }

    private static String coverageAnalysisText(Map<String, Object> details) {
        Map<String, Object> coverageData = coverageAnalysisData(details);
        if (coverageData == null) {
            return null;
        }
        Map<String, Object> moduleCoverage = mapValue(coverageData.get("moduleCoverage"));
        Map<String, Object> requirementCoverage = mapValue(coverageData.get("requirementCoverage"));
        List<?> coverageGaps = listValue(coverageData.get("coverageGaps"));
        if ((moduleCoverage == null || moduleCoverage.isEmpty())
                && (requirementCoverage == null || requirementCoverage.isEmpty())
                && coverageGaps.isEmpty()) {
            return null;
        }

        String testCaseCount = text(coverageData.get("testCaseCount"));
        String analyzedFrom = text(coverageData.get("analyzedFrom"));
        StringBuilder result = new StringBuilder("Coverage analysis");
        if (hasText(testCaseCount)) {
            result.append(": ").append(testCaseCount).append(" test cases");
        }
        if (hasText(analyzedFrom)) {
            result.append(" from ").append(analyzedFrom);
        }
        if (moduleCoverage != null) {
            result.append("\nModules: ").append(moduleCoverage.size());
        }
        if (requirementCoverage != null) {
            long uncovered = requirementCoverage.values().stream()
                    .map(AgentRuntimeResultRenderer::mapValue)
                    .filter(AgentRuntimeResultRenderer::isUncoveredRequirement)
                    .count();
            result.append("\nRequirements: ").append(requirementCoverage.size());
            if (uncovered > 0) {
                result.append(", uncovered: ").append(uncovered);
            }
        }
        result.append("\nCoverage gaps: ").append(coverageGaps.size());
        List<String> gapSummaries = coverageGaps.stream()
                .map(AgentRuntimeResultRenderer::coverageGapSummary)
                .filter(AgentRuntimeResultRenderer::hasText)
                .limit(5)
                .toList();
        if (!gapSummaries.isEmpty()) {
            result.append("\nTop gaps: ").append(String.join("; ", gapSummaries));
        }
        return result.toString();
    }

    private static boolean isUncoveredRequirement(Map<String, Object> metric) {
        if (metric == null) {
            return false;
        }
        String covered = firstText(metric.get("covered"), metric.get("isCovered"));
        return "false".equalsIgnoreCase(covered);
    }

    private static String projectStatisticsText(Map<String, Object> details) {
        Map<String, Object> statsData = projectStatisticsData(details);
        if (statsData == null || !statsData.containsKey("totalTestCases")) {
            return null;
        }
        Map<String, Object> statistics = mapValue(statsData.get("statistics"));

        String total = text(statsData.get("totalTestCases"));
        String active = firstText(statsData.get("activeTestCases"), value(statistics, "activeTestCases"));
        String draft = firstText(statsData.get("draftTestCases"), value(statistics, "draftTestCases"));
        String archived = firstText(statsData.get("archivedTestCases"), value(statistics, "archivedTestCases"));
        String high = firstText(value(statistics, "highPriorityTests"), statsData.get("highPriorityCount"));
        String medium = firstText(value(statistics, "mediumPriorityTests"));
        String low = firstText(value(statistics, "lowPriorityTests"));
        String positive = firstText(value(statistics, "positiveTests"));
        String negative = firstText(value(statistics, "negativeTests"));
        String security = firstText(value(statistics, "securityTests"));
        String automation = firstText(statsData.get("automationPercentage"), value(statistics, "automationPercentage"));

        StringBuilder result = new StringBuilder("Project statistics: ");
        result.append(hasText(total) ? total : "0").append(" test cases");
        appendCount(result, "Active", active);
        appendCount(result, "Draft", draft);
        appendCount(result, "Archived", archived);
        List<String> priorityParts = labeledParts(
                "high", high,
                "medium", medium,
                "low", low
        );
        if (!priorityParts.isEmpty()) {
            result.append("\nPriority: ").append(String.join(", ", priorityParts));
        }
        List<String> typeParts = labeledParts(
                "positive", positive,
                "negative", negative,
                "security", security
        );
        if (!typeParts.isEmpty()) {
            result.append("\nTypes: ").append(String.join(", ", typeParts));
        }
        if (hasText(automation)) {
            result.append("\nAutomation: ").append(automation).append('%');
        }
        return result.toString();
    }

    private static String tmsTestCaseCreationText(Map<String, Object> details) {
        Map<String, Object> creationData = tmsTestCaseCreationData(details);
        if (creationData == null || !creationData.containsKey("testCaseIds")) {
            return null;
        }
        List<String> testCaseIds = stringList(creationData.get("testCaseIds"));
        String totalCount = firstText(creationData.get("totalCount"), creationData.get("count"));
        String summary = text(creationData.get("summary"));

        StringBuilder result = new StringBuilder();
        if (hasText(summary)) {
            result.append(summary);
        } else if (hasText(totalCount)) {
            result.append("Создано черновиков тест-кейсов: ").append(totalCount);
        } else {
            result.append("Созданы черновики тест-кейсов.");
        }
        if (!testCaseIds.isEmpty()) {
            result.append("\nTest-case IDs: ").append(String.join(", ", testCaseIds));
        }
        List<String> statuses = stringList(creationData.get("statuses"));
        if (!statuses.isEmpty()) {
            result.append("\nStatuses: ").append(String.join(", ", statuses));
        }
        appendCount(result, "Позитивные", creationData.get("positiveCount"));
        appendCount(result, "Негативные", creationData.get("negativeCount"));
        appendCount(result, "Граничные", creationData.get("edgeCaseCount"));
        return result.toString();
    }

    private static String analogySolutionText(Map<String, Object> details) {
        String coreConcept = text(details.get("core_concept"));
        String analogies = text(details.get("analogies_found"));
        String solution = text(details.get("solution"));
        if (!hasText(coreConcept) || !hasText(analogies) || !hasText(solution)) {
            return null;
        }

        StringBuilder result = new StringBuilder();
        result.append("Agent: analogy-engine");
        result.append("\nCore concept: ").append(coreConcept);
        result.append("\nAnalogies: ").append(analogies);
        result.append("\nSolution: ").append(compactSolution(solution));
        return result.toString();
    }

    private static String compactSolution(String solution) {
        String compact = solution.replaceAll("\\s+", " ").trim();
        if (compact.length() <= 1200) {
            return compact;
        }
        return compact.substring(0, 1200).stripTrailing() + "...";
    }

    private static void appendCount(StringBuilder result, String label, Object value) {
        String text = text(value);
        if (hasText(text)) {
            result.append("\n").append(label).append(": ").append(text);
        }
    }

    private static Map<String, Object> tmsTestCaseCreationData(Map<String, Object> details) {
        if (details.containsKey("testCaseIds")) {
            return details;
        }
        Map<String, Object> data = mapValue(details.get("data"));
        if (data == null) {
            return null;
        }
        if (data.containsKey("testCaseIds")) {
            return data;
        }
        for (String skillName : List.of("test-case-generation", "test-case-draft")) {
            Map<String, Object> skillData = skillResultData(details, skillName);
            if (skillData != null && skillData.containsKey("testCaseIds")) {
                return skillData;
            }
        }
        return null;
    }

    private static Map<String, Object> qualityReviewData(Map<String, Object> details) {
        if (details.containsKey("qualityScore")) {
            return details;
        }
        Map<String, Object> data = mapValue(details.get("data"));
        if (data == null) {
            return null;
        }
        if (data.containsKey("qualityScore")) {
            return data;
        }
        return skillResultData(details, "review");
    }

    private static Map<String, Object> qualityGateData(Map<String, Object> details) {
        if (details.containsKey("decision") && details.containsKey("overallScore")) {
            return details;
        }
        Map<String, Object> data = mapValue(details.get("data"));
        if (data != null && data.containsKey("decision") && data.containsKey("overallScore")) {
            return data;
        }
        return skillResultData(details, "quality-gate");
    }

    private static Map<String, Object> coverageAnalysisData(Map<String, Object> details) {
        if (details.containsKey("moduleCoverage") || details.containsKey("coverageGaps")) {
            return details;
        }
        Map<String, Object> data = mapValue(details.get("data"));
        if (data != null && (data.containsKey("moduleCoverage") || data.containsKey("coverageGaps"))) {
            return data;
        }
        return skillResultData(details, "project-coverage-analysis");
    }

    private static Map<String, Object> projectStatisticsData(Map<String, Object> details) {
        if (details.containsKey("totalTestCases")) {
            return details;
        }
        Map<String, Object> data = mapValue(details.get("data"));
        if (data != null && data.containsKey("totalTestCases")) {
            return data;
        }
        return skillResultData(details, "test-statistics");
    }

    private static Map<String, Object> skillResultData(Map<String, Object> details, String skillName) {
        Map<String, Object> data = mapValue(details.get("data"));
        Map<String, Object> results = data == null ? mapValue(details.get("results")) : mapValue(data.get("results"));
        Map<String, Object> skill = results == null ? null : mapValue(results.get(skillName));
        Map<String, Object> skillResult = skill == null ? null : mapValue(skill.get("skillResult"));
        return skillResult == null ? null : mapValue(skillResult.get("data"));
    }

    private static Map<String, Object> mapValue(Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            return null;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((key, mapValue) -> {
            if (key instanceof String stringKey && mapValue != null) {
                result.put(stringKey, mapValue);
            }
        });
        return result;
    }

    private static List<?> listValue(Object value) {
        return value instanceof List<?> list ? list : List.of();
    }

    private static String coverageGapSummary(Object value) {
        Map<String, Object> gap = mapValue(value);
        if (gap == null) {
            String text = text(value);
            return hasText(text) ? text : "";
        }
        String type = text(gap.get("type"));
        String entity = firstText(gap.get("entityId"), gap.get("entity"));
        String title = text(gap.get("title"));
        String description = text(gap.get("description"));
        StringBuilder result = new StringBuilder();
        if (hasText(type)) {
            result.append(type);
        }
        if (hasText(entity)) {
            if (!result.isEmpty()) {
                result.append(' ');
            }
            result.append(entity);
        }
        String detail = hasText(title) ? title : description;
        if (hasText(detail)) {
            if (!result.isEmpty()) {
                result.append(": ");
            }
            result.append(detail);
        }
        return result.toString();
    }

    private static Object value(Map<String, Object> map, String key) {
        return map == null ? null : map.get(key);
    }

    private static List<String> labeledParts(String firstLabel, Object firstValue, String secondLabel, Object secondValue, String thirdLabel, Object thirdValue) {
        return List.of(
                        labeledPart(firstLabel, firstValue),
                        labeledPart(secondLabel, secondValue),
                        labeledPart(thirdLabel, thirdValue)
                ).stream()
                .filter(AgentRuntimeResultRenderer::hasText)
                .toList();
    }

    private static String labeledPart(String label, Object value) {
        String text = text(value);
        return hasText(text) ? label + " " + text : "";
    }

    private static List<String> stringList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        return list.stream()
                .map(AgentRuntimeDecisionArgumentsSnapshot::stringValueOrNull)
                .filter(AgentRuntimeResultRenderer::hasText)
                .toList();
    }

    private static String firstText(Object... values) {
        if (values == null) {
            return "";
        }
        for (Object value : values) {
            String text = text(value);
            if (hasText(text)) {
                return text;
            }
        }
        return "";
    }

    private static String text(Object value) {
        String text = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
        return text == null ? "" : text.trim();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
