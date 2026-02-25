package com.example.ragollama.cognitive;

import com.example.ragollama.agent.*;
import com.example.ragollama.shared.config.properties.AppProperties;
import com.example.ragollama.shared.exception.LlmJsonResponseParseException;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.tokenization.TokenizationService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.KNOWLEDGE, tags = {"knowledge-graph", "extraction", "neo4j", "nlp"})
@RequiredArgsConstructor
public class KnowledgeGraphExtractorAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;
    private final TokenizationService tokenizationService;
    private final AppProperties appProperties;

    private static final String PROMPT_TEMPLATE = "knowledgeGraphExtractorPrompt";
    private static final int OUTPUT_RESERVE_TOKENS = 1024;
    private static final int MIN_TEXT_TOKENS = 256;

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record KnowledgeGraph(List<GraphNode> nodes, List<GraphRelationship> relationships) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record GraphNode(String id, String label, Map<String, Object> properties) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record GraphRelationship(String source, String target, String type) {
    }

    @Override
    public String getName() {
        return "knowledge-graph-extractor";
    }

    @Override
    public String getDescription() {
        return "Извлекает из текста сущности и связи для построения графа знаний.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("text_content");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String textContent = (String) context.payload().get("text_content");
        
        return calculateMaxTextTokens()
                .flatMap(maxTextTokens -> {
                    String safeText = tokenizationService.truncate(textContent, maxTextTokens);
                    log.debug("Graph extraction: text truncated from {} to {} tokens (max allowed: {})",
                            tokenizationService.countTokens(textContent),
                            tokenizationService.countTokens(safeText),
                            maxTextTokens);
                    
                    return promptService.renderAsync(PROMPT_TEMPLATE, Map.of("text_content", safeText))
                            .flatMap(promptString -> performExtractionWithRetry(new Prompt(promptString)));
                })
                .map(graph -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Successfully extracted " + (graph.nodes() != null ? graph.nodes().size() : 0) + " nodes",
                        Map.of("knowledgeGraph", graph)
                ));
    }

    /**
     * Вычисляет максимальное количество токенов для текста на основе:
     * contextWindow - promptTokens - outputReserve
     */
    private Mono<Integer> calculateMaxTextTokens() {
        return promptService.renderAsync(PROMPT_TEMPLATE, Map.of("text_content", ""))
                .map(emptyPrompt -> {
                    int promptTokens = tokenizationService.countTokens(emptyPrompt);
                    int contextWindow = appProperties.context().maxTokens();
                    int maxTextTokens = contextWindow - promptTokens - OUTPUT_RESERVE_TOKENS;
                    
                    log.info("Context calculation: window={}, promptTokens={}, outputReserve={}, calculatedMaxText={}",
                            contextWindow, promptTokens, OUTPUT_RESERVE_TOKENS, maxTextTokens);
                    
                    if (maxTextTokens < MIN_TEXT_TOKENS) {
                        log.warn("Calculated max text tokens ({}) is below minimum ({}). Using minimum. " +
                                "Context window: {}, Prompt tokens: {}, Output reserve: {}",
                                maxTextTokens, MIN_TEXT_TOKENS, contextWindow, promptTokens, OUTPUT_RESERVE_TOKENS);
                        return MIN_TEXT_TOKENS;
                    }
                    
                    return maxTextTokens;
                });
    }

    private Mono<KnowledgeGraph> performExtractionWithRetry(Prompt prompt) {
        return llmClient.callChat(prompt, ModelCapability.BALANCED, true)
                .map(tuple -> parseLlmResponse(tuple.getT1()))
                .retryWhen(Retry.backoff(1, Duration.ofSeconds(1))
                        .filter(e -> e instanceof LlmJsonResponseParseException)
                        .doBeforeRetry(retrySignal -> log.warn("Retrying graph extraction due to invalid JSON...")));
    }

    private KnowledgeGraph parseLlmResponse(String jsonResponse) {
        String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
        if (cleanedJson.isEmpty()) {
            return new KnowledgeGraph(Collections.emptyList(), Collections.emptyList());
        }
        try {
            return objectMapper.readValue(cleanedJson, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            throw new LlmJsonResponseParseException("JSON syntax error in LLM response", e, jsonResponse);
        }
    }
}
