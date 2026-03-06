package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.skills.AgentSkill;
import com.example.ragollama.tms.application.service.agents.skills.TestCaseDraftSkill;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

/**
 * L3 Универсальный агент для генерации черновиков тест-кейсов.
 * <p>
 * Создаёт тест-кейсы со статусом DRAFT на основе требований.
 * Это первый этап workflow генерации тест-кейсов.
 * <p>
 * Особенности после рефакторинга:
 * - Использует TestCaseDraftSkill с FTL-шаблонами
 * - Сохранение вынесено в TestCasePersistenceService
 * - Упрощённая конфигурация через @UnifiedAgentConfig
 */
@Slf4j
@Component
@UnifiedTmsAgent.UnifiedAgentConfig(
        domain = UnifiedTmsAgent.AgentDomain.GENERATION,
        name = "test-case-draft-generator",
        description = "Генерирует тест-кейсы (черновики) на основе требований. Создаёт тест-кейсы со статусом DRAFT.",
        level = AgentLevel.L3,
        categories = {"TESTING", "GENERATION"},
        skills = {TestCaseDraftSkill.NAME},
        defaultMode = UnifiedTmsAgent.Mode.SINGLE,
        adaptiveEnrichment = true,
        ragEnabled = true,
        examplesEnabled = true,
        historyEnabled = false)
public class UniversalTestCaseDraftAgent extends UnifiedTmsAgent {

    public static final String SOURCE_CONTENT_KEY = "sourceContent";
    public static final String SOURCE_ID_KEY = "sourceId";
    public static final String PROJECT_ID_KEY = "projectId";

    public UniversalTestCaseDraftAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            @Qualifier("skillRegistry") Map<String, AgentSkill<?, ?>> skillRegistry,
            @Qualifier("toolRegistry") Map<String, AgentTool<?, ?>> toolRegistry) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry);
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(SOURCE_CONTENT_KEY);
    }

    @Override
    protected Object createSkillContext(
            String skillName,
            AgentContext context,
            UUID testCaseId,
            UUID projectId) {

        // Извлекаем параметры из контекста
        String sourceContent = (String) context.payload().get(SOURCE_CONTENT_KEY);
        String sourceId = (String) context.payload().get(SOURCE_ID_KEY);
        String projectIdStr = (String) context.payload().get(PROJECT_ID_KEY);
        String additionalContext = (String) context.payload().get("additionalContext");

        // Валидация обязательных параметров
        if (sourceContent == null || sourceContent.isBlank()) {
            throw new IllegalArgumentException("sourceContent is required");
        }
        if (sourceId == null) {
            throw new IllegalArgumentException("sourceId is required");
        }
        if (projectIdStr == null) {
            throw new IllegalArgumentException("projectId is required");
        }

        // Создаём контекст для Skill
        return new TestCaseDraftSkill.Context(
                sourceContent,
                additionalContext,
                UUID.fromString(projectIdStr),
                UUID.fromString(sourceId)
        );
    }
}
