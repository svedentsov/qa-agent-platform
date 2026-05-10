package com.svedentsov.qa.agentops.api.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.TrendsDriftDashboardResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;

class TrendsDriftDashboardSchemaContractTest {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void shouldMatchContractRequiredFields() throws Exception {
        UUID projectId = UUID.fromString("10000000-0000-0000-0000-000000000001");
        UUID modelVersionId = UUID.fromString("20000000-0000-0000-0000-000000000002");

        TrendsDriftDashboardResponse response = TrendsDriftDashboardResponse.builder()
                .headerMeta(TrendsDriftDashboardResponse.HeaderMetaDto.builder()
                        .generatedAt(Instant.parse("2026-05-07T10:00:00Z"))
                        .projectId(projectId)
                        .modelVersionId(modelVersionId)
                        .periodStart(Instant.parse("2026-04-30T00:00:00Z"))
                        .periodEnd(Instant.parse("2026-05-07T00:00:00Z"))
                        .compareStart(Instant.parse("2026-04-23T00:00:00Z"))
                        .compareEnd(Instant.parse("2026-04-30T00:00:00Z"))
                        .currentBucketStart(Instant.parse("2026-05-07T00:00:00Z"))
                        .currentBucketEnd(Instant.parse("2026-05-08T00:00:00Z"))
                        .baselineWindowStart(Instant.parse("2026-04-23T00:00:00Z"))
                        .baselineWindowEnd(Instant.parse("2026-04-30T00:00:00Z"))
                        .baselineFound(true)
                        .dataFreshness("fresh")
                        .dataQualityStatus("full_data")
                        .dataQualityWarnings(List.of())
                        .selectedMetricCode("success_rate")
                        .selectedAgentName("support-agent")
                        .build())
                .filters(TrendsDriftDashboardResponse.FilterStateDto.builder()
                        .projectId(projectId)
                        .modelVersionId(modelVersionId)
                        .start(Instant.parse("2026-04-30T00:00:00Z"))
                        .end(Instant.parse("2026-05-07T00:00:00Z"))
                        .compareStart(Instant.parse("2026-04-23T00:00:00Z"))
                        .compareEnd(Instant.parse("2026-04-30T00:00:00Z"))
                        .agentName("support")
                        .agentLevel("L3")
                        .metricCodes(List.of("success_rate", "p95_latency_sec"))
                        .severity("high")
                        .status("active")
                        .groupBy("agent")
                        .interval("day")
                        .selectedMetricCode("success_rate")
                        .selectedAgentName("support-agent")
                        .availableMetricCodes(List.of("success_rate"))
                        .availableAgentNames(List.of("support-agent"))
                        .availableAgentLevels(List.of("L3"))
                        .availableSeverities(List.of("high"))
                        .availableStatuses(List.of("active"))
                        .build())
                .kpis(List.of(TrendsDriftDashboardResponse.KpiDto.builder()
                        .key("success_rate")
                        .title("Доля успешных запусков")
                        .value(BigDecimal.valueOf(86.1))
                        .formattedValue("86.1%")
                        .unit("%")
                        .delta(BigDecimal.valueOf(-8.7))
                        .formattedDelta("-8.7 п.п.")
                        .deltaUnit("%")
                        .deltaDirection("degraded")
                        .severity("high")
                        .sourceMetricCode("success_rate")
                        .sourceType("runtime")
                        .currentSampleCount(14)
                        .baselineSampleCount(12)
                        .currentStdDev(BigDecimal.valueOf(0.04))
                        .baselineStdDev(BigDecimal.valueOf(0.02))
                        .severityReason("Метрика ухудшилась относительно baseline.")
                        .periodLabel("30 апр. 2026 - 6 мая 2026")
                        .comparePeriodLabel("23 апр. 2026 - 29 апр. 2026")
                        .build()))
                .metricTrends(List.of(TrendsDriftDashboardResponse.MetricTrendDto.builder()
                        .metricCode("success_rate")
                        .metricName("Доля успешных запусков")
                        .unit("%")
                        .direction("higher_is_better")
                        .points(List.of(TrendsDriftDashboardResponse.TrendPointDto.builder()
                                .timestamp(OffsetDateTime.parse("2026-05-07T00:00:00Z"))
                                .value(BigDecimal.valueOf(86.1))
                                .formattedValue("86.1%")
                                .baselineValue(BigDecimal.valueOf(94.8))
                                .formattedBaselineValue("94.8%")
                                .severity("high")
                                .sampleCount(6)
                                .delta(BigDecimal.valueOf(-8.7))
                                .formattedDelta("-8.7 Рї.Рї.")
                                .deltaDirection("degraded")
                                .build()))
                        .build()))
                .driftHeatmap(TrendsDriftDashboardResponse.DriftHeatmapDto.builder()
                        .metricCodes(List.of("success_rate"))
                        .metricNames(List.of("Доля успешных запусков"))
                        .metricGroups(List.of(TrendsDriftDashboardResponse.MetricGroupHeaderDto.builder()
                                .groupCode("answer_quality")
                                .groupName("Качество ответов")
                                .startIndex(0)
                                .span(1)
                                .metricCodes(List.of("success_rate"))
                                .build()))
                        .rows(List.of(TrendsDriftDashboardResponse.DriftHeatmapRowDto.builder()
                                .agentName("support-agent")
                                .agentLevel("L3")
                                .maxSeverity("high")
                                .cells(List.of(TrendsDriftDashboardResponse.DriftHeatmapCellDto.builder()
                                        .agentName("support-agent")
                                        .agentLevel("L3")
                                        .metricCode("success_rate")
                                .metricName("Доля успешных запусков")
                                        .currentValue(BigDecimal.valueOf(86.1))
                                        .formattedCurrentValue("86.1%")
                                        .baselineValue(BigDecimal.valueOf(94.8))
                                        .formattedBaselineValue("94.8%")
                                        .delta(BigDecimal.valueOf(-8.7))
                                        .formattedDelta("-8.7 п.п.")
                                        .relativeDeltaPercent(BigDecimal.valueOf(-9.18))
                                        .zScore(BigDecimal.valueOf(-2.3))
                                        .driftScore(BigDecimal.valueOf(0.76))
                                        .severity("high")
                                        .status("active")
                                        .direction("higher_is_better")
                                        .unit("%")
                                        .groupCode("answer_quality")
                                        .groupName("Качество ответов")
                                        .sourceType("runtime")
                                        .lastSeenAt(OffsetDateTime.parse("2026-05-07T09:00:00Z"))
                                        .currentSampleCount(14)
                                        .baselineSampleCount(12)
                                        .currentStdDev(BigDecimal.valueOf(0.04))
                                        .baselineStdDev(BigDecimal.valueOf(0.02))
                                        .severityReason("Метрика ухудшилась относительно baseline.")
                                        .thresholdContext("Пороги severity: low >= 3%.")
                                        .tooltip("Success Rate / support-agent. n=14/12.")
                                        .build()))
                                .build()))
                        .minZScore(BigDecimal.valueOf(-2.3))
                        .maxZScore(BigDecimal.valueOf(-2.3))
                        .build())
                .regressions(List.of(TrendsDriftDashboardResponse.RegressionAnomalyRowDto.builder()
                        .anomalyId("success_rate:support-agent")
                        .detectedAt(OffsetDateTime.parse("2026-05-07T09:00:00Z"))
                        .agentName("support-agent")
                        .agentLevel("L3")
                        .metricCode("success_rate")
                        .metricName("Доля успешных запусков")
                        .severity("high")
                        .delta(BigDecimal.valueOf(-8.7))
                        .formattedDelta("-8.7 п.п.")
                        .zScore(BigDecimal.valueOf(-2.3))
                        .duration("7 д 0 ч")
                        .status("active")
                        .currentValue(BigDecimal.valueOf(86.1))
                        .formattedCurrentValue("86.1%")
                        .baselineValue(BigDecimal.valueOf(94.8))
                        .formattedBaselineValue("94.8%")
                        .unit("%")
                        .direction("higher_is_better")
                        .linkedRunCount(14)
                        .anomalyType("signal_anomaly")
                        .relatedRunIds(List.of(UUID.fromString("30000000-0000-0000-0000-000000000003")))
                        .drillDownParams(Map.of("metricCode", "success_rate"))
                        .detectionModel("rolling_zscore_ewma")
                        .confidenceDeltaPct(BigDecimal.valueOf(87.5))
                        .confidenceLabel("high")
                        .baselineWindowLabel("23 апр. 2026 - 29 апр. 2026")
                        .currentWindowLabel("30 апр. 2026 - 6 мая 2026")
                        .severityReason("Метрика ухудшилась относительно baseline.")
                        .build()))
                .selectedDrift(TrendsDriftDashboardResponse.SelectedDriftDto.builder()
                        .title("Дрейф: доля успешных запусков")
                        .metricCode("success_rate")
                        .metricName("Доля успешных запусков")
                        .agentName("support-agent")
                        .severity("high")
                        .status("active")
                        .explanation("Доля успешных запусков снизилась относительно базовой линии.")
                        .currentValue(BigDecimal.valueOf(86.1))
                        .formattedCurrentValue("86.1%")
                        .baselineValue(BigDecimal.valueOf(94.8))
                        .formattedBaselineValue("94.8%")
                        .delta(BigDecimal.valueOf(-8.7))
                        .formattedDelta("-8.7 п.п.")
                        .relativeDeltaPercent(BigDecimal.valueOf(-9.18))
                        .zScore(BigDecimal.valueOf(-2.3))
                        .periodStart(Instant.parse("2026-04-30T00:00:00Z"))
                        .periodEnd(Instant.parse("2026-05-07T00:00:00Z"))
                        .compareStart(Instant.parse("2026-04-23T00:00:00Z"))
                        .compareEnd(Instant.parse("2026-04-30T00:00:00Z"))
                        .affectedAgents(List.of(TrendsDriftDashboardResponse.AffectedAgentDto.builder()
                                .agentName("support-agent")
                                .agentLevel("L3")
                                .currentValue(BigDecimal.valueOf(86.1))
                                .formattedCurrentValue("86.1%")
                                .baselineValue(BigDecimal.valueOf(94.8))
                                .formattedBaselineValue("94.8%")
                                .delta(BigDecimal.valueOf(-8.7))
                                .formattedDelta("-8.7 п.п.")
                                .severity("high")
                                .build()))
                        .verdictChanges(List.of(TrendsDriftDashboardResponse.VerdictChangeDto.builder()
                                .agentName("support-agent")
                                .agentLevel("L3")
                                .fromVerdict("pass")
                                .toVerdict("warn")
                                .currentScore(BigDecimal.valueOf(82))
                                .baselineScore(BigDecimal.valueOf(91))
                                .build()))
                        .verdictDistribution(List.of(
                                TrendsDriftDashboardResponse.VerdictDistributionDto.builder()
                                        .category("positive")
                                        .label("Позитивный")
                                        .currentCount(1)
                                        .baselineCount(2)
                                        .currentPercent(BigDecimal.valueOf(50))
                                        .baselinePercent(BigDecimal.valueOf(100))
                                        .deltaPercent(BigDecimal.valueOf(-50))
                                        .formattedCurrentPercent("50%")
                                        .formattedBaselinePercent("100%")
                                        .formattedDeltaPercent("-50 п.п.")
                                        .build(),
                                TrendsDriftDashboardResponse.VerdictDistributionDto.builder()
                                        .category("borderline")
                                        .label("Пограничный")
                                        .currentCount(1)
                                        .baselineCount(0)
                                        .currentPercent(BigDecimal.valueOf(50))
                                        .baselinePercent(BigDecimal.ZERO)
                                        .deltaPercent(BigDecimal.valueOf(50))
                                        .formattedCurrentPercent("50%")
                                        .formattedBaselinePercent("0%")
                                        .formattedDeltaPercent("+50 п.п.")
                                        .build(),
                                TrendsDriftDashboardResponse.VerdictDistributionDto.builder()
                                        .category("negative")
                                        .label("Негативный")
                                        .currentCount(0)
                                        .baselineCount(0)
                                        .currentPercent(BigDecimal.ZERO)
                                        .baselinePercent(BigDecimal.ZERO)
                                        .deltaPercent(BigDecimal.ZERO)
                                        .formattedCurrentPercent("0%")
                                        .formattedBaselinePercent("0%")
                                        .formattedDeltaPercent("0 п.п.")
                                        .build()
                        ))
                        .alertStatus(TrendsDriftDashboardResponse.AlertStatusDto.builder()
                                .sourceAlertId("success_rate:support-agent")
                                .level("high")
                                .createdAt(OffsetDateTime.parse("2026-05-07T09:00:00Z"))
                                .openedAt(OffsetDateTime.parse("2026-05-07T09:00:00Z"))
                                .lastTriggeredAt(OffsetDateTime.parse("2026-05-07T09:00:00Z"))
                                .frequency("Каждые 5 минут")
                                .channel("#ai-observability")
                                .channels(List.of("email", "slack"))
                                .status("active")
                                .build())
                        .recommendedActions(List.of(TrendsDriftDashboardResponse.RecommendedActionDto.builder()
                                .code("inspect_metric_success_rate")
                                .title("Проверить входные данные метрики")
                                .description("Inspect recent runs.")
                                .priority("high")
                                .status("open")
                                .actionType("drill_down")
                                .sourceAnomalyId("success_rate:support-agent")
                                .metricCode("success_rate")
                                .agentName("support-agent")
                                .expectedImpact(Map.of("metricCode", "success_rate"))
                                .linkParams(Map.of("metricCode", "success_rate"))
                                .build()))
                        .drillDownParams(Map.of("metricCode", "success_rate"))
                        .currentWindowLabel("30 апр. 2026 - 6 мая 2026")
                        .baselineWindowLabel("23 апр. 2026 - 29 апр. 2026")
                        .comparePeriodLabel("23 апр. 2026 - 29 апр. 2026")
                        .severityReason("Метрика ухудшилась относительно baseline.")
                        .detectionModel("rolling_zscore_ewma")
                        .confidenceDeltaPct(BigDecimal.valueOf(87.5))
                        .relatedLinks(List.of(TrendsDriftDashboardResponse.RelatedLinkDto.builder()
                                .code("metric_risk")
                                .title("Открыть risk dashboard метрики")
                                .type("metric")
                                .path("/agentops/metrics/success_rate/risk-dashboard")
                                .build()))
                        .recentChanges(List.of())
                        .build())
                .dataQuality(TrendsDriftDashboardResponse.DataQualityDto.builder()
                        .status("full_data")
                        .currentSampleCount(20)
                        .baselineSampleCount(20)
                        .baselineFound(true)
                        .warnings(List.of())
                        .notes(List.of("Текущее окно и окно базовой линии сопоставимы."))
                        .build())
                .pageMeta(TrendsDriftDashboardResponse.PageMetaDto.builder()
                        .offset(0)
                        .limit(50)
                        .returned(1)
                        .total(1)
                        .hasMore(false)
                        .build())
                .build();

        JsonNode root = objectMapper.readTree(objectMapper.writeValueAsBytes(response));

        assertHas(root, "headerMeta");
        assertHas(root, "filters");
        assertHas(root, "kpis");
        assertHas(root, "metricTrends");
        assertHas(root, "driftHeatmap");
        assertHas(root, "regressions");
        assertHas(root, "selectedDrift");
        assertHas(root, "dataQuality");
        assertHas(root, "pageMeta");
        assertHas(root.path("headerMeta"), "baselineFound");
        assertHas(root.path("headerMeta"), "currentBucketStart");
        assertHas(root.path("headerMeta"), "baselineWindowStart");
        assertHas(root.path("filters"), "metricCodes");
        assertHas(root.path("kpis").get(0), "deltaDirection");
        assertHas(root.path("kpis").get(0), "sourceType");
        assertHas(root.path("kpis").get(0), "currentSampleCount");
        assertHas(root.path("kpis").get(0), "baselineSampleCount");
        assertHas(root.path("kpis").get(0), "severityReason");
        assertHas(root.path("kpis").get(0), "periodLabel");
        assertHas(root.path("metricTrends").get(0).path("points").get(0), "baselineValue");
        assertHas(root.path("metricTrends").get(0).path("points").get(0), "sampleCount");
        assertHas(root.path("metricTrends").get(0).path("points").get(0), "formattedDelta");
        assertHas(root.path("driftHeatmap"), "metricGroups");
        assertHas(root.path("driftHeatmap").path("rows").get(0).path("cells").get(0), "driftScore");
        assertHas(root.path("driftHeatmap").path("rows").get(0).path("cells").get(0), "groupCode");
        assertHas(root.path("driftHeatmap").path("rows").get(0).path("cells").get(0), "sourceType");
        assertHas(root.path("driftHeatmap").path("rows").get(0).path("cells").get(0), "thresholdContext");
        assertHas(root.path("driftHeatmap").path("rows").get(0).path("cells").get(0), "tooltip");
        assertHas(root.path("regressions").get(0), "linkedRunCount");
        assertHas(root.path("regressions").get(0), "anomalyType");
        assertHas(root.path("regressions").get(0), "relatedRunIds");
        assertHas(root.path("regressions").get(0), "detectionModel");
        assertHas(root.path("regressions").get(0), "confidenceDeltaPct");
        assertHas(root.path("regressions").get(0), "baselineWindowLabel");
        assertHas(root.path("selectedDrift"), "verdictDistribution");
        assertHas(root.path("selectedDrift"), "recommendedActions");
        assertHas(root.path("selectedDrift"), "relatedLinks");
        assertHas(root.path("selectedDrift"), "currentWindowLabel");
        assertHas(root.path("selectedDrift"), "severityReason");
        assertHas(root.path("selectedDrift").path("alertStatus"), "sourceAlertId");
        assertHas(root.path("selectedDrift").path("alertStatus"), "level");
        assertHas(root.path("selectedDrift").path("alertStatus"), "channels");
        assertHas(root.path("dataQuality"), "warnings");
        assertHas(root.path("pageMeta"), "hasMore");
    }

    private void assertHas(JsonNode node, String field) {
        assertTrue(node.has(field), "Missing required field: " + field);
        assertTrue(!node.get(field).isNull(), "Field must be non-null: " + field);
    }
}
