package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.List;

@Builder
public record SignalDomainUsageMatrixResponse(
        SummaryDto summary,
        FiltersDto filters,
        List<DomainDto> domains,
        List<RowDto> rows,
        DomainPanelDto selectedDomain
) {

    @Builder
    public record SummaryDto(
            int totalSignals,
            int totalDomains,
            int requiredCells,
            int optionalCells,
            int hardGateCells,
            int inheritedCells,
            int overriddenCells,
            int notUsedCells,
            int inconsistencyCount,
            OffsetDateTime updatedAt
    ) {
    }

    @Builder
    public record FiltersDto(
            List<String> signalTypes,
            List<String> statuses,
            List<String> sources,
            List<String> domains
    ) {
    }

    @Builder
    public record DomainDto(
            String code,
            String name,
            String description,
            String parentDomainCode,
            int sortOrder,
            boolean active
    ) {
    }

    @Builder
    public record RowDto(
            String signalId,
            String signalCode,
            String displayName,
            String category,
            String signalType,
            String source,
            boolean required,
            List<String> metricCodes,
            List<CellDto> cells
    ) {
    }

    @Builder
    public record CellDto(
            String signalCode,
            String domainCode,
            String usageStatus,
            String computedStatus,
            String explicitStatus,
            boolean inherited,
            boolean overridden,
            boolean hardGate,
            boolean editable,
            String overrideReason,
            String changedBy,
            OffsetDateTime updatedAt,
            List<String> metricCodes,
            List<String> inconsistencyCodes
    ) {
    }

    @Builder
    public record DomainPanelDto(
            DomainDto domain,
            String evaluationModel,
            int hardGateSignals,
            String parentDomainCode,
            int overrideCount,
            List<CriticalSignalDto> criticalSignals,
            List<InconsistencyDto> inconsistencies
    ) {
    }

    @Builder
    public record CriticalSignalDto(
            String signalCode,
            String displayName,
            String usageStatus,
            List<String> metricCodes
    ) {
    }

    @Builder
    public record InconsistencyDto(
            String code,
            String severity,
            String domainCode,
            String signalCode,
            String title,
            String recommendation
    ) {
    }
}
