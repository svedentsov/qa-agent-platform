package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.RecommendationResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.AgentOpsRecommendationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentOpsRecommendationControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private AgentOpsRecommendationService recommendationService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient.bindToController(new AgentOpsRecommendationController(recommendationService, permissionService)).build();
    }

    @Test
    void shouldReturnRecommendations() {
        UUID projectId = UUID.randomUUID();
        UUID recommendationId = UUID.randomUUID();
        when(recommendationService.getRecommendations(eq(projectId), eq("support-agent"), eq("open"), eq(3)))
                .thenReturn(Flux.just(recommendation(recommendationId)));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/recommendations")
                        .queryParam("projectId", projectId)
                        .queryParam("agentName", "support-agent")
                        .queryParam("status", "open")
                        .queryParam("limit", 3)
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].id").isEqualTo(recommendationId.toString())
                .jsonPath("$[0].priority").isEqualTo("high");
    }

    @Test
    void shouldCreateRecommendation() {
        UUID recommendationId = UUID.randomUUID();
        when(recommendationService.createRecommendation(any())).thenReturn(Mono.just(recommendation(recommendationId)));

        webTestClient.post()
                .uri("/api/v1/agentops/recommendations")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "priority": "high",
                          "title": "Reduce latency"
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(recommendationId.toString())
                .jsonPath("$.title").isEqualTo("Reduce latency");
    }

    @Test
    void shouldRejectInvalidRecommendation() {
        when(recommendationService.createRecommendation(any()))
                .thenReturn(Mono.error(new IllegalArgumentException("title is required")));

        webTestClient.post()
                .uri("/api/v1/agentops/recommendations")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{}")
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void shouldUpdateRecommendationStatus() {
        UUID recommendationId = UUID.randomUUID();
        when(recommendationService.updateStatus(eq(recommendationId), any())).thenReturn(Mono.just(
                RecommendationResponse.builder()
                        .id(recommendationId)
                        .priority("high")
                        .title("Reduce latency")
                        .description("Optimize slow tool calls")
                        .status("done")
                        .createdAt(OffsetDateTime.parse("2026-04-24T10:00:00Z"))
                        .updatedAt(OffsetDateTime.parse("2026-04-24T10:00:00Z"))
                        .build()
        ));

        webTestClient.patch()
                .uri("/api/v1/agentops/recommendations/{recommendationId}/status", recommendationId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"status\":\"done\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("done");
    }

    private RecommendationResponse recommendation(UUID id) {
        return RecommendationResponse.builder()
                .id(id)
                .priority("high")
                .title("Reduce latency")
                .description("Optimize slow tool calls")
                .status("open")
                .createdAt(OffsetDateTime.parse("2026-04-24T10:00:00Z"))
                .updatedAt(OffsetDateTime.parse("2026-04-24T10:00:00Z"))
                .build();
    }
}
