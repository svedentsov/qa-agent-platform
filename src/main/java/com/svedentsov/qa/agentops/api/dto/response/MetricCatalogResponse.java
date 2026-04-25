package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.util.List;

@Builder
public record MetricCatalogResponse(
        List<MetricDefinitionResponse> items,
        List<MetricGroupResponse> groups,
        FacetsDto facets,
        PageMetaDto pageMeta
) {

    @Builder
    public record FacetsDto(
            List<FacetCountDto> statuses,
            List<FacetCountDto> hardGate,
            List<FacetCountDto> domains,
            List<FacetCountDto> profiles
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
