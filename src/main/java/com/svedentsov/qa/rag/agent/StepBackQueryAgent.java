package com.svedentsov.qa.rag.agent;

import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

@Slf4j
@Component
@Order(30)
@RequiredArgsConstructor
public class StepBackQueryAgent implements QueryEnhancementAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;

    @Override
    public Mono<List<String>> enhance(String originalQuery) {
        return promptService.renderAsync("stepBackPrompt", Map.of("query", originalQuery))
                .flatMap(promptString -> {
                    Prompt prompt = new Prompt(promptString);
                    return llmClient.callChat(prompt, ModelCapability.FASTEST);
                })
                .map(tuple -> {
                    String stepBackQuery = tuple.getT1();
                    log.info("Step-Back: для запроса '{}' сгенерирован концептуальный запрос '{}'", originalQuery, stepBackQuery);
                    return List.of(stepBackQuery);
                });
    }
}
