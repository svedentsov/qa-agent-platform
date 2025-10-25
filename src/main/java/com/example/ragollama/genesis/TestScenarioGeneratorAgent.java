package com.example.ragollama.genesis;

import com.example.ragollama.agent.*;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * L3 Агент-Специалист, который генерирует описания тест-кейсов
 * на основе концептов и связанных с ними "режимов отказа".
 */
@Component
@AgentMetadata(level = AgentLevel.L3)
@RequiredArgsConstructor
public class TestScenarioGeneratorAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;

    @Override
    public String getName() {
        return "test-scenario-generator-agent";
    }

    @Override
    public String getDescription() {
        return "Генерирует описания негативных и граничных тест-кейсов.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("code_concept") && context.payload().containsKey("failure_concept");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String codeConcept = (String) context.payload().get("code_concept");
        String failureConcept = (String) context.payload().get("failure_concept");

        String promptString = promptService.render("testScenarioPrompt", Map.of(
                "code_concept", codeConcept,
                "failure_concept", failureConcept
        ));

        return llmClient.callChat(new Prompt(promptString), ModelCapability.FASTEST, true)
                .map(tuple -> {
                    try {
                        Map<String, String> result = objectMapper.readValue(tuple.getT1(), Map.class);
                        return new AgentResult(
                                getName(),
                                AgentResult.Status.SUCCESS,
                                "Сценарий теста сгенерирован.",
                                Map.of("title", result.get("title"), "description", result.get("description"))
                        );
                    } catch (JsonProcessingException e) {
                        throw new RuntimeException(e);
                    }
                });
    }
}
