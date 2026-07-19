package com.svedentsov.qa.shared.llm;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.test.StepVerifier;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

class OllamaManagementServiceTest {

    @Test
    void listModelsUsesDedicatedManagementBaseUrl() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        server.setExecutor(executor);
        server.createContext("/api/tags", exchange -> {
            byte[] body = "{\"models\":[{\"name\":\"management-model:latest\",\"model\":\"management-model:latest\"}]}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            String managementBaseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            OllamaManagementService service = new OllamaManagementService(WebClient.builder(), managementBaseUrl);

            StepVerifier.create(service.listModels())
                    .assertNext(models -> assertThat(models)
                            .extracting(OllamaManagementService.ModelInfo::name)
                            .containsExactly("management-model:latest"))
                    .verifyComplete();
        } finally {
            server.stop(0);
            executor.shutdownNow();
        }
    }
}
