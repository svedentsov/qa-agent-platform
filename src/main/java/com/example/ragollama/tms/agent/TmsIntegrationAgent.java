package com.example.ragollama.tms.agent;

import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.agent.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.agent.core.AgentDomain;
import com.example.ragollama.tms.agent.core.AgentMode;
import com.example.ragollama.tms.agent.core.TmsAgentConfiguration;
import com.example.ragollama.tms.agent.execution.StrategyResolver;
import com.example.ragollama.tms.agent.skills.AgentSkillRegistry;
import com.example.ragollama.tms.agent.tools.AgentToolRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * L3 Универсальный агент для интеграций.
 * <p>
 * Заменяет:
 * - TestIntegrationAgent
 * - TestCaseRelationshipAgent
 * <p>
 * Поддерживает:
 * - Синхронизацию с внешними системами
 * <p>
 * Использует адаптивное обогащение промптов через UnifiedTmsAgent.
 */
@Component
public class TmsIntegrationAgent extends UnifiedTmsAgent {

    public TmsIntegrationAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentSkillRegistry skillRegistry,
            AgentToolRegistry toolRegistry,
            StrategyResolver strategyResolver) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry,
                TmsAgentConfiguration.builder()
                        .domain(AgentDomain.INTEGRATION)
                        .name("integration")
                        .description("Универсальный агент для интеграций")
                        .level(AgentLevel.L3)
                        .categories(List.of("INTEGRATION", "TESTING"))
                        .skills(List.of())
                        .defaultMode(AgentMode.SEQUENTIAL)
                        .enrichmentConfig(TmsAgentConfiguration.EnrichmentConfig.builder()
                                .adaptiveEnabled(true)
                                .ragEnabled(false)
                                .examplesEnabled(true)
                                .historyEnabled(false)
                                .build())
                        .executionConfig(TmsAgentConfiguration.ExecutionConfig.sequential())
                        .build(),
                strategyResolver);
    }
}