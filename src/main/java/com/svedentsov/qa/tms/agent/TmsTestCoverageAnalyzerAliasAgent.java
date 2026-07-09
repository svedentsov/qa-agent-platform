package com.svedentsov.qa.tms.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.execution.StrategyResolver;
import com.svedentsov.qa.tms.agent.service.AgentCollaborationEventService;
import com.svedentsov.qa.tms.agent.skills.AgentSkillRegistry;
import com.svedentsov.qa.tms.agent.skills.ProjectCoverageAnalysisSkill;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class TmsTestCoverageAnalyzerAliasAgent extends TmsAliasAgent {

    public TmsTestCoverageAnalyzerAliasAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentSkillRegistry skillRegistry,
            AgentToolRegistry toolRegistry,
            StrategyResolver strategyResolver) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry, strategyResolver,
                analyticsConfig(
                        "test-coverage-analyzer",
                        "Analyzes test coverage by requirements, risks and project scope",
                        "test-coverage-analyzer",
                        List.of(ProjectCoverageAnalysisSkill.NAME)));
    }

    @Override
    public Object createSkillContext(String skillName, AgentContext context, UUID testCaseId, UUID projectId) {
        UUID resolvedProjectId = projectId != null ? projectId : extractProjectId(context);
        if (ProjectCoverageAnalysisSkill.NAME.equals(skillName)) {
            List<UUID> testCaseIds = uuidList(firstNonNull(context.getInput("testCaseIds"), context.getInput("testCaseId")));
            if (testCaseId != null && !testCaseIds.contains(testCaseId)) {
                testCaseIds = new java.util.ArrayList<>(testCaseIds);
                testCaseIds.add(testCaseId);
            }
            Map<String, Integer> requirements = requirementsMap(context.getInput("requirements"));
            String agentName = firstNonBlank(context.getInput("agentName"), getAgentName());
            if (!testCaseIds.isEmpty()) {
                return ProjectCoverageAnalysisSkill.Context.forTestCaseIds(
                        testCaseIds,
                        requirements,
                        resolvedProjectId,
                        agentName
                );
            }
            return ProjectCoverageAnalysisSkill.Context.forProject(
                    resolvedProjectId,
                    requirements,
                    agentName
            );
        }
        return super.createSkillContext(skillName, context, testCaseId, projectId);
    }

    private static Object firstNonNull(Object first, Object second) {
        return first != null ? first : second;
    }

    private static String firstNonBlank(Object... values) {
        for (Object value : values) {
            if (value == null) {
                continue;
            }
            String text = String.valueOf(value).trim();
            if (!text.isEmpty() && !"null".equalsIgnoreCase(text)) {
                return text;
            }
        }
        return "";
    }

    private static List<UUID> uuidList(Object value) {
        if (value == null) {
            return List.of();
        }
        if (value instanceof UUID uuid) {
            return List.of(uuid);
        }
        if (value instanceof Collection<?> collection) {
            return collection.stream()
                    .map(TmsTestCoverageAnalyzerAliasAgent::uuidValue)
                    .filter(java.util.Objects::nonNull)
                    .distinct()
                    .toList();
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty() || "null".equalsIgnoreCase(text)) {
            return List.of();
        }
        return java.util.Arrays.stream(text.split(","))
                .map(String::trim)
                .map(TmsTestCoverageAnalyzerAliasAgent::uuidValue)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
    }

    private static UUID uuidValue(Object value) {
        if (value instanceof UUID uuid) {
            return uuid;
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return UUID.fromString(text.trim());
            } catch (IllegalArgumentException ignored) {
            }
        }
        return null;
    }

    private static Map<String, Integer> requirementsMap(Object value) {
        if (!(value instanceof Map<?, ?> map) || map.isEmpty()) {
            return null;
        }
        Map<String, Integer> result = new LinkedHashMap<>();
        map.forEach((key, rawValue) -> {
            String requirementId = key == null ? "" : String.valueOf(key).trim();
            Integer count = intValue(rawValue);
            if (!requirementId.isEmpty() && count != null) {
                result.put(requirementId, count);
            }
        });
        return result.isEmpty() ? null : result;
    }

    private static Integer intValue(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Integer.parseInt(text.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }
}
