package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Builder
public record SignalCoverageMatrixResponse(
        SummaryDto summary,
        FiltersDto filters,
        List<ColumnDto> columns,
        List<RowDto> rows,
        SelectedGapDto selectedGap
) {

    @Builder
    public record SummaryDto(
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            OffsetDateTime updatedAt,
            String environment,
            String profile,
            String grouping,
            boolean problemOnly,
            int totalRuns,
            int totalAgents,
            int totalRows,
            int problemRows,
            int warningCells,
            int dangerCells,
            BigDecimal averageCoveragePercent
    ) {
    }

    @Builder
    public record FiltersDto(
            List<String> environments,
            List<String> profiles,
            List<String> agentLevels,
            List<String> agents,
            List<String> groupings,
            List<String> statuses
    ) {
    }

    @Builder
    public record ColumnDto(
            String key,
            String label,
            String description,
            BigDecimal thresholdPercent,
            List<String> signalCodes,
            List<String> affectedMetricCodes
    ) {
    }

    @Builder
    public record RowDto(
            String rowId,
            String parentRowId,
            String rowType,
            String name,
            String displayName,
            String agentLevel,
            String groupName,
            int depth,
            int childCount,
            int totalRuns,
            boolean problem,
            List<CellDto> cells
    ) {
    }

    @Builder
    public record CellDto(
            String gapId,
            String rowId,
            String categoryKey,
            BigDecimal coveragePercent,
            String status,
            OffsetDateTime lastSeenAt,
            Long freshnessSeconds,
            int totalRuns,
            int runsWithSignal,
            BigDecimal thresholdPercent,
            BigDecimal gapPercentPoints,
            List<String> signalCodes,
            List<String> affectedMetricCodes,
            List<String> affectedProfiles
    ) {
    }

    @Builder
    public record SelectedGapDto(
            String gapId,
            String rowId,
            String rowType,
            String rowName,
            String categoryKey,
            String categoryLabel,
            BigDecimal coveragePercent,
            BigDecimal thresholdPercent,
            BigDecimal gapPercentPoints,
            String status,
            OffsetDateTime lastSeenAt,
            Long freshnessSeconds,
            List<String> signalCodes,
            List<String> affectedMetricCodes,
            List<String> affectedProfiles,
            List<RelatedRunDto> relatedRuns,
            List<RecommendationDto> recommendations
    ) {
    }

    @Builder
    public record RelatedRunDto(
            UUID runId,
            String agentName,
            String agentLevel,
            String status,
            OffsetDateTime startedAt,
            String inspectorPath
    ) {
    }

    @Builder
    public record RecommendationDto(
            String code,
            String title,
            String description,
            String priority,
            String actionType,
            String target
    ) {
    }

    @Builder
    public record ReviewerInputResponse(
            UUID runId,
            String decision,
            BigDecimal score,
            String reviewerId,
            OffsetDateTime reviewedAt,
            String qualityStatus,
            List<String> recordedSignals,
            OffsetDateTime recordedAt
    ) {
    }
}
