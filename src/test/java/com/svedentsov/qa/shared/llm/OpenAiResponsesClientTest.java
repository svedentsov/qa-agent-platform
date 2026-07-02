package com.svedentsov.qa.shared.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class OpenAiResponsesClientTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void buildsResponsesApiJsonModeRequest() {
        OpenAiResponsesClient client = client();

        Map<String, Object> body = client.buildRequestBody(
                "Верни фрагменты в JSON.",
                new OpenAiResponsesClient.OpenAiRequestOptions("gpt-4.1-mini", true, 2048));

        assertThat(body)
                .containsEntry("model", "gpt-4.1-mini")
                .containsEntry("store", false)
                .containsEntry("max_output_tokens", 2048);
        assertThat(body.get("text"))
                .isEqualTo(Map.of("format", Map.of("type", "json_object")));
        assertThat(body.get("input").toString())
                .contains("input_text")
                .contains("Верни фрагменты");
    }

    @Test
    void buildsResponsesApiJsonSchemaRequest() {
        OpenAiResponsesClient client = client();
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", Map.of("payload", Map.of("type", "object", "additionalProperties", false)));
        schema.put("required", java.util.List.of("payload"));
        schema.put("additionalProperties", false);

        Map<String, Object> body = client.buildRequestBody(
                "Return an artifact.",
                new OpenAiResponsesClient.OpenAiRequestOptions(
                        "gpt-4.1-mini",
                        true,
                        2048,
                        new JsonSchemaResponseFormat("artifact_agent_test", schema, true)));

        assertThat(body)
                .containsEntry("model", "gpt-4.1-mini")
                .containsEntry("store", false)
                .containsEntry("max_output_tokens", 2048);
        assertThat(body.get("text"))
                .isEqualTo(Map.of("format", Map.of(
                        "type", "json_schema",
                        "name", "artifact_agent_test",
                        "schema", schema,
                        "strict", true
                )));
    }

    @Test
    void buildsResponsesApiToolRequest() {
        OpenAiResponsesClient client = client();
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("type", "object");
        parameters.put("properties", Map.of("target", Map.of("type", "string")));
        parameters.put("additionalProperties", true);
        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("type", "function");
        tool.put("name", "CALL_AGENT");
        tool.put("description", "Call an agent");
        tool.put("parameters", parameters);
        tool.put("strict", false);

        Map<String, Object> body = client.buildRequestBody(
                "Plan the next action.",
                new OpenAiResponsesClient.OpenAiRequestOptions(
                        "gpt-4.1-mini",
                        true,
                        2048,
                        null,
                        List.of(tool),
                        "required"));

        assertThat(body)
                .containsEntry("model", "gpt-4.1-mini")
                .containsEntry("store", false)
                .containsEntry("tool_choice", "required");
        assertThat(body.get("tools")).isEqualTo(List.of(tool));
        assertThat(body).doesNotContainKey("text");
    }

    @Test
    @SuppressWarnings("unchecked")
    void buildsResponsesApiToolContinuationRequest() {
        OpenAiResponsesClient client = client();
        Map<String, Object> functionOutput = new LinkedHashMap<>();
        functionOutput.put("type", "function_call_output");
        functionOutput.put("call_id", "call_abc");
        functionOutput.put("output", "{\"status\":\"SUCCESS\",\"summary\":\"RCA complete\"}");
        Map<String, Object> tool = Map.of(
                "type", "function",
                "name", "FINAL_ANSWER",
                "parameters", Map.of("type", "object")
        );

        Map<String, Object> body = client.buildRequestBody(
                "This prompt should not be repeated during continuation.",
                new OpenAiResponsesClient.OpenAiRequestOptions(
                        "gpt-4.1-mini",
                        false,
                        2048,
                        null,
                        List.of(tool),
                        "required",
                        List.of(functionOutput),
                        "resp_456",
                        true));

        assertThat(body)
                .containsEntry("model", "gpt-4.1-mini")
                .containsEntry("store", true)
                .containsEntry("previous_response_id", "resp_456")
                .containsEntry("tool_choice", "required");
        assertThat(body.get("tools")).isEqualTo(List.of(tool));
        assertThat((List<Map<String, Object>>) body.get("input")).containsExactly(functionOutput);
        assertThat(body.toString()).doesNotContain("This prompt should not be repeated");
        assertThat(body).doesNotContainKey("text");
    }

    @Test
    void parsesOutputItemsAndUsageFromResponsesApiResponse() throws Exception {
        OpenAiResponsesClient client = client();

        OpenAiResponsesClient.OpenAiResponse response = client.parseResponse(objectMapper.readTree("""
                {
                  "id": "resp_123",
                  "object": "response",
                  "output": [
                    {
                      "type": "message",
                      "role": "assistant",
                      "content": [
                        {
                          "type": "output_text",
                          "text": "{\\"fragments\\":[]}"
                        }
                      ]
                    }
                  ],
                  "usage": {
                    "input_tokens": 321,
                    "output_tokens": 45,
                    "total_tokens": 366
                  }
                }
                """));

        assertThat(response.text()).isEqualTo("{\"fragments\":[]}");
        assertThat(response.inputTokens()).isEqualTo(321);
        assertThat(response.outputTokens()).isEqualTo(45);
        assertThat(response.responseId()).isEqualTo("resp_123");
    }

    @Test
    void parsesFunctionCallOutputAsPlannerToolCalls() throws Exception {
        OpenAiResponsesClient client = client();

        OpenAiResponsesClient.OpenAiResponse response = client.parseResponse(objectMapper.readTree("""
                {
                  "id": "resp_456",
                  "object": "response",
                  "output": [
                    {
                      "type": "function_call",
                      "id": "fc_123",
                      "call_id": "call_abc",
                      "name": "CALL_AGENT",
                      "arguments": "{\\"target\\":\\"root-cause-analyzer\\",\\"query\\":\\"Find RCA\\"}"
                    }
                  ],
                  "usage": {
                    "input_tokens": 111,
                    "output_tokens": 22
                  }
                }
                """));

        assertThat(response.inputTokens()).isEqualTo(111);
        assertThat(response.outputTokens()).isEqualTo(22);
        assertThat(response.responseId()).isEqualTo("resp_456");
        JsonNode parsed = objectMapper.readTree(response.text());
        assertThat(parsed.path("response_id").asText()).isEqualTo("resp_456");
        JsonNode toolCall = parsed.path("tool_calls").get(0);
        assertThat(toolCall.path("id").asText()).isEqualTo("call_abc");
        assertThat(toolCall.path("call_id").asText()).isEqualTo("call_abc");
        assertThat(toolCall.path("responseItemId").asText()).isEqualTo("fc_123");
        assertThat(toolCall.path("providerResponseId").asText()).isEqualTo("resp_456");
        assertThat(toolCall.path("function").path("name").asText()).isEqualTo("CALL_AGENT");
        assertThat(toolCall.path("function").path("arguments").asText())
                .contains("root-cause-analyzer")
                .contains("Find RCA");
    }

    private OpenAiResponsesClient client() {
        LlmRouterService.LlmProperties properties = new LlmRouterService.LlmProperties();
        LlmRouterService.LlmProperties.OpenAi openAi = new LlmRouterService.LlmProperties.OpenAi();
        openAi.setEnabled(true);
        properties.setOpenai(openAi);
        return new OpenAiResponsesClient(WebClient.builder(), properties);
    }
}
