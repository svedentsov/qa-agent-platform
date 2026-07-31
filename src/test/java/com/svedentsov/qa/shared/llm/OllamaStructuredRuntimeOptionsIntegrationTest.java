package com.svedentsov.qa.shared.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OllamaStructuredRuntimeOptionsIntegrationTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    @SuppressWarnings("unchecked")
    void sendsTaskSchemaAndPinnedOptionsOverTheActualOllamaHttpPath()
            throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();
        HttpServer server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0),
                0
        );
        server.createContext(
                "/api/chat",
                exchange -> respond(exchange, requestBody)
        );
        server.start();
        try {
            String baseUrl = "http://127.0.0.1:"
                    + server.getAddress().getPort();
            OllamaApi ollamaApi = OllamaApi.builder()
                    .baseUrl(baseUrl)
                    .build();
            OllamaChatModel chatModel = OllamaChatModel.builder()
                    .ollamaApi(ollamaApi)
                    .defaultOptions(
                            OllamaChatOptions.builder()
                                    .model("global-default")
                                    .temperature(0.7d)
                                    .build()
                    )
                    .build();
            DefaultLlmGateway gateway = new DefaultLlmGateway(
                    ChatClient.builder(chatModel).build()
            );
            LlmRouterService router = mock(LlmRouterService.class);
            when(router.getModelFor(
                    ModelCapability.FAST_RELIABLE,
                    "gpt-oss:20b"
            )).thenReturn(Mono.just("gpt-oss:20b"));
            ResilientLlmExecutor executor =
                    mock(ResilientLlmExecutor.class);
            when(executor.execute(any(Supplier.class), any()))
                    .thenAnswer(invocation -> {
                        Supplier<Mono<ChatResponse>> call =
                                invocation.getArgument(0);
                        return call.get();
                    });
            LlmClient llmClient = new LlmClient(
                    gateway,
                    router,
                    executor,
                    null,
                    null
            );
            UnifiedLlmClient unified = new UnifiedLlmClient(
                    llmClient,
                    null,
                    router,
                    null
            );
            Map<String, Object> schema = Map.of(
                    "type", "object",
                    "additionalProperties", false,
                    "required", List.of("status"),
                    "properties", Map.of(
                            "status",
                            Map.of("type", "string")
                    )
            );
            OllamaRuntimeOptions runtime =
                    OllamaRuntimeOptions.deterministic(
                            8192,
                            424242,
                            OllamaRuntimeOptions.ReasoningLevel.MEDIUM
                    );
            LlmRequestOptions options = new LlmRequestOptions(
                    LlmProvider.OLLAMA,
                    "gpt-oss:20b",
                    true,
                    false,
                    256,
                    new JsonSchemaResponseFormat(
                            "finding-verify-v1",
                            schema,
                            true
                    )
            ).withOllamaRuntimeOptions(runtime);

            var response = unified.callForJsonWithTokenUsage(
                    "runtime options integration probe",
                    ModelCapability.FAST_RELIABLE,
                    options
            ).block();

            assertThat(response).isNotNull();
            assertThat(response.text()).isEqualTo("{\"status\":\"ACCEPT\"}");
            assertThat(response.promptTokens()).isEqualTo(7);
            assertThat(response.completionTokens()).isEqualTo(3);
            JsonNode request = JSON.readTree(requestBody.get());
            assertThat(request.path("model").asText())
                    .isEqualTo("gpt-oss:20b");
            assertThat(request.path("stream").asBoolean()).isFalse();
            assertThat(request.path("format"))
                    .isEqualTo(JSON.valueToTree(schema));
            assertThat(request.path("think").asText())
                    .isEqualTo("medium");
            JsonNode applied = request.path("options");
            assertThat(applied.path("temperature").asDouble())
                    .isZero();
            assertThat(applied.path("seed").asInt())
                    .isEqualTo(424242);
            assertThat(applied.path("num_ctx").asInt())
                    .isEqualTo(8192);
            assertThat(applied.path("top_p").asDouble())
                    .isEqualTo(1.0d);
            assertThat(applied.path("top_k").asInt()).isZero();
            assertThat(applied.path("min_p").asDouble()).isZero();
            assertThat(applied.path("repeat_penalty").asDouble())
                    .isEqualTo(1.0d);
            assertThat(applied.path("num_predict").asInt())
                    .isEqualTo(256);
            assertThat(runtime.canonicalFingerprintInput())
                    .doesNotContain("runtime options integration probe");
        } finally {
            server.stop(0);
        }
    }

    private static void respond(
            HttpExchange exchange,
            AtomicReference<String> requestBody
    ) throws IOException {
        requestBody.set(new String(
                exchange.getRequestBody().readAllBytes(),
                StandardCharsets.UTF_8
        ));
        byte[] response = """
                {
                  "model":"gpt-oss:20b",
                  "created_at":"2026-07-29T00:00:00Z",
                  "message":{
                    "role":"assistant",
                    "content":"{\\"status\\":\\"ACCEPT\\"}",
                    "thinking":"discarded-private-reasoning"
                  },
                  "done_reason":"stop",
                  "done":true,
                  "total_duration":10,
                  "load_duration":1,
                  "prompt_eval_count":7,
                  "prompt_eval_duration":2,
                  "eval_count":3,
                  "eval_duration":4
                }
                """.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set(
                "Content-Type",
                "application/json"
        );
        exchange.sendResponseHeaders(200, response.length);
        exchange.getResponseBody().write(response);
        exchange.close();
    }
}
