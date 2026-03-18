package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.api.dto.MergeDtos.ApprovedMergePreview;
import com.example.ragollama.tms.api.dto.MergeDtos.MergeOptions;
import com.example.ragollama.tms.api.dto.MergeDtos.MergedStepDto;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.core.AgentConfiguration;
import com.example.ragollama.tms.application.service.agents.core.AgentDomain;
import com.example.ragollama.tms.application.service.agents.core.AgentMode;
import com.example.ragollama.tms.application.service.agents.skills.AgentSkill;
import com.example.ragollama.tms.application.service.agents.skills.TestCaseMergeSkill;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * L3 Агент для интеллектуального объединения тест-кейсов.
 * <p>
 * Функциональность:
 * - Анализ тест-кейсов через LLM для оптимального объединения
 * - Предпросмотр результата объединения
 * - Выполнение объединения с переносом связей и комментариев
 * - Сохранение истории для возможности отката
 * <p>
 * Режимы работы:
 * 1. PREVIEW - только предпросмотр результата (без изменений в БД)
 * 2. EXECUTE - выполнить объединение после подтверждения
 * <p>
 * Входные ключи контекста:
 * - testCaseIds: List<UUID> - список ID тест-кейсов для объединения
 * - projectId: UUID - ID проекта
 * - mode: "PREVIEW" | "EXECUTE" - режим работы
 * - options: MergeOptions - настройки объединения
 * - approvedPreview: ApprovedMergePreview - утверждённый предпросмотр (для EXECUTE)
 */
@Slf4j
@Component
public class TmsMergeAgent extends UnifiedTmsAgent {

    // Ключи контекста
    public static final String TEST_CASE_IDS_KEY = "testCaseIds";
    public static final String PROJECT_ID_KEY = "projectId";
    public static final String MODE_KEY = "mode";
    public static final String OPTIONS_KEY = "options";
    public static final String APPROVED_PREVIEW_KEY = "approvedPreview";
    public static final String MERGED_BY_KEY = "mergedBy";

    public TmsMergeAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            @Qualifier("skillRegistry") Map<String, AgentSkill<?, ?>> skillRegistry,
            @Qualifier("toolRegistry") Map<String, AgentTool<?, ?>> toolRegistry) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry,
                AgentConfiguration.builder()
                        .domain(AgentDomain.GENERATION)
                        .name("test-case-merge")
                        .description("Интеллектуальное объединение тест-кейсов с сохранением связей и комментариев")
                        .level(AgentLevel.L3)
                        .categories(List.of("TESTING", "MERGE", "GENERATION"))
                        .skills(List.of(TestCaseMergeSkill.NAME))
                        .defaultMode(AgentMode.SINGLE)
                        .adaptiveEnrichment(false)
                        .ragEnabled(false)
                        .examplesEnabled(false)
                        .historyEnabled(false)
                        .build());
    }

    @Override
    public boolean canHandle(AgentContext context) {
        // Поддерживаем если есть testCaseIds и их минимум 2
        Object testCaseIds = context.payload().get(TEST_CASE_IDS_KEY);
        if (testCaseIds instanceof List<?> list) {
            return list.size() >= 2;
        }
        return false;
    }

    @Override
    public Object createSkillContext(
            String skillName,
            AgentContext context,
            UUID testCaseId,
            UUID projectId) {

        if (!TestCaseMergeSkill.NAME.equals(skillName)) {
            throw new IllegalArgumentException("Unknown skill: " + skillName);
        }

        return createMergeSkillContext(context);
    }

    /**
     * Создаёт контекст для Skill из AgentContext.
     */
    @SuppressWarnings("unchecked")
    private TestCaseMergeSkill.Context createMergeSkillContext(AgentContext context) {
        // Извлекаем testCaseIds
        List<String> testCaseIdsStr = (List<String>) context.payload().get(TEST_CASE_IDS_KEY);
        if (testCaseIdsStr == null || testCaseIdsStr.size() < 2) {
            throw new IllegalArgumentException("testCaseIds must contain at least 2 test cases");
        }

        List<UUID> testCaseIds = testCaseIdsStr.stream()
                .map(UUID::fromString)
                .toList();

        // Извлекаем projectId
        String projectIdStr = (String) context.payload().get(PROJECT_ID_KEY);
        if (projectIdStr == null) {
            throw new IllegalArgumentException("projectId is required");
        }
        UUID projectId = UUID.fromString(projectIdStr);

        // Определяем режим
        String modeStr = (String) context.payload().get(MODE_KEY);
        TestCaseMergeSkill.MergeMode mode = "EXECUTE".equalsIgnoreCase(modeStr)
                ? TestCaseMergeSkill.MergeMode.EXECUTE
                : TestCaseMergeSkill.MergeMode.PREVIEW;

        // Извлекаем опции
        Map<String, Object> optionsMap = (Map<String, Object>) context.payload().get(OPTIONS_KEY);
        MergeOptions options = optionsMap != null
                ? parseOptions(optionsMap)
                : new MergeOptions(true, true, true, true, null, "User requested merge");

        // Извлекаем утверждённый предпросмотр (для EXECUTE режима)
        Map<String, Object> previewMap = (Map<String, Object>) context.payload().get(APPROVED_PREVIEW_KEY);
        ApprovedMergePreview approvedPreview = previewMap != null
                ? parseApprovedPreview(previewMap)
                : null;

        // Извлекаем кто выполняет объединение
        String mergedBy = (String) context.payload().get(MERGED_BY_KEY);

        log.info("TmsMergeAgent: режим {}, {} тест-кейсов, projectId={}",
                mode, testCaseIds.size(), projectId);

        return TestCaseMergeSkill.Context.forExecute(
                testCaseIds,
                projectId,
                options,
                approvedPreview,
                mergedBy
        );
    }

    /**
     * Парсит опции из Map.
     */
    private MergeOptions parseOptions(Map<String, Object> map) {
        return new MergeOptions(
                (Boolean) map.getOrDefault("preserveHistory", true),
                (Boolean) map.getOrDefault("mergeComments", true),
                (Boolean) map.getOrDefault("mergeTraceabilityLinks", true),
                (Boolean) map.getOrDefault("archiveMerged", true),
                (String) map.get("customTitle"),
                (String) map.getOrDefault("mergeReason", "User requested merge")
        );
    }

    /**
     * Парсит утверждённый предпросмотр из Map.
     */
    @SuppressWarnings("unchecked")
    private ApprovedMergePreview parseApprovedPreview(Map<String, Object> map) {
        List<Map<String, Object>> stepsMap = (List<Map<String, Object>>) map.get("steps");
        List<MergedStepDto> steps = stepsMap != null
                ? stepsMap.stream()
                .map(s -> new MergedStepDto(
                        ((Number) s.getOrDefault("order", 0)).intValue(),
                        (String) s.get("action"),
                        (String) s.get("testData"),
                        (String) s.get("expectedResult"),
                        (List<String>) s.getOrDefault("sourceTestCases", List.of()),
                        Boolean.TRUE.equals(s.get("isMerged")),
                        (String) s.get("mergeNote")
                ))
                .toList()
                : List.of();

        String typeStr = (String) map.get("type");
        String priorityStr = (String) map.get("priority");

        return new ApprovedMergePreview(
                (String) map.get("title"),
                (String) map.get("description"),
                steps,
                (String) map.get("preconditions"),
                (String) map.get("expectedResult"),
                typeStr != null ? com.example.ragollama.tms.domain.model.TestType.valueOf(typeStr) : null,
                priorityStr != null ? com.example.ragollama.tms.domain.model.Priority.valueOf(priorityStr) : null
        );
    }
}