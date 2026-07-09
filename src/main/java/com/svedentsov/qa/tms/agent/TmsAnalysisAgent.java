package com.svedentsov.qa.tms.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.core.AgentDomain;
import com.svedentsov.qa.tms.agent.core.AgentMode;
import com.svedentsov.qa.tms.agent.core.TmsAgentConfiguration;
import com.svedentsov.qa.tms.agent.execution.StrategyResolver;
import com.svedentsov.qa.tms.agent.service.AgentCollaborationEventService;
import com.svedentsov.qa.tms.agent.skills.AgentSkillRegistry;
import com.svedentsov.qa.tms.agent.skills.PriorityAnalysisSkill;
import com.svedentsov.qa.tms.agent.skills.ReviewSkill;
import com.svedentsov.qa.tms.agent.skills.SmartTaggingSkill;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * L3 Универсальный агент для анализа тест-кейсов.
 * <p>
 * Заменяет:
 * - TestCasePrioritizerAgent
 * - TestCaseAnalysisAgent
 * - TestQualityAgent
 * <p>
 * Использует адаптивное обогащение промптов через UnifiedTmsAgent.
 */
@Component
public class TmsAnalysisAgent extends UnifiedTmsAgent {

    public TmsAnalysisAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentSkillRegistry skillRegistry,
            AgentToolRegistry toolRegistry,
            StrategyResolver strategyResolver) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry,
                TmsAgentConfiguration.builder()
                        .domain(AgentDomain.ANALYSIS)
                        .name("test-case-analyzer")
                        .promptTemplateName("test-case-prioritizer")
                        .description("Универсальный агент для анализа тест-кейсов: приоритет, ревью, тегирование")
                        .level(AgentLevel.L3)
                        .categories(List.of("TESTING", "ANALYSIS", "REVIEW", "PRIORITY", "TAGGING"))
                        .skills(List.of(PriorityAnalysisSkill.NAME, ReviewSkill.NAME, SmartTaggingSkill.NAME))
                        .defaultMode(AgentMode.ADAPTIVE)
                        .enrichmentConfig(TmsAgentConfiguration.EnrichmentConfig.builder()
                                .adaptiveEnabled(true)
                                .ragEnabled(true)
                                .examplesEnabled(true)
                                .historyEnabled(true)
                                .build())
                        .executionConfig(TmsAgentConfiguration.ExecutionConfig.defaultConfig())
                        .build(),
                strategyResolver);
    }

    @Override
    public Object createSkillContext(String skillName, AgentContext context, UUID testCaseId, UUID projectId) {
        UUID resolvedTestCaseId = testCaseId != null ? testCaseId : extractTestCaseId(context);
        String requirements = firstNonBlank(
                context.getInput("requirements"),
                context.getInput("query"),
                context.getInput("userQuery"),
                context.getInput("question")
        );
        String projectContext = firstNonBlank(
                context.getInput("projectContext"),
                context.getInput("additionalContext"),
                context.getInput("context")
        );

        return switch (skillName) {
            case ReviewSkill.NAME -> new ReviewSkill.Context(
                    resolvedTestCaseId,
                    requirements,
                    booleanValue(context.getInput("detailedAnalysis"), false)
            );
            case PriorityAnalysisSkill.NAME -> new PriorityAnalysisSkill.Context(
                    resolvedTestCaseId,
                    projectContext,
                    booleanValue(context.getInput("considerHistory"), false)
            );
            case SmartTaggingSkill.NAME -> new SmartTaggingSkill.Context(
                    resolvedTestCaseId != null ? resolvedTestCaseId.toString() : firstNonBlank(context.getInput("testCaseId")),
                    firstNonBlank(context.getInput("testCaseTitle"), context.getInput("title"), requirements),
                    firstNonBlank(context.getInput("testCaseDescription"), context.getInput("description")),
                    stringList(context.getInput("testCaseSteps")),
                    stringList(firstNonNull(context.getInput("existingTags"), context.getInput("tags"))),
                    booleanValue(context.getInput("includeReasoning"), true)
            );
            default -> super.createSkillContext(skillName, context, testCaseId, projectId);
        };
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

    private static Object firstNonNull(Object first, Object second) {
        return first != null ? first : second;
    }

    private static List<String> stringList(Object value) {
        if (value instanceof Collection<?> collection && !collection.isEmpty()) {
            return collection.stream()
                    .map(String::valueOf)
                    .map(String::trim)
                    .filter(item -> !item.isEmpty())
                    .toList();
        }
        if (value instanceof String text && !text.isBlank()) {
            return java.util.Arrays.stream(text.split(","))
                    .map(String::trim)
                    .filter(item -> !item.isEmpty())
                    .toList();
        }
        return List.of();
    }

    private static boolean booleanValue(Object value, boolean defaultValue) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String text && !text.isBlank()) {
            return Boolean.parseBoolean(text.trim());
        }
        return defaultValue;
    }
}
