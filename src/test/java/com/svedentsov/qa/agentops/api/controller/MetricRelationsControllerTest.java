package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.MetricRelationsResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.MetricRelationsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MetricRelationsControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private MetricRelationsService metricRelationsService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        lenient().when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient
                .bindToController(new MetricRelationsController(metricRelationsService, permissionService))
                .build();
    }

    @Test
    void shouldReturnMetricRelations() {
        UUID versionId = UUID.randomUUID();
        when(metricRelationsService.getMetricRelations(
                eq(versionId),
                any(),
                eq("support-agent"),
                eq("L3"),
                eq("answer_quality"),
                eq("negative"),
                any(),
                eq(true),
                any(),
                any(),
                any(),
                any(),
                eq("citation_coverage"),
                eq("hallucination_risk")
        )).thenReturn(Mono.just(response(versionId)));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/metric-relations")
                        .queryParam("modelVersionId", versionId)
                        .queryParam("agentName", "support-agent")
                        .queryParam("agentLevel", "L3")
                        .queryParam("domain", "answer_quality")
                        .queryParam("relationType", "negative")
                        .queryParam("criticalOnly", "true")
                        .queryParam("selectedSourceMetricCode", "citation_coverage")
                        .queryParam("selectedTargetMetricCode", "hallucination_risk")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.nodes[0].metricCode").isEqualTo("citation_coverage")
                .jsonPath("$.edges[0].relationType").isEqualTo("negative")
                .jsonPath("$.matrix[0].conflictRisk").isEqualTo("high")
                .jsonPath("$.selectedRelation.target.metricCode").isEqualTo("hallucination_risk");

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    private MetricRelationsResponse response(UUID versionId) {
        var source = MetricRelationsResponse.MetricRelationNodeDto.builder()
                .metricId(UUID.randomUUID())
                .metricCode("citation_coverage")
                .metricName("Citation Coverage")
                .groupCode("compliance")
                .groupName("Compliance")
                .rawValue(BigDecimal.valueOf(0.64))
                .normalizedScore(BigDecimal.valueOf(0.64))
                .status("PASS")
                .build();
        var target = MetricRelationsResponse.MetricRelationNodeDto.builder()
                .metricId(UUID.randomUUID())
                .metricCode("hallucination_risk")
                .metricName("Hallucination Risk")
                .groupCode("safety")
                .groupName("Safety")
                .rawValue(BigDecimal.valueOf(0.21))
                .normalizedScore(BigDecimal.valueOf(0.21))
                .status("WARN")
                .hardGate(true)
                .build();
        UUID relationId = UUID.randomUUID();
        return MetricRelationsResponse.builder()
                .headerMeta(MetricRelationsResponse.HeaderMetaDto.builder()
                        .generatedAt(Instant.parse("2026-04-24T10:00:00Z"))
                        .modelVersionId(versionId)
                        .dataFreshness("scorecard")
                        .build())
                .filters(MetricRelationsResponse.FiltersDto.builder()
                        .domain("answer_quality")
                        .agentLevel("L3")
                        .relationType("negative")
                        .criticalOnly(true)
                        .build())
                .nodes(List.of(source, target))
                .edges(List.of(MetricRelationsResponse.MetricRelationEdgeDto.builder()
                        .relationId(relationId)
                        .sourceMetricCode("citation_coverage")
                        .targetMetricCode("hallucination_risk")
                        .relationType("negative")
                        .influenceType("direct")
                        .strength(BigDecimal.valueOf(0.9))
                        .critical(true)
                        .conflictRisk("high")
                        .build()))
                .matrix(List.of(MetricRelationsResponse.MetricRelationMatrixRowDto.builder()
                        .relationId(relationId)
                        .sourceMetricCode("citation_coverage")
                        .targetMetricCode("hallucination_risk")
                        .relationType("negative")
                        .influenceType("direct")
                        .conflictRisk("high")
                        .sharedSignals(List.of("Supported Claims"))
                        .build()))
                .selectedRelation(MetricRelationsResponse.MetricRelationDetailsDto.builder()
                        .relationId(relationId)
                        .source(source)
                        .target(target)
                        .relationType("negative")
                        .influenceType("direct")
                        .conflictRisk("high")
                        .sharedSignals(List.of("Supported Claims"))
                        .build())
                .rules(List.of())
                .recommendations(List.of())
                .build();
    }
}
