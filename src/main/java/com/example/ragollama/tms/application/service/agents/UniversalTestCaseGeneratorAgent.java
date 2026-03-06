package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.skills.AgentSkill;
import com.example.ragollama.tms.application.service.agents.skills.ChecklistGenerationSkill;
import com.example.ragollama.tms.application.service.agents.skills.TestCaseGenerationSkill;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * L3 Универсальный агент для генерации тест-кейсов.
 * <p>
 * Заменяет:
 * - TestCaseGeneratorAgent
 * - TestChecklistAgent
 * <p>
 * Поддерживает генерацию различных типов тестов.
 * Использует адаптивное обогащение промптов через UnifiedTmsAgent.
 */
@Component
@UnifiedTmsAgent.UnifiedAgentConfig(
        domain = UnifiedTmsAgent.AgentDomain.GENERATION,
        name = "test-case-generator",
        description = "Генерирует тест-кейсы и чек-листы на основе требований",
        level = AgentLevel.L3,
        categories = {"TESTING", "GENERATION", "CHECKLIST"},
        skills = {TestCaseGenerationSkill.NAME, ChecklistGenerationSkill.NAME},
        defaultMode = UnifiedTmsAgent.Mode.ADAPTIVE,
        adaptiveEnrichment = true,
        ragEnabled = true,
        examplesEnabled = true,
        historyEnabled = true)
public class UniversalTestCaseGeneratorAgent extends UnifiedTmsAgent {

    public UniversalTestCaseGeneratorAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry);
    }
}
