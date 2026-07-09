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
import com.svedentsov.qa.tms.agent.skills.QualityGateSkill;
import com.svedentsov.qa.tms.agent.skills.ReviewSkill;
import com.svedentsov.qa.tms.agent.skills.TestStatisticsSkill;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * L4 Универсальный агент для Quality Gate.
 * <p>
 * Заменяет:
 * - TestCaseQualityGateAgent
 * - TestQualityAgent
 * - TestVerificationAgent
 * <p>
 * Оценивает качество тестирования и принимает решение о готовности релиза.
 * Использует адаптивное обогащение промптов через UnifiedTmsAgent.
 */
@Component
public class TmsQualityGateAgent extends UnifiedTmsAgent {

    public TmsQualityGateAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentSkillRegistry skillRegistry,
            AgentToolRegistry toolRegistry,
            StrategyResolver strategyResolver) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry,
                TmsAgentConfiguration.builder()
                        .domain(AgentDomain.QUALITY)
                        .name("quality-gate")
                        .description("Универсальный агент для оценки качества тестирования, верификации и принятия решений о готовности релиза")
                        .level(AgentLevel.L4)
                        .categories(List.of("TESTING", "QUALITY", "RELEASE", "VERIFICATION"))
                        .skills(List.of(QualityGateSkill.NAME, ReviewSkill.NAME, TestStatisticsSkill.NAME))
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
        UUID resolvedProjectId = projectId != null ? projectId : extractProjectId(context);
        if (QualityGateSkill.NAME.equals(skillName)) {
            return new QualityGateSkill.Context(
                    resolvedProjectId,
                    firstNonBlank(context.getInput("releaseVersion"), context.getInput("version")),
                    doubleValue(context.getInput("minPassRate"), 85.0),
                    doubleValue(context.getInput("minOverallScore"), 70.0),
                    booleanValue(context.getInput("allowHighRisk"), false),
                    booleanValue(firstNonNull(context.getInput("useAiAnalysis"), context.getInput("aiAnalysis")), true),
                    intValue(context.getInput("passedTests"), 0),
                    intValue(context.getInput("failedTests"), -1),
                    intValue(context.getInput("skippedTests"), -1)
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

    private static boolean booleanValue(Object value, boolean defaultValue) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String text && !text.isBlank()) {
            return Boolean.parseBoolean(text.trim());
        }
        return defaultValue;
    }

    private static double doubleValue(Object value, double defaultValue) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Double.parseDouble(text.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return defaultValue;
    }

    private static int intValue(Object value, int defaultValue) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Integer.parseInt(text.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return defaultValue;
    }
}
