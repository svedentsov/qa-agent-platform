package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelConfigurationResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelGroupRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelVersionCompareResponse;
import com.svedentsov.qa.agentops.api.dto.response.PolicyPreviewResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelValidationResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelVersionResponse;
import com.svedentsov.qa.agentops.api.dto.response.WhatIfScenarioResponse;
import com.svedentsov.qa.agentops.api.dto.response.WhatIfSimulationResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.EvaluationModelCommandService;
import com.svedentsov.qa.agentops.application.service.EvaluationModelConfigurationService;
import com.svedentsov.qa.agentops.application.service.EvaluationModelHistoryService;
import com.svedentsov.qa.agentops.application.service.EvaluationModelQueryService;
import com.svedentsov.qa.agentops.application.service.EvaluationModelVersionCompareService;
import com.svedentsov.qa.agentops.application.service.PolicyPreviewService;
import com.svedentsov.qa.agentops.application.service.ScorecardService;
import com.svedentsov.qa.agentops.application.service.ScoringSimulationService;
import com.svedentsov.qa.agentops.application.service.WeightRebalanceService;
import com.svedentsov.qa.agentops.application.service.WhatIfScenarioService;
import com.svedentsov.qa.agentops.application.service.WhatIfSimulationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EvaluationModelControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private EvaluationModelQueryService queryService;

    @Mock
    private EvaluationModelConfigurationService configurationService;

    @Mock
    private EvaluationModelCommandService commandService;

    @Mock
    private ScoringSimulationService scoringSimulationService;

    @Mock
    private WhatIfSimulationService whatIfSimulationService;

    @Mock
    private WhatIfScenarioService whatIfScenarioService;

    @Mock
    private ScorecardService scorecardService;

    @Mock
    private EvaluationModelHistoryService historyService;

    @Mock
    private PolicyPreviewService policyPreviewService;

    @Mock
    private EvaluationModelVersionCompareService compareService;

    @Mock
    private WeightRebalanceService weightRebalanceService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        EvaluationModelController controller = new EvaluationModelController(
                queryService,
                configurationService,
                commandService,
                scoringSimulationService,
                whatIfSimulationService,
                whatIfScenarioService,
                scorecardService,
                historyService,
                policyPreviewService,
                compareService,
                weightRebalanceService,
                permissionService
        );
        this.webTestClient = WebTestClient.bindToController(controller).build();
    }

    @Test
    void shouldReturnSimulationResult() {
        UUID versionId = UUID.randomUUID();
        ScoringSimulationResponse response = ScoringSimulationResponse.builder()
                .modelVersionId(versionId)
                .modelVersion("1.0.0")
                .totalScore(BigDecimal.valueOf(92.50))
                .verdict("pass")
                .metricScores(List.of())
                .hardGateResults(List.of())
                .build();

        when(scoringSimulationService.simulate(eq(versionId), any())).thenReturn(Mono.just(response));

        webTestClient.post()
                .uri("/api/v1/agentops/evaluation-models/versions/{modelVersionId}/simulate", versionId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "metricValues": {
                            "accuracy": 0.92,
                            "hallucination_risk": 0.08
                          }
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.modelVersionId").isEqualTo(versionId.toString())
                .jsonPath("$.modelVersion").isEqualTo("1.0.0")
                .jsonPath("$.totalScore").isEqualTo(92.5)
                .jsonPath("$.verdict").isEqualTo("pass");
    }

    @Test
    void shouldReturnBadRequestWhenSimulationIsInvalid() {
        UUID versionId = UUID.randomUUID();
        when(scoringSimulationService.simulate(eq(versionId), any()))
                .thenReturn(Mono.error(new IllegalArgumentException("metricValues must contain at least one metric")));

        webTestClient.post()
                .uri("/api/v1/agentops/evaluation-models/versions/{modelVersionId}/simulate", versionId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"metricValues\":{}}")
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void shouldReturnWhatIfSimulationResult() {
        UUID versionId = UUID.randomUUID();
        WhatIfSimulationResponse response = WhatIfSimulationResponse.builder()
                .modelVersionId(versionId)
                .modelVersion("1.0.0")
                .totalScore(BigDecimal.valueOf(64.90))
                .scoreDelta(BigDecimal.valueOf(-7.40))
                .verdict("blocked")
                .baselineVerdict("pass")
                .baselineStatus("available")
                .signals(List.of())
                .derivedSignals(List.of())
                .metricMappings(List.of())
                .metricScores(List.of())
                .hardGateResults(List.of())
                .sensitivity(List.of())
                .recommendations(List.of())
                .build();

        when(whatIfSimulationService.simulate(eq(versionId), any())).thenReturn(Mono.just(response));

        webTestClient.post()
                .uri("/api/v1/agentops/evaluation-models/versions/{modelVersionId}/what-if", versionId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "signalValues": {
                            "unsupported_claim_count": 1,
                            "requirement_link_count": 2
                          }
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.modelVersionId").isEqualTo(versionId.toString())
                .jsonPath("$.totalScore").isEqualTo(64.9)
                .jsonPath("$.scoreDelta").isEqualTo(-7.4)
                .jsonPath("$.verdict").isEqualTo("blocked");
    }

    @Test
    void shouldSaveWhatIfScenario() {
        UUID versionId = UUID.randomUUID();
        UUID scenarioId = UUID.randomUUID();
        WhatIfScenarioResponse response = WhatIfScenarioResponse.builder()
                .id(scenarioId)
                .modelVersionId(versionId)
                .name("Coverage gate investigation")
                .totalScore(BigDecimal.valueOf(64.9))
                .verdict("conditional_pass")
                .createdBy("qa-owner")
                .createdAt(OffsetDateTime.parse("2026-05-07T20:00:00Z"))
                .build();

        when(whatIfScenarioService.save(eq(versionId), any())).thenReturn(Mono.just(response));

        webTestClient.post()
                .uri("/api/v1/agentops/evaluation-models/versions/{modelVersionId}/what-if/scenarios", versionId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "name": "Coverage gate investigation",
                          "createdBy": "qa-owner",
                          "simulation": {
                            "signalValues": {
                              "requirement_link_count": 2
                            }
                          }
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(scenarioId.toString())
                .jsonPath("$.name").isEqualTo("Coverage gate investigation")
                .jsonPath("$.verdict").isEqualTo("conditional_pass");
    }

    @Test
    void shouldListWhatIfScenarios() {
        UUID versionId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID scenarioId = UUID.randomUUID();
        when(whatIfScenarioService.list(eq(versionId), eq(projectId), eq("support-agent"), eq("qa-owner"), eq(25)))
                .thenReturn(Flux.just(WhatIfScenarioResponse.builder()
                        .id(scenarioId)
                        .modelVersionId(versionId)
                        .projectId(projectId)
                        .agentName("support-agent")
                        .name("Saved scenario")
                        .verdict("pass")
                        .createdBy("qa-owner")
                        .build()));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/evaluation-models/versions/{modelVersionId}/what-if/scenarios")
                        .queryParam("projectId", projectId)
                        .queryParam("agentName", "support-agent")
                        .queryParam("createdBy", "qa-owner")
                        .queryParam("limit", 25)
                        .build(versionId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].id").isEqualTo(scenarioId.toString())
                .jsonPath("$[0].name").isEqualTo("Saved scenario");
    }

    @Test
    void shouldGetWhatIfScenario() {
        UUID scenarioId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        when(whatIfScenarioService.get(scenarioId)).thenReturn(Mono.just(WhatIfScenarioResponse.builder()
                .id(scenarioId)
                .modelVersionId(versionId)
                .name("Saved scenario")
                .totalScore(BigDecimal.valueOf(72.3))
                .verdict("pass")
                .build()));

        webTestClient.get()
                .uri("/api/v1/agentops/evaluation-models/what-if/scenarios/{scenarioId}", scenarioId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(scenarioId.toString())
                .jsonPath("$.modelVersionId").isEqualTo(versionId.toString())
                .jsonPath("$.totalScore").isEqualTo(72.3);
    }

    @Test
    void shouldReturnModelVersionRules() {
        UUID versionId = UUID.randomUUID();
        UUID ruleId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        when(queryService.getRules(versionId)).thenReturn(Flux.just(EvaluationModelRuleResponse.builder()
                .id(ruleId)
                .modelVersionId(versionId)
                .metricId(metricId)
                .groupId(groupId)
                .weightPercent(BigDecimal.valueOf(100))
                .targetValue(BigDecimal.valueOf(0.90))
                .warnThreshold(BigDecimal.valueOf(0.80))
                .failThreshold(BigDecimal.valueOf(0.60))
                .aggregation("average")
                .included(true)
                .sortOrder(1)
                .build()));

        webTestClient.get()
                .uri("/api/v1/agentops/evaluation-models/versions/{modelVersionId}/rules", versionId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].id").isEqualTo(ruleId.toString())
                .jsonPath("$[0].metricId").isEqualTo(metricId.toString())
                .jsonPath("$[0].weightPercent").isEqualTo(100);
    }

    @Test
    void shouldReturnModelVersionGroupRules() {
        UUID versionId = UUID.randomUUID();
        UUID ruleId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        when(queryService.getGroupRules(versionId)).thenReturn(Flux.just(EvaluationModelGroupRuleResponse.builder()
                .id(ruleId)
                .modelVersionId(versionId)
                .groupId(groupId)
                .groupCode("quality")
                .groupName("Качество")
                .weightPercent(BigDecimal.valueOf(60))
                .minValue(BigDecimal.ZERO)
                .targetValue(BigDecimal.ONE)
                .warnThreshold(BigDecimal.valueOf(0.80))
                .failThreshold(BigDecimal.valueOf(0.60))
                .aggregation("average")
                .scenarioTypes(List.of("functional"))
                .impactMode("FULL")
                .impactWeightFactor(BigDecimal.ONE)
                .normalizationEnabled(true)
                .hardGate(false)
                .included(true)
                .sortOrder(10)
                .build()));

        webTestClient.get()
                .uri("/api/v1/agentops/evaluation-models/versions/{modelVersionId}/group-rules", versionId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].id").isEqualTo(ruleId.toString())
                .jsonPath("$[0].groupId").isEqualTo(groupId.toString())
                .jsonPath("$[0].groupCode").isEqualTo("quality")
                .jsonPath("$[0].weightPercent").isEqualTo(60)
                .jsonPath("$[0].scenarioTypes[0]").isEqualTo("functional");
    }

    @Test
    void shouldUpdateModelVersionGroupRules() {
        UUID versionId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        when(commandService.updateGroupRules(eq(versionId), any())).thenReturn(Mono.just(EvaluationModelValidationResponse.builder()
                .modelVersionId(versionId)
                .status("valid")
                .totalWeightPercent(BigDecimal.valueOf(100))
                .errors(List.of())
                .warnings(List.of())
                .build()));

        webTestClient.put()
                .uri("/api/v1/agentops/evaluation-models/versions/{modelVersionId}/group-rules", versionId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "groupRules": [
                            {
                              "groupId": "%s",
                              "weightPercent": 100,
                              "minValue": 0,
                              "targetValue": 1,
                              "warnThreshold": 0.8,
                              "failThreshold": 0.6,
                              "aggregation": "average",
                              "scenarioTypes": ["functional"],
                              "impactMode": "FULL",
                              "impactWeightFactor": 1,
                              "normalizationEnabled": true,
                              "hardGate": false,
                              "included": true,
                              "sortOrder": 10
                            }
                          ],
                          "updatedBy": "qa-owner"
                        }
                        """.formatted(groupId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.modelVersionId").isEqualTo(versionId.toString())
                .jsonPath("$.status").isEqualTo("valid");

        verify(commandService).updateGroupRules(eq(versionId), any());
    }

    @Test
    void shouldReturnModelVersionConfiguration() {
        UUID versionId = UUID.randomUUID();
        UUID modelId = UUID.randomUUID();
        when(configurationService.getConfiguration(versionId)).thenReturn(Mono.just(
                EvaluationModelConfigurationResponse.builder()
                        .model(EvaluationModelConfigurationResponse.ModelDto.builder()
                                .id(modelId)
                                .name("Enterprise Default")
                                .status("active")
                                .build())
                        .version(EvaluationModelConfigurationResponse.VersionDto.builder()
                                .id(versionId)
                                .modelId(modelId)
                                .version("1.0.0")
                                .status("published")
                                .verdictPassThreshold(BigDecimal.valueOf(80))
                                .verdictWarnThreshold(BigDecimal.valueOf(60))
                                .verdictFailThreshold(BigDecimal.valueOf(40))
                                .build())
                        .rules(List.of())
                        .weightTree(EvaluationModelConfigurationResponse.WeightTreeDto.builder()
                                .totalWeightPercent(BigDecimal.valueOf(100))
                                .groups(List.of())
                                .build())
                        .formulaPreview(EvaluationModelConfigurationResponse.FormulaPreviewDto.builder()
                                .expression("Итоговый балл = сумма(вес_i * нормализованный_балл_i)")
                                .scoreScale("percent_and_ratio")
                                .build())
                        .verdictRanges(List.of())
                        .historySummary(EvaluationModelConfigurationResponse.HistorySummaryDto.builder()
                                .runs(List.of())
                                .auditEvents(List.of())
                                .build())
                        .build()));

        webTestClient.get()
                .uri("/api/v1/agentops/evaluation-models/versions/{modelVersionId}/configuration", versionId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.model.id").isEqualTo(modelId.toString())
                .jsonPath("$.version.id").isEqualTo(versionId.toString())
                .jsonPath("$.weightTree.totalWeightPercent").isEqualTo(100)
                .jsonPath("$.formulaPreview.scoreScale").isEqualTo("percent_and_ratio");
    }

    @Test
    void shouldReturnBadRequestWhenPublishingInvalidVersion() {
        UUID versionId = UUID.randomUUID();
        when(commandService.publish(eq(versionId), isNull()))
                .thenReturn(Mono.error(new IllegalArgumentException("Версия модели не прошла валидацию")));

        webTestClient.post()
                .uri("/api/v1/agentops/evaluation-models/versions/{modelVersionId}/publish", versionId)
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void shouldReturnPolicyPreview() {
        UUID versionId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        when(policyPreviewService.preview(eq(versionId), eq(projectId), eq("support-agent"), eq(64), isNull(), isNull(), isNull()))
                .thenReturn(Mono.just(PolicyPreviewResponse.builder()
                        .modelVersionId(versionId)
                        .sampleSize(2)
                        .forecastScore(BigDecimal.valueOf(82.50))
                        .forecastLabel("good")
                        .scoreRange(PolicyPreviewResponse.ScoreRangeDto.builder()
                                .min(BigDecimal.valueOf(75))
                                .max(BigDecimal.valueOf(90))
                                .build())
                        .impact(PolicyPreviewResponse.ImpactDto.builder()
                                .scoreDelta(BigDecimal.valueOf(3.40))
                                .passThresholdDelta(BigDecimal.ZERO)
                                .passRateDelta(BigDecimal.valueOf(5))
                                .build())
                        .verdictDistribution(List.of(PolicyPreviewResponse.VerdictDistributionDto.builder()
                                .verdict("pass")
                                .count(1)
                                .percent(BigDecimal.valueOf(50))
                                .build()))
                        .histogram(List.of())
                        .warnings(List.of())
                        .build()));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/evaluation-models/versions/{modelVersionId}/policy-preview")
                        .queryParam("projectId", projectId)
                        .queryParam("agentName", "support-agent")
                        .queryParam("sampleLimit", 64)
                        .build(versionId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.modelVersionId").isEqualTo(versionId.toString())
                .jsonPath("$.sampleSize").isEqualTo(2)
                .jsonPath("$.forecastScore").isEqualTo(82.5)
                .jsonPath("$.verdictDistribution[0].verdict").isEqualTo("pass");
    }

    @Test
    void shouldCompareEvaluationModelVersions() {
        UUID leftVersionId = UUID.randomUUID();
        UUID rightVersionId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        when(compareService.compare(leftVersionId, rightVersionId)).thenReturn(Mono.just(
                EvaluationModelVersionCompareResponse.builder()
                        .leftVersionId(leftVersionId)
                        .rightVersionId(rightVersionId)
                        .leftVersion("1.0.0")
                        .rightVersion("1.1.0")
                        .summary(EvaluationModelVersionCompareResponse.SummaryDto.builder()
                                .added(0)
                                .removed(0)
                                .changed(1)
                                .weightDelta(BigDecimal.valueOf(5))
                                .thresholdsChanged(false)
                                .scoringSettingsChanged(false)
                                .build())
                        .diffs(List.of(EvaluationModelVersionCompareResponse.DiffItemDto.builder()
                                .scope("metric_rule")
                                .entityId(metricId)
                                .entityCode("accuracy")
                                .field("weightPercent")
                                .leftValue("20")
                                .rightValue("25")
                                .delta(BigDecimal.valueOf(5))
                                .severity("high")
                                .build()))
                        .build()));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/evaluation-models/versions/compare")
                        .queryParam("leftVersionId", leftVersionId)
                        .queryParam("rightVersionId", rightVersionId)
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.leftVersionId").isEqualTo(leftVersionId.toString())
                .jsonPath("$.summary.changed").isEqualTo(1)
                .jsonPath("$.diffs[0].field").isEqualTo("weightPercent");
    }

    @Test
    void shouldRebalanceWeights() {
        UUID versionId = UUID.randomUUID();
        when(weightRebalanceService.rebalance(eq(versionId), any())).thenReturn(Mono.just(EvaluationModelValidationResponse.builder()
                .modelVersionId(versionId)
                .status("valid")
                .totalWeightPercent(BigDecimal.valueOf(100).setScale(3))
                .errors(List.of())
                .warnings(List.of())
                .build()));

        webTestClient.post()
                .uri("/api/v1/agentops/evaluation-models/versions/{modelVersionId}/rebalance", versionId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "scope": "metric_rules",
                          "strategy": "equal",
                          "updatedBy": "qa-owner"
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.modelVersionId").isEqualTo(versionId.toString())
                .jsonPath("$.status").isEqualTo("valid")
                .jsonPath("$.totalWeightPercent").isEqualTo(100.0);

        verify(weightRebalanceService).rebalance(eq(versionId), any());
    }

    @Test
    void shouldRevertDraftToSource() {
        UUID versionId = UUID.randomUUID();
        UUID modelId = UUID.randomUUID();
        when(commandService.revertToSource(eq(versionId), eq("qa-owner"))).thenReturn(Mono.just(EvaluationModelVersionResponse.builder()
                .id(versionId)
                .modelId(modelId)
                .sourceVersionId(UUID.randomUUID())
                .version("1.1.0")
                .status("draft")
                .build()));

        webTestClient.post()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/evaluation-models/versions/{draftVersionId}/revert-to-source")
                        .queryParam("requestedBy", "qa-owner")
                        .build(versionId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(versionId.toString())
                .jsonPath("$.status").isEqualTo("draft");

        verify(commandService).revertToSource(eq(versionId), eq("qa-owner"));
    }

    @Test
    void shouldPassRequestedByToValidation() {
        UUID versionId = UUID.randomUUID();
        when(commandService.validate(eq(versionId), eq("qa-owner"))).thenReturn(Mono.just(EvaluationModelValidationResponse.builder()
                .modelVersionId(versionId)
                .status("valid")
                .totalWeightPercent(BigDecimal.valueOf(100))
                .errors(List.of())
                .warnings(List.of())
                .build()));

        webTestClient.post()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/evaluation-models/versions/{modelVersionId}/validate")
                        .queryParam("requestedBy", "qa-owner")
                        .build(versionId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.modelVersionId").isEqualTo(versionId.toString())
                .jsonPath("$.status").isEqualTo("valid");
    }

    @Test
    void shouldUpdateModelVersionParameters() {
        UUID versionId = UUID.randomUUID();
        UUID modelId = UUID.randomUUID();
        when(commandService.updateVersion(eq(versionId), any())).thenReturn(Mono.just(EvaluationModelVersionResponse.builder()
                .id(versionId)
                .modelId(modelId)
                .version("1.1.0")
                .status("draft")
                .formula("weighted_sum")
                .verdictPassThreshold(BigDecimal.valueOf(85))
                .verdictWarnThreshold(BigDecimal.valueOf(65))
                .verdictFailThreshold(BigDecimal.valueOf(45))
                .build()));

        webTestClient.put()
                .uri("/api/v1/agentops/evaluation-models/versions/{modelVersionId}", versionId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "formula": "weighted_sum",
                          "verdictPassThreshold": 85,
                          "verdictWarnThreshold": 65,
                          "verdictFailThreshold": 45,
                          "updatedBy": "qa-owner"
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(versionId.toString())
                .jsonPath("$.formula").isEqualTo("weighted_sum")
                .jsonPath("$.verdictPassThreshold").isEqualTo(85)
                .jsonPath("$.verdictWarnThreshold").isEqualTo(65)
                .jsonPath("$.verdictFailThreshold").isEqualTo(45);
    }
}
