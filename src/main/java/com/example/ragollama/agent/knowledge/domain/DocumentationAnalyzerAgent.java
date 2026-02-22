package com.example.ragollama.agent.knowledge.domain;

import com.example.ragollama.agent.AgentCategory;
import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.agent.knowledge.model.ExtractedRequirement;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Агент для анализа документации и извлечения требований.
 * Выявляет функциональные требования, бизнес-правила, API-эндпоинты и пользовательские сценарии.
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.ANALYTICS, tags = {"documentation", "requirements", "analysis"})
@RequiredArgsConstructor
public class DocumentationAnalyzerAgent implements ToolAgent {

    public static final String DOCUMENT_CONTENT_KEY = "documentContent";
    public static final String DOCUMENT_TITLE_KEY = "documentTitle";
    public static final String ANALYSIS_TYPE_KEY = "analysisType";

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "documentation-analyzer-agent";
    }

    @Override
    public String getDescription() {
        return "Анализирует документацию и извлекает требования, бизнес-правила, API-эндпоинты и пользовательские сценарии.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(DOCUMENT_CONTENT_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String documentContent = (String) context.payload().get(DOCUMENT_CONTENT_KEY);
        String documentTitle = (String) context.payload().getOrDefault(DOCUMENT_TITLE_KEY, "Untitled Document");
        String analysisType = (String) context.payload().getOrDefault(ANALYSIS_TYPE_KEY, "FULL");

        log.info("DocumentationAnalyzerAgent: анализ документа '{}' типа {}", documentTitle, analysisType);

        Map<String, Object> promptParams = Map.of(
                "documentContent", documentContent,
                "documentTitle", documentTitle,
                "analysisType", analysisType
        );

        return promptService.renderAsync("documentationAnalysisPrompt", promptParams)
                .flatMap(promptString -> llmClient.callChat(
                        new Prompt(promptString),
                        ModelCapability.BALANCED,
                        true
                ))
                .map(tuple -> parseLlmResponse(tuple.getT1()))
                .map(requirements -> buildSuccessResult(requirements, documentTitle))
                .onErrorResume(e -> {
                    log.error("DocumentationAnalyzerAgent: ошибка анализа", e);
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка анализа документации: " + e.getMessage(),
                            Map.of()
                    ));
                });
    }

    private List<ExtractedRequirement> parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                log.warn("Не удалось извлечь JSON из ответа LLM. Ответ: {}", jsonResponse);
                return Collections.emptyList();
            }
            return objectMapper.readValue(cleanedJson, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-ответ от LLM: {}", jsonResponse, e);
            throw new ProcessingException("LLM вернула невалидный JSON для требований.", e);
        }
    }

    private AgentResult buildSuccessResult(List<ExtractedRequirement> requirements, String documentTitle) {
        // Подсчет по типам требований
        long functionalCount = requirements.stream()
                .filter(r -> "FUNCTIONAL".equalsIgnoreCase(r.type()))
                .count();
        long businessCount = requirements.stream()
                .filter(r -> "BUSINESS_RULE".equalsIgnoreCase(r.type()))
                .count();
        long apiCount = requirements.stream()
                .filter(r -> "API_ENDPOINT".equalsIgnoreCase(r.type()))
                .count();
        long userScenarioCount = requirements.stream()
                .filter(r -> "USER_SCENARIO".equalsIgnoreCase(r.type()))
                .count();

        String summary = String.format(
                "Извлечено %d требований из документа '%s': %d функциональных, %d бизнес-правил, %d API, %d сценариев",
                requirements.size(), documentTitle, functionalCount, businessCount, apiCount, userScenarioCount);

        log.info(summary);

        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                summary,
                Map.of(
                        "requirements", requirements,
                        "count", requirements.size(),
                        "functionalCount", functionalCount,
                        "businessRuleCount", businessCount,
                        "apiEndpointCount", apiCount,
                        "userScenarioCount", userScenarioCount,
                        "sourceDocument", documentTitle
                )
        );
    }
}
