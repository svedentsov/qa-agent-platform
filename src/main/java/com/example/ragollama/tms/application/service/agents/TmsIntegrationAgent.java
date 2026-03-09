package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.core.AgentConfiguration;
import com.example.ragollama.tms.application.service.agents.core.AgentDomain;
import com.example.ragollama.tms.application.service.agents.core.AgentMode;
import com.example.ragollama.tms.application.service.agents.skills.AgentSkill;
import com.example.ragollama.tms.application.service.agents.skills.ConfluenceIntegrationSkill;
import com.example.ragollama.tms.application.service.agents.skills.JiraIntegrationSkill;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * L3 Универсальный агент для интеграций.
 * <p>
 * Заменяет:
 * - TestIntegrationAgent
 * - TestCaseRelationshipAgent
 * <p>
 * Поддерживает:
 * - Интеграцию с Jira
 * - Интеграцию с Confluence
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
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry,
                AgentConfiguration.builder()
                        .domain(AgentDomain.INTEGRATION)
                        .name("test-integration")
                        .description("Универсальный агент для интеграций с Jira и Confluence")
                        .level(AgentLevel.L3)
                        .categories(List.of("INTEGRATION", "JIRA", "CONFLUENCE", "TESTING"))
                        .skills(List.of(JiraIntegrationSkill.NAME, ConfluenceIntegrationSkill.NAME))
                        .defaultMode(AgentMode.SEQUENTIAL)
                        .adaptiveEnrichment(true)
                        .ragEnabled(false)
                        .examplesEnabled(true)
                        .historyEnabled(false)
                        .build());
    }
}
