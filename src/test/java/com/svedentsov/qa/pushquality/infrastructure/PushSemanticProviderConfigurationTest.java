package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.client.HttpClient;
import reactor.netty.http.server.HttpServer;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticProviderConfigurationTest {

    @Test
    void replacesTheSharedClientTimeoutWithThePinnedSemanticTimeout() {
        DisposableServer server = HttpServer.create()
                .host("127.0.0.1")
                .port(0)
                .route(routes -> routes.get("/delayed", (request, response) ->
                        response.sendString(Mono.delay(
                                        Duration.ofMillis(120)
                                )
                                .thenReturn("ok"))))
                .bindNow();
        try {
            WebClient.Builder sharedBuilder = WebClient.builder()
                    .clientConnector(new ReactorClientHttpConnector(
                            HttpClient.create().responseTimeout(
                                    Duration.ofMillis(20)
                            )
                    ));
            PushSemanticProviderConfiguration configuration =
                    new PushSemanticProviderConfiguration();
            WebClient semanticClient = configuration
                    .pushSemanticProviderWebClient(
                            sharedBuilder,
                            "http://127.0.0.1:" + server.port(),
                            new PushSemanticProviderConfiguration
                                    .PushSemanticProviderSettings(
                                    Duration.ofSeconds(1),
                                    262_144
                            )
                    );

            String body = semanticClient.get()
                    .uri("/delayed")
                    .retrieve()
                    .bodyToMono(String.class)
                    .block(Duration.ofSeconds(2));

            assertThat(body).isEqualTo("ok");
        } finally {
            server.disposeNow();
        }
    }
}
