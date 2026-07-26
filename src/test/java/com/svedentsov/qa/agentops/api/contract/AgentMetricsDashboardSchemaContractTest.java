package com.svedentsov.qa.agentops.api.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.AgentMetricsDashboardResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentMetricsDashboardSchemaContractTest {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void shouldMatchContractRequiredFields() throws Exception {
        UUID projectId = UUID.fromString("10000000-0000-0000-0000-000000000001");
        UUID modelVersionId = UUID.fromString("20000000-0000-0000-0000-000000000002");
        UUID scorecardId = UUID.fromString("30000000-0000-0000-0000-000000000003");
        UUID runId = UUID.fromString("40000000-0000-0000-0000-000000000004");

        AgentMetricsDashboardResponse response = AgentMetricsDashboardResponse.builder()
                .headerMeta(AgentMetricsDashboardResponse.HeaderMetaDto.builder()
                        .generatedAt(Instant.parse("2026-04-28T10:00:00Z"))
                        .projectId(projectId)
                        .modelVersionId(modelVersionId)
                        .periodStart(Instant.parse("2026-04-21T00:00:00Z"))
                        .periodEnd(Instant.parse("2026-04-28T00:00:00Z"))
                        .compareStart(Instant.parse("2026-04-14T00:00:00Z"))
                        .compareEnd(Instant.parse("2026-04-21T00:00:00Z"))
                        .baselineFound(true)
                        .dataFreshness("scorecard_runtime")
                        .runtimeRunCount(12)
                        .scorecardCount(4)
                        .tokenMeasuredRunCount(10)
                        .costMeasuredRunCount(9)
                        .latestDataAt(Instant.parse("2026-04-28T08:05:00Z"))
                        .build())
                .kpis(List.of(AgentMetricsDashboardResponse.KpiDto.builder()
                        .key("overall_score")
                        .title("Overall score")
                        .value(BigDecimal.valueOf(82.4))
                        .formattedValue("82.4")
                        .unit("score")
                        .delta(BigDecimal.valueOf(2.1))
                        .deltaUnit("score")
                        .deltaDirection("up")
                        .severity("good")
                        .sourceMetricCode("overall_score")
                        .build()))
                .levelSummaries(List.of(AgentMetricsDashboardResponse.AgentLevelSummaryDto.builder()
                        .agentLevel("L3")
                        .score(BigDecimal.valueOf(76.2))
                        .status("warning")
                        .scoreDelta(BigDecimal.valueOf(-3.2))
                        .successRate(BigDecimal.valueOf(86.0))
                        .reliability(BigDecimal.valueOf(87.0))
                        .safety(BigDecimal.valueOf(95.1))
                        .p95LatencySec(BigDecimal.valueOf(3.12))
                        .failures(2)
                        .hardGateViolations(1)
                        .agentCount(4)
                        .runCount(12)
                        .knownOutcomeRunCount(12)
                        .scoredAgentCount(4)
                        .build()))
                .agents(List.of(AgentMetricsDashboardResponse.AgentMetricsRowDto.builder()
                        .scorecardId(scorecardId)
                        .projectId(projectId)
                        .agentName("support-agent")
                        .agentLevel("L3")
                        .modelName("gpt-4.1")
                        .score(BigDecimal.valueOf(76.2))
                        .verdict("warn")
                        .scoreSource("scorecard")
                        .scoreTrend(List.of(AgentMetricsDashboardResponse.TrendPointDto.builder()
                                .timestamp(OffsetDateTime.parse("2026-04-28T08:00:00Z"))
                                .value(BigDecimal.valueOf(76.2))
                                .build()))
                        .executionStatus("SUCCESS")
                        .runCount(3)
                        .knownOutcomeRunCount(3)
                        .successfulRunCount(2)
                        .technicalSuccessRate(BigDecimal.valueOf(66.7))
                        .costUsd(BigDecimal.valueOf(12.4))
                        .totalTokens(4200L)
                        .tokenMeasuredRunCount(3)
                        .costMeasuredRunCount(3)
                        .p95LatencySec(BigDecimal.valueOf(3.12))
                        .failures(2)
                        .hardGateViolation(true)
                        .lastRunId(runId)
                        .lastRunAt(OffsetDateTime.parse("2026-04-28T08:00:00Z"))
                        .lastCalculatedAt(OffsetDateTime.parse("2026-04-28T08:05:00Z"))
                        .build()))
                .topRisks(List.of(AgentMetricsDashboardResponse.RiskDto.builder()
                        .title("L3 success rate degradation")
                        .description("Success rate is below the baseline period.")
                        .severity("medium")
                        .entityType("level")
                        .entityId("L3")
                        .agentLevel("L3")
                        .metricCode("success_rate")
                        .currentValue(BigDecimal.valueOf(86.0))
                        .baselineValue(BigDecimal.valueOf(89.2))
                        .delta(BigDecimal.valueOf(-3.2))
                        .build()))
                .degradingMetrics(List.of(AgentMetricsDashboardResponse.DegradingMetricDto.builder()
                        .metricCode("p95_latency_sec")
                        .metricName("p95 latency")
                        .scope("level")
                        .agentLevel("L3")
                        .currentValue(BigDecimal.valueOf(3.12))
                        .baselineValue(BigDecimal.valueOf(2.54))
                        .delta(BigDecimal.valueOf(0.58))
                        .deltaDirection("up")
                        .severity("medium")
                        .unit("s")
                        .build()))
                .recommendedActions(List.of(AgentMetricsDashboardResponse.RecommendedActionDto.builder()
                        .code("inspect_latency")
                        .title("Inspect slow routes")
                        .description("Review the slowest runs.")
                        .priority("medium")
                        .status("open")
                        .agentLevel("L3")
                        .agentName("support-agent")
                        .metricCode("p95_latency_sec")
                        .sourceRiskTitle("L3 success rate degradation")
                        .build()))
                .actionPlan(AgentMetricsDashboardResponse.ActionPlanSummaryDto.builder()
                        .totalActions(3)
                        .openActions(2)
                        .inProgressActions(1)
                        .completedActions(0)
                        .dismissedActions(0)
                        .completionPercent(BigDecimal.ZERO)
                        .status("open")
                        .url("/agentops/metrics-hub")
                        .build())
                .hardGateSummary(AgentMetricsDashboardResponse.HardGateSummaryDto.builder()
                        .totalViolations(1)
                        .delta(1)
                        .violatingAgents(List.of("support-agent"))
                        .violatingMetrics(List.of("policy_compliance"))
                        .highestSeverity("high")
                        .evaluatedScorecardCount(4)
                        .evaluationStatus("evaluated")
                        .items(List.of(AgentMetricsDashboardResponse.HardGateItemDto.builder()
                                .scorecardId(scorecardId)
                                .agentName("support-agent")
                                .agentLevel("L3")
                                .metricCode("policy_compliance")
                                .metricName("Policy compliance")
                                .groupCode("compliance")
                                .rawValue(BigDecimal.valueOf(0.72))
                                .failThreshold(BigDecimal.valueOf(0.8))
                                .reason("Hard gate threshold breached")
                                .severity("high")
                                .build()))
                        .build())
                .pageMeta(AgentMetricsDashboardResponse.PageMetaDto.builder()
                        .offset(0)
                        .limit(10)
                        .returned(1)
                        .total(1)
                        .hasMore(false)
                        .build())
                .build();

        JsonNode root = objectMapper.readTree(objectMapper.writeValueAsBytes(response));

        assertTopLevel(root);
        assertHeader(root.path("headerMeta"));
        assertKpi(root.path("kpis").get(0));
        assertLevel(root.path("levelSummaries").get(0));
        assertAgent(root.path("agents").get(0));
        assertRisk(root.path("topRisks").get(0));
        assertDegradingMetric(root.path("degradingMetrics").get(0));
        assertRecommendedAction(root.path("recommendedActions").get(0));
        assertActionPlan(root.path("actionPlan"));
        assertHardGateSummary(root.path("hardGateSummary"));
        assertPageMeta(root.path("pageMeta"));
    }

    private void assertTopLevel(JsonNode root) {
        assertHas(root, "headerMeta");
        assertHas(root, "kpis");
        assertHas(root, "levelSummaries");
        assertHas(root, "agents");
        assertHas(root, "topRisks");
        assertHas(root, "degradingMetrics");
        assertHas(root, "recommendedActions");
        assertHas(root, "actionPlan");
        assertHas(root, "hardGateSummary");
        assertHas(root, "pageMeta");
    }

    private void assertHeader(JsonNode header) {
        assertHas(header, "generatedAt");
        assertHas(header, "projectId");
        assertHas(header, "modelVersionId");
        assertHas(header, "periodStart");
        assertHas(header, "periodEnd");
        assertHas(header, "compareStart");
        assertHas(header, "compareEnd");
        assertHas(header, "baselineFound");
        assertHas(header, "dataFreshness");
        assertHas(header, "runtimeRunCount");
        assertHas(header, "scorecardCount");
        assertHas(header, "tokenMeasuredRunCount");
        assertHas(header, "costMeasuredRunCount");
        assertHas(header, "latestDataAt");
    }

    private void assertKpi(JsonNode kpi) {
        assertHas(kpi, "key");
        assertHas(kpi, "title");
        assertHas(kpi, "value");
        assertHas(kpi, "formattedValue");
        assertHas(kpi, "unit");
        assertHas(kpi, "delta");
        assertHas(kpi, "deltaUnit");
        assertHas(kpi, "deltaDirection");
        assertHas(kpi, "severity");
        assertHas(kpi, "sourceMetricCode");
    }

    private void assertLevel(JsonNode level) {
        assertHas(level, "agentLevel");
        assertHas(level, "score");
        assertHas(level, "status");
        assertHas(level, "scoreDelta");
        assertHas(level, "successRate");
        assertHas(level, "reliability");
        assertHas(level, "safety");
        assertHas(level, "p95LatencySec");
        assertHas(level, "failures");
        assertHas(level, "hardGateViolations");
        assertHas(level, "agentCount");
        assertHas(level, "runCount");
        assertHas(level, "knownOutcomeRunCount");
        assertHas(level, "scoredAgentCount");
    }

    private void assertAgent(JsonNode agent) {
        assertHas(agent, "scorecardId");
        assertHas(agent, "projectId");
        assertHas(agent, "agentName");
        assertHas(agent, "agentLevel");
        assertHas(agent, "modelName");
        assertHas(agent, "score");
        assertHas(agent, "verdict");
        assertHas(agent, "scoreSource");
        assertHas(agent, "scoreTrend");
        assertHas(agent, "executionStatus");
        assertHas(agent, "runCount");
        assertHas(agent, "knownOutcomeRunCount");
        assertHas(agent, "successfulRunCount");
        assertHas(agent, "technicalSuccessRate");
        assertHas(agent, "costUsd");
        assertHas(agent, "totalTokens");
        assertHas(agent, "tokenMeasuredRunCount");
        assertHas(agent, "costMeasuredRunCount");
        assertHas(agent, "p95LatencySec");
        assertHas(agent, "failures");
        assertHas(agent, "hardGateViolation");
        assertHas(agent, "lastRunId");
        assertHas(agent, "lastRunAt");
        assertHas(agent, "lastCalculatedAt");
        assertHas(agent.path("scoreTrend").get(0), "timestamp");
        assertHas(agent.path("scoreTrend").get(0), "value");
    }

    private void assertRisk(JsonNode risk) {
        assertHas(risk, "title");
        assertHas(risk, "description");
        assertHas(risk, "severity");
        assertHas(risk, "entityType");
        assertHas(risk, "entityId");
        assertHas(risk, "agentLevel");
        assertHas(risk, "metricCode");
        assertHas(risk, "currentValue");
        assertHas(risk, "baselineValue");
        assertHas(risk, "delta");
    }

    private void assertDegradingMetric(JsonNode degradingMetric) {
        assertHas(degradingMetric, "metricCode");
        assertHas(degradingMetric, "metricName");
        assertHas(degradingMetric, "scope");
        assertHas(degradingMetric, "agentLevel");
        assertHas(degradingMetric, "currentValue");
        assertHas(degradingMetric, "baselineValue");
        assertHas(degradingMetric, "delta");
        assertHas(degradingMetric, "deltaDirection");
        assertHas(degradingMetric, "severity");
        assertHas(degradingMetric, "unit");
    }

    private void assertRecommendedAction(JsonNode action) {
        assertHas(action, "code");
        assertHas(action, "title");
        assertHas(action, "description");
        assertHas(action, "priority");
        assertHas(action, "status");
        assertHas(action, "agentLevel");
        assertHas(action, "agentName");
        assertHas(action, "metricCode");
        assertHas(action, "sourceRiskTitle");
    }

    private void assertActionPlan(JsonNode actionPlan) {
        assertHas(actionPlan, "totalActions");
        assertHas(actionPlan, "openActions");
        assertHas(actionPlan, "inProgressActions");
        assertHas(actionPlan, "completedActions");
        assertHas(actionPlan, "dismissedActions");
        assertHas(actionPlan, "completionPercent");
        assertHas(actionPlan, "status");
        assertHas(actionPlan, "url");
    }

    private void assertHardGateSummary(JsonNode hardGateSummary) {
        assertHas(hardGateSummary, "totalViolations");
        assertHas(hardGateSummary, "delta");
        assertHas(hardGateSummary, "violatingAgents");
        assertHas(hardGateSummary, "violatingMetrics");
        assertHas(hardGateSummary, "highestSeverity");
        assertHas(hardGateSummary, "evaluatedScorecardCount");
        assertHas(hardGateSummary, "evaluationStatus");
        assertHas(hardGateSummary, "items");

        JsonNode hardGateItem = hardGateSummary.path("items").get(0);
        assertHas(hardGateItem, "scorecardId");
        assertHas(hardGateItem, "agentName");
        assertHas(hardGateItem, "agentLevel");
        assertHas(hardGateItem, "metricCode");
        assertHas(hardGateItem, "metricName");
        assertHas(hardGateItem, "groupCode");
        assertHas(hardGateItem, "rawValue");
        assertHas(hardGateItem, "failThreshold");
        assertHas(hardGateItem, "reason");
        assertHas(hardGateItem, "severity");
    }

    private void assertPageMeta(JsonNode pageMeta) {
        assertHas(pageMeta, "offset");
        assertHas(pageMeta, "limit");
        assertHas(pageMeta, "returned");
        assertHas(pageMeta, "total");
        assertHas(pageMeta, "hasMore");
    }

    private void assertHas(JsonNode node, String field) {
        assertTrue(node.has(field), "Missing required field: " + field);
        assertTrue(!node.get(field).isNull(), "Field must be non-null: " + field);
    }
}
