package com.svedentsov.qa.agent.datageneration.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.datageneration.impl.PiiAnonymizerAgent;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PiiAnonymizerControllerTest {

    private final WebTestClient webTestClient = WebTestClient
            .bindToController(new PiiAnonymizerController(
                    new PiiAnonymizerAgent(null, new ObjectMapper(), null)))
            .build();

    @Test
    void anonymizeReturnsUiContractForTextPayload() {
        webTestClient.post()
                .uri("/api/agents/pii-anonymizer")
                .bodyValue(Map.of(
                        "text", "Contact Ivan at ivan.petrov@example.com or +7 000 000-00-00.",
                        "method", "REPLACE",
                        "locale", "ru"))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.success").isEqualTo(true)
                .jsonPath("$.method").isEqualTo("REPLACE")
                .jsonPath("$.anonymizedText").value(value -> assertThat((String) value)
                        .contains("[EMAIL]")
                        .contains("[PHONE_RU]")
                        .doesNotContain("ivan.petrov@example.com")
                        .doesNotContain("+7 000 000-00-00"))
                .jsonPath("$.detectionsCount").value(value -> assertThat((Integer) value).isGreaterThanOrEqualTo(2))
                .jsonPath("$.detections[0].type").exists();
    }

    @Test
    void anonymizeReturnsBadRequestForMissingData() {
        webTestClient.post()
                .uri("/api/agents/pii-anonymizer")
                .bodyValue(Map.of("method", "REPLACE"))
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.success").isEqualTo(false)
                .jsonPath("$.detectionsCount").isEqualTo(0)
                .jsonPath("$.error").exists();
    }
}
