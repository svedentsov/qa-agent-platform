package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.EvaluationProfileDraftSaveRequest;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationProfileEditorWorkspaceResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.EvaluationProfileEditorService;
import com.svedentsov.qa.agentops.application.service.EvaluationProfilePresetService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EvaluationProfileEditorControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private EvaluationProfilePresetService presetService;

    @Mock
    private EvaluationProfileEditorService editorService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient
                .bindToController(new EvaluationProfileEditorController(presetService, editorService, permissionService))
                .build();
    }

    @Test
    void shouldReturnProfilePresets() {
        when(presetService.getPresets()).thenReturn(Flux.just(EvaluationProfileEditorWorkspaceResponse.ProfilePresetDto.builder()
                .id(UUID.randomUUID())
                .code("universal")
                .name("Универсальный")
                .agentClass("Универсальный")
                .domainCode("universal")
                .recommendedMetricCodes(List.of("accuracy"))
                .requiredMetricCodes(List.of("accuracy"))
                .scenarioPackageCodes(List.of("refund"))
                .defaultPolicySettings(Map.of("approvalLogic", "weighted"))
                .sortOrder(10)
                .build()));

        webTestClient.get()
                .uri("/api/v1/agentops/evaluation-profile-editor/presets")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].code").isEqualTo("universal")
                .jsonPath("$[0].requiredMetricCodes[0]").isEqualTo("accuracy");
    }

    @Test
    void shouldReturnWorkspaceForDraftVersion() {
        UUID projectId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        when(editorService.getWorkspace(projectId, versionId, "security-agent"))
                .thenReturn(Mono.just(workspace(versionId)));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/evaluation-profile-editor/workspace")
                        .queryParam("projectId", projectId)
                        .queryParam("modelVersionId", versionId)
                        .queryParam("presetCode", "security-agent")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.draft.modelVersionId").isEqualTo(versionId.toString())
                .jsonPath("$.configurationSummary.includedMetricCount").isEqualTo(1)
                .jsonPath("$.expectedVerdict.label").isEqualTo("no_data");
    }

    @Test
    void shouldCreateDraftFromPayload() {
        UUID versionId = UUID.randomUUID();
        when(editorService.createDraft(any(EvaluationProfileDraftSaveRequest.class))).thenReturn(Mono.just(workspace(versionId)));

        webTestClient.post()
                .uri("/api/v1/agentops/evaluation-profile-editor/drafts")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "name": "Универсальный QA",
                          "presetCode": "universal",
                          "updatedBy": "qa-admin"
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.draft.modelVersionId").isEqualTo(versionId.toString());
    }

    @Test
    void shouldApplyPresetToDraft() {
        UUID versionId = UUID.randomUUID();
        when(editorService.applyPreset(versionId, "security-agent", "qa-admin")).thenReturn(Mono.just(workspace(versionId)));

        webTestClient.post()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/evaluation-profile-editor/drafts/{modelVersionId}/apply-preset")
                        .queryParam("presetCode", "security-agent")
                        .queryParam("requestedBy", "qa-admin")
                        .build(versionId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.draft.modelVersionId").isEqualTo(versionId.toString());

        verify(editorService).applyPreset(eq(versionId), eq("security-agent"), eq("qa-admin"));
    }

    @Test
    void shouldPublishDraft() {
        UUID versionId = UUID.randomUUID();
        when(editorService.publish(versionId, "qa-admin")).thenReturn(Mono.just(workspace(versionId)));

        webTestClient.post()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/evaluation-profile-editor/drafts/{modelVersionId}/publish")
                        .queryParam("requestedBy", "qa-admin")
                        .build(versionId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.draft.modelVersionId").isEqualTo(versionId.toString());
    }

    @Test
    void shouldReturnBadRequestForUnknownWorkspace() {
        UUID versionId = UUID.randomUUID();
        when(editorService.getWorkspace(isNull(), eq(versionId), isNull()))
                .thenReturn(Mono.error(new IllegalArgumentException("не найдено")));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/evaluation-profile-editor/workspace")
                        .queryParam("modelVersionId", versionId)
                        .build())
                .exchange()
                .expectStatus().isBadRequest();
    }

    private EvaluationProfileEditorWorkspaceResponse workspace(UUID versionId) {
        return EvaluationProfileEditorWorkspaceResponse.builder()
                .presets(List.of())
                .draft(EvaluationProfileEditorWorkspaceResponse.ProfileDraftDto.builder()
                        .modelVersionId(versionId)
                        .name("Универсальный")
                        .status("draft")
                        .policySettings(EvaluationProfileEditorWorkspaceResponse.ProfilePolicySettingsDto.builder()
                                .tracingMode("full")
                                .evidencePolicy("required")
                                .costMode("optimized")
                                .approvalLogic("weighted")
                                .hardGateAction("block")
                                .exclusions(List.of())
                                .additionalSettings(Map.of())
                                .build())
                        .build())
                .metrics(List.of())
                .groups(List.of())
                .scenarioPackages(List.of())
                .configurationSummary(EvaluationProfileEditorWorkspaceResponse.ConfigurationSummaryDto.builder()
                        .metricCount(1)
                        .includedMetricCount(1)
                        .requiredMetricCount(1)
                        .scenarioSetCount(1)
                        .totalMetricWeight(BigDecimal.valueOf(100))
                        .build())
                .expectedVerdict(EvaluationProfileEditorWorkspaceResponse.ExpectedVerdictDto.builder()
                        .score(null)
                        .label("no_data")
                        .sampleSize(0)
                        .distribution(List.of())
                        .warnings(List.of("Нет исторических scorecards"))
                        .build())
                .blockers(List.of())
                .warnings(List.of())
                .generatedAt(OffsetDateTime.parse("2026-05-15T12:00:00Z"))
                .build();
    }
}
