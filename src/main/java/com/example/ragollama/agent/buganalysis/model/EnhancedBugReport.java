package com.example.ragollama.agent.buganalysis.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Обогащенный отчет о баге")
public record EnhancedBugReport(
        BugReportSummary structuredReport,
        DuplicateAnalysis duplicateAnalysis
) {
    @Schema(description = "Результат анализа на дубликаты")
    public record DuplicateAnalysis(
            boolean isDuplicate,
            List<String> duplicateCandidates
    ) {
    }
}
