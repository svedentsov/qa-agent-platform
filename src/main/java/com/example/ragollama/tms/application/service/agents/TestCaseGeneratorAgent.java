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
import com.example.ragollama.tms.domain.model.TestCaseGenerationResult;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * L3 Specialist Agent для генерации тест-кейсов.
 * Поддерживает генерацию различных типов тестов: positive, negative, edge case.
 * 
 * Мигрирован на UnifiedLlmClient для унифицированных LLM вызовов.
 */
@Slf4j
@Component
@AgentMetadata(
        level = AgentLevel.L3, 
        category = AgentCategory.TESTING, 
        tags = {"test-case", "generation", "qa"},
        categories = {"TESTING", "GENERATION"},
        requiresApproval = false
)
public class TestCaseGeneratorAgent extends TestCaseAgent {

    public static final String REQUIREMENTS_KEY = "requirementsText";
    public static final String TEST_TYPES_KEY = "testTypes";
    public static final String COUNT_KEY = "count";
    public static final String CONTEXT_KEY = "additionalContext";

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    public TestCaseGeneratorAgent(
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
    protected Mono<AgentResult> doExecute(AgentContext context) {
        String requirementsText = (String) context.getInput(REQUIREMENTS_KEY);

        @SuppressWarnings("unchecked")
        List<String> testTypes = (List<String>) context.getInputOrDefault(
                TEST_TYPES_KEY, List.of("POSITIVE", "NEGATIVE", "EDGE_CASE"));

        int count = ((Number) context.getInputOrDefault(COUNT_KEY, 5)).intValue();
        String additionalContext = (String) context.getInputOrDefault(CONTEXT_KEY, "");

        log.info("TestCaseGeneratorAgent: генерация {} тест-кейсов типов {} для требований.",
                count, testTypes);

        Map<String, Object> promptParams = Map.of(
                "requirements", requirementsText,
                "testTypes", String.join(", ", testTypes),
                "count", count,
                "additionalContext", additionalContext
        );

        return llmClient.callWithTemplateForJson("test-case-generation", promptParams, ModelCapability.BALANCED)
                .map(this::parseLlmResponse)
                .map(testCases -> {
                    // Подсчет по типам
                    long positiveCount = testCases.stream()
                            .filter(tc -> "POSITIVE".equalsIgnoreCase(tc.type())).count();
                    long negativeCount = testCases.stream()
                            .filter(tc -> "NEGATIVE".equalsIgnoreCase(tc.type())).count();
                    long edgeCount = testCases.stream()
                            .filter(tc -> "EDGE_CASE".equalsIgnoreCase(tc.type())).count();

                    String summary = String.format(
                            "Создано %d тест-кейсов: %d positive, %d negative, %d edge case",
                            testCases.size(), positiveCount, negativeCount, edgeCount);

                    log.info(summary);

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of(
                                    "testCases", testCases,
                                    "count", testCases.size(),
                                    "positiveCount", positiveCount,
                                    "negativeCount", negativeCount,
                                    "edgeCaseCount", edgeCount
                            )
                    );
                })
                .onErrorResume(e -> {
                    log.error("TestCaseGeneratorAgent: ошибка генерации", e);
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка генерации тест-кейсов: " + e.getMessage(),
                            Map.of()
                    ));
                });
    }

    private List<TestCaseGenerationResult> parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                log.warn("Не удалось извлечь JSON из ответа LLM. Ответ: {}", jsonResponse);
                return Collections.emptyList();
            }
            return objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-ответ от LLM для TestCase: {}", jsonResponse, e);
            throw new ProcessingException("LLM вернула невалидный JSON для TestCase.", e);
        }
    }
}
