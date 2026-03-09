package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.core.AgentConfiguration;
import com.example.ragollama.tms.application.service.agents.core.AgentDomain;
import com.example.ragollama.tms.application.service.agents.core.AgentMode;
import com.example.ragollama.tms.application.service.agents.skills.*;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * L3 Универсальный агент для поиска схожести и дубликатов.
 * <p>
 * Заменяет:
 * - TestCaseSimilarityAgent
 * - TestCaseRelationshipAgent
 * <p>
 * Поддерживает:
 * - Поиск похожих тест-кейсов
 * - Дедупликацию
 * - Кластеризацию
 * - Рекомендации
 * <p>
 * Использует адаптивное обогащение промптов через UnifiedTmsAgent.
 */
@Component
public class TmsSimilarityAgent extends UnifiedTmsAgent {

    public TmsSimilarityAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry,
                AgentConfiguration.builder()
                        .domain(AgentDomain.SIMILARITY)
                        .name("test-case-similarity")
                        .description("Универсальный агент для поиска схожести, дубликатов, кластеризации и рекомендаций тест-кейсов")
                        .level(AgentLevel.L3)
                        .categories(List.of("TESTING", "SIMILARITY", "DEDUPLICATION", "CLUSTERING", "RECOMMENDATIONS"))
                        .skills(List.of(SimilarityDetectionSkill.NAME, DeduplicationSkill.NAME, ClusteringSkill.NAME, RecommendationSkill.NAME))
                        .defaultMode(AgentMode.ADAPTIVE)
                        .adaptiveEnrichment(true)
                        .ragEnabled(true)
                        .examplesEnabled(true)
                        .historyEnabled(true)
                        .build());
    }
}
