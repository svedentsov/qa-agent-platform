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
import java.util.Objects;
import java.util.UUID;

/**
 * Traceability analysis agent.
 */
@Slf4j
@Component
public class TmsTraceabilityAgent extends UnifiedTmsAgent {

    public static final String TEST_CASE_ID_KEY = "testCaseId";
    public static final String TEST_CASE_IDS_KEY = "testCaseIds";
    public static final String PROJECT_ID_KEY = "projectId";
    public static final String KNOWLEDGE_PAGE_ID_KEY = "knowledgePageId";
    public static final String MODE_KEY = "mode";
    public static final String CONFIDENCE_THRESHOLD_KEY = "confidenceThreshold";
    public static final String MAX_LINKS_KEY = "maxLinks";
    public static final String REQUIREMENT_TYPES_KEY = "requirementTypes";
    public static final String CREATED_BY_KEY = "createdBy";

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
                        .description("РђРЅР°Р»РёР·СѓРµС‚ С‚РµСЃС‚-РєРµР№СЃС‹ Рё СЃРІСЏР·С‹РІР°РЅРёСЃС‚С‹ РёС… СЃ РѕРєР»Р°РґР°РјР°Рј Р±РѕРґРґРµС‚РµР»С‚РЅРѕ РґРѕР±РѕСЂРёС‡РёСЂСѓ Рє РѕР±СЂР°РЅС‚Р°РјС‹ Рё СЃРєСЂР°РЅРµРЅР°). ")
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
        if (payload.containsKey(TEST_CASE_ID_KEY)) {
            return true;
        }
        if (payload.containsKey(TEST_CASE_IDS_KEY)) {
            return true;
        }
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

        String mode = determineMode(payload);
        log.info("Resolved skill context for mode: {}", mode);

        UUID testCaseIdParam = extractUuid(payload, TEST_CASE_ID_KEY);
        List<UUID> testCaseIdsParam = extractUuidList(payload, TEST_CASE_IDS_KEY);
        UUID projectIdParam = extractUuid(payload, PROJECT_ID_KEY);

        if (projectIdParam == null) {
            projectIdParam = projectId;
        }

        List<String> requirementTypes = (List<String>) payload.get(REQUIREMENT_TYPES_KEY);
        if (requirementTypes == null || requirementTypes.isEmpty()) {
            requirementTypes = List.of("KNOWLEDGE_PAGE", "DOCUMENT");
        }

        Float confidenceThreshold = extractFloat(payload, CONFIDENCE_THRESHOLD_KEY, 0.7f);
        Integer maxLinks = extractInteger(payload, MAX_LINKS_KEY, 5);
        String createdBy = extractString(payload, CREATED_BY_KEY);

        log.info("Traceability context details: mode={}, projectId={}, confidenceThreshold={}, maxLinks={}, createdBy={}",
                mode, projectIdParam, confidenceThreshold, maxLinks, createdBy);

        return new TraceabilityAnalysisSkill.Context(
                TraceabilityAnalysisSkill.AnalysisMode.valueOf(mode),
                testCaseIdParam,
                testCaseIdsParam,
                projectIdParam,
                requirementTypes,
                confidenceThreshold,
                maxLinks,
                createdBy
        );
    }

    private String determineMode(Map<String, Object> payload) {
        String explicitMode = (String) payload.get(MODE_KEY);
        if (explicitMode != null && !explicitMode.isBlank()) {
            return explicitMode.toUpperCase();
        }
        if (payload.containsKey(TEST_CASE_ID_KEY)) {
            return "SINGLE";
        }
        if (payload.containsKey(TEST_CASE_IDS_KEY)) {
            return "BATCH";
        }
        if (payload.containsKey(KNOWLEDGE_PAGE_ID_KEY) || payload.containsKey(PROJECT_ID_KEY)) {
            return "COVERAGE";
        }
        return "SINGLE";
    }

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
                    .filter(Objects::nonNull)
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

    private String extractString(Map<String, Object> payload, String key) {
        Object value = payload.get(key);
        if (value instanceof String str) {
            String trimmed = str.trim();
            return trimmed.isBlank() ? null : trimmed;
        }
        return null;
    }
}
