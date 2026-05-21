package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.EvidenceTraceResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.EvidenceTraceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EvidenceTraceControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private EvidenceTraceService evidenceTraceService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient.bindToController(new EvidenceTraceController(evidenceTraceService, permissionService)).build();
    }

    @Test
    void shouldReturnEvidenceTraceWithFilters() {
        UUID runId = UUID.randomUUID();
        when(evidenceTraceService.getEvidenceTrace(eq(runId), any(), any(), eq("traceability_completeness"), any(), eq("missing"), eq("document"), eq("policy"), eq(10), eq(25)))
                .thenReturn(Mono.just(EvidenceTraceResponse.builder()
                        .header(EvidenceTraceResponse.HeaderDto.builder().runId(runId).build())
                        .tabs(List.of())
                        .graph(EvidenceTraceResponse.GraphDto.builder().stages(List.of()).edges(List.of()).linkedOnly(false).build())
                        .relatedObjects(List.of())
                        .inspector(EvidenceTraceResponse.InspectorPanelDto.builder().evidence(List.of()).missing(List.of()).ambiguous(List.of()).actions(List.of()).build())
                        .auditStatus(EvidenceTraceResponse.AuditStatusDto.builder().reviewerInputAvailable(false).build())
                        .qualityMetrics(EvidenceTraceResponse.QualityMetricsDto.builder().build())
                        .reviewHistory(List.of())
                        .deepLinks(List.of())
                        .pageMeta(EvidenceTraceResponse.PageMetaDto.builder().offset(10).limit(25).build())
                        .build()));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/runs/{runId}/evidence-trace")
                        .queryParam("selectedMetricCode", "traceability_completeness")
                        .queryParam("relationStatus", "missing")
                        .queryParam("objectType", "document")
                        .queryParam("query", "policy")
                        .queryParam("offset", 10)
                        .queryParam("limit", 25)
                        .build(runId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.header.runId").isEqualTo(runId.toString())
                .jsonPath("$.pageMeta.offset").isEqualTo(10);

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    @Test
    void shouldBulkReviewEvidenceLinks() {
        UUID runId = UUID.randomUUID();
        UUID linkId = UUID.randomUUID();
        when(evidenceTraceService.bulkReviewEvidenceLinks(eq(runId), any()))
                .thenReturn(Mono.just(List.of(EvidenceTraceResponse.RelatedObjectDto.builder()
                        .linkId(linkId)
                        .objectId("doc-1")
                        .relationStatus("supports")
                        .relationLabel("Поддерживает")
                        .required(true)
                        .verified(true)
                        .build())));

        webTestClient.patch()
                .uri("/api/v1/agentops/runs/{runId}/evidence-links", runId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "linkIds": ["%s"],
                          "relationStatus": "supports",
                          "verified": true,
                          "reviewerReason": "source_confirmed"
                        }
                        """.formatted(linkId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].linkId").isEqualTo(linkId.toString())
                .jsonPath("$[0].relationStatus").isEqualTo("supports");

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
    }
}
