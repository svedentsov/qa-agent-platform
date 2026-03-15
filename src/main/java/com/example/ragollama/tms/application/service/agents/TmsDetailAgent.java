package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.core.AgentConfiguration;
import com.example.ragollama.tms.application.service.agents.core.AgentDomain;
import com.example.ragollama.tms.application.service.agents.core.AgentMode;
import com.example.ragollama.tms.application.service.agents.skills.AgentSkill;
import com.example.ragollama.tms.application.service.agents.skills.TestCaseDetailSkill;
import com.example.ragollama.tms.application.service.agents.skills.TestCaseDetailSkill.DraftItem;
import com.example.ragollama.tms.application.service.agents.skills.TestCaseEnrichmentSkill;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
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
            @Qualifier("skillRegistry") Map<String, AgentSkill<?, ?>> skillRegistry,
            @Qualifier("toolRegistry") Map<String, AgentTool<?, ?>> toolRegistry) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry,
                AgentConfiguration.builder()
                        .domain(AgentDomain.GENERATION)
                        .name("test-case-detail-generator")
                        .description("Превращает черновик чек-листа в детальные тест-кейсы или обогащает существующие тест-кейсы.")
                        .level(AgentLevel.L3)
                        .categories(List.of("TESTING", "GENERATION"))
                        .skills(List.of(TestCaseDetailSkill.NAME, TestCaseEnrichmentSkill.NAME))
                        .defaultMode(AgentMode.SINGLE)
                        .adaptiveEnrichment(true)
                        .ragEnabled(true)
                        .examplesEnabled(true)
                        .historyEnabled(false)
                        .build());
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
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> draftItemsData = (List<Map<String, Object>>) context.payload().get(DRAFT_ITEMS_KEY);
        String sourceContent = (String) context.payload().get(SOURCE_CONTENT_KEY);
        String projectIdStr = (String) context.payload().get(PROJECT_ID_KEY);
        String sourceId = (String) context.payload().get(SOURCE_ID_KEY);
        String draftId = (String) context.payload().get(DRAFT_ID_KEY);

        // Валидация обязательных параметров
        if (draftItemsData == null || draftItemsData.isEmpty()) {
            throw new IllegalArgumentException("draftItems is required and cannot be empty");
        }
        if (sourceContent == null || sourceContent.isBlank()) {
            throw new IllegalArgumentException("sourceContent is required");
        }
        if (projectIdStr == null) {
            throw new IllegalArgumentException("projectId is required");
        }
        if (sourceId == null) {
            throw new IllegalArgumentException("sourceId is required");
        }
        if (draftId == null) {
            throw new IllegalArgumentException("draftId is required");
        }

        // Конвертируем Map в DraftItem объекты
        List<DraftItem> draftItems = draftItemsData.stream()
                .map(m -> new DraftItem(
                        (String) m.getOrDefault("id", UUID.randomUUID().toString()),
                        (String) m.get("title"),
                        (String) m.get("description"),
                        (String) m.getOrDefault("priority", "MEDIUM"),
                        (String) m.getOrDefault("type", "POSITIVE")
                ))
                .toList();

        log.info("TmsDetailAgent: режим DRAFT_DETAIL для {} пунктов черновика {}", draftItems.size(), draftId);

        return new TestCaseDetailSkill.Context(
                draftItems,
                sourceContent,
                UUID.fromString(projectIdStr),
                UUID.fromString(sourceId),
                UUID.fromString(draftId)
        );
    }
}
