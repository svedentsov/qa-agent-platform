package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.DomainManagementDomainRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainManagementFormulaSettingsRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainManagementGroupRulesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainManagementMetricRulesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainProfileAgentTypesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainProfileEnvironmentOverrideRequest;
import com.svedentsov.qa.agentops.api.dto.response.DomainManagementMatrixResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelVersionResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.DomainManagementCommandService;
import com.svedentsov.qa.agentops.application.service.DomainManagementMatrixService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DomainManagementControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private DomainManagementMatrixService matrixService;

    @Mock
    private DomainManagementCommandService commandService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient.bindToController(new DomainManagementController(
                matrixService,
                commandService,
                permissionService
        )).build();
    }

    @Test
    void shouldReturnMatrixAndRequireViewPermission() {
        UUID projectId = UUID.randomUUID();
        UUID profileId = UUID.randomUUID();
        when(matrixService.getMatrix(projectId, "support", profileId, "Prod", "cust", "assigned", true))
                .thenReturn(Mono.just(matrix(profileId)));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/domain-management/matrix")
                        .queryParam("projectId", projectId)
                        .queryParam("domainCode", "support")
                        .queryParam("profileId", profileId)
                        .queryParam("environment", "Prod")
                        .queryParam("query", "cust")
                        .queryParam("status", "assigned")
                        .queryParam("conflictsOnly", true)
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.selectedDomainCode").isEqualTo("support")
                .jsonPath("$.selectedProfileId").isEqualTo(profileId.toString())
                .jsonPath("$.summary.domainCount").isEqualTo(1);

        verify(permissionService).require("AGENTOPS_VIEW");
        verify(matrixService).getMatrix(projectId, "support", profileId, "Prod", "cust", "assigned", true);
    }

    @Test
    void shouldCreateDomainAndRequireManagePermission() {
        UUID profileId = UUID.randomUUID();
        when(commandService.createDomain(any())).thenReturn(Mono.just(matrix(profileId)));

        webTestClient.post()
                .uri("/api/v1/agentops/domain-management/domains")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "code": "support",
                          "name": "Customer Support",
                          "description": "Support automation",
                          "sortOrder": 20,
                          "updatedBy": "qa-owner"
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.selectedDomainCode").isEqualTo("support");

        ArgumentCaptor<DomainManagementDomainRequest> captor = ArgumentCaptor.forClass(DomainManagementDomainRequest.class);
        verify(permissionService).require("AGENTOPS_MANAGE");
        verify(commandService).createDomain(captor.capture());
        assertThat(captor.getValue().code()).isEqualTo("support");
        assertThat(captor.getValue().name()).isEqualTo("Customer Support");
        assertThat(captor.getValue().sortOrder()).isEqualTo(20);
    }

    @Test
    void shouldUpdateGroupRulesAndRequireModelEditPermission() {
        UUID profileId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        when(commandService.updateProfileGroupRules(eq(profileId), any())).thenReturn(Mono.just(matrix(profileId)));

        webTestClient.put()
                .uri("/api/v1/agentops/domain-management/profiles/{profileId}/groups", profileId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "environment": "Prod",
                          "updatedBy": "qa-owner",
                          "groupRules": [
                            {
                              "groupId": "%s",
                              "weightPercent": 35,
                              "minValue": 0,
                              "targetValue": 1,
                              "warnThreshold": 0.7,
                              "failThreshold": 0.4,
                              "aggregation": "average",
                              "impactMode": "FULL",
                              "impactWeightFactor": 1,
                              "normalizationEnabled": true,
                              "hardGate": true,
                              "gateMode": "blocking",
                              "hardGateAction": "block",
                              "severity": "high",
                              "included": true,
                              "sortOrder": 10
                            }
                          ]
                        }
                        """.formatted(groupId))
                .exchange()
                .expectStatus().isOk();

        ArgumentCaptor<DomainManagementGroupRulesUpdateRequest> captor =
                ArgumentCaptor.forClass(DomainManagementGroupRulesUpdateRequest.class);
        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
        verify(commandService).updateProfileGroupRules(eq(profileId), captor.capture());
        assertThat(captor.getValue().environment()).isEqualTo("Prod");
        assertThat(captor.getValue().groupRules()).hasSize(1);
        assertThat(captor.getValue().groupRules().get(0).groupId()).isEqualTo(groupId);
        assertThat(captor.getValue().groupRules().get(0).weightPercent()).isEqualByComparingTo(BigDecimal.valueOf(35));
        assertThat(captor.getValue().groupRules().get(0).hardGate()).isTrue();
    }

    @Test
    void shouldUpdateFormulaSettingsAndRequireModelEditPermission() {
        UUID versionId = UUID.randomUUID();
        when(commandService.updateFormulaSettings(eq(versionId), any())).thenReturn(Mono.just(EvaluationModelVersionResponse.builder()
                .id(versionId)
                .formula("0.35*correctness + 0.65*safety")
                .verdictPassThreshold(BigDecimal.valueOf(80))
                .build()));

        webTestClient.put()
                .uri("/api/v1/agentops/domain-management/versions/{modelVersionId}/formula-settings", versionId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "formula": "0.35*correctness + 0.65*safety",
                          "verdictPassThreshold": 80,
                          "verdictWarnThreshold": 60,
                          "verdictFailThreshold": 40,
                          "updatedBy": "qa-owner"
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(versionId.toString())
                .jsonPath("$.formula").isEqualTo("0.35*correctness + 0.65*safety");

        ArgumentCaptor<DomainManagementFormulaSettingsRequest> captor =
                ArgumentCaptor.forClass(DomainManagementFormulaSettingsRequest.class);
        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
        verify(commandService).updateFormulaSettings(eq(versionId), captor.capture());
        assertThat(captor.getValue().verdictPassThreshold()).isEqualByComparingTo(BigDecimal.valueOf(80));
        assertThat(captor.getValue().updatedBy()).isEqualTo("qa-owner");
    }

    @Test
    void shouldUpdateMetricRulesAndRequireModelEditPermission() {
        UUID profileId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        when(commandService.updateProfileMetricRules(eq(profileId), any())).thenReturn(Mono.just(matrix(profileId)));

        webTestClient.put()
                .uri("/api/v1/agentops/domain-management/profiles/{profileId}/metrics", profileId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "environment": "Prod",
                          "updatedBy": "qa-owner",
                          "rules": [
                            {
                              "metricId": "%s",
                              "groupId": "%s",
                              "weightPercent": 35,
                              "minValue": 0,
                              "targetValue": 1,
                              "warnThreshold": 0.7,
                              "failThreshold": 0.4,
                              "aggregation": "average",
                              "hardGate": false,
                              "included": true,
                              "sortOrder": 10
                            }
                          ]
                        }
                        """.formatted(metricId, groupId))
                .exchange()
                .expectStatus().isOk();

        ArgumentCaptor<DomainManagementMetricRulesUpdateRequest> captor =
                ArgumentCaptor.forClass(DomainManagementMetricRulesUpdateRequest.class);
        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
        verify(commandService).updateProfileMetricRules(eq(profileId), captor.capture());
        assertThat(captor.getValue().rules()).hasSize(1);
        assertThat(captor.getValue().rules().getFirst().metricId()).isEqualTo(metricId);
    }

    @Test
    void shouldUpdateAgentTypesAndRequireModelEditPermission() {
        UUID profileId = UUID.randomUUID();
        when(commandService.updateProfileAgentTypes(eq(profileId), any())).thenReturn(Mono.just(matrix(profileId)));

        webTestClient.put()
                .uri("/api/v1/agentops/domain-management/profiles/{profileId}/agent-types", profileId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "agentTypes": ["Support Copilot"],
                          "updatedBy": "qa-owner"
                        }
                        """)
                .exchange()
                .expectStatus().isOk();

        ArgumentCaptor<DomainProfileAgentTypesUpdateRequest> captor =
                ArgumentCaptor.forClass(DomainProfileAgentTypesUpdateRequest.class);
        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
        verify(commandService).updateProfileAgentTypes(eq(profileId), captor.capture());
        assertThat(captor.getValue().agentTypes()).containsExactly("Support Copilot");
    }

    @Test
    void shouldUpsertEnvironmentOverrideAndRequireModelEditPermission() {
        UUID versionId = UUID.randomUUID();
        UUID ruleId = UUID.randomUUID();
        when(commandService.upsertEnvironmentOverride(eq(versionId), any())).thenReturn(Mono.just(matrix(UUID.randomUUID())));

        webTestClient.put()
                .uri("/api/v1/agentops/domain-management/versions/{modelVersionId}/environment-overrides", versionId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "ruleId": "%s",
                          "ruleKind": "group",
                          "environment": "Prod",
                          "weightPercent": 70,
                          "updatedBy": "qa-owner"
                        }
                        """.formatted(ruleId))
                .exchange()
                .expectStatus().isOk();

        ArgumentCaptor<DomainProfileEnvironmentOverrideRequest> captor =
                ArgumentCaptor.forClass(DomainProfileEnvironmentOverrideRequest.class);
        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
        verify(commandService).upsertEnvironmentOverride(eq(versionId), captor.capture());
        assertThat(captor.getValue().ruleId()).isEqualTo(ruleId);
        assertThat(captor.getValue().environment()).isEqualTo("Prod");
    }

    private DomainManagementMatrixResponse matrix(UUID profileId) {
        UUID domainId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        return DomainManagementMatrixResponse.builder()
                .metricGroups(List.of(DomainManagementMatrixResponse.MetricGroupColumnDto.builder()
                        .groupId(groupId)
                        .groupCode("correctness")
                        .groupName("Correctness")
                        .metricCount(4)
                        .build()))
                .domains(List.of(DomainManagementMatrixResponse.DomainRowDto.builder()
                        .domainId(domainId)
                        .domainCode("support")
                        .domainName("Customer Support")
                        .profileId(profileId)
                        .profileName("Support Profile")
                        .profileStatus("draft")
                        .agentCount(12)
                        .conflictCount(0)
                        .totalWeightPercent(BigDecimal.valueOf(100))
                        .cells(List.of(DomainManagementMatrixResponse.DomainCellDto.builder()
                                .groupId(groupId)
                                .groupCode("correctness")
                                .status("assigned")
                                .weightPercent(BigDecimal.valueOf(35))
                                .build()))
                        .build()))
                .selectedDomainCode("support")
                .selectedProfileId(profileId)
                .selectedEnvironment("Prod")
                .environments(List.of("Prod"))
                .inspector(DomainManagementMatrixResponse.DomainInspectorDto.builder()
                        .domain(DomainManagementMatrixResponse.DomainDto.builder()
                                .id(domainId)
                                .code("support")
                                .name("Customer Support")
                                .sortOrder(20)
                                .status("active")
                                .build())
                        .hardGates(List.of())
                        .affectedAgents(List.of())
                        .conflicts(List.of())
                        .auditHighlights(List.of())
                        .editable(true)
                        .build())
                .summary(DomainManagementMatrixResponse.MatrixSummaryDto.builder()
                        .domainCount(1)
                        .groupCount(1)
                        .assignedCount(1)
                        .partialCount(0)
                        .notAssignedCount(0)
                        .conflictCount(0)
                        .build())
                .build();
    }
}
