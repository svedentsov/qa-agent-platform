package com.example.ragollama.agent.security.domain;

import com.example.ragollama.agent.*;
import com.example.ragollama.agent.security.model.AttackPersonas;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.SECURITY, tags = {"persona", "security-testing", "rbac", "attack-simulation"})
@RequiredArgsConstructor
public class PersonaGeneratorAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "persona-generator";
    }

    @Override
    public String getDescription() {
        return "Генерирует набор атакующих и легитимных персон на основе правил RBAC.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("extractedRules");
    }

    @Override
    @SuppressWarnings("unchecked")
    public Mono<AgentResult> execute(AgentContext context) {
        List<Map<String, String>> rbacRules = (List<Map<String, String>>) context.payload().get("extractedRules");
        if (rbacRules.isEmpty()) {
            return Mono.just(new AgentResult(getName(), AgentResult.Status.SUCCESS, "Правила RBAC не найдены, генерация персон пропущена.", Map.of()));
        }

        try {
            String rbacJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(rbacRules);
            return promptService.renderAsync("personaGeneratorPrompt", Map.of("rbac_rules_json", rbacJson))
                    .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                    .map(tuple -> parseLlmResponse(tuple.getT1()))
                    .map(attackPersonas -> new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            "Персоны для атаки успешно сгенерированы.",
                            Map.of("attackPersonas", attackPersonas)
                    ));
        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка сериализации правил RBAC", e));
        }
    }

    private AttackPersonas parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, AttackPersonas.class);
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-ответ от Persona Generator LLM: {}", jsonResponse, e);
            throw new ProcessingException("Persona Generator LLM вернул невалидный JSON.", e);
        }
    }
}
