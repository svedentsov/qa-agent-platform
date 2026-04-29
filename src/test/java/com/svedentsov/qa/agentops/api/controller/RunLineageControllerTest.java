package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.RunLineageResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.RunLineageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RunLineageControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private RunLineageService runLineageService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient.bindToController(new RunLineageController(runLineageService, permissionService)).build();
    }

    @Test
    void shouldReturnRunLineage() {
        UUID runId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        when(runLineageService.getRunLineage(eq(runId), eq(modelVersionId), eq(projectId), eq("trace_coverage"), eq("traceability")))
                .thenReturn(Mono.just(response(runId)));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/runs/{runId}/lineage")
                        .queryParam("modelVersionId", modelVersionId)
                        .queryParam("projectId", projectId)
                        .queryParam("selectedSignalCode", "trace_coverage")
                        .queryParam("selectedMetricCode", "traceability")
                        .build(runId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.runHeader.runId").isEqualTo(runId.toString())
                .jsonPath("$.eventRows[0].metricCode").isEqualTo("traceability")
                .jsonPath("$.selectedSignal.selectedCode").isEqualTo("trace_coverage");
    }

    private RunLineageResponse response(UUID runId) {
        return RunLineageResponse.builder()
                .runHeader(RunLineageResponse.RunHeaderDto.builder()
                        .runId(runId)
                        .status("completed")
                        .totalScore(BigDecimal.valueOf(87))
                        .verdict("PASS")
                        .build())
                .pipelineStages(List.of())
                .legend(List.of())
                .eventRows(List.of(RunLineageResponse.LineageEventRowDto.builder()
                        .index(1)
                        .derivedSignalCode("trace_coverage")
                        .metricCode("traceability")
                        .metricImpact(BigDecimal.valueOf(4.9))
                        .build()))
                .summary(RunLineageResponse.LineageSummaryDto.builder()
                        .runEvents(1)
                        .metrics(1)
                        .finalScore(BigDecimal.valueOf(87))
                        .verdict("PASS")
                        .build())
                .scoreExplanation(RunLineageResponse.ScoreExplanationDto.builder()
                        .totalScore(BigDecimal.valueOf(87))
                        .verdict("PASS")
                        .build())
                .selectedSignal(RunLineageResponse.SelectedSignalLineageDto.builder()
                        .selectedCode("trace_coverage")
                        .selectedType("derived_signal")
                        .status("pass")
                        .chain(List.of())
                        .artifacts(List.of())
                        .build())
                .relatedArtifacts(List.of())
                .build();
    }
}
