package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.util.List;

@Builder
public record SignalQualityRuleListResponse(
        List<SignalQualityRuleResponse> items,
        FacetsDto facets,
        PageMetaDto pageMeta
) {

    @Builder
    public record FacetsDto(
            List<FacetCountDto> domains,
            List<FacetCountDto> severities,
            List<FacetCountDto> actions,
            List<FacetCountDto> enabled
    ) {
    }

    @Builder
    public record FacetCountDto(
            String value,
            long count
    ) {
    }

    @Builder
    public record PageMetaDto(
            int offset,
            int limit,
            int returned,
            int total,
            boolean hasMore
    ) {
    }
}
