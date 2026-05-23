package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.MetricNoteResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsMetricNoteService;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentOpsMetricNoteControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private AgentOpsMetricNoteService noteService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient.bindToController(new AgentOpsMetricNoteController(noteService, permissionService)).build();
    }

    @Test
    void shouldReturnMetricNotes() {
        UUID projectId = UUID.randomUUID();
        UUID noteId = UUID.randomUUID();
        when(noteService.listNotes(eq(projectId), eq("p95_latency_sec"), eq(null), eq("open"), eq(5)))
                .thenReturn(Flux.just(note(noteId)));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/metric-notes")
                        .queryParam("projectId", projectId)
                        .queryParam("metricCode", "p95_latency_sec")
                        .queryParam("status", "open")
                        .queryParam("limit", 5)
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].id").isEqualTo(noteId.toString())
                .jsonPath("$[0].body").isEqualTo("Проверить всплеск после релиза");

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    @Test
    void shouldCreateMetricNote() {
        UUID noteId = UUID.randomUUID();
        when(noteService.createNote(any())).thenReturn(Mono.just(note(noteId)));

        webTestClient.post()
                .uri("/api/v1/agentops/metric-notes")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "metricCode": "p95_latency_sec",
                          "body": "Проверить всплеск после релиза"
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(noteId.toString());

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
    }

    @Test
    void shouldUpdateMetricNoteStatus() {
        UUID noteId = UUID.randomUUID();
        when(noteService.updateStatus(eq(noteId), any())).thenReturn(Mono.just(MetricNoteResponse.builder()
                .id(noteId)
                .metricCode("p95_latency_sec")
                .body("Проверить всплеск после релиза")
                .status("resolved")
                .build()));

        webTestClient.patch()
                .uri("/api/v1/agentops/metric-notes/{noteId}/status", noteId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"status\":\"resolved\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("resolved");
    }

    private MetricNoteResponse note(UUID noteId) {
        return MetricNoteResponse.builder()
                .id(noteId)
                .metricCode("p95_latency_sec")
                .body("Проверить всплеск после релиза")
                .status("open")
                .createdBy("qa-lead")
                .createdAt(OffsetDateTime.parse("2026-05-23T10:00:00Z"))
                .updatedAt(OffsetDateTime.parse("2026-05-23T10:00:00Z"))
                .build();
    }
}
