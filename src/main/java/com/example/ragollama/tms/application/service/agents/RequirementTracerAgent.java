package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentCategory;
import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.domain.model.GeneratedTestCase;
import com.example.ragollama.agent.testanalysis.model.TestOracleReport;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

/**
 * L3 Specialist Agent для трассировки требований.
 * Анализирует сгенерированные тесты, связывает их с требованиями и находит пробелы в покрытии.
 * 
 * Мигрирован на UnifiedLlmClient для унифицированных LLM вызовов.
 */
@Slf4j
@Component
@AgentMetadata(
        level = AgentLevel.L3, 
        category = AgentCategory.XAI, 
        tags = {"traceability", "requirements", "coverage", "test-mapping"},
        categories = {"TESTING", "TRACEABILITY"},
        requiresApproval = false
)
public class RequirementTracerAgent extends TestCaseAgent {

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    public RequirementTracerAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil) {
        super(eventService);
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
        this.jsonExtractorUtil = jsonExtractorUtil;
    }

    @Override
    public AgentMetadata getMetadata() {
        return this.getClass().getAnnotation(AgentMetadata.class);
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

        try {
            String testsJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(generatedTests);
            return llmClient.callWithTemplateForJson("requirement-tracer", Map.of(
                            "requirements", requirements,
                            "generated_tests_json", testsJson
                    ), ModelCapability.BALANCED)
                    .map(this::parseLlmResponse)
                    .map(report -> new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            report.overallAssessment(),
                            Map.of("traceabilityReport", report)
                    ));
        } catch (JsonProcessingException e) {
            return Mono.just(AgentResult.failure(getAgentName(), "Ошибка сериализации тестов: " + e.getMessage()));
        }
    }

    private TestOracleReport parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, TestOracleReport.class);
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-ответ от RequirementTracerAgent LLM: {}", jsonResponse, e);
            throw new ProcessingException("RequirementTracerAgent LLM вернул невалидный JSON.", e);
        }
    }
}
