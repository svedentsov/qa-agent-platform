package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.CostPerformanceDashboardResponse;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Service
public class DashboardExportService {

    public String toCsv(CostPerformanceDashboardResponse response) {
        List<String> lines = new ArrayList<>();
        lines.add("section,key,title,value,unit,deltaPercent");

        if (response.kpis() != null) {
            for (CostPerformanceDashboardResponse.KpiCardDto kpi : response.kpis()) {
                lines.add(csv(
                        "kpi",
                        safe(kpi.key()),
                        safe(kpi.title()),
                        String.format(Locale.US, "%.4f", kpi.value()),
                        safe(kpi.unit()),
                        kpi.deltaPercent() != null ? String.format(Locale.US, "%.4f", kpi.deltaPercent()) : ""
                ));
            }
        }

        if (response.modelComparison() != null) {
            lines.add("section,key,title,value,unit,deltaPercent");
            for (CostPerformanceDashboardResponse.ModelComparisonRowDto row : response.modelComparison()) {
                lines.add(csv(
                        "model",
                        safe(row.modelName()),
                        "total_cost_usd",
                        String.format(Locale.US, "%.4f", row.totalCostUsd()),
                        "USD",
                        ""
                ));
            }
        }

        if (response.runs() != null) {
            lines.add("section,key,title,value,unit,deltaPercent");
            for (CostPerformanceDashboardResponse.AgentRunRowDto run : response.runs()) {
                lines.add(csv(
                        "run",
                        safe(run.runId()),
                        safe(run.agentName()),
                        run.costUsd() != null ? String.format(Locale.US, "%.4f", run.costUsd()) : "",
                        "USD",
                        ""
                ));
            }
        }

        return String.join("\n", lines);
    }

    private String csv(String... values) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < values.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('"').append(values[i].replace("\"", "\"\"")).append('"');
        }
        return sb.toString();
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    public byte[] toXlsx(CostPerformanceDashboardResponse response) {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            writeKpiSheet(workbook.createSheet("KPI"), response);
            writeModelsSheet(workbook.createSheet("Models"), response);
            writeRunsSheet(workbook.createSheet("Runs"), response);
            workbook.write(output);
            return output.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to generate XLSX export", e);
        }
    }

    public byte[] toPdf(CostPerformanceDashboardResponse response) {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);

            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(PDType1Font.HELVETICA_BOLD, 14);
                content.newLineAtOffset(50, 780);
                content.showText("AgentOps Observability Report");
                content.setFont(PDType1Font.HELVETICA, 10);
                content.newLineAtOffset(0, -20);
                content.showText("Generated at: " + (response.headerMeta() != null ? response.headerMeta().generatedAt() : "n/a"));
                content.newLineAtOffset(0, -20);
                content.showText("KPIs: " + (response.kpis() == null ? 0 : response.kpis().size()));
                content.newLineAtOffset(0, -14);
                content.showText("Model rows: " + (response.modelComparison() == null ? 0 : response.modelComparison().size()));
                content.newLineAtOffset(0, -14);
                content.showText("Runs: " + (response.runs() == null ? 0 : response.runs().size()));
                content.newLineAtOffset(0, -20);
                content.showText("Top KPI:");
                if (response.kpis() != null && !response.kpis().isEmpty()) {
                    CostPerformanceDashboardResponse.KpiCardDto top = response.kpis().getFirst();
                    content.newLineAtOffset(0, -14);
                    content.showText(safe(top.title()) + " = " + safe(top.formattedValue()));
                }
                content.endText();
            }

            document.save(output);
            return output.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to generate PDF export", e);
        }
    }

    private void writeKpiSheet(Sheet sheet, CostPerformanceDashboardResponse response) {
        int rowNum = 0;
        Row header = sheet.createRow(rowNum++);
        header.createCell(0).setCellValue("Key");
        header.createCell(1).setCellValue("Title");
        header.createCell(2).setCellValue("Value");
        header.createCell(3).setCellValue("Unit");
        header.createCell(4).setCellValue("DeltaPercent");

        if (response.kpis() == null) {
            return;
        }
        for (CostPerformanceDashboardResponse.KpiCardDto kpi : response.kpis()) {
            Row row = sheet.createRow(rowNum++);
            row.createCell(0).setCellValue(safe(kpi.key()));
            row.createCell(1).setCellValue(safe(kpi.title()));
            row.createCell(2).setCellValue(kpi.value());
            row.createCell(3).setCellValue(safe(kpi.unit()));
            row.createCell(4).setCellValue(kpi.deltaPercent() == null ? "" : String.format(Locale.US, "%.4f", kpi.deltaPercent()));
        }
    }

    private void writeModelsSheet(Sheet sheet, CostPerformanceDashboardResponse response) {
        int rowNum = 0;
        Row header = sheet.createRow(rowNum++);
        header.createCell(0).setCellValue("Model");
        header.createCell(1).setCellValue("Executions");
        header.createCell(2).setCellValue("TotalCostUsd");
        header.createCell(3).setCellValue("TotalTokens");

        if (response.modelComparison() == null) {
            return;
        }
        for (CostPerformanceDashboardResponse.ModelComparisonRowDto rowData : response.modelComparison()) {
            Row row = sheet.createRow(rowNum++);
            row.createCell(0).setCellValue(safe(rowData.modelName()));
            row.createCell(1).setCellValue(rowData.executions());
            row.createCell(2).setCellValue(rowData.totalCostUsd());
            row.createCell(3).setCellValue(rowData.totalTokens());
        }
    }

    private void writeRunsSheet(Sheet sheet, CostPerformanceDashboardResponse response) {
        int rowNum = 0;
        Row header = sheet.createRow(rowNum++);
        header.createCell(0).setCellValue("RunId");
        header.createCell(1).setCellValue("AgentName");
        header.createCell(2).setCellValue("Model");
        header.createCell(3).setCellValue("Status");
        header.createCell(4).setCellValue("CostUsd");

        if (response.runs() == null) {
            return;
        }
        for (CostPerformanceDashboardResponse.AgentRunRowDto run : response.runs()) {
            Row row = sheet.createRow(rowNum++);
            row.createCell(0).setCellValue(safe(run.runId()));
            row.createCell(1).setCellValue(safe(run.agentName()));
            row.createCell(2).setCellValue(safe(run.modelName()));
            row.createCell(3).setCellValue(safe(run.status()));
            row.createCell(4).setCellValue(run.costUsd() == null ? 0 : run.costUsd());
        }
    }
}
