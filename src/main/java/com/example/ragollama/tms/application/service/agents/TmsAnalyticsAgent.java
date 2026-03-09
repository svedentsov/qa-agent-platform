package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.core.AgentConfiguration;
import com.example.ragollama.tms.application.service.agents.core.AgentDomain;
import com.example.ragollama.tms.application.service.agents.core.AgentMode;
import com.example.ragollama.tms.application.service.agents.skills.AgentSkill;
import com.example.ragollama.tms.application.service.agents.skills.ProjectCoverageAnalysisSkill;
import com.example.ragollama.tms.application.service.agents.skills.TestStatisticsSkill;
import com.example.ragollama.tms.application.service.agents.skills.TrendAnalysisSkill;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * L3 Агент для аналитики проекта.
 * <p>
 * Заменяет:
 * - UniversalProjectAnalyticsAgent
 * - TestCaseAnalyticsAgent
 * <p>
 * Использует адаптивное обогащение промптов через UnifiedTmsAgent.
 */
@Component
public class TmsAnalyticsAgent extends UnifiedTmsAgent {

    public TmsAnalyticsAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry,
                AgentConfiguration.builder()
                        .domain(AgentDomain.ANALYTICS)
                        .name("project-statistics")
                        .description("Агент для статистики проекта: статистика тестов, покрытие, тренды")
                        .level(AgentLevel.L3)
                        .categories(List.of("TESTING", "ANALYTICS", "COVERAGE", "STATISTICS"))
                        .skills(List.of(TestStatisticsSkill.NAME, ProjectCoverageAnalysisSkill.NAME, TrendAnalysisSkill.NAME))
                        .defaultMode(AgentMode.ADAPTIVE)
                        .adaptiveEnrichment(true)
                        .ragEnabled(true)
                        .examplesEnabled(true)
                        .historyEnabled(true)
                        .build());
    }
}
