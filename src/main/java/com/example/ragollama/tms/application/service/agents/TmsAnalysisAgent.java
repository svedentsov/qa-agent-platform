package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.core.AgentConfiguration;
import com.example.ragollama.tms.application.service.agents.core.AgentDomain;
import com.example.ragollama.tms.application.service.agents.core.AgentMode;
import com.example.ragollama.tms.application.service.agents.skills.AgentSkill;
import com.example.ragollama.tms.application.service.agents.skills.PriorityAnalysisSkill;
import com.example.ragollama.tms.application.service.agents.skills.ReviewSkill;
import com.example.ragollama.tms.application.service.agents.skills.SmartTaggingSkill;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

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
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry,
                AgentConfiguration.builder()
                        .domain(AgentDomain.ANALYSIS)
                        .name("test-case-analyzer")
                        .description("Универсальный агент для анализа тест-кейсов: приоритет, ревью, тегирование")
                        .level(AgentLevel.L3)
                        .categories(List.of("TESTING", "ANALYSIS", "REVIEW", "PRIORITY", "TAGGING"))
                        .skills(List.of(PriorityAnalysisSkill.NAME, ReviewSkill.NAME, SmartTaggingSkill.NAME))
                        .defaultMode(AgentMode.ADAPTIVE)
                        .adaptiveEnrichment(true)
                        .ragEnabled(true)
                        .examplesEnabled(true)
                        .historyEnabled(true)
                        .build());
    }
}
