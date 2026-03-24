package com.svedentsov.rag.tms.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.rag.agent.AgentLevel;
import com.svedentsov.rag.shared.llm.UnifiedLlmClient;
import com.svedentsov.rag.shared.util.JsonExtractorUtil;
import com.svedentsov.rag.tms.agent.application.service.AgentCollaborationEventService;
import com.svedentsov.rag.tms.agent.core.AgentDomain;
import com.svedentsov.rag.tms.agent.core.AgentMode;
import com.svedentsov.rag.tms.agent.core.TmsAgentConfiguration;
import com.svedentsov.rag.tms.agent.execution.StrategyResolver;
import com.svedentsov.rag.tms.agent.skills.AgentSkillRegistry;
import com.svedentsov.rag.tms.agent.tools.AgentToolRegistry;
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