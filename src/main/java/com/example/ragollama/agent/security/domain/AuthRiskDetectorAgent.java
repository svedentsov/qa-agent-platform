package com.example.ragollama.agent.security.domain;

import com.example.ragollama.agent.*;
import com.example.ragollama.agent.security.model.AuthRisk;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * QA-агент, который анализирует извлеченные правила доступа на предмет
 * потенциальных рисков безопасности, таких как нарушение принципа
 * наименьших привилегий.
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3)
@RequiredArgsConstructor
public class AuthRiskDetectorAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "auth-risk-detector";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Анализирует список правил RBAC/ACL и выявляет потенциальные риски безопасности.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("extractedRules");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @SuppressWarnings("unchecked")
    public Mono<AgentResult> execute(AgentContext context) {
        List<Map<String, String>> extractedRules = (List<Map<String, String>>) context.payload()
                .getOrDefault("extractedRules", Collections.emptyList());

        if (extractedRules.isEmpty()) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Анализ рисков не проводился, так как не было найдено правил доступа.",
                    Map.of("risks", Collections.emptyList())
            ));
        }

        try {
            String rulesAsJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(extractedRules);
            return promptService.renderAsync("authRiskDetectorPrompt", Map.of("rulesAsJson", rulesAsJson))
                    .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                    .map(tuple -> parseLlmResponse(tuple.getT1()))
                    .map(risks -> {
                        String summary = String.format("Анализ рисков завершен. Найдено %d потенциальных проблем.", risks.size());
                        log.info(summary);
                        return new AgentResult(
                                getName(),
                                AgentResult.Status.SUCCESS,
                                summary,
                                Map.of("risks", risks)
                        );
                    });
        } catch (JsonProcessingException e) {
            log.error("Не удалось сериализовать правила доступа в JSON", e);
            return Mono.error(new ProcessingException("Ошибка сериализации правил RBAC.", e));
        }
    }

    private List<AuthRisk> parseLlmResponse(String llmResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(llmResponse);
            if (cleanedJson.isEmpty() || "[]".equals(cleanedJson)) {
                return Collections.emptyList();
            }
            return objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-ответ от LLM для AuthRisk: {}", llmResponse, e);
            throw new ProcessingException("LLM вернула невалидный JSON для AuthRisk.", e);
        }
    }
}
