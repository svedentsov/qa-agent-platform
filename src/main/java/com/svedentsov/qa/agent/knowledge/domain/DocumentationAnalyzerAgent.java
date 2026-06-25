package com.svedentsov.qa.agent.knowledge.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.knowledge.model.ExtractedRequirement;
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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Агент для анализа документации и извлечения требований.
 * Выявляет функциональные требования, бизнес-правила, API-эндпоинты и пользовательские сценарии.
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.ANALYTICS, tags = {"documentation", "requirements", "analysis"})
@RequiredArgsConstructor
public class DocumentationAnalyzerAgent implements ToolAgent {

    public static final String DOCUMENT_CONTENT_KEY = "documentContent";
    public static final String DOCUMENT_TITLE_KEY = "documentTitle";
    public static final String ANALYSIS_TYPE_KEY = "analysisType";

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "documentation-analyzer-agent";
    }

    @Override
    public String getDescription() {
        return "Анализирует документацию и извлекает требования, бизнес-правила, API-эндпоинты и пользовательские сценарии.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(DOCUMENT_CONTENT_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String documentContent = (String) context.payload().get(DOCUMENT_CONTENT_KEY);
        String documentTitle = (String) context.payload().getOrDefault(DOCUMENT_TITLE_KEY, "Untitled Document");
        String analysisType = (String) context.payload().getOrDefault(ANALYSIS_TYPE_KEY, "FULL");

        log.info("DocumentationAnalyzerAgent: анализ документа '{}' типа {}", documentTitle, analysisType);

        Map<String, Object> promptParams = Map.of(
                "documentContent", documentContent,
                "documentTitle", documentTitle,
                "analysisType", analysisType
        );

        return promptService.renderAsync("documentationAnalysisPrompt", promptParams)
                .flatMap(promptString -> llmClient.callChat(
                        new Prompt(promptString),
                        ModelCapability.BALANCED,
                        true
                ))
                .map(tuple -> parseLlmResponse(tuple.getT1()))
                .map(requirements -> buildSuccessResult(requirements, documentTitle))
                .onErrorResume(e -> {
                    log.error("DocumentationAnalyzerAgent: ошибка анализа", e);
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка анализа документации: " + e.getMessage(),
                            Map.of()
                    ));
                });
    }

    private List<ExtractedRequirement> parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                log.warn("Не удалось извлечь JSON из ответа LLM. Ответ: {}", jsonResponse);
                return Collections.emptyList();
            }
            JsonNode root = objectMapper.readTree(cleanedJson);
            JsonNode requirementsNode = unwrapRequirementsNode(root);
            if (requirementsNode == null || requirementsNode.isNull()) {
                return Collections.emptyList();
            }
            return toRequirements(requirementsNode);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            log.error("Не удалось распарсить JSON-ответ от LLM: {}", jsonResponse, e);
            throw new ProcessingException("LLM вернула невалидный JSON для требований.", e);
        }
    }

    private List<ExtractedRequirement> toRequirements(JsonNode requirementsNode) throws JsonProcessingException {
        if (!requirementsNode.isArray()) {
            ExtractedRequirement requirement = toRequirement(requirementsNode, 1);
            return requirement == null ? Collections.emptyList() : List.of(requirement);
        }

        List<ExtractedRequirement> requirements = new ArrayList<>();
        for (JsonNode item : requirementsNode) {
            ExtractedRequirement requirement = toRequirement(item, requirements.size() + 1);
            if (requirement != null) {
                requirements.add(requirement);
            }
        }
        return requirements;
    }

    private ExtractedRequirement toRequirement(JsonNode item, int index) throws JsonProcessingException {
        if (item == null || item.isNull()) {
            return null;
        }
        if (item.isTextual()) {
            String text = item.asText("").trim();
            if (text.isBlank() || looksLikeJsonFragment(text)) {
                return null;
            }
            return ExtractedRequirement.simple("REQ-" + index, titleFrom(text), "FUNCTIONAL", text);
        }
        if (!item.isObject()) {
            return null;
        }

        String description = textField(item, "description", textField(item, "rawText", ""));
        String title = textField(item, "title", titleFrom(description));
        return new ExtractedRequirement(
                textField(item, "id", "REQ-" + index),
                title,
                description,
                textField(item, "type", "FUNCTIONAL"),
                textField(item, "priority", "MEDIUM"),
                textField(item, "source", ""),
                stringList(item.get("acceptanceCriteria")),
                stringList(item.get("relatedEntities")),
                textField(item, "rawText", description)
        );
    }

    private boolean looksLikeJsonFragment(String text) {
        return text.contains("\":") || text.contains("\":[") || text.contains("\":{");
    }

    private String textField(JsonNode node, String field, String defaultValue) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return defaultValue;
        }
        if (value.isTextual()) {
            return value.asText();
        }
        return value.toString();
    }

    private List<String> stringList(JsonNode node) throws JsonProcessingException {
        if (node == null || node.isNull()) {
            return List.of();
        }
        if (node.isArray()) {
            List<String> values = new ArrayList<>();
            for (JsonNode item : node) {
                if (!item.isNull()) {
                    values.add(item.isTextual() ? item.asText() : item.toString());
                }
            }
            return values;
        }
        if (node.isTextual()) {
            String value = node.asText().trim();
            return value.isBlank() ? List.of() : List.of(value);
        }
        return objectMapper.convertValue(node, new TypeReference<>() {
        });
    }

    private String titleFrom(String text) {
        if (text == null || text.isBlank()) {
            return "Requirement";
        }
        String normalized = text.replaceAll("\\s+", " ").trim();
        return normalized.length() <= 80 ? normalized : normalized.substring(0, 77) + "...";
    }

    private JsonNode unwrapRequirementsNode(JsonNode root) {
        if (root == null || root.isNull() || root.isArray()) {
            return root;
        }
        for (String field : List.of("requirements", "extractedRequirements", "items", "data", "results")) {
            JsonNode node = root.get(field);
            if (node != null) {
                return node;
            }
        }
        return root;
    }

    private AgentResult buildSuccessResult(List<ExtractedRequirement> requirements, String documentTitle) {
        // Подсчет по типам требований
        long functionalCount = requirements.stream()
                .filter(r -> "FUNCTIONAL".equalsIgnoreCase(r.type()))
                .count();
        long businessCount = requirements.stream()
                .filter(r -> "BUSINESS_RULE".equalsIgnoreCase(r.type()))
                .count();
        long apiCount = requirements.stream()
                .filter(r -> "API_ENDPOINT".equalsIgnoreCase(r.type()))
                .count();
        long userScenarioCount = requirements.stream()
                .filter(r -> "USER_SCENARIO".equalsIgnoreCase(r.type()))
                .count();

        String summary = String.format(
                "Извлечено %d требований из документа '%s': %d функциональных, %d бизнес-правил, %d API, %d сценариев",
                requirements.size(), documentTitle, functionalCount, businessCount, apiCount, userScenarioCount);

        log.info(summary);

        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                summary,
                Map.of(
                        "requirements", requirements,
                        "count", requirements.size(),
                        "functionalCount", functionalCount,
                        "businessRuleCount", businessCount,
                        "apiEndpointCount", apiCount,
                        "userScenarioCount", userScenarioCount,
                        "sourceDocument", documentTitle
                )
        );
    }
}
