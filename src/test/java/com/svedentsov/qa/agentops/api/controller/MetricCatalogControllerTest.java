package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.AgentOpsAuditEventResponse;
import com.svedentsov.qa.agentops.api.dto.response.MetricDefinitionResponse;
import com.svedentsov.qa.agentops.api.dto.response.MetricGroupResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.MetricCatalogService;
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
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MetricCatalogControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private MetricCatalogService metricCatalogService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(reactor.core.publisher.Mono.empty());
        webTestClient = WebTestClient.bindToController(new MetricCatalogController(metricCatalogService, permissionService)).build();
    }

    @Test
    void shouldReturnMetricGroups() {
        UUID groupId = UUID.randomUUID();
        when(metricCatalogService.getGroups()).thenReturn(Flux.just(MetricGroupResponse.builder()
                .id(groupId)
                .code("quality")
                .name("Quality")
                .sortOrder(10)
                .build()));

        webTestClient.get()
                .uri("/api/v1/agentops/metric-catalog/groups")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].id").isEqualTo(groupId.toString())
                .jsonPath("$[0].code").isEqualTo("quality")
                .jsonPath("$[0].name").isEqualTo("Quality");
    }

    @Test
    void shouldReturnMetricDefinitionsByGroup() {
        UUID groupId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        when(metricCatalogService.getMetrics(groupId)).thenReturn(Flux.just(MetricDefinitionResponse.builder()
                .id(metricId)
                .code("accuracy")
                .name("Accuracy")
                .groupId(groupId)
                .groupCode("quality")
                .groupName("Quality")
                .direction("HIGHER_IS_BETTER")
                .active(true)
                .build()));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/metric-catalog/metrics")
                        .queryParam("groupId", groupId)
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].id").isEqualTo(metricId.toString())
                .jsonPath("$[0].groupCode").isEqualTo("quality");
    }

    @Test
    void shouldCreateMetricGroup() {
        UUID groupId = UUID.randomUUID();
        when(metricCatalogService.createGroup(any())).thenReturn(Mono.just(MetricGroupResponse.builder()
                .id(groupId)
                .code("data_quality")
                .name("Data Quality")
                .sortOrder(140)
                .active(true)
                .build()));

        webTestClient.post()
                .uri("/api/v1/agentops/metric-catalog/groups")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"code":"data_quality","name":"Data Quality","sortOrder":140}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(groupId.toString())
                .jsonPath("$.code").isEqualTo("data_quality");
    }

    @Test
    void shouldReturnMetricHistory() {
        UUID metricId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        when(metricCatalogService.getMetricHistory(metricId, 25)).thenReturn(Flux.just(AgentOpsAuditEventResponse.builder()
                .id(eventId)
                .entityType("metric_definition")
                .entityId(metricId)
                .action("update")
                .actor("tester")
                .createdAt(OffsetDateTime.now())
                .build()));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/metric-catalog/metrics/{metricId}/history")
                        .queryParam("limit", 25)
                        .build(metricId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].id").isEqualTo(eventId.toString())
                .jsonPath("$[0].action").isEqualTo("update");
    }

}
