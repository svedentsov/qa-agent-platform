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
import com.example.ragollama.tms.agent.skills.PriorityAnalysisSkill;
import com.example.ragollama.tms.agent.skills.ReviewSkill;
import com.example.ragollama.tms.agent.skills.SmartTaggingSkill;
import com.example.ragollama.tms.agent.tools.AgentToolRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * L3 Универсальный агент для анализа тест-кейсов.
 * <p>
 * Заменяет:
 * - TestCasePrioritizerAgent
 * - TestCaseAnalysisAgent
 * - TestQualityAgent
 * <p>
 * Использует адаптивное обогащение промптов через UnifiedTmsAgent.
 */
@Component
public class TmsAnalysisAgent extends UnifiedTmsAgent {

    public TmsAnalysisAgent(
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
                        .name("test-case-analyzer")
                        .description("Универсальный агент для анализа тест-кейсов: приоритет, ревью, тегирование")
                        .level(AgentLevel.L3)
                        .categories(List.of("TESTING", "ANALYSIS", "REVIEW", "PRIORITY", "TAGGING"))
                        .skills(List.of(PriorityAnalysisSkill.NAME, ReviewSkill.NAME, SmartTaggingSkill.NAME))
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
