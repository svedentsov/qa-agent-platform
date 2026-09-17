package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.svedentsov.qa.pushquality.application
        .PushSemanticLlmRequestSecurityGuard;
import com.svedentsov.qa.pushquality.application
        .PushSemanticOutputSchemaRegistry;
import com.svedentsov.qa.pushquality.application
        .PushSemanticPromptEnvelopeFactory;
import com.svedentsov.qa.pushquality.application
        .PushSemanticProviderPort.ProviderCallException;
import com.svedentsov.qa.pushquality.application
        .PushSemanticProviderRequestFactory;
import com.svedentsov.qa.pushquality.application
        .PushSemanticResolvedInferenceManifest;
import com.svedentsov.qa.pushquality.application
        .PushSemanticRubricRegistry;
import com.svedentsov.qa.pushquality.application
        .PushSemanticTaskContractRegistry;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.pushquality.infrastructure
        .PushSemanticProviderConfiguration.PushSemanticProviderSettings;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HttpPushSemanticProviderAdapterTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void postsTheExactNonStreamingSecuredChatRequestAndReturnsRawEnvelope()
            throws Exception {
        AtomicReference<String> captured = new AtomicReference<>();
        String rawEnvelope = """
                {
                  "model":"gpt-oss:20b",
                  "message":{"role":"assistant","content":"{}"},
                  "done":true
                }
                """;
        HttpServer server = server(exchange -> {
            captured.set(read(exchange));
            respond(exchange, 200, rawEnvelope);
        });
        try {
            var adapter = adapter(server, Duration.ofSeconds(2), 262_144);
            var secured = securedRequest();

            assertThat(adapter.providerName()).isEqualTo("OLLAMA");
            var transport = adapter.transportSnapshot();
            assertThat(transport.configurationVersion()).isEqualTo(PushSemanticProviderConfiguration.TRANSPORT_VERSION);
            assertThat(transport.responseTimeoutNanos()).isEqualTo(Duration.ofSeconds(2).toNanos());
            assertThat(transport.connectTimeoutMillis()).isEqualTo(PushSemanticProviderConfiguration.CONNECT_TIMEOUT_MILLIS);
            assertThat(transport.maxResponseBytes()).isEqualTo(262_144);
            String actual = adapter.execute(secured).block();
            assertThat(adapter.transportSnapshot()).isSameAs(transport);

            assertThat(actual).isEqualTo(rawEnvelope);
            JsonNode request = JSON.readTree(captured.get());
            assertThat(request.fieldNames()).toIterable()
                    .containsExactlyInAnyOrder(
                            "model",
                            "messages",
                            "stream",
                            "format",
                            "options",
                            "think"
                    );
            assertThat(request.path("model").asText())
                    .isEqualTo("gpt-oss:20b");
            assertThat(request.path("stream").asBoolean()).isFalse();
            assertThat(request.path("think").asText()).isEqualTo("low");
            assertThat(request.path("messages")).hasSize(2);
            assertThat(request.path("messages").get(0).path("role")
                    .asText()).isEqualTo("system");
            assertThat(request.path("messages").get(0).path("content")
                    .asText()).isEqualTo(
                            secured.promptEnvelope().systemMessage()
                    );
            assertThat(request.path("messages").get(1).path("role")
                    .asText()).isEqualTo("user");
            assertThat(request.path("messages").get(1).path("content")
                    .asText()).isEqualTo(
                            secured.promptEnvelope().userMessage()
                    ).contains("private-title-sentinel");
            assertThat(request.path("format").path("type").asText())
                    .isEqualTo("object");
            JsonNode options = request.path("options");
            assertThat(options.fieldNames()).toIterable()
                    .containsExactlyInAnyOrder(
                            "temperature",
                            "seed",
                            "num_ctx",
                            "top_p",
                            "top_k",
                            "min_p",
                            "repeat_penalty",
                            "num_predict"
                    );
            assertThat(options.path("temperature").asDouble()).isZero();
            assertThat(options.path("seed").asInt()).isEqualTo(424242);
            assertThat(options.path("num_ctx").asInt()).isEqualTo(8192);
            assertThat(options.path("num_predict").asInt())
                    .isEqualTo(4_096);
            assertThat(request.fieldNames()).toIterable()
                    .doesNotContain("tools", "tool_choice", "store");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rejectsAnOversizedEnvelopeWithoutExposingItsBody()
            throws IOException {
        String sentinel = "private-provider-body-sentinel";
        String oversized = sentinel + "x".repeat(2_048);
        HttpServer server = server(exchange -> {
            read(exchange);
            respond(exchange, 200, oversized);
        });
        try {
            var adapter = adapter(server, Duration.ofSeconds(2), 1_024);

            assertThatThrownBy(() ->
                    adapter.execute(securedRequest()).block())
                    .isInstanceOf(ProviderCallException.class)
                    .hasMessageContaining("RESPONSE_TOO_LARGE")
                    .hasMessageNotContaining(sentinel);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void boundsProviderResponseTimeWithASafeFailure()
            throws IOException {
        HttpServer server = server(exchange -> {
            read(exchange);
            try {
                Thread.sleep(150L);
                respond(exchange, 200, "{}");
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            } catch (IOException ignored) {
                // The bounded client may close the exchange after timeout.
            }
        });
        try {
            var adapter = adapter(server, Duration.ofMillis(20), 262_144);

            assertThatThrownBy(() ->
                    adapter.execute(securedRequest()).block())
                    .isInstanceOf(ProviderCallException.class)
                    .hasMessageContaining("TIMEOUT");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void configurationRejectsUnboundedProviderLimits() {
        assertThatThrownBy(() -> new PushSemanticProviderSettings(
                Duration.ofMinutes(31),
                262_144
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PushSemanticProviderSettings(
                Duration.ofMinutes(1),
                262_145
        )).isInstanceOf(IllegalArgumentException.class);
    }

    private static HttpPushSemanticProviderAdapter adapter(
            HttpServer server,
            Duration timeout,
            int maximumBytes
    ) {
        String baseUrl = "http://127.0.0.1:"
                + server.getAddress().getPort();
        WebClient client = WebClient.builder()
                .baseUrl(baseUrl)
                .codecs(configurer -> configurer.defaultCodecs()
                        .maxInMemorySize(maximumBytes))
                .build();
        return new HttpPushSemanticProviderAdapter(
                client,
                new PushSemanticProviderSettings(
                        timeout,
                        maximumBytes
                )
        );
    }

    private static PushSemanticLlmRequestSecurityGuard.SecuredRequest
    securedRequest() {
        PushSemanticTaskContractRegistry contracts =
                new PushSemanticTaskContractRegistry(
                        new PushSemanticRubricRegistry(),
                        new PushSemanticOutputSchemaRegistry()
                );
        PushSemanticPromptEnvelopeFactory prompts =
                new PushSemanticPromptEnvelopeFactory(contracts);
        String storedPrompt = "Exact stored claim evaluator prompt.";
        ContentTaskInput input = new ContentTaskInput(
                SemanticTaskType.CLAIM_EXTRACT,
                List.of(new SemanticContentItem(
                        "item-1",
                        "a".repeat(64),
                        "private-title-sentinel",
                        "private-description-sentinel",
                        List.of()
                ))
        );
        var instruction = new PushSemanticPromptEnvelopeFactory
                .ProfileTaskInstruction(
                SemanticTaskType.CLAIM_EXTRACT,
                "evaluator-version:10000000-0000-4000-8000-000000000001:1",
                storedPrompt,
                sha256(storedPrompt)
        );
        return new PushSemanticProviderRequestFactory(
                prompts,
                new PushSemanticLlmRequestSecurityGuard(
                        contracts,
                        prompts
                )
        ).create(
                UUID.fromString(
                        "10000000-0000-4000-8000-000000000001"
                ),
                input,
                instruction,
                1,
                PushSemanticResolvedInferenceManifest.resolve(
                        input.taskType(),
                        instruction.modelConfiguration()
                )
        );
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(
                    java.security.MessageDigest.getInstance("SHA-256")
                            .digest(value.getBytes(StandardCharsets.UTF_8))
            );
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static HttpServer server(Handler handler)
            throws IOException {
        HttpServer server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0),
                0
        );
        server.createContext("/api/chat", exchange -> {
            try {
                handler.handle(exchange);
            } finally {
                exchange.close();
            }
        });
        server.start();
        return server;
    }

    private static String read(HttpExchange exchange)
            throws IOException {
        return new String(
                exchange.getRequestBody().readAllBytes(),
                StandardCharsets.UTF_8
        );
    }

    private static void respond(
            HttpExchange exchange,
            int status,
            String body
    ) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set(
                "Content-Type",
                "application/json"
        );
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    @FunctionalInterface
    private interface Handler {

        void handle(HttpExchange exchange) throws IOException;
    }
}
