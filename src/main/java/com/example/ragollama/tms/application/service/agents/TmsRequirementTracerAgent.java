package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.core.AgentConfiguration;
import com.example.ragollama.tms.application.service.agents.core.AgentDomain;
import com.example.ragollama.tms.application.service.agents.core.AgentMode;
import com.example.ragollama.tms.application.service.agents.skills.AgentSkill;
import com.example.ragollama.tms.application.service.agents.skills.RequirementTracingSkill;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.domain.model.GeneratedTestCase;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * L3 Specialist Agent для трассировки требований.
 * <p>
 * Анализирует сгенерированные тесты, связывает их с требованиями и находит пробелы в покрытии.
 * <p>
 * Функциональность:
 * - Построение матрицы трассировки
 * - Выявление пробелов в покрытии
 * - Поиск "сиротских" тестов (без привязки к требованиям)
 * - Расчёт процента покрытия требований
 */
@Slf4j
@Component
public class TmsRequirementTracerAgent extends UnifiedTmsAgent {

    public TmsRequirementTracerAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry,
                AgentConfiguration.builder()
                        .domain(AgentDomain.ANALYSIS)
                        .name("requirement-tracer")
                        .description("Агент для трассировки требований и анализа покрытия тестами")
                        .skills(List.of(RequirementTracingSkill.NAME, "CoverageGapAnalysisSkill", "TestMappingSkill"))
                        .defaultMode(AgentMode.SINGLE)
                        .adaptiveEnrichment(true)
                        .ragEnabled(true)
                        .historyEnabled(false)
                        .examplesEnabled(true)
                        .build());
    }

    @Override
    @SuppressWarnings("unchecked")
    protected Mono<AgentResult> doExecute(AgentContext context) {
        String requirements = (String) context.getInput("requirementsText");
        List<GeneratedTestCase> generatedTests = (List<GeneratedTestCase>) context.getInput("generatedTests");

        if (requirements == null || requirements.isBlank()) {
            return Mono.just(AgentResult.failure(getAgentName(), "requirementsText is required"));
        }
        if (generatedTests == null || generatedTests.isEmpty()) {
            return Mono.just(new AgentResult(getName(), AgentResult.Status.SUCCESS, "Нет тестов для анализа.", Map.of()));
        }

        log.info("TmsRequirementTracerAgent: трассировка требований для {} тестов", generatedTests.size());

        // Конвертируем в формат для Skill
        List<Map<String, Object>> requirementsList = parseRequirements(requirements);
        List<Map<String, Object>> testCasesList = convertTestCases(generatedTests);

        // Создаём контекст для Skill
        RequirementTracingSkill.Context skillContext = RequirementTracingSkill.Context.of(
                null, requirementsList, testCasesList);

        // Обогащаем контекст для UnifiedTmsAgent
        Map<String, Object> modifiedPayload = new HashMap<>(context.payload() != null ? context.payload() : Map.of());
        modifiedPayload.put("skillName", RequirementTracingSkill.NAME);
        modifiedPayload.put("skillContext", skillContext);
        modifiedPayload.put("requirementsCount", requirementsList.size());
        modifiedPayload.put("testCasesCount", testCasesList.size());

        AgentContext enrichedContext = AgentContext.builder()
                .payload(modifiedPayload)
                .build();

        // Проверяем наличие Skill
        if (!hasSkill(RequirementTracingSkill.NAME)) {
            log.warn("RequirementTracingSkill not available, using fallback");
            return executeFallback(requirements, generatedTests);
        }

        // Выполняем через UnifiedTmsAgent
        return super.doExecute(enrichedContext)
                .onErrorResume(e -> {
                    log.warn("RequirementTracingSkill failed, using fallback: {}", e.getMessage());
                    return executeFallback(requirements, generatedTests);
                });
    }

    /**
     * Парсит требования в список.
     */
    private List<Map<String, Object>> parseRequirements(String requirements) {
        List<Map<String, Object>> list = new ArrayList<>();
        String[] lines = requirements.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (!line.isEmpty()) {
                Map<String, Object> req = new HashMap<>();
                req.put("id", "REQ-" + (i + 1));
                req.put("description", line);
                list.add(req);
            }
        }
        return list;
    }

    /**
     * Конвертирует тест-кейсы в формат для Skill.
     */
    private List<Map<String, Object>> convertTestCases(List<GeneratedTestCase> tests) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (GeneratedTestCase tc : tests) {
            Map<String, Object> map = new HashMap<>();
            map.put("id", tc.testName());
            map.put("title", tc.testName());
            map.put("type", tc.testType());
            map.put("code", tc.testCode());
            list.add(map);
        }
        return list;
    }

    /**
     * Fallback-реализация на случай отсутствия Skill.
     */
    private Mono<AgentResult> executeFallback(String requirements, List<GeneratedTestCase> tests) {
        log.info("Using fallback requirement tracing for {} tests", tests.size());

        return Mono.just(resultBuilder()
                .data("message", "RequirementTracingSkill not available")
                .data("testsCount", tests.size())
                .data("summary", "Трассировка требований недоступна")
                .analyzedAt()
                .buildWithTiming());
    }
}