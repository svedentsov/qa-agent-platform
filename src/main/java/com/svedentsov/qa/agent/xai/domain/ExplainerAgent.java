package com.svedentsov.qa.agent.xai.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.KNOWLEDGE, tags = {"xai", "explanation", "interpretability"})
@RequiredArgsConstructor
public class ExplainerAgent implements ToolAgent {

    private static final String QUESTION = "question";
    private static final String CONTEXT = "context";

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;

    @Override
    public String getName() {
        return "explainer";
    }

    @Override
    public String getDescription() {
        return "Объясняет предоставленный технический контекст (например, отчет другого агента) в ответ на вопрос пользователя.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        Map<String, Object> payload = payload(context);
        return hasText(question(payload)) && requestContext(payload) != null;
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = payload(context);
        String question = question(payload);
        Object requestContext = requestContext(payload);
        String modelName = nullableText(payload.get("modelName"));
        if (requestContext == null) {
            requestContext = Map.of("notice", "Контекст не передан.");
        }
        try {
            Map<String, Object> contextForPrompt = Map.of(
                    "summary", "Это технические данные, которые нужно объяснить.",
                    "data", requestContext
            );
            String contextAsJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(contextForPrompt);
            return promptService.renderAsync("explainerAgentPrompt", Map.of(
                            "question", question,
                            "contextJson", contextAsJson
                    )).flatMap(promptString -> {
                        long startedNanos = System.nanoTime();
                        return llmClient.callChatWithTokenUsage(
                                        new Prompt(promptString),
                                        ModelCapability.BALANCED,
                                        false,
                                        false,
                                        null,
                                        modelName
                                )
                                .map(usage -> result(usage, elapsedMillis(startedNanos)));
                    });
        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка сериализации контекста для ExplainerAgent", e));
        }
    }

    private Map<String, Object> payload(AgentContext context) {
        return context == null || context.payload() == null ? Map.of() : context.payload();
    }

    private String question(Map<String, Object> payload) {
        return text(payload.get(QUESTION));
    }

    private Object requestContext(Map<String, Object> payload) {
        return payload.get(CONTEXT);
    }

    private String text(Object value) {
        return value == null ? "" : Objects.toString(value, "").trim();
    }

    private String nullableText(Object value) {
        String text = text(value);
        return text.isBlank() ? null : text;
    }

    private AgentResult result(LlmClient.TokenUsageResult usage, long durationMs) {
        Map<String, Object> generation = new LinkedHashMap<>();
        if (usage.modelName() != null && !usage.modelName().isBlank()) {
            generation.put("modelName", usage.modelName());
        }
        generation.put("promptTokens", usage.promptTokens());
        generation.put("completionTokens", usage.completionTokens());
        generation.put("totalTokens", usage.totalTokens());
        generation.put("durationMs", durationMs);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("explanation", usage.text());
        details.put("generation", generation);
        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                "Объяснение успешно сгенерировано.",
                details
        );
    }

    private long elapsedMillis(long startedNanos) {
        return Math.max(0L, (System.nanoTime() - startedNanos) / 1_000_000L);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
