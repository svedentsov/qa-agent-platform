package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.DomainProfileAgentTypesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainProfileCreateRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainProfileEnvironmentOverrideRequest;
import com.svedentsov.qa.agentops.api.dto.response.DomainProfilesWorkspaceResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.DomainProfileCommandService;
import com.svedentsov.qa.agentops.application.service.DomainProfileQueryService;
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
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DomainProfileControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private DomainProfileQueryService queryService;

    @Mock
    private DomainProfileCommandService commandService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient.bindToController(new DomainProfileController(
                queryService,
                commandService,
                permissionService
        )).build();
    }

    @Test
    void shouldReturnWorkspaceAndRequireViewPermission() {
        UUID projectId = UUID.randomUUID();
        UUID profileId = UUID.randomUUID();
        when(queryService.getWorkspace(projectId, "rag", profileId, "Prod")).thenReturn(Mono.just(workspace(profileId)));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/domain-profiles/workspace")
                        .queryParam("projectId", projectId)
                        .queryParam("domainCode", "rag")
                        .queryParam("profileId", profileId)
                        .queryParam("environment", "Prod")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.selectedProfileId").isEqualTo(profileId.toString())
                .jsonPath("$.selectedDomainCode").isEqualTo("rag")
                .jsonPath("$.selectedEnvironment").isEqualTo("Prod");

        verify(permissionService).require("AGENTOPS_VIEW");
        verify(queryService).getWorkspace(projectId, "rag", profileId, "Prod");
    }

    @Test
    void shouldCreateProfileAndRequireEditPermission() {
        UUID profileId = UUID.randomUUID();
        when(commandService.createProfile(any())).thenReturn(Mono.just(workspace(profileId)));

        webTestClient.post()
                .uri("/api/v1/agentops/domain-profiles")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "domainCode": "rag",
                          "name": "Качество RAG",
                          "supportedAgentTypes": ["rag-test-data-generator"],
                          "createdBy": "qa-owner"
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.selectedProfileId").isEqualTo(profileId.toString());

        ArgumentCaptor<DomainProfileCreateRequest> captor = ArgumentCaptor.forClass(DomainProfileCreateRequest.class);
        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
        verify(commandService).createProfile(captor.capture());
        assertThat(captor.getValue().domainCode()).isEqualTo("rag");
        assertThat(captor.getValue().name()).isEqualTo("Качество RAG");
        assertThat(captor.getValue().supportedAgentTypes()).containsExactly("rag-test-data-generator");
    }

    @Test
    void shouldReturnBadRequestWhenCreateProfileIsInvalid() {
        when(commandService.createProfile(any())).thenReturn(Mono.error(new IllegalArgumentException("Название профиля обязательно")));

        webTestClient.post()
                .uri("/api/v1/agentops/domain-profiles")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"\"}")
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void shouldUpdateSupportedAgentTypes() {
        UUID modelId = UUID.randomUUID();
        when(commandService.updateAgentTypes(eq(modelId), any())).thenReturn(Mono.just(workspace(modelId)));

        webTestClient.put()
                .uri("/api/v1/agentops/domain-profiles/{modelId}/agent-types", modelId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"agentTypes":["rag-test-data-generator","incident-commander"],"updatedBy":"qa-owner"}
                        """)
                .exchange()
                .expectStatus().isOk();

        ArgumentCaptor<DomainProfileAgentTypesUpdateRequest> captor = ArgumentCaptor.forClass(DomainProfileAgentTypesUpdateRequest.class);
        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
        verify(commandService).updateAgentTypes(eq(modelId), captor.capture());
        assertThat(captor.getValue().agentTypes()).containsExactly("rag-test-data-generator", "incident-commander");
    }

    @Test
    void shouldUpsertEnvironmentOverride() {
        UUID versionId = UUID.randomUUID();
        UUID ruleId = UUID.randomUUID();
        when(commandService.upsertEnvironmentOverride(eq(versionId), any())).thenReturn(Mono.just(workspace(UUID.randomUUID())));

        webTestClient.put()
                .uri("/api/v1/agentops/domain-profiles/versions/{modelVersionId}/environment-overrides", versionId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "ruleId": "%s",
                          "ruleKind": "metric",
                          "environment": "Prod",
                          "warnThreshold": 0.91,
                          "updatedBy": "qa-owner"
                        }
                        """.formatted(ruleId))
                .exchange()
                .expectStatus().isOk();

        ArgumentCaptor<DomainProfileEnvironmentOverrideRequest> captor = ArgumentCaptor.forClass(DomainProfileEnvironmentOverrideRequest.class);
        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
        verify(commandService).upsertEnvironmentOverride(eq(versionId), captor.capture());
        assertThat(captor.getValue().ruleId()).isEqualTo(ruleId);
        assertThat(captor.getValue().environment()).isEqualTo("Prod");
        assertThat(captor.getValue().warnThreshold()).isEqualByComparingTo(BigDecimal.valueOf(0.91));
    }

    private DomainProfilesWorkspaceResponse workspace(UUID profileId) {
        return DomainProfilesWorkspaceResponse.builder()
                .domains(List.of())
                .profiles(List.of())
                .environments(List.of("Prod"))
                .selectedProfileId(profileId)
                .selectedDomainCode("rag")
                .selectedEnvironment("Prod")
                .matrix(DomainProfilesWorkspaceResponse.ProfileMatrixDto.builder()
                        .groups(List.of())
                        .conflicts(List.of())
                        .totals(DomainProfilesWorkspaceResponse.TotalsDto.builder()
                                .includedGroupWeight(BigDecimal.ZERO)
                                .includedMetricWeight(BigDecimal.ZERO)
                                .build())
                        .build())
                .inspector(DomainProfilesWorkspaceResponse.ProfileInspectorDto.builder()
                        .supportedAgentTypes(List.of())
                        .conflicts(List.of())
                        .environmentOverrides(List.of())
                        .auditHighlights(List.of())
                        .build())
                .preview(Map.of("профиль", "Качество RAG"))
                .build();
    }
}
