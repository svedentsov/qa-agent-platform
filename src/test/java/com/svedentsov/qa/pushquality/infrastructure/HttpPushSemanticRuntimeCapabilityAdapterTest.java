package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

class HttpPushSemanticRuntimeCapabilityAdapterTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void readsOnlyPromptFreeRuntimeModelAndCapabilityFacts()
            throws Exception {
        List<CapturedRequest> requests = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0),
                0
        );
        server.createContext(
                "/api/version",
                exchange -> respond(
                        exchange,
                        requests,
                        "{\"version\":\"0.18.2\"}"
                )
        );
        server.createContext(
                "/api/tags",
                exchange -> respond(
                        exchange,
                        requests,
                        """
                        {"models":[{
                          "name":"gpt-oss:20b",
                          "model":"gpt-oss:20b",
                          "digest":
                            "17052f91a42e97930aa6e28a6c6c06a983e6a58dbb00434885a0cf5313e376f7",
                          "details":{
                            "format":"gguf",
                            "family":"gptoss",
                            "parameter_size":"20.9B",
                            "quantization_level":"MXFP4"
                          }
                        }]}
                        """
                )
        );
        server.createContext(
                "/api/show",
                exchange -> respond(
                        exchange,
                        requests,
                        """
                        {
                          "details":{
                            "family":"gptoss",
                            "parameter_size":"20.9B",
                            "quantization_level":"MXFP4"
                          },
                          "model_info":{"gptoss.context_length":131072},
                          "capabilities":["completion","tools","thinking"]
                        }
                        """
                )
        );
        server.start();
        try {
            String baseUrl = "http://127.0.0.1:"
                    + server.getAddress().getPort();
            var adapter =
                    new HttpPushSemanticRuntimeCapabilityAdapter(
                            WebClient.builder()
                                    .baseUrl(baseUrl)
                                    .build()
                    );

            var facts = adapter.inspect("gpt-oss:20b").block();

            assertThat(facts).isNotNull();
            assertThat(facts.runtimeVersion()).isEqualTo("0.18.2");
            assertThat(facts.modelName()).isEqualTo("gpt-oss:20b");
            assertThat(facts.nativeContextTokens()).isEqualTo(131072);
            assertThat(facts.capabilities()).containsExactlyInAnyOrder(
                    "completion",
                    "tools",
                    "thinking"
            );
            assertThat(requests).hasSize(3);
            CapturedRequest show = requests.stream()
                    .filter(request -> request.path().equals("/api/show"))
                    .findFirst()
                    .orElseThrow();
            JsonNode showBody = JSON.readTree(show.body());
            assertThat(showBody.fieldNames())
                    .toIterable()
                    .containsExactlyInAnyOrder("model", "verbose");
            assertThat(showBody.path("model").asText())
                    .isEqualTo("gpt-oss:20b");
            assertThat(showBody.path("verbose").asBoolean()).isFalse();
            assertThat(requests)
                    .allSatisfy(request -> assertThat(request.body())
                            .doesNotContain("prompt")
                            .doesNotContain("content")
                            .doesNotContain("private-content-sentinel"));
        } finally {
            server.stop(0);
        }
    }

    private static void respond(
            HttpExchange exchange,
            List<CapturedRequest> requests,
            String response
    ) throws IOException {
        String body = new String(
                exchange.getRequestBody().readAllBytes(),
                StandardCharsets.UTF_8
        );
        requests.add(new CapturedRequest(
                exchange.getRequestMethod(),
                exchange.getRequestURI().getPath(),
                body
        ));
        byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set(
                "Content-Type",
                "application/json"
        );
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private record CapturedRequest(
            String method,
            String path,
            String body
    ) {
    }
}
