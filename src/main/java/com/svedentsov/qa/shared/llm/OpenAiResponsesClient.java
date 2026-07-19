package com.svedentsov.qa.shared.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.exception.ProcessingException;
import org.springframework.beans.factory.annotation.Autowired;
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
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final LocalModelEndpointNormalizer endpointNormalizer;

    public OpenAiResponsesClient(
            WebClient.Builder webClientBuilder,
            LlmRouterService.LlmProperties llmProperties) {
        this(webClientBuilder, llmProperties, new LocalModelEndpointNormalizer());
    }

    @Autowired
    public OpenAiResponsesClient(
            WebClient.Builder webClientBuilder,
            LlmRouterService.LlmProperties llmProperties,
            LocalModelEndpointNormalizer endpointNormalizer) {
        this.llmProperties = llmProperties;
        this.endpointNormalizer = endpointNormalizer == null ? new LocalModelEndpointNormalizer() : endpointNormalizer;
        this.webClient = webClientBuilder
                .baseUrl(normalizeBaseUrl(openAiProperties().getBaseUrl()))
                .build();
    }

    public Mono<OpenAiResponse> call(String prompt, OpenAiRequestOptions options) {
        return callUnaudited(prompt, options);
    }

    private Mono<OpenAiResponse> callUnaudited(String prompt, OpenAiRequestOptions options) {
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
        body.put("input", requestInputItems(prompt, safeOptions));
        body.put("store", safeOptions.store() == null ? false : safeOptions.store());
        if (hasText(safeOptions.previousResponseId())) {
            body.put("previous_response_id", safeOptions.previousResponseId().trim());
        }
        if (safeOptions.maxOutputTokens() != null && safeOptions.maxOutputTokens() > 0) {
            body.put("max_output_tokens", safeOptions.maxOutputTokens());
        }
        if (safeOptions.hasTools()) {
            body.put("tools", safeOptions.tools());
            body.put("tool_choice", safeOptions.toolChoice() == null ? "required" : safeOptions.toolChoice());
        } else if (safeOptions.hasJsonSchema()) {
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
            text = extractToolCallsText(root);
        }
        if (!hasText(text)) {
            throw new ProcessingException("OpenAI Responses API не вернул текст результата.");
        }

        JsonNode usage = root.path("usage");
        long inputTokens = firstLong(usage, "input_tokens", "prompt_tokens");
        long outputTokens = firstLong(usage, "output_tokens", "completion_tokens");
        return new OpenAiResponse(text, inputTokens, outputTokens, firstText(root, "id", "response_id", "responseId"));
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

    private String extractToolCallsText(JsonNode root) {
        List<Map<String, Object>> toolCalls = new ArrayList<>();
        String responseId = firstText(root, "id", "response_id", "responseId");
        JsonNode output = root.path("output");
        if (output.isArray()) {
            for (JsonNode item : output) {
                if (isResponsesFunctionCall(item)) {
                    toolCalls.add(toPlannerToolCall(item, responseId));
                }
            }
        }
        JsonNode rootToolCalls = root.path("tool_calls");
        if (rootToolCalls.isArray()) {
            for (JsonNode item : rootToolCalls) {
                toolCalls.add(toPlannerToolCall(item, responseId));
            }
        }
        JsonNode choices = root.path("choices");
        if (choices.isArray()) {
            for (JsonNode choice : choices) {
                JsonNode choiceToolCalls = choice.path("message").path("tool_calls");
                if (choiceToolCalls.isArray()) {
                    for (JsonNode item : choiceToolCalls) {
                        toolCalls.add(toPlannerToolCall(item, responseId));
                    }
                }
            }
        }
        if (toolCalls.isEmpty()) {
            return "";
        }
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("tool_calls", toolCalls);
            if (hasText(responseId)) {
                payload.put("response_id", responseId);
            }
            return objectMapper.writeValueAsString(payload);
        } catch (Exception error) {
            throw new ProcessingException("OpenAI Responses API returned unserializable tool calls.");
        }
    }

    private boolean isResponsesFunctionCall(JsonNode node) {
        return node != null && node.isObject()
                && "function_call".equalsIgnoreCase(node.path("type").asText(""));
    }

    private Map<String, Object> toPlannerToolCall(JsonNode node, String responseId) {
        String toolCallId = firstText(node, "call_id", "callId", "id");
        String itemId = firstText(node, "id");
        String toolName = firstText(node.path("function"), "name");
        if (!hasText(toolName)) {
            toolName = firstText(node.path("functionCall"), "name");
        }
        if (!hasText(toolName)) {
            toolName = firstText(node, "name");
        }

        Map<String, Object> function = new LinkedHashMap<>();
        function.put("name", toolName == null ? "" : toolName);
        function.put("arguments", plannerArgumentsText(node));

        Map<String, Object> toolCall = new LinkedHashMap<>();
        toolCall.put("id", hasText(toolCallId) ? toolCallId : "");
        if (hasText(itemId)) {
            toolCall.put("responseItemId", itemId);
        }
        if (hasText(responseId)) {
            toolCall.put("providerResponseId", responseId);
            toolCall.put("response_id", responseId);
        }
        if (hasText(toolCallId)) {
            toolCall.put("call_id", toolCallId);
        }
        toolCall.put("type", "function");
        toolCall.put("function", function);
        return toolCall;
    }

    private String plannerArgumentsText(JsonNode node) {
        JsonNode arguments = firstNode(
                node.path("function").path("arguments"),
                node.path("function").path("args"),
                node.path("functionCall").path("arguments"),
                node.path("functionCall").path("args"),
                node.path("arguments"),
                node.path("input"),
                node.path("args")
        );
        if (arguments == null || arguments.isMissingNode() || arguments.isNull()) {
            return "{}";
        }
        if (arguments.isTextual()) {
            return arguments.asText();
        }
        if (arguments.isObject()) {
            try {
                return objectMapper.writeValueAsString(arguments);
            } catch (Exception error) {
                throw new ProcessingException("OpenAI Responses API returned unserializable tool-call arguments.");
            }
        }
        return "{}";
    }

    private List<Map<String, Object>> requestInputItems(String prompt, OpenAiRequestOptions options) {
        List<Map<String, Object>> input = new ArrayList<>();
        if (options != null && options.hasInputItems()) {
            input.addAll(options.inputItems());
        }
        if (input.isEmpty() || !hasText(options == null ? null : options.previousResponseId())) {
            input.add(userInputItem(prompt));
        }
        return List.copyOf(input);
    }

    private Map<String, Object> userInputItem(String prompt) {
        return Map.of(
                "role", "user",
                "content", List.of(Map.of(
                        "type", "input_text",
                        "text", prompt == null ? "" : prompt
                ))
        );
    }

    private JsonNode firstNode(JsonNode... nodes) {
        if (nodes == null) {
            return null;
        }
        for (JsonNode node : nodes) {
            if (node != null && !node.isMissingNode() && !node.isNull()) {
                return node;
            }
        }
        return null;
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
        return endpointNormalizer.normalizeOpenAiCompatibleBaseUrl(value);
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

    private String firstText(JsonNode node, String... fields) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        for (String field : fields) {
            JsonNode value = node.get(field);
            if (value != null && value.isValueNode() && hasText(value.asText())) {
                return value.asText().trim();
            }
        }
        return null;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public record OpenAiRequestOptions(
            String model,
            boolean json,
            Integer maxOutputTokens,
            JsonSchemaResponseFormat jsonSchema,
            List<Map<String, Object>> tools,
            Object toolChoice,
            List<Map<String, Object>> inputItems,
            String previousResponseId,
            Boolean store
    ) {
        public OpenAiRequestOptions {
            tools = tools == null ? List.of() : List.copyOf(tools);
            inputItems = inputItems == null ? List.of() : List.copyOf(inputItems);
            previousResponseId = previousResponseId == null || previousResponseId.isBlank()
                    ? null
                    : previousResponseId.trim();
        }

        public OpenAiRequestOptions(
                String model,
                boolean json,
                Integer maxOutputTokens,
                JsonSchemaResponseFormat jsonSchema) {
            this(model, json, maxOutputTokens, jsonSchema, List.of(), null, List.of(), null, null);
        }

        public OpenAiRequestOptions(
                String model,
                boolean json,
                Integer maxOutputTokens,
                JsonSchemaResponseFormat jsonSchema,
                List<Map<String, Object>> tools,
                Object toolChoice) {
            this(model, json, maxOutputTokens, jsonSchema, tools, toolChoice, List.of(), null, null);
        }

        public OpenAiRequestOptions(String model, boolean json, Integer maxOutputTokens) {
            this(model, json, maxOutputTokens, null);
        }

        boolean hasJsonSchema() {
            return jsonSchema != null && jsonSchema.isUsable();
        }

        boolean hasTools() {
            return tools != null && !tools.isEmpty();
        }

        boolean hasInputItems() {
            return inputItems != null && !inputItems.isEmpty();
        }
    }

    public record OpenAiResponse(String text, long inputTokens, long outputTokens, String responseId) {
        public OpenAiResponse(String text, long inputTokens, long outputTokens) {
            this(text, inputTokens, outputTokens, null);
        }
    }
}
