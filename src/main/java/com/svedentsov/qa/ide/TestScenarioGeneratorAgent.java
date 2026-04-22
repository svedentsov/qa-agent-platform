package com.svedentsov.qa.ide;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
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
@AgentMetadata(
        level = AgentLevel.L3,
        category = AgentCategory.TESTING,
        tags = {"test-scenario", "generation", "edge-cases"},
        promptTemplateName = "testScenarioPrompt"
)
@RequiredArgsConstructor
public class TestScenarioGeneratorAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;

    @Override
    public String getName() {
        return "test-scenario-generator";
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
        return promptService.renderAsync("testScenarioPrompt", Map.of(
                "code_concept", codeConcept,
                "failure_concept", failureConcept
        )).flatMap(promptString -> {
            return llmClient.callChat(new Prompt(promptString), ModelCapability.FASTEST, true);
        }).map(tuple -> {
            try {
                @SuppressWarnings("unchecked")
                Map<String, String> result = objectMapper.readValue(tuple.getT1(), Map.class);
                return new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Сценарий теста сгенерирован.",
                        Map.of("title", result.get("title"), "description", result.get("description"))
                );
            } catch (JsonProcessingException e) {
                throw new RuntimeException("Ошибка парсинга ответа LLM", e);
            }
        });
    }
}
