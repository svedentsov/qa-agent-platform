package com.svedentsov.qa.shared.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.shared.exception.ProcessingException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class OpenAiResponsesClient {

    private final WebClient webClient;
    private final LlmRouterService.LlmProperties llmProperties;

    public OpenAiResponsesClient(
            WebClient.Builder webClientBuilder,
            LlmRouterService.LlmProperties llmProperties) {
        this.llmProperties = llmProperties;
        this.webClient = webClientBuilder
                .baseUrl(normalizeBaseUrl(openAiProperties().getBaseUrl()))
                .build();
    }

    public Mono<OpenAiResponse> call(String prompt, OpenAiRequestOptions options) {
        LlmRouterService.LlmProperties.OpenAi properties = openAiProperties();
        if (!properties.isEnabled()) {
            return Mono.error(new ProcessingException(
                    "Поставщик OpenAI отключен. Для вызовов во время выполнения задайте app.llm.openai.enabled=true."));
        }
        return webClient.post()
                .uri("responses")
                .headers(headers -> applyHeaders(headers, properties))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(buildRequestBody(prompt, options))
                .retrieve()
                .onStatus(
                        status -> status.is4xxClientError() || status.is5xxServerError(),
                        response -> response.bodyToMono(String.class)
                                .defaultIfEmpty("")
                                .map(body -> new ProcessingException(
                                        "OpenAI Responses API вернул HTTP " + response.statusCode().value()
                                                + sanitizeErrorBody(body))))
                .bodyToMono(JsonNode.class)
                .map(this::parseResponse);
    }

    Map<String, Object> buildRequestBody(String prompt, OpenAiRequestOptions options) {
        OpenAiRequestOptions safeOptions = options == null
                ? new OpenAiRequestOptions(null, false, null, null)
                : options;
        if (!hasText(safeOptions.model())) {
            throw new ProcessingException("Модель OpenAI не настроена для вызова во время выполнения.");
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", safeOptions.model().trim());
        body.put("input", List.of(Map.of(
                "role", "user",
                "content", List.of(Map.of(
                        "type", "input_text",
                        "text", prompt == null ? "" : prompt
                ))
        )));
        body.put("store", false);
        if (safeOptions.maxOutputTokens() != null && safeOptions.maxOutputTokens() > 0) {
            body.put("max_output_tokens", safeOptions.maxOutputTokens());
        }
        if (safeOptions.hasJsonSchema()) {
            body.put("text", Map.of(
                    "format", jsonSchemaFormat(safeOptions.jsonSchema())
            ));
        } else if (safeOptions.json()) {
            body.put("text", Map.of(
                    "format", Map.of("type", "json_object")
            ));
        }
        return body;
    }

    private Map<String, Object> jsonSchemaFormat(JsonSchemaResponseFormat schema) {
        Map<String, Object> format = new LinkedHashMap<>();
        format.put("type", "json_schema");
        format.put("name", schema.name());
        format.put("schema", schema.schema());
        format.put("strict", schema.strict());
        return format;
    }

    OpenAiResponse parseResponse(JsonNode root) {
        if (root == null || root.isNull()) {
            throw new ProcessingException("OpenAI Responses API вернул пустой ответ.");
        }
        JsonNode error = root.path("error");
        if (error.isObject()) {
            String message = error.path("message").asText("неизвестная ошибка");
            throw new ProcessingException("OpenAI Responses API вернул ошибку: " + message);
        }

        String text = extractText(root);
        if (!hasText(text)) {
            throw new ProcessingException("OpenAI Responses API не вернул текст результата.");
        }

        JsonNode usage = root.path("usage");
        long inputTokens = firstLong(usage, "input_tokens", "prompt_tokens");
        long outputTokens = firstLong(usage, "output_tokens", "completion_tokens");
        return new OpenAiResponse(text, inputTokens, outputTokens);
    }

    private void applyHeaders(HttpHeaders headers, LlmRouterService.LlmProperties.OpenAi properties) {
        if (hasText(properties.getOrganization())) {
            headers.set("OpenAI-Organization", properties.getOrganization().trim());
        }
        if (hasText(properties.getProject())) {
            headers.set("OpenAI-Project", properties.getProject().trim());
        }
    }

    private String extractText(JsonNode root) {
        JsonNode outputText = root.get("output_text");
        if (outputText != null && outputText.isTextual() && hasText(outputText.asText())) {
            return outputText.asText();
        }

        List<String> parts = new ArrayList<>();
        JsonNode output = root.path("output");
        if (output.isArray()) {
            for (JsonNode item : output) {
                JsonNode content = item.path("content");
                if (content.isArray()) {
                    for (JsonNode contentItem : content) {
                        JsonNode text = contentItem.get("text");
                        if (text != null && text.isTextual() && hasText(text.asText())) {
                            parts.add(text.asText());
                        }
                    }
                }
            }
        }
        if (!parts.isEmpty()) {
            return String.join("", parts);
        }

        JsonNode choices = root.path("choices");
        if (choices.isArray() && !choices.isEmpty()) {
            return choices.get(0).path("message").path("content").asText("");
        }
        return "";
    }

    private long firstLong(JsonNode node, String... fields) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return 0L;
        }
        for (String field : fields) {
            JsonNode value = node.get(field);
            if (value != null && value.isNumber()) {
                return value.asLong();
            }
        }
        return 0L;
    }

    private LlmRouterService.LlmProperties.OpenAi openAiProperties() {
        if (llmProperties.getOpenai() == null) {
            llmProperties.setOpenai(new LlmRouterService.LlmProperties.OpenAi());
        }
        return llmProperties.getOpenai();
    }

    private String normalizeBaseUrl(String value) {
        String baseUrl = hasText(value) ? value.trim() : "https://api.openai.com/v1";
        return baseUrl.endsWith("/") ? baseUrl : baseUrl + "/";
    }

    private String sanitizeErrorBody(String body) {
        if (!hasText(body)) {
            return ".";
        }
        String compact = body.replaceAll("\\s+", " ").trim();
        if (compact.length() > 600) {
            compact = compact.substring(0, 600) + "...";
        }
        return ": " + compact;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public record OpenAiRequestOptions(
            String model,
            boolean json,
            Integer maxOutputTokens,
            JsonSchemaResponseFormat jsonSchema
    ) {
        public OpenAiRequestOptions(String model, boolean json, Integer maxOutputTokens) {
            this(model, json, maxOutputTokens, null);
        }

        boolean hasJsonSchema() {
            return jsonSchema != null && jsonSchema.isUsable();
        }
    }

    public record OpenAiResponse(String text, long inputTokens, long outputTokens) {
    }
}
