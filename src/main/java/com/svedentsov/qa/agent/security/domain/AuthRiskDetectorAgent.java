package com.svedentsov.qa.agent.security.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.security.model.AuthRisk;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.SECURITY, tags = {"auth", "rbac", "security", "risk-analysis"})
@RequiredArgsConstructor
public class AuthRiskDetectorAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "auth-risk-detector";
    }

    @Override
    public String getDescription() {
        return "Анализирует список правил RBAC/ACL и выявляет потенциальные риски безопасности.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("extractedRules");
    }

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
            JsonNode root = objectMapper.readTree(cleanedJson);
            JsonNode risksNode = extractRisksNode(root);
            if (risksNode == null || risksNode.isNull()) {
                return Collections.emptyList();
            }
            if (risksNode.isArray()) {
                return objectMapper.convertValue(risksNode, new TypeReference<>() {
                });
            }
            if (risksNode.isObject()) {
                return List.of(objectMapper.convertValue(risksNode, AuthRisk.class));
            }
            return Collections.emptyList();
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-ответ от LLM для AuthRisk: {}", llmResponse, e);
            throw new ProcessingException("LLM вернула невалидный JSON для AuthRisk.", e);
        }
    }

    private JsonNode extractRisksNode(JsonNode root) {
        if (root == null || root.isArray()) {
            return root;
        }
        for (String fieldName : List.of("risks", "authRisks", "findings", "items", "results")) {
            JsonNode candidate = root.get(fieldName);
            if (candidate != null) {
                return candidate;
            }
        }
        if (root.has("riskLevel") || root.has("description")) {
            return root;
        }
        return null;
    }
}
