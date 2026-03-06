package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.skills.AgentSkill;
import com.example.ragollama.tms.application.service.agents.skills.TestCaseDetailSkill;
import com.example.ragollama.tms.application.service.agents.skills.TestCaseDetailSkill.DraftItem;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * L3 Универсальный агент для детализации тест-кейсов.
 * <p>
 * Заменяет старый TestCaseDetailAgent.
 * <p>
 * Превращает черновик чек-листа в детальные тест-кейсы с шагами,
 * предусловиями и ожидаемыми результатами.
 * Это второй этап workflow генерации тест-кейсов.
 * <p>
 * Использует:
 * - TestCaseDetailSkill для детализации
 * - Адаптивное обогащение промптов через UnifiedTmsAgent
 */
@Slf4j
@Component
@UnifiedTmsAgent.UnifiedAgentConfig(
        domain = UnifiedTmsAgent.AgentDomain.GENERATION,
        name = "test-case-detail-generator",
        description = "Превращает черновик чек-листа в детальные тест-кейсы. Этап 2 workflow.",
        level = AgentLevel.L3,
        categories = {"TESTING", "GENERATION"},
        skills = {TestCaseDetailSkill.NAME},
        defaultMode = UnifiedTmsAgent.Mode.SINGLE,
        adaptiveEnrichment = true,
        ragEnabled = true,
        examplesEnabled = true,
        historyEnabled = false
)
public class UniversalTestCaseDetailAgent extends UnifiedTmsAgent {

    public static final String DRAFT_ITEMS_KEY = "draftItems";
    public static final String SOURCE_CONTENT_KEY = "sourceContent";
    public static final String PROJECT_ID_KEY = "projectId";
    public static final String SOURCE_ID_KEY = "sourceId";
    public static final String DRAFT_ID_KEY = "draftId";

    public UniversalTestCaseDetailAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry);
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(DRAFT_ITEMS_KEY);
    }

    @Override
    protected Object createSkillContext(
            String skillName,
            AgentContext context,
            UUID testCaseId,
            UUID projectId) {

        // Извлекаем параметры из контекста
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

        // Создаём контекст для Skill
        return new TestCaseDetailSkill.Context(
                draftItems,
                sourceContent,
                UUID.fromString(projectIdStr),
                UUID.fromString(sourceId),
                UUID.fromString(draftId)
        );
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> draftItems = (List<Map<String, Object>>) context.payload().get(DRAFT_ITEMS_KEY);
        String draftId = (String) context.payload().get(DRAFT_ID_KEY);

        log.info("UniversalTestCaseDetailAgent: детализация {} пунктов черновика {}",
                draftItems != null ? draftItems.size() : 0, draftId);

        return super.doExecute(context)
                .map(result -> {
                    if (result.status() == AgentResult.Status.SUCCESS) {
                        log.info("UniversalTestCaseDetailAgent: успешно завершено");
                    }
                    return result;
                });
    }
}
