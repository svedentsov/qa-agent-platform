package com.svedentsov.qa.shared.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.LinkedHashMap;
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
    }

    private OpenAiResponsesClient client() {
        LlmRouterService.LlmProperties properties = new LlmRouterService.LlmProperties();
        LlmRouterService.LlmProperties.OpenAi openAi = new LlmRouterService.LlmProperties.OpenAi();
        openAi.setEnabled(true);
        properties.setOpenai(openAi);
        return new OpenAiResponsesClient(WebClient.builder(), properties);
    }
}
