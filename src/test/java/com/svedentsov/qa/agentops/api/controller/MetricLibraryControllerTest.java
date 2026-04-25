package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelSummaryResponse;
import com.svedentsov.qa.agentops.api.dto.response.MetricLibraryTemplateComparisonResponse;
import com.svedentsov.qa.agentops.api.dto.response.MetricLibraryTemplateResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.MetricLibraryService;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MetricLibraryControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private MetricLibraryService metricLibraryService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient.bindToController(new MetricLibraryController(metricLibraryService, permissionService)).build();
    }

    @Test
    void shouldReturnTemplates() {
        UUID templateId = UUID.randomUUID();
        when(metricLibraryService.getTemplates()).thenReturn(Flux.just(template(templateId)));

        webTestClient.get()
                .uri("/api/v1/agentops/metric-library/templates")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].id").isEqualTo(templateId.toString())
                .jsonPath("$[0].code").isEqualTo("enterprise_default")
                .jsonPath("$[0].recommended").isEqualTo(true);
    }

    @Test
    void shouldApplyTemplate() {
        UUID templateId = UUID.randomUUID();
        UUID modelId = UUID.randomUUID();
        when(metricLibraryService.applyTemplate(eq(templateId), any())).thenReturn(Mono.just(
                EvaluationModelSummaryResponse.builder()
                        .id(modelId)
                        .name("Production Model")
                        .status("active")
                        .build()
        ));

        webTestClient.post()
                .uri("/api/v1/agentops/metric-library/templates/{templateId}/apply", templateId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "modelName": "Production Model",
                          "publish": true
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(modelId.toString())
                .jsonPath("$.status").isEqualTo("active");
    }

    @Test
    void shouldCloneTemplate() {
        UUID templateId = UUID.randomUUID();
        UUID cloneId = UUID.randomUUID();
        when(metricLibraryService.cloneTemplate(eq(templateId), any())).thenReturn(Mono.just(template(cloneId)));

        webTestClient.post()
                .uri("/api/v1/agentops/metric-library/templates/{templateId}/clone", templateId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "name": "Enterprise Copy"
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(cloneId.toString());
    }

    @Test
    void shouldCompareTemplates() {
        UUID leftId = UUID.randomUUID();
        UUID rightId = UUID.randomUUID();
        when(metricLibraryService.compareTemplates(leftId, rightId)).thenReturn(Mono.just(
                MetricLibraryTemplateComparisonResponse.builder()
                        .leftTemplate(template(leftId))
                        .rightTemplate(template(rightId))
                        .groupWeightDiffs(List.of(MetricLibraryTemplateComparisonResponse.GroupWeightDiffDto.builder()
                                .groupCode("quality")
                                .leftWeight(50)
                                .rightWeight(60)
                                .delta(10)
                                .build()))
                        .supportedAgentTypeDiffs(List.of())
                        .configDiffKeys(List.of("groupWeights"))
                        .build()
        ));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/metric-library/templates/compare")
                        .queryParam("leftTemplateId", leftId)
                        .queryParam("rightTemplateId", rightId)
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.groupWeightDiffs[0].groupCode").isEqualTo("quality")
                .jsonPath("$.configDiffKeys[0]").isEqualTo("groupWeights");
    }

    @Test
    void shouldReturnNotFoundWhenTemplateDetailsMissing() {
        UUID templateId = UUID.randomUUID();
        when(metricLibraryService.getTemplate(templateId)).thenReturn(Mono.error(new IllegalArgumentException("not found")));

        webTestClient.get()
                .uri("/api/v1/agentops/metric-library/templates/{templateId}", templateId)
                .exchange()
                .expectStatus().isNotFound();
    }

    private MetricLibraryTemplateResponse template(UUID templateId) {
        return MetricLibraryTemplateResponse.builder()
                .id(templateId)
                .code("enterprise_default")
                .name("Enterprise Default")
                .status("active")
                .version("1.0.0")
                .recommended(true)
                .supportedAgentTypes(List.of("chat", "rag"))
                .templateConfig(Map.of("qualityWeight", 50))
                .createdAt(OffsetDateTime.parse("2026-04-24T10:00:00Z"))
                .updatedAt(OffsetDateTime.parse("2026-04-24T10:00:00Z"))
                .build();
    }
}
