package com.example.ragollama.tms.agent;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.agent.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.agent.core.AgentDomain;
import com.example.ragollama.tms.agent.core.AgentMode;
import com.example.ragollama.tms.agent.core.TmsAgentConfiguration;
import com.example.ragollama.tms.agent.execution.StrategyResolver;
import com.example.ragollama.tms.agent.skills.AgentSkillRegistry;
import com.example.ragollama.tms.agent.skills.TestCaseDraftSkill;
import com.example.ragollama.tms.agent.tools.AgentToolRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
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
 * - Параметризация генерации: testTypes, count, priority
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
        return context.payload().containsKey(SOURCE_CONTENT_KEY);
    }

    @Override
    @SuppressWarnings("unchecked")
    public Object createSkillContext(String skillName, AgentContext context, UUID testCaseId, UUID projectId) {

        log.info("=== TmsDraftAgent.createSkillContext ===");
        log.info("skillName={}, testCaseId={}, projectId={}", skillName, testCaseId, projectId);
        log.debug("context.payload() keys: {}", context.payload().keySet());

        // Извлекаем параметры из контекста
        String sourceContent = (String) context.payload().get(SOURCE_CONTENT_KEY);
        String sourceId = (String) context.payload().get(SOURCE_ID_KEY);
        String projectIdStr = (String) context.payload().get(PROJECT_ID_KEY);
        String additionalContext = (String) context.payload().get("additionalContext");

        log.info("sourceContent length: {}", sourceContent != null ? sourceContent.length() : "null");
        log.debug("sourceContent preview: {}", sourceContent != null && sourceContent.length() > 200 ? sourceContent.substring(0, 200) + "..." : sourceContent);
        log.info("sourceId={}, projectIdStr={}", sourceId, projectIdStr);

        // Валидация обязательных параметров
        validateRequired(sourceContent, SOURCE_CONTENT_KEY);
        validateRequired(sourceId, SOURCE_ID_KEY);
        validateRequired(projectIdStr, PROJECT_ID_KEY);

        // Извлекаем новые параметры генерации с значениями по умолчанию
        List<String> testTypes = (List<String>) context.payload().get(TEST_TYPES_KEY);
        if (testTypes == null || testTypes.isEmpty()) {
            testTypes = List.of("POSITIVE", "NEGATIVE", "EDGE_CASE");
        }

        Integer count = (Integer) context.payload().get(COUNT_KEY);
        if (count == null || count <= 0) {
            count = 10;
        }

        String priority = (String) context.payload().get(PRIORITY_KEY);
        if (priority == null || priority.isBlank()) {
            priority = "AUTO";
        }

        log.info("Параметры генерации: testTypes={}, count={}, priority={}", testTypes, count, priority);

        // Создаём контекст для Skill с полными параметрами
        TestCaseDraftSkill.Context skillContext = new TestCaseDraftSkill.Context(
                sourceContent,
                additionalContext,
                UUID.fromString(projectIdStr),
                UUID.fromString(sourceId),
                testTypes,
                count,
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
}
