package com.svedentsov.qa.scaffolding;

import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.CODE_GENERATION, tags = {"service-layer", "code-generation", "spring"})
@RequiredArgsConstructor
public class ServiceLayerAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;

    @Override
    public String getName() {
        return "service-layer";
    }

    @Override
    public String getDescription() {
        return "Генерирует код для метода в @Service на основе User Story.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("user_story") && context.payload().containsKey("api_contract");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String userStory = (String) context.payload().get("user_story");
        Map<?, ?> apiContract = context.payload().get("api_contract") instanceof Map<?, ?> map ? map : Map.of();
        return promptService.renderAsync("serviceLayerPrompt", Map.of(
                        "user_story", userStory,
                        "dto_code", stringValue(apiContract, "dto_code", "dtoCode"),
                        "controller_code", stringValue(apiContract, "controller_code", "controllerCode")
                )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED))
                .map(tuple -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Код сервисного слоя успешно сгенерирован.",
                        Map.of("service_code", tuple.getT1())
                ));
    }

    private String stringValue(Map<?, ?> values, String primaryKey, String fallbackKey) {
        Object value = values.containsKey(primaryKey) ? values.get(primaryKey) : values.get(fallbackKey);
        return value == null ? "" : String.valueOf(value);
    }
}
