package com.example.ragollama.agent.xai.domain;

import com.example.ragollama.agent.*;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.KNOWLEDGE, tags = {"xai", "explanation", "interpretability"})
@RequiredArgsConstructor
public class ExplainerAgent implements ToolAgent {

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
        return context.payload().containsKey("userQuestion") && context.payload().containsKey("technicalContext");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String userQuestion = (String) context.payload().get("userQuestion");
        Object technicalContext = context.payload().get("technicalContext");
        try {
            Map<String, Object> contextForPrompt = Map.of(
                    "summary", "Это технические данные, которые нужно объяснить.",
                    "data", technicalContext
            );
            String contextAsJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(contextForPrompt);
            return promptService.renderAsync("explainerAgentPrompt", Map.of(
                            "userQuestion", userQuestion,
                            "technicalContextJson", contextAsJson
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
}
