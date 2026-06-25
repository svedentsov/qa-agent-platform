package com.svedentsov.qa.agent.security.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.security.model.AttackPersonas;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.SECURITY, tags = {"fuzzing", "security-testing", "idor", "test-generation"})
@RequiredArgsConstructor
public class FuzzingTestGeneratorAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;

    @Override
    public String getName() {
        return "fuzzing-test-generator";
    }

    @Override
    public String getDescription() {
        return "Генерирует Java/RestAssured код для RBAC Fuzzing теста, симулирующего IDOR атаку.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("extractedRules") && context.payload().containsKey("attackPersonas");
    }

    @Override
    @SuppressWarnings("unchecked")
    public Mono<AgentResult> execute(AgentContext context) {
        List<Map<String, String>> rbacRules = (List<Map<String, String>>) context.payload().get("extractedRules");
        AttackPersonas personas = toAttackPersonas(context.payload().get("attackPersonas"));

        try {
            String rbacJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(rbacRules);
            String personasJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(personas);
            return promptService.renderAsync("fuzzingTestGeneratorPrompt", Map.of(
                            "rbac_rules_json", rbacJson,
                            "personas_json", personasJson
                    )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED))
                    .map(tuple -> new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            "Код Fuzzing-теста успешно сгенерирован.",
                            Map.of("generatedFuzzTest", tuple.getT1())
                    ));
        } catch (JsonProcessingException e) {
            return Mono.error(new RuntimeException("Ошибка сериализации данных для Fuzzing-генератора", e));
        }
    }

    private AttackPersonas toAttackPersonas(Object rawPersonas) {
        if (rawPersonas instanceof AttackPersonas attackPersonas) {
            return attackPersonas;
        }
        return objectMapper.convertValue(rawPersonas, AttackPersonas.class);
    }
}
