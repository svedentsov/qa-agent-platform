package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.skills.AgentSkill;
import com.example.ragollama.tms.application.service.agents.skills.QualityGateSkill;
import com.example.ragollama.tms.application.service.agents.skills.ReviewSkill;
import com.example.ragollama.tms.application.service.agents.skills.TestStatisticsSkill;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * L4 Универсальный агент для Quality Gate.
 * <p>
 * Заменяет:
 * - TestCaseQualityGateAgent
 * - TestQualityAgent
 * - TestVerificationAgent
 * <p>
 * Оценивает качество тестирования и принимает решение о готовности релиза.
 * Использует адаптивное обогащение промптов через UnifiedTmsAgent.
 */
@Component
@UnifiedTmsAgent.UnifiedAgentConfig(
        domain = UnifiedTmsAgent.AgentDomain.QUALITY,
        name = "test-quality-gate",
        description = "Универсальный агент для оценки качества тестирования, верификации и принятия решений о готовности релиза",
        level = AgentLevel.L4,
        categories = {"TESTING", "QUALITY", "RELEASE", "VERIFICATION"},
        skills = {QualityGateSkill.NAME, ReviewSkill.NAME, TestStatisticsSkill.NAME},
        defaultMode = UnifiedTmsAgent.Mode.ADAPTIVE,
        adaptiveEnrichment = true,
        ragEnabled = true,
        examplesEnabled = true,
        historyEnabled = true)
public class UniversalTestCaseQualityGateAgent extends UnifiedTmsAgent {

    public UniversalTestCaseQualityGateAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry);
    }
}
