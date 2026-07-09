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
import com.svedentsov.qa.tms.agent.skills.TestCaseDraftSkill;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * L3 Универсальный агент для генерации черновиков тест-кейсов.
 * <p>
 * Создаёт тест-кейсы со статусом DRAFT на основе требований.
 * Это первый этап workflow генерации тест-кейсов.
 * <p>
 * Особенности:
 * - Использует TestCaseDraftSkill с FTL-шаблонами
 * - Сохранение вынесено в TestCasePersistenceService
 * - Упрощённая конфигурация через AgentConfiguration
 * - Параметризация генерации: testTypes, count (upper bound), priority
 */
@Slf4j
@Component
public class TmsDraftAgent extends UnifiedTmsAgent {

    public static final String SOURCE_CONTENT_KEY = "sourceContent";
    public static final String SOURCE_ID_KEY = "sourceId";
    public static final String PROJECT_ID_KEY = "projectId";

    // Новые ключи параметров генерации
    public static final String TEST_TYPES_KEY = "testTypes";
    public static final String COUNT_KEY = "count";
    public static final String PRIORITY_KEY = "priority";

    /**
     * Конструктор для Spring инъекции.
     */
    public TmsDraftAgent(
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
                        .name("test-draft")
                        .promptTemplateName("test-case-draft")
                        .description("Генерирует тест-кейсы (черновики) на основе требований. Создаёт тест-кейсы со статусом DRAFT.")
                        .level(AgentLevel.L3)
                        .categories(List.of("TESTING", "GENERATION"))
                        .skills(List.of(TestCaseDraftSkill.NAME))
                        .defaultMode(AgentMode.SINGLE)
                        .enrichmentConfig(TmsAgentConfiguration.EnrichmentConfig.builder()
                                .adaptiveEnabled(true)
                                .ragEnabled(true)
                                .examplesEnabled(true)
                                .historyEnabled(false)
                                .build())
                        .executionConfig(TmsAgentConfiguration.ExecutionConfig.defaultConfig())
                        .build(),
                strategyResolver);
    }

    @Override
    public boolean canHandle(AgentContext context) {
        String sourceContent = firstText(
                context.payload().get(SOURCE_CONTENT_KEY),
                context.payload().get("query"),
                context.payload().get("task"),
                context.payload().get("userQuery"),
                context.payload().get("question")
        );
        return super.canHandle(context)
                || context.payload().containsKey(SOURCE_CONTENT_KEY)
                || (sourceContent != null && firstText(context.payload().get(PROJECT_ID_KEY)) != null);
    }

    @Override
    @SuppressWarnings("unchecked")
    public Object createSkillContext(String skillName, AgentContext context, UUID testCaseId, UUID projectId) {

        log.info("CreateSkillContext: skillName={}, testCaseId={}, projectId={}", skillName, testCaseId, projectId);
        log.debug("context.payload() keys: {}", context.payload().keySet());

        // Извлекаем параметры из контекста
        String sourceContent = firstText(
                context.payload().get(SOURCE_CONTENT_KEY),
                context.payload().get("query"),
                context.payload().get("task"),
                context.payload().get("userQuery"),
                context.payload().get("question")
        );
        String sourceId = firstText(context.payload().get(SOURCE_ID_KEY));
        String projectIdStr = firstText(context.payload().get(PROJECT_ID_KEY), projectId);
        String additionalContext = firstText(context.payload().get("additionalContext"));

        log.info("sourceContent length: {}", sourceContent != null ? sourceContent.length() : "null");
        log.debug("sourceContent preview: {}", sourceContent != null && sourceContent.length() > 200 ? sourceContent.substring(0, 200) + "..." : sourceContent);
        log.info("sourceId={}, projectIdStr={}", sourceId, projectIdStr);

        // Валидация обязательных параметров
        validateRequired(sourceContent, SOURCE_CONTENT_KEY);
        validateRequired(projectIdStr, PROJECT_ID_KEY);

        // Извлекаем новые параметры генерации с значениями по умолчанию
        List<String> testTypes = (List<String>) context.payload().get(TEST_TYPES_KEY);
        if (testTypes == null || testTypes.isEmpty()) {
            testTypes = List.of("POSITIVE", "NEGATIVE", "EDGE_CASE");
        }

        Integer maxCount = integerValue(context.payload().get(COUNT_KEY));
        if (maxCount == null || maxCount <= 0) {
            maxCount = looksLikeSingleDraftRequest(sourceContent) ? 1 : 10;
        }

        String priority = firstText(context.payload().get(PRIORITY_KEY));
        if (priority == null || priority.isBlank()) {
            priority = "AUTO";
        }

        log.info("Параметры генерации: testTypes={}, maxCount={}, priority={}", testTypes, maxCount, priority);

        // Создаём контекст для Skill с полными параметрами
        TestCaseDraftSkill.Context skillContext = new TestCaseDraftSkill.Context(
                sourceContent,
                additionalContext,
                UUID.fromString(projectIdStr),
                uuidOrNull(sourceId),
                testTypes,
                maxCount,
                priority
        );

        log.info("Создан Context для TestCaseDraftSkill: requirements length={}", skillContext.requirements() != null ? skillContext.requirements().length() : "null");

        return skillContext;
    }

    /**
     * Валидирует обязательный параметр.
     */
    private void validateRequired(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " is required");
        }
    }

    private String firstText(Object... values) {
        if (values == null) {
            return null;
        }
        for (Object value : values) {
            if (value == null) {
                continue;
            }
            String text = String.valueOf(value).trim();
            if (!text.isBlank()) {
                return text;
            }
        }
        return null;
    }

    private UUID uuidOrNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private Integer integerValue(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null) {
            return null;
        }
        try {
            return Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private boolean looksLikeSingleDraftRequest(String sourceContent) {
        if (sourceContent == null) {
            return false;
        }
        String normalized = sourceContent.toLowerCase();
        return normalized.contains("one draft")
                || normalized.contains("single draft")
                || normalized.contains("a draft test-case")
                || normalized.contains("draft test-case")
                || normalized.contains("создай черновик")
                || normalized.contains("один черновик")
                || normalized.contains("черновик тест-кейс")
                || normalized.contains("черновика тест-кейс")
                || normalized.contains("черновой тест-кейс")
                || normalized.contains("один чернов");
    }
}
