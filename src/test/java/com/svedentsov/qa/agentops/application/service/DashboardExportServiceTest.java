package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.CostPerformanceDashboardResponse;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class DashboardExportServiceTest {

    private final DashboardExportService service = new DashboardExportService();

    @Test
    void shouldRenderCsvSections() {
        CostPerformanceDashboardResponse response = CostPerformanceDashboardResponse.builder()
                .headerMeta(CostPerformanceDashboardResponse.HeaderMetaDto.builder()
                        .generatedAt(Instant.now())
                        .autoRefreshSeconds(60)
                        .dataFreshness("near-real-time")
                        .build())
                .kpis(List.of(
                        CostPerformanceDashboardResponse.KpiCardDto.builder()
                                .key("total_cost")
                                .title("Total Cost")
                                .value(100.5)
                                .formattedValue("$100.50")
                                .unit("USD")
                                .deltaPercent(5.2)
                                .deltaDirection("up")
                                .build()
                ))
                .modelComparison(List.of(
                        CostPerformanceDashboardResponse.ModelComparisonRowDto.builder()
                                .modelName("gpt-4o")
                                .totalCostUsd(70.2)
                                .build()
                ))
                .runs(List.of(
                        CostPerformanceDashboardResponse.AgentRunRowDto.builder()
                                .runId("run-1")
                                .agentName("Agent A")
                                .costUsd(0.12)
                                .build()
                ))
                .build();

        String csv = service.toCsv(response);

        assertTrue(csv.contains("\"kpi\",\"total_cost\",\"Total Cost\""));
        assertTrue(csv.contains("\"model\",\"gpt-4o\",\"total_cost_usd\""));
        assertTrue(csv.contains("\"run\",\"run-1\",\"Agent A\""));
    }

    @Test
    void shouldRenderBinaryExports() {
        CostPerformanceDashboardResponse response = CostPerformanceDashboardResponse.builder()
                .headerMeta(CostPerformanceDashboardResponse.HeaderMetaDto.builder()
                        .generatedAt(Instant.now())
                        .autoRefreshSeconds(60)
                        .dataFreshness("near-real-time")
                        .build())
                .kpis(List.of())
                .modelComparison(List.of())
                .runs(List.of())
                .build();

        byte[] xlsx = service.toXlsx(response);
        byte[] pdf = service.toPdf(response);

        assertTrue(xlsx.length > 0);
        assertTrue(pdf.length > 0);
    }
}
