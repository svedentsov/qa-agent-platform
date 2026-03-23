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
import com.example.ragollama.tms.agent.skills.TestCaseDetailSkill;
import com.example.ragollama.tms.agent.skills.TestCaseDetailSkill.DraftItem;
import com.example.ragollama.tms.agent.skills.TestCaseEnrichmentSkill;
import com.example.ragollama.tms.agent.tools.AgentToolRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * L3 Универсальный агент для детализации тест-кейсов.
 * <p>
 * Поддерживает два режима работы:
 * 1. DRAFT_ITEMS - детализация черновика чек-листа в тест-кейсы (TestCaseDetailSkill)
 * 2. TEST_CASE_IDS - обогащение существующих тест-кейсов (TestCaseEnrichmentSkill)
 * <p>
 * Особенности:
 * - Использует Skill с FTL-шаблонами
 * - Сохранение вынесено в TestCasePersistenceService
 * - Упрощённая конфигурация через AgentConfiguration
 */
@Slf4j
@Component
public class TmsDetailAgent extends UnifiedTmsAgent {

    // Режим работы: детализация черновика
    public static final String DRAFT_ITEMS_KEY = "draftItems";
    public static final String SOURCE_CONTENT_KEY = "sourceContent";
    public static final String PROJECT_ID_KEY = "projectId";
    public static final String SOURCE_ID_KEY = "sourceId";
    public static final String DRAFT_ID_KEY = "draftId";

    // Режим работы: обогащение тест-кейсов
    public static final String TEST_CASE_IDS_KEY = "testCaseIds";

    public TmsDetailAgent(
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
                        .name("test-detail")
                        .description("Превращает черновик чек-листа в детальные тест-кейсы или обогащает существующие тест-кейсы.")
                        .level(AgentLevel.L3)
                        .categories(List.of("TESTING", "GENERATION"))
                        .skills(List.of(TestCaseDetailSkill.NAME, TestCaseEnrichmentSkill.NAME))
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
        // Поддерживаем оба режима
        return context.payload().containsKey(DRAFT_ITEMS_KEY)
                || context.payload().containsKey(TEST_CASE_IDS_KEY);
    }

    @Override
    public Object createSkillContext(
            String skillName,
            AgentContext context,
            UUID testCaseId,
            UUID projectId) {

        // Определяем режим работы по наличию ключей
        if (context.payload().containsKey(TEST_CASE_IDS_KEY)) {
            // Режим обогащения существующих тест-кейсов
            return createTestCaseEnrichmentContext(context);
        } else if (context.payload().containsKey(DRAFT_ITEMS_KEY)) {
            // Режим детализации черновика
            return createDraftDetailContext(context);
        }

        throw new IllegalArgumentException("Unknown mode: neither testCaseIds nor draftItems provided");
    }

    /**
     * Создаёт контекст для обогащения существующих тест-кейсов.
     */
    private Object createTestCaseEnrichmentContext(AgentContext context) {
        @SuppressWarnings("unchecked")
        List<String> testCaseIdsStr = (List<String>) context.payload().get(TEST_CASE_IDS_KEY);
        String projectIdStr = (String) context.payload().get(PROJECT_ID_KEY);

        if (testCaseIdsStr == null || testCaseIdsStr.isEmpty()) {
            throw new IllegalArgumentException("testCaseIds is required and cannot be empty");
        }

        List<UUID> testCaseIds = testCaseIdsStr.stream()
                .map(UUID::fromString)
                .toList();

        UUID projectId = projectIdStr != null ? UUID.fromString(projectIdStr) : null;

        log.info("TmsDetailAgent: режим ENRICHMENT для {} тест-кейсов (projectId={})", testCaseIds.size(), projectId);

        return TestCaseEnrichmentSkill.Context.fromIdsWithProject(testCaseIds, projectId);
    }

    /**
     * Создаёт контекст для детализации черновика.
     */
    private Object createDraftDetailContext(AgentContext context) {
        log.info("=== TmsDetailAgent.createDraftDetailContext ===");
        log.debug("context.payload() keys: {}", context.payload().keySet());

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> draftItemsData = (List<Map<String, Object>>) context.payload().get(DRAFT_ITEMS_KEY);
        String sourceContent = (String) context.payload().get(SOURCE_CONTENT_KEY);
        String projectIdStr = (String) context.payload().get(PROJECT_ID_KEY);
        String sourceId = (String) context.payload().get(SOURCE_ID_KEY);
        String draftId = (String) context.payload().get(DRAFT_ID_KEY);

        log.info("draftItemsData size: {}", draftItemsData != null ? draftItemsData.size() : "null");
        log.info("sourceContent length: {}", sourceContent != null ? sourceContent.length() : "null");
        log.debug("sourceContent preview: {}", sourceContent != null && sourceContent.length() > 200 ? sourceContent.substring(0, 200) + "..." : sourceContent);
        log.info("projectId={}, sourceId={}, draftId={}", projectIdStr, sourceId, draftId);

        // Валидация обязательных параметров
        if (draftItemsData == null || draftItemsData.isEmpty()) {
            log.error("draftItems is null or empty!");
            throw new IllegalArgumentException("draftItems is required and cannot be empty");
        }
        if (sourceContent == null || sourceContent.isBlank()) {
            log.error("sourceContent is null or blank!");
            throw new IllegalArgumentException("sourceContent is required");
        }
        if (projectIdStr == null) {
            log.error("projectId is null!");
            throw new IllegalArgumentException("projectId is required");
        }
        if (sourceId == null) {
            log.error("sourceId is null!");
            throw new IllegalArgumentException("sourceId is required");
        }
        if (draftId == null) {
            log.error("draftId is null!");
            throw new IllegalArgumentException("draftId is required");
        }

        // Конвертируем Map в DraftItem объекты
        List<DraftItem> draftItems = draftItemsData.stream()
                .map(m -> {
                    String id = (String) m.getOrDefault("id", UUID.randomUUID().toString());
                    String title = (String) m.get("title");
                    String description = (String) m.get("description");
                    String priority = (String) m.getOrDefault("priority", "MEDIUM");
                    String type = (String) m.getOrDefault("type", "POSITIVE");

                    log.debug("DraftItem: id={}, title='{}', type={}, priority={}", id, title, type, priority);

                    return new DraftItem(id, title, description, priority, type);
                })
                .toList();

        log.info("TmsDetailAgent: режим DRAFT_DETAIL для {} пунктов черновика {}", draftItems.size(), draftId);

        TestCaseDetailSkill.Context skillContext = new TestCaseDetailSkill.Context(
                draftItems,
                sourceContent,
                UUID.fromString(projectIdStr),
                UUID.fromString(sourceId),
                UUID.fromString(draftId)
        );

        log.info("Создан Context для TestCaseDetailSkill: draftItems={}, sourceContent length={}",
                skillContext.draftItems().size(),
                skillContext.sourceContent() != null ? skillContext.sourceContent().length() : "null");

        return skillContext;
    }
}
