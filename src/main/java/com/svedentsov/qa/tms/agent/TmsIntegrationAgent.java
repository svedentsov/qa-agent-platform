package com.svedentsov.qa.tms.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.core.AgentDomain;
import com.svedentsov.qa.tms.agent.core.AgentMode;
import com.svedentsov.qa.tms.agent.core.TmsAgentConfiguration;
import com.svedentsov.qa.tms.agent.execution.StrategyResolver;
import com.svedentsov.qa.tms.agent.service.AgentCollaborationEventService;
import com.svedentsov.qa.tms.agent.skills.AgentSkillRegistry;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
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
                        .promptTemplateName("agent-cicd-integration")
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
