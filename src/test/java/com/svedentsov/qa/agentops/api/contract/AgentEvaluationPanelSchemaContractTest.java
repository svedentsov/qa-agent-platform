package com.svedentsov.qa.agentops.api.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.AgentEvaluationPanelResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentEvaluationPanelSchemaContractTest {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void shouldExposePanelContractWithoutImportExportFields() {
        UUID runId = UUID.fromString("40000000-0000-0000-0000-000000000004");
        UUID projectId = UUID.fromString("10000000-0000-0000-0000-000000000001");
        UUID scorecardId = UUID.fromString("30000000-0000-0000-0000-000000000003");
        UUID modelVersionId = UUID.fromString("20000000-0000-0000-0000-000000000002");

        AgentEvaluationPanelResponse response = AgentEvaluationPanelResponse.builder()
                .header(AgentEvaluationPanelResponse.HeaderDto.builder()
                        .runId(runId)
                        .scorecardId(scorecardId)
                        .modelVersionId(modelVersionId)
                        .projectId(projectId)
                        .agentName("workflow-orchestrator")
                        .agentLevel("L4")
                        .status("completed")
                        .verdict("WARN")
                        .totalScore(BigDecimal.valueOf(78.6))
                        .calculatedAt(OffsetDateTime.parse("2026-04-28T10:00:00Z"))
                        .build())
                .context(AgentEvaluationPanelResponse.ContextDto.builder()
                        .periodStart(OffsetDateTime.parse("2026-04-20T00:00:00Z"))
                        .periodEnd(OffsetDateTime.parse("2026-04-28T00:00:00Z"))
                        .compareStart(OffsetDateTime.parse("2026-04-12T00:00:00Z"))
                        .compareEnd(OffsetDateTime.parse("2026-04-20T00:00:00Z"))
                        .selectedSignalCode("response_time")
                        .selectedMetricCode("reliability")
                        .includeTracePayload(true)
                        .baselineFound(true)
                        .dataQualityStatus("complete")
                        .dataQualityWarnings(List.of())
                        .build())
                .agentCatalog(List.of(AgentEvaluationPanelResponse.AgentCatalogGroupDto.builder()
                        .level("L4")
                        .title("Оркестраторы и командиры")
                        .total(1)
                        .agents(List.of(AgentEvaluationPanelResponse.AgentCatalogItemDto.builder()
                                .name("workflow-orchestrator")
                                .description("Оркестратор workflow")
                                .level("L4")
                                .categoryCode("EXECUTIVE")
                                .categoryLabel("Управление")
                                .tags(List.of("agentops"))
                                .selected(true)
                                .build()))
                        .build()))
                .kpis(List.of(AgentEvaluationPanelResponse.KpiDto.builder()
                        .key("overall_score")
                        .title("Общий балл")
                        .value(BigDecimal.valueOf(78.6))
                        .formattedValue("78.6 /100")
                        .severity("warn")
                        .source("scorecard")
                        .build()))
                .secondaryMetrics(List.of(AgentEvaluationPanelResponse.SecondaryMetricDto.builder()
                        .key("p95_latency")
                        .label("p95 latency")
                        .value("3.87")
                        .unit("s")
                        .severity("warn")
                        .source("dashboard")
                        .build()))
                .baselineComparison(List.of(AgentEvaluationPanelResponse.BaselineComparisonRowDto.builder()
                        .metricKey("overall_score")
                        .label("Общий балл")
                        .baselineValue(BigDecimal.valueOf(84.3))
                        .currentValue(BigDecimal.valueOf(78.6))
                        .absoluteDelta(BigDecimal.valueOf(-5.7))
                        .percentDelta(BigDecimal.valueOf(-6.76))
                        .deltaDirection("degraded")
                        .severity("warn")
                        .source("scorecard")
                        .build()))
                .metricProfile(AgentEvaluationPanelResponse.MetricProfileDto.builder()
                        .axes(List.of())
                        .baselineAxes(List.of())
                        .build())
                .trends(AgentEvaluationPanelResponse.TrendPanelDto.builder()
                        .series(List.of())
                        .build())
                .qualityChecks(List.of(AgentEvaluationPanelResponse.QualityCheckRowDto.builder()
                        .code("quality_timeout")
                        .name("Response time under SLA")
                        .source("signal_quality")
                        .severity("high")
                        .status("failed")
                        .signalCode("response_time")
                        .metricCode("reliability")
                        .blocking(true)
                        .build()))
                .trace(AgentEvaluationPanelResponse.TracePanelDto.builder()
                        .summary(AgentEvaluationPanelResponse.TraceSummaryDto.builder()
                                .eventCount(1)
                                .toolCallCount(1)
                                .durationMs(830L)
                                .status("passed")
                                .build())
                        .timeline(List.of(AgentEvaluationPanelResponse.TraceTimelineRowDto.builder()
                                .id("trace-1")
                                .type("tool_call")
                                .name("get_workflow_status")
                                .status("success")
                                .durationMs(830L)
                                .payload(Map.of("signalCode", "response_time"))
                                .build()))
                        .toolCalls(List.of())
                        .build())
                .dataTabs(AgentEvaluationPanelResponse.DataTabsDto.builder()
                        .input(Map.of("scenario_id", "SC-03"))
                        .output(Map.of("answer_status", "missing"))
                        .rawSignals(List.of())
                        .derivedSignals(List.of())
                        .metricsImpact(List.of(RunInspectorResponse.MetricImpactDto.builder()
                                .metricCode("reliability")
                                .metricName("Надежность")
                                .normalizedScore(BigDecimal.valueOf(60))
                                .signalCodes(List.of("response_time"))
                                .status("fail")
                                .build()))
                        .extractedSignals(List.of(RunInspectorResponse.ExtractedSignalRowDto.builder()
                                .signalCode("response_time")
                                .displayName("Response time")
                                .rawValuePreview("4.87s")
                                .usedMetricCodes(List.of("reliability"))
                                .qualityStatus("warning")
                                .build()))
                        .build())
                .artifacts(List.of())
                .runHistory(List.of())
                .failedAssertions(List.of(AgentEvaluationPanelResponse.FailedAssertionDto.builder()
                        .code("hard_gate_reliability")
                        .title("Надежность")
                        .source("hard_gate")
                        .severity("critical")
                        .status("failed")
                        .metricCode("reliability")
                        .build()))
                .scenarioCoverage(AgentEvaluationPanelResponse.ScenarioCoverageDto.builder()
                        .total(1)
                        .passed(0)
                        .warning(0)
                        .failed(1)
                        .metricColumns(List.of("reliability"))
                        .rows(List.of())
                        .build())
                .recommendations(List.of())
                .relatedEntities(AgentEvaluationPanelResponse.RelatedEntitiesDto.builder()
                        .requirements(List.of())
                        .testCases(List.of())
                        .documents(List.of())
                        .tools(List.of())
                        .childAgents(List.of())
                        .build())
                .verdictRail(AgentEvaluationPanelResponse.VerdictRailDto.builder()
                        .verdict("WARN")
                        .status("requires_attention")
                        .score(BigDecimal.valueOf(78.6))
                        .maxScore(BigDecimal.valueOf(100))
                        .title("Требует внимания")
                        .message("Проверьте регрессионные отклонения перед утверждением этого прогона как базового.")
                        .canApproveBaseline(false)
                        .regressionRisk(AgentEvaluationPanelResponse.RegressionRiskDto.builder()
                                .value(BigDecimal.valueOf(42))
                                .status("warn")
                                .label("Умеренный")
                                .formula("score_drop*0.35 + hard_gates*0.30 + quality_checks*0.20 + dashboard_risk*0.15")
                                .blockers(List.of("Нарушений жестких порогов: 1"))
                                .build())
                        .blockers(List.of("Нарушений жестких порогов: 1"))
                        .weightedScores(List.of())
                        .build())
                .pageMeta(AgentEvaluationPanelResponse.PageMetaDto.builder()
                        .generatedAt(OffsetDateTime.parse("2026-04-28T10:00:00Z"))
                        .kpiCount(1)
                        .checkCount(1)
                        .failedAssertionCount(1)
                        .artifactCount(0)
                        .runHistoryCount(0)
                        .build())
                .build();

        JsonNode json = objectMapper.valueToTree(response);

        assertTrue(json.hasNonNull("header"));
        assertTrue(json.get("header").hasNonNull("runId"));
        assertTrue(json.get("context").has("selectedSignalCode"));
        assertTrue(json.get("agentCatalog").isArray());
        assertTrue(json.get("agentCatalog").get(0).get("agents").get(0).hasNonNull("name"));
        assertTrue(json.get("kpis").isArray());
        assertTrue(json.get("baselineComparison").isArray());
        assertTrue(json.get("qualityChecks").isArray());
        assertTrue(json.get("trace").get("timeline").isArray());
        assertTrue(json.get("dataTabs").get("metricsImpact").isArray());
        assertTrue(json.get("dataTabs").get("extractedSignals").isArray());
        assertTrue(json.get("failedAssertions").isArray());
        assertTrue(json.get("scenarioCoverage").has("metricColumns"));
        assertTrue(json.get("verdictRail").get("regressionRisk").hasNonNull("status"));
        assertFalse(json.toString().contains("export"));
        assertFalse(json.toString().contains("import"));
    }
}
