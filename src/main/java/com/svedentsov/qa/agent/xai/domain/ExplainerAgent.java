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
                    )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED))
                    .map(tuple -> new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            "Объяснение успешно сгенерировано.",
                            Map.of("explanation", tuple.getT1())
                    ));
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

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
