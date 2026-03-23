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
import com.example.ragollama.tms.agent.skills.ProjectCoverageAnalysisSkill;
import com.example.ragollama.tms.agent.skills.TestStatisticsSkill;
import com.example.ragollama.tms.agent.skills.TrendAnalysisSkill;
import com.example.ragollama.tms.agent.tools.AgentToolRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.List;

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
            AgentSkillRegistry skillRegistry,
            AgentToolRegistry toolRegistry,
            StrategyResolver strategyResolver) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry,
                TmsAgentConfiguration.builder()
                        .domain(AgentDomain.ANALYTICS)
                        .name("project-statistics")
                        .description("Агент для статистики проекта: статистика тестов, покрытие, тренды")
                        .level(AgentLevel.L3)
                        .categories(List.of("TESTING", "ANALYTICS", "COVERAGE", "STATISTICS"))
                        .skills(List.of(TestStatisticsSkill.NAME, ProjectCoverageAnalysisSkill.NAME, TrendAnalysisSkill.NAME))
                        .defaultMode(AgentMode.ADAPTIVE)
                        .enrichmentConfig(TmsAgentConfiguration.EnrichmentConfig.builder()
                                .adaptiveEnabled(true)
                                .ragEnabled(true)
                                .examplesEnabled(true)
                                .historyEnabled(true)
                                .build())
                        .executionConfig(TmsAgentConfiguration.ExecutionConfig.defaultConfig())
                        .build(),
                strategyResolver);
    }
}
