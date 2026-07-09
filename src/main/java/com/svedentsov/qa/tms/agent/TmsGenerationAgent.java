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
import com.svedentsov.qa.tms.agent.skills.ChecklistGenerationSkill;
import com.svedentsov.qa.tms.agent.skills.TestCaseGenerationSkill;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * L3 Универсальный агент для генерации тест-кейсов.
 * <p>
 * Заменяет:
 * - TestCaseGeneratorAgent
 * - TestChecklistAgent
 * <p>
 * Поддерживает генерацию различных типов тестов.
 * Использует адаптивное обогащение промптов через UnifiedTmsAgent.
 */
@Primary
@Component
public class TmsGenerationAgent extends UnifiedTmsAgent {

    private static final List<String> DEFAULT_TEST_TYPES = List.of("POSITIVE", "NEGATIVE", "EDGE_CASE");
    private static final Pattern COUNT_PATTERN = Pattern.compile(
            "(?iU)(?:count|limit|количеств\\S*|числ\\S*)\\s*[:=]\\s*(\\d{1,2})"
    );

    public TmsGenerationAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentSkillRegistry skillRegistry,
            AgentToolRegistry toolRegistry,
            StrategyResolver strategyResolver) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry,
                TmsAgentConfiguration.builder()
                        .domain(AgentDomain.GENERATION)
                        .name("test-generator")
                        .description("Генерирует тест-кейсы и чек-листы на основе требований")
                        .level(AgentLevel.L3)
                        .categories(List.of("TESTING", "GENERATION", "CHECKLIST"))
                        .skills(List.of(TestCaseGenerationSkill.NAME, ChecklistGenerationSkill.NAME))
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
    public boolean canHandle(AgentContext context) {
        return super.canHandle(context)
                || hasAnyText(context,
                        "requirements",
                        "requirementsText",
                        "functionality",
                        "query",
                        "userQuery",
                        "question",
                        "task"
                );
    }

    @Override
    public Object createSkillContext(String skillName, AgentContext context, UUID testCaseId, UUID projectId) {
        UUID resolvedProjectId = projectId != null ? projectId : extractProjectId(context);
        String requirements = firstNonBlank(
                context.getInput("requirements"),
                context.getInput("requirementsText"),
                context.getInput("query"),
                context.getInput("userQuery"),
                context.getInput("question"),
                context.getInput("task")
        );
        String additionalContext = firstNonBlank(
                context.getInput("additionalContext"),
                context.getInput("context"),
                context.getInput("description")
        );
        List<String> resolvedTestTypes = stringList(
                context.getInput("testTypes"),
                testTypesFromText(requirements, DEFAULT_TEST_TYPES)
        );
        int resolvedCount = intValue(context.getInput("count"), countFromText(requirements, 5));

        return switch (skillName) {
            case TestCaseGenerationSkill.NAME -> new TestCaseGenerationSkill.Context(
                    requirements,
                    resolvedTestTypes,
                    resolvedCount,
                    additionalContext,
                    resolvedProjectId
            );
            case ChecklistGenerationSkill.NAME -> new ChecklistGenerationSkill.Context(
                    firstNonBlank(context.getInput("functionality"), requirements),
                    firstNonBlank(context.getInput("description"), additionalContext),
                    firstNonBlank(context.getInput("testType"), "functional"),
                    resolvedProjectId != null ? resolvedProjectId.toString() : null,
                    intValue(context.getInput("maxItems"), 50)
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

    private static List<String> stringList(Object value, List<String> defaultValue) {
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

    private static int countFromText(String text, int defaultValue) {
        if (text == null || text.isBlank()) {
            return defaultValue;
        }
        Matcher matcher = COUNT_PATTERN.matcher(text);
        if (matcher.find()) {
            return intValue(matcher.group(1), defaultValue);
        }
        String normalized = text.toLowerCase(Locale.ROOT);
        if (normalized.contains("два ") || normalized.contains("две ")) {
            return 2;
        }
        if (normalized.contains("один ") || normalized.contains("одну ") || normalized.contains("одно ")) {
            return 1;
        }
        return defaultValue;
    }

    private static List<String> testTypesFromText(String text, List<String> defaultValue) {
        if (text == null || text.isBlank()) {
            return defaultValue;
        }
        String normalized = text.toUpperCase(Locale.ROOT);
        java.util.ArrayList<String> types = new java.util.ArrayList<>();
        if (normalized.contains("POSITIVE") || normalized.contains("ПОЗИТИВ")) {
            types.add("POSITIVE");
        }
        if (normalized.contains("NEGATIVE") || normalized.contains("НЕГАТИВ")) {
            types.add("NEGATIVE");
        }
        if (normalized.contains("EDGE_CASE") || normalized.contains("EDGE CASE") || normalized.contains("ГРАНИЧ")) {
            types.add("EDGE_CASE");
        }
        return types.isEmpty() ? defaultValue : types.stream().distinct().toList();
    }

    private static boolean hasAnyText(AgentContext context, String... keys) {
        if (context == null || keys == null) {
            return false;
        }
        for (String key : keys) {
            Object value = context.getInput(key);
            if (value != null && !String.valueOf(value).isBlank()) {
                return true;
            }
        }
        return false;
    }
}
