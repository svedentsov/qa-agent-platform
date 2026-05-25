package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;

@Builder
public record ScenarioCatalogResponse(
        SummaryDto summary,
        int page,
        int size,
        long totalElements,
        int totalPages,
        List<GeneratedScenarioCardResponse> items
) {

    @Builder
    public record SummaryDto(
            long generated,
            long draft,
            long favorite,
            long archived,
            long approved,
            long published,
            long total,
            List<BreakdownDto> coverageByType,
            List<BreakdownDto> riskCoverage,
            List<BreakdownDto> sourceCoverage
    ) {
    }

    @Builder
    public record BreakdownDto(
            String code,
            String label,
            long count,
            BigDecimal percent
    ) {
    }
}
