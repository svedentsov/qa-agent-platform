package com.svedentsov.qa.agentops.api.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.api.dto.response.WhatIfSimulationResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;

class WhatIfSimulationResponseSchemaContractTest {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void shouldMatchContractRequiredFields() throws Exception {
        UUID modelVersionId = UUID.fromString("91000000-0000-0000-0000-000000000002");
        UUID runId = UUID.fromString("30000000-0000-0000-0000-000000000003");
        UUID scenarioId = UUID.fromString("40000000-0000-0000-0000-000000000004");

        WhatIfSimulationResponse response = WhatIfSimulationResponse.builder()
                .modelVersionId(modelVersionId)
                .modelVersion("v2")
                .sourceRunId(runId)
                .savedScenarioId(scenarioId)
                .scenarioName("Coverage gate investigation")
                .totalScore(BigDecimal.valueOf(64.9))
                .totalScoreRatio(BigDecimal.valueOf(0.649))
                .baselineTotalScore(BigDecimal.valueOf(72.3))
                .scoreDelta(BigDecimal.valueOf(-7.4))
                .scoreScale("percent_and_ratio")
                .verdict("conditional_pass")
                .baselineVerdict("pass")
                .baselineStatus("available")
                .decisionSummary(WhatIfSimulationResponse.DecisionSummaryDto.builder()
                        .status("conditional_pass")
                        .title("Условно пройдено")
                        .message("Требуется внимание к условным порогам.")
                        .blockingReason("Условные пороги: requirements_coverage")
                        .conditionalGateCodes(List.of("requirements_coverage"))
                        .failedGateCodes(List.of())
                        .build())
                .signals(List.of(WhatIfSimulationResponse.SignalValueDto.builder()
                        .signalCode("requirement_link_count")
                        .displayName("Ссылки на требования")
                        .signalType("raw")
                        .currentValue(BigDecimal.valueOf(3))
                        .simulatedValue(BigDecimal.valueOf(2))
                        .delta(BigDecimal.valueOf(-1))
                        .unit("count")
                        .minValue(BigDecimal.ZERO)
                        .maxValue(BigDecimal.valueOf(20))
                        .step(BigDecimal.ONE)
                        .precision(0)
                        .inputType("number")
                        .options(List.of())
                        .description("Количество ссылок на требования")
                        .editable(true)
                        .source("run_signal")
                        .status("available")
                        .missingReason("")
                        .provenance(Map.of("source", "baseline"))
                        .build()))
                .derivedSignals(List.of(WhatIfSimulationResponse.DerivedSignalDto.builder()
                        .signalCode("requirements_coverage")
                        .displayName("Покрытие требований")
                        .value(BigDecimal.valueOf(0.4))
                        .unit("ratio")
                        .formula("requirement_link_count / 5")
                        .sourceSignalCodes(List.of("requirement_link_count"))
                        .status("calculated")
                        .missingReason("")
                        .provenance(Map.of("source", "formula_config"))
                        .build()))
                .metricMappings(List.of(WhatIfSimulationResponse.MetricMappingDto.builder()
                        .metricCode("requirements_coverage")
                        .metricName("Покрытие требований")
                        .signalCode("requirement_link_count")
                        .signalRole("primary")
                        .signalValue(BigDecimal.valueOf(0.4))
                        .metricValue(BigDecimal.valueOf(0.4))
                        .baselineMetricValue(BigDecimal.valueOf(0.6))
                        .rawDelta(BigDecimal.valueOf(-0.2))
                        .formula("requirements_coverage")
                        .formulaDescription("requirement_link_count / 5")
                        .sourceSignalCodes(List.of("requirement_link_count"))
                        .status("calculated")
                        .missingReason("")
                        .provenance(Map.of("source", "metric formula"))
                        .build()))
                .groupScores(List.of(ScoringSimulationResponse.GroupScoreDto.builder()
                        .groupId(UUID.fromString("50000000-0000-0000-0000-000000000005"))
                        .groupCode("coverage")
                        .groupName("Полнота требований")
                        .rawValue(BigDecimal.valueOf(0.4))
                        .normalizedScore(BigDecimal.valueOf(40))
                        .weightPercent(BigDecimal.valueOf(15))
                        .effectiveWeightPercent(BigDecimal.valueOf(15))
                        .contribution(BigDecimal.valueOf(6))
                        .status("fail")
                        .impactMode("FULL")
                        .scenarioTypes(List.of("support"))
                        .normalizationApplied(true)
                        .hardGate(true)
                        .reason("Below threshold")
                        .build()))
                .metricScores(List.of(ScoringSimulationResponse.MetricScoreDto.builder()
                        .metricId(UUID.fromString("60000000-0000-0000-0000-000000000006"))
                        .metricCode("requirements_coverage")
                        .metricName("Покрытие требований")
                        .groupCode("coverage")
                        .groupName("Полнота требований")
                        .rawValue(BigDecimal.valueOf(0.4))
                        .normalizedScore(BigDecimal.valueOf(40))
                        .weightPercent(BigDecimal.valueOf(15))
                        .effectiveWeightPercent(BigDecimal.valueOf(15))
                        .contribution(BigDecimal.valueOf(6))
                        .status("fail")
                        .impactMode("FULL")
                        .scenarioTypes(List.of("support"))
                        .normalizationApplied(true)
                        .hardGate(true)
                        .reason("Below threshold")
                        .build()))
                .hardGateResults(List.of(ScoringSimulationResponse.HardGateResultDto.builder()
                        .metricId(UUID.fromString("60000000-0000-0000-0000-000000000006"))
                        .metricCode("requirements_coverage")
                        .metricName("Покрытие требований")
                        .groupId(UUID.fromString("50000000-0000-0000-0000-000000000005"))
                        .groupCode("coverage")
                        .groupName("Полнота требований")
                        .scope("metric")
                        .rawValue(BigDecimal.valueOf(0.4))
                        .failThreshold(BigDecimal.valueOf(0.6))
                        .passed(false)
                        .gateMode("conditional")
                        .operator(">=")
                        .thresholdLabel(">= 0.6")
                        .actualValue(BigDecimal.valueOf(0.4))
                        .status("conditional")
                        .statusLabel("Условно")
                        .reason("Conditional gate failed")
                        .build()))
                .scoringSummary(ScoringSimulationResponse.SimulationSummaryDto.builder()
                        .hardGatesPassed(4)
                        .hardGatesTotal(5)
                        .metricsBelowWarn(1)
                        .metricsBelowFail(1)
                        .observabilityOnlyMetrics(0)
                        .partialImpactMetrics(0)
                        .topNegativeContributors(List.of())
                        .topPositiveContributors(List.of())
                        .groupBreakdown(List.of())
                        .build())
                .sensitivity(List.of(WhatIfSimulationResponse.SensitivityDto.builder()
                        .signalCode("unsupported_claim_count")
                        .displayName("Неподтвержденные утверждения")
                        .baseValue(BigDecimal.ONE)
                        .minusValue(BigDecimal.ZERO)
                        .plusValue(BigDecimal.valueOf(2))
                        .minusScoreDelta(BigDecimal.valueOf(6.2))
                        .plusScoreDelta(BigDecimal.valueOf(-6.2))
                        .maxAbsImpact(BigDecimal.valueOf(6.2))
                        .direction("lower_improves")
                        .unit("count")
                        .build()))
                .recommendations(List.of(WhatIfSimulationResponse.RecommendationDto.builder()
                        .priority("high")
                        .signalCode("unsupported_claim_count")
                        .metricCode("accuracy_grounding_score")
                        .currentValue(BigDecimal.ONE)
                        .targetValue(BigDecimal.ZERO)
                        .expectedScoreDelta(BigDecimal.valueOf(6.2))
                        .message("Снизьте значение сигнала.")
                        .reason("Сигнал влияет на итоговый балл.")
                        .build()))
                .build();

        JsonNode root = objectMapper.readTree(objectMapper.writeValueAsBytes(response));

        assertTopLevel(root);
        assertDecisionSummary(root.path("decisionSummary"));
        assertSignal(root.path("signals").get(0));
        assertDerivedSignal(root.path("derivedSignals").get(0));
        assertMetricMapping(root.path("metricMappings").get(0));
        assertGroupScore(root.path("groupScores").get(0));
        assertMetricScore(root.path("metricScores").get(0));
        assertHardGate(root.path("hardGateResults").get(0));
        assertScoringSummary(root.path("scoringSummary"));
        assertSensitivity(root.path("sensitivity").get(0));
        assertRecommendation(root.path("recommendations").get(0));
    }

    private void assertTopLevel(JsonNode root) {
        assertHas(root, "modelVersionId");
        assertHas(root, "modelVersion");
        assertHas(root, "sourceRunId");
        assertHas(root, "savedScenarioId");
        assertHas(root, "scenarioName");
        assertHas(root, "totalScore");
        assertHas(root, "totalScoreRatio");
        assertHas(root, "baselineTotalScore");
        assertHas(root, "scoreDelta");
        assertHas(root, "scoreScale");
        assertHas(root, "verdict");
        assertHas(root, "baselineVerdict");
        assertHas(root, "baselineStatus");
        assertHas(root, "decisionSummary");
        assertHas(root, "signals");
        assertHas(root, "derivedSignals");
        assertHas(root, "metricMappings");
        assertHas(root, "groupScores");
        assertHas(root, "metricScores");
        assertHas(root, "hardGateResults");
        assertHas(root, "scoringSummary");
        assertHas(root, "sensitivity");
        assertHas(root, "recommendations");
    }

    private void assertDecisionSummary(JsonNode summary) {
        assertHas(summary, "status");
        assertHas(summary, "title");
        assertHas(summary, "message");
        assertHas(summary, "blockingReason");
        assertHas(summary, "conditionalGateCodes");
        assertHas(summary, "failedGateCodes");
    }

    private void assertSignal(JsonNode signal) {
        assertHas(signal, "signalCode");
        assertHas(signal, "displayName");
        assertHas(signal, "signalType");
        assertHas(signal, "currentValue");
        assertHas(signal, "simulatedValue");
        assertHas(signal, "delta");
        assertHas(signal, "unit");
        assertHas(signal, "minValue");
        assertHas(signal, "maxValue");
        assertHas(signal, "step");
        assertHas(signal, "precision");
        assertHas(signal, "inputType");
        assertHas(signal, "options");
        assertHas(signal, "description");
        assertHas(signal, "editable");
        assertHas(signal, "source");
        assertHas(signal, "status");
        assertHas(signal, "provenance");
    }

    private void assertDerivedSignal(JsonNode signal) {
        assertHas(signal, "signalCode");
        assertHas(signal, "displayName");
        assertHas(signal, "value");
        assertHas(signal, "unit");
        assertHas(signal, "formula");
        assertHas(signal, "sourceSignalCodes");
        assertHas(signal, "status");
        assertHas(signal, "provenance");
    }

    private void assertMetricMapping(JsonNode mapping) {
        assertHas(mapping, "metricCode");
        assertHas(mapping, "metricName");
        assertHas(mapping, "signalCode");
        assertHas(mapping, "signalRole");
        assertHas(mapping, "signalValue");
        assertHas(mapping, "metricValue");
        assertHas(mapping, "baselineMetricValue");
        assertHas(mapping, "rawDelta");
        assertHas(mapping, "formula");
        assertHas(mapping, "formulaDescription");
        assertHas(mapping, "sourceSignalCodes");
        assertHas(mapping, "status");
        assertHas(mapping, "provenance");
    }

    private void assertGroupScore(JsonNode groupScore) {
        assertHas(groupScore, "groupId");
        assertHas(groupScore, "groupCode");
        assertHas(groupScore, "groupName");
        assertHas(groupScore, "rawValue");
        assertHas(groupScore, "normalizedScore");
        assertHas(groupScore, "weightPercent");
        assertHas(groupScore, "effectiveWeightPercent");
        assertHas(groupScore, "contribution");
        assertHas(groupScore, "status");
        assertHas(groupScore, "impactMode");
        assertHas(groupScore, "scenarioTypes");
        assertHas(groupScore, "normalizationApplied");
        assertHas(groupScore, "hardGate");
        assertHas(groupScore, "reason");
    }

    private void assertMetricScore(JsonNode metricScore) {
        assertHas(metricScore, "metricId");
        assertHas(metricScore, "metricCode");
        assertHas(metricScore, "metricName");
        assertHas(metricScore, "groupCode");
        assertHas(metricScore, "groupName");
        assertHas(metricScore, "rawValue");
        assertHas(metricScore, "normalizedScore");
        assertHas(metricScore, "weightPercent");
        assertHas(metricScore, "effectiveWeightPercent");
        assertHas(metricScore, "contribution");
        assertHas(metricScore, "status");
        assertHas(metricScore, "impactMode");
        assertHas(metricScore, "scenarioTypes");
        assertHas(metricScore, "normalizationApplied");
        assertHas(metricScore, "hardGate");
        assertHas(metricScore, "reason");
    }

    private void assertHardGate(JsonNode gate) {
        assertHas(gate, "metricId");
        assertHas(gate, "metricCode");
        assertHas(gate, "metricName");
        assertHas(gate, "groupId");
        assertHas(gate, "groupCode");
        assertHas(gate, "groupName");
        assertHas(gate, "scope");
        assertHas(gate, "rawValue");
        assertHas(gate, "failThreshold");
        assertHas(gate, "passed");
        assertHas(gate, "gateMode");
        assertHas(gate, "operator");
        assertHas(gate, "thresholdLabel");
        assertHas(gate, "actualValue");
        assertHas(gate, "status");
        assertHas(gate, "statusLabel");
        assertHas(gate, "reason");
    }

    private void assertScoringSummary(JsonNode summary) {
        assertHas(summary, "hardGatesPassed");
        assertHas(summary, "hardGatesTotal");
        assertHas(summary, "metricsBelowWarn");
        assertHas(summary, "metricsBelowFail");
        assertHas(summary, "observabilityOnlyMetrics");
        assertHas(summary, "partialImpactMetrics");
        assertHas(summary, "topNegativeContributors");
        assertHas(summary, "topPositiveContributors");
        assertHas(summary, "groupBreakdown");
    }

    private void assertSensitivity(JsonNode item) {
        assertHas(item, "signalCode");
        assertHas(item, "displayName");
        assertHas(item, "baseValue");
        assertHas(item, "minusValue");
        assertHas(item, "plusValue");
        assertHas(item, "minusScoreDelta");
        assertHas(item, "plusScoreDelta");
        assertHas(item, "maxAbsImpact");
        assertHas(item, "direction");
        assertHas(item, "unit");
    }

    private void assertRecommendation(JsonNode recommendation) {
        assertHas(recommendation, "priority");
        assertHas(recommendation, "signalCode");
        assertHas(recommendation, "metricCode");
        assertHas(recommendation, "currentValue");
        assertHas(recommendation, "targetValue");
        assertHas(recommendation, "expectedScoreDelta");
        assertHas(recommendation, "message");
        assertHas(recommendation, "reason");
    }

    private void assertHas(JsonNode node, String field) {
        assertTrue(node.has(field), "Missing required field: " + field);
        assertTrue(!node.get(field).isNull(), "Field must be non-null: " + field);
    }
}
