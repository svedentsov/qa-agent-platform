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
import com.svedentsov.qa.tms.agent.skills.LinkConfidenceEvaluationSkill;
import com.svedentsov.qa.tms.agent.skills.RequirementExtractionSkill;
import com.svedentsov.qa.tms.agent.skills.RequirementMatchingSkill;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * L3 Агент для извлечения требований и построения матрицы трассировки.
 * <p>
 * Поддерживает режимы работы:
 * - EXTRACT: извлечение требований из документа
 * - MATCH: сопоставление требований с тест-кейсами
 * - EXTRACT_AND_MATCH: полный цикл (извлечение + сопоставление)
 * - EVALUATE_LINK: оценка уверенности связи между требованием и тест-кейсом
 * <p>
 * Особенности:
 * - Использует RequirementExtractionSkill для извлечения требований
 * - Использует RequirementMatchingSkill для сопоставления с тест-кейсами
 * - Использует LinkConfidenceEvaluationSkill для оценки уверенности связи
 * - Создаёт связи в таблице requirement_test_case_links
 * - Поддерживает Human-in-the-Loop для требований с низкой уверенностью
 */
@Slf4j
@Component
public class TmsRequirementExtractorAgent extends UnifiedTmsAgent {

    // Ключи контекста
    public static final String PROJECT_ID_KEY = "projectId";
    public static final String MODE_KEY = "mode";
    public static final String DOCUMENT_TITLE_KEY = "documentTitle";
    public static final String DOCUMENT_CONTENT_KEY = "documentContent";
    public static final String SOURCE_TYPE_KEY = "sourceType";
    public static final String SOURCE_ID_KEY = "sourceId";
    public static final String SOURCE_REFERENCE_KEY = "sourceReference";
    public static final String EXTRACTION_MODE_KEY = "extractionMode";
    public static final String REQUIREMENT_TYPES_KEY = "types";
    public static final String TARGET_PRIORITY_KEY = "priority";
    public static final String MAX_REQUIREMENTS_KEY = "maxRequirements";
    public static final String REQUIREMENT_IDS_KEY = "requirementIds";
    public static final String TEST_CASE_IDS_KEY = "testCaseIds";
    public static final String REQUIREMENT_ID_KEY = "requirementId";
    public static final String TEST_CASE_ID_KEY = "testCaseId";
    public static final String CONFIDENCE_THRESHOLD_KEY = "confidenceThreshold";
    public static final String MAX_LINKS_KEY = "maxLinks";
    public static final String TASK_ID_KEY = "taskId";

    public TmsRequirementExtractorAgent(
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
                        .name("requirement-extractor")
                        .promptTemplateName("requirement-extraction")
                        .description("Извлекает требования из документов и строит матрицу трассировки. " +
                                "Поддерживает режимы: EXTRACT (извлечение), MATCH (сопоставление), " +
                                "EXTRACT_AND_MATCH (полный цикл), EVALUATE_LINK (оценка связи).")
                        .level(AgentLevel.L3)
                        .categories(List.of("REQUIREMENTS", "TRACEABILITY", "ANALYSIS"))
                        .skills(List.of(
                                RequirementExtractionSkill.NAME,
                                RequirementMatchingSkill.NAME))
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

        // Проверяем режим работы
        String mode = (String) payload.get(MODE_KEY);
        if (mode == null) {
            return false;
        }

        return switch (mode.toUpperCase()) {
            case "EXTRACT" -> payload.containsKey(DOCUMENT_CONTENT_KEY);
            case "MATCH" -> payload.containsKey(PROJECT_ID_KEY);
            case "EXTRACT_AND_MATCH" ->
                    payload.containsKey(DOCUMENT_CONTENT_KEY) && payload.containsKey(PROJECT_ID_KEY);
            case "EVALUATE_LINK" -> payload.containsKey(REQUIREMENT_ID_KEY) && payload.containsKey(TEST_CASE_ID_KEY);
            default -> false;
        };
    }

    @Override
    public AgentMode determineMode(AgentContext context) {
        // Сначала проверяем бизнес-режим (EXTRACT, MATCH, etc.)
        String businessMode = (String) context.getInput(MODE_KEY);
        if (businessMode != null) {
            // Мапим бизнес-режим в режим выполнения
            return switch (businessMode.toUpperCase()) {
                case "EXTRACT", "MATCH", "EVALUATE_LINK" -> AgentMode.SINGLE;
                case "EXTRACT_AND_MATCH" -> AgentMode.SEQUENTIAL;
                default -> AgentMode.ADAPTIVE;
            };
        }

        // Если бизнес-режим не указан, используем логику по умолчанию
        @SuppressWarnings("unchecked")
        List<String> skillNames = (List<String>) context.getInput("skillNames");
        if (skillNames != null && skillNames.size() > 1) {
            return AgentMode.COMBINED;
        }

        return configuration.getDefaultMode() != null
                ? configuration.getDefaultMode()
                : AgentMode.ADAPTIVE;
    }

    @Override
    public Object createSkillContext(
            String skillName,
            AgentContext context,
            UUID testCaseId,
            UUID projectId) {

        Map<String, Object> payload = context.payload();
        String mode = determineBusinessMode(payload);

        log.info("Создание контекста для skill: {}, режим: {}, projectId: {}", skillName, mode, projectId);

        return switch (skillName) {
            case RequirementExtractionSkill.NAME -> {
                log.info("Создание контекста извлечения требований");
                yield createExtractionContext(payload);
            }
            case RequirementMatchingSkill.NAME -> {
                log.info("Создание контекста сопоставления требований");
                yield createMatchingContext(payload, projectId);
            }
            case LinkConfidenceEvaluationSkill.NAME -> {
                log.info("Создание контекста оценки связи");
                yield createEvaluationContext(payload);
            }
            default -> {
                log.warn("Неизвестный skill: {}", skillName);
                yield null;
            }
        };
    }

    /**
     * Определяет бизнес-режим работы на основе payload.
     */
    private String determineBusinessMode(Map<String, Object> payload) {
        String explicitMode = (String) payload.get(MODE_KEY);
        if (explicitMode != null && !explicitMode.isBlank()) {
            return explicitMode.toUpperCase();
        }
        return "EXTRACT";
    }

    /**
     * Создаёт контекст для извлечения требований.
     */
    private RequirementExtractionSkill.Context createExtractionContext(Map<String, Object> payload) {
        return RequirementExtractionSkill.Context.fromMap(payload);
    }

    /**
     * Создаёт контекст для сопоставления требований с тест-кейсами.
     */
    @SuppressWarnings("unchecked")
    private RequirementMatchingSkill.Context createMatchingContext(Map<String, Object> payload, UUID defaultProjectId) {
        UUID projectId = extractUuid(payload, PROJECT_ID_KEY);
        if (projectId == null) {
            projectId = defaultProjectId;
        }

        List<UUID> requirementIds = extractUuidList(payload, REQUIREMENT_IDS_KEY);
        List<UUID> testCaseIds = extractUuidList(payload, TEST_CASE_IDS_KEY);

        Float confidenceThreshold = extractFloat(payload, CONFIDENCE_THRESHOLD_KEY, 0.7f);
        Integer maxLinks = extractInteger(payload, MAX_LINKS_KEY, 5);

        // Извлекаем taskId для поддержки отмены
        UUID taskId = extractUuid(payload, TASK_ID_KEY);

        return new RequirementMatchingSkill.Context(
                projectId, requirementIds, testCaseIds, confidenceThreshold, maxLinks, taskId
        );
    }

    /**
     * Создаёт контекст для оценки уверенности связи.
     */
    private LinkConfidenceEvaluationSkill.Context createEvaluationContext(Map<String, Object> payload) {
        UUID requirementId = extractUuid(payload, REQUIREMENT_ID_KEY);
        UUID testCaseId = extractUuid(payload, TEST_CASE_ID_KEY);

        return new LinkConfidenceEvaluationSkill.Context(requirementId, testCaseId);
    }

    // ==================== Helper Methods ====================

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
