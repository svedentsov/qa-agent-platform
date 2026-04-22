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
import com.svedentsov.qa.tms.agent.skills.TraceabilityAnalysisSkill;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * L3 Агент для анализа и связывания тест-кейсов с требованиями.
 * <p>
 * Поддерживает три режима работы:
 * - SINGLE: анализ одного тест-кейса и поиск связанных требований
 * - BATCH: массовый анализ нескольких тест-кейсов
 * - COVERAGE: анализ покрытия требований тестами
 * <p>
 * Особенности:
 * - Использует TraceabilityAnalysisSkill с FTL-шаблонами
 * - Создаёт связи в таблице traceability_links
 * - Поддерживает Human-in-the-Loop для связей с низкой уверенностью
 * - Создаёт обратные связи (TEST_CASE → REQUIREMENT и REQUIREMENT → TEST_CASE)
 */
@Slf4j
@Component
public class TmsTraceabilityAgent extends UnifiedTmsAgent {

    // Ключи контекста
    public static final String TEST_CASE_ID_KEY = "testCaseId";
    public static final String TEST_CASE_IDS_KEY = "testCaseIds";
    public static final String PROJECT_ID_KEY = "projectId";
    public static final String KNOWLEDGE_PAGE_ID_KEY = "knowledgePageId";
    public static final String MODE_KEY = "mode";
    public static final String CONFIDENCE_THRESHOLD_KEY = "confidenceThreshold";
    public static final String MAX_LINKS_KEY = "maxLinks";
    public static final String REQUIREMENT_TYPES_KEY = "requirementTypes";

    public TmsTraceabilityAgent(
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
                        .name("traceability")
                        .promptTemplateName("traceability-analysis")
                        .description("Анализирует тест-кейсы и связывает их с требованиями (Knowledge Pages, Documents). " +
                                "Поддерживает режимы: SINGLE (один тест-кейс), BATCH (массовый анализ), COVERAGE (покрытие требований).")
                        .level(AgentLevel.L3)
                        .categories(List.of("TESTING", "ANALYSIS", "TRACEABILITY"))
                        .skills(List.of(TraceabilityAnalysisSkill.NAME))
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
        Map<String, Object> payload = context.payload();

        // SINGLE режим: есть testCaseId
        if (payload.containsKey(TEST_CASE_ID_KEY)) {
            return true;
        }

        // BATCH режим: есть testCaseIds
        if (payload.containsKey(TEST_CASE_IDS_KEY)) {
            return true;
        }

        // COVERAGE режим: есть projectId или knowledgePageId без testCaseId
        if (payload.containsKey(PROJECT_ID_KEY) || payload.containsKey(KNOWLEDGE_PAGE_ID_KEY)) {
            return true;
        }

        return false;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Object createSkillContext(
            String skillName,
            AgentContext context,
            UUID testCaseId,
            UUID projectId) {

        Map<String, Object> payload = context.payload();

        // Определяем режим работы
        String mode = determineMode(payload);
        log.info("Создание контекста для режима: {}", mode);

        // Извлекаем параметры в зависимости от режима
        UUID testCaseIdParam = extractUuid(payload, TEST_CASE_ID_KEY);
        List<UUID> testCaseIdsParam = extractUuidList(payload, TEST_CASE_IDS_KEY);
        UUID projectIdParam = extractUuid(payload, PROJECT_ID_KEY);

        // Если projectId не указан явно, используем из параметра метода
        if (projectIdParam == null) {
            projectIdParam = projectId;
        }

        List<String> requirementTypes = (List<String>) payload.get(REQUIREMENT_TYPES_KEY);
        if (requirementTypes == null || requirementTypes.isEmpty()) {
            requirementTypes = List.of("KNOWLEDGE_PAGE", "DOCUMENT");
        }

        Float confidenceThreshold = extractFloat(payload, CONFIDENCE_THRESHOLD_KEY, 0.7f);
        Integer maxLinks = extractInteger(payload, MAX_LINKS_KEY, 5);

        log.info("Параметры анализа: mode={}, projectId={}, confidenceThreshold={}, maxLinks={}",
                mode, projectIdParam, confidenceThreshold, maxLinks);

        return new TraceabilityAnalysisSkill.Context(
                TraceabilityAnalysisSkill.AnalysisMode.valueOf(mode),
                testCaseIdParam,
                testCaseIdsParam,
                projectIdParam,
                requirementTypes,
                confidenceThreshold,
                maxLinks
        );
    }

    /**
     * Определяет режим работы на основе payload.
     */
    private String determineMode(Map<String, Object> payload) {
        // Явно указанный режим
        String explicitMode = (String) payload.get(MODE_KEY);
        if (explicitMode != null && !explicitMode.isBlank()) {
            return explicitMode.toUpperCase();
        }

        // Автоопределение по наличию ключей
        if (payload.containsKey(TEST_CASE_ID_KEY)) {
            return "SINGLE";
        }
        if (payload.containsKey(TEST_CASE_IDS_KEY)) {
            return "BATCH";
        }
        if (payload.containsKey(KNOWLEDGE_PAGE_ID_KEY)) {
            return "COVERAGE";
        }
        if (payload.containsKey(PROJECT_ID_KEY)) {
            return "COVERAGE";
        }

        return "SINGLE"; // По умолчанию
    }

    /**
     * Извлекает UUID из payload.
     */
    private UUID extractUuid(Map<String, Object> payload, String key) {
        Object value = payload.get(key);
        if (value == null) {
            return null;
        }
        if (value instanceof UUID uuid) {
            return uuid;
        }
        if (value instanceof String str && !str.isBlank()) {
            return UUID.fromString(str);
        }
        return null;
    }

    /**
     * Извлекает список UUID из payload.
     */
    @SuppressWarnings("unchecked")
    private List<UUID> extractUuidList(Map<String, Object> payload, String key) {
        Object value = payload.get(key);
        if (value == null) {
            return null;
        }
        if (value instanceof List<?> list) {
            return list.stream()
                    .map(item -> {
                        if (item instanceof UUID uuid) {
                            return uuid;
                        }
                        if (item instanceof String str) {
                            return UUID.fromString(str);
                        }
                        return null;
                    })
                    .filter(java.util.Objects::nonNull)
                    .toList();
        }
        return null;
    }

    /**
     * Извлекает Float из payload с значением по умолчанию.
     */
    private Float extractFloat(Map<String, Object> payload, String key, float defaultValue) {
        Object value = payload.get(key);
        if (value == null) {
            return defaultValue;
        }
        if (value instanceof Number number) {
            return number.floatValue();
        }
        if (value instanceof String str) {
            try {
                return Float.parseFloat(str);
            } catch (NumberFormatException e) {
                return defaultValue;
            }
        }
        return defaultValue;
    }

    /**
     * Извлекает Integer из payload с значением по умолчанию.
     */
    private Integer extractInteger(Map<String, Object> payload, String key, int defaultValue) {
        Object value = payload.get(key);
        if (value == null) {
            return defaultValue;
        }
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String str) {
            try {
                return Integer.parseInt(str);
            } catch (NumberFormatException e) {
                return defaultValue;
            }
        }
        return defaultValue;
    }
}
