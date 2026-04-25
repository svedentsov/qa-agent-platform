package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.UUID;

@Builder
public record MetricGroupResponse(
        UUID id,
        String code,
        String name,
        String displayNameRu,
        String displayNameEn,
        String description,
        UUID parentGroupId,
        int sortOrder,
        String color,
        String icon,
        boolean active,
        Integer metricCount,
        BigDecimal riskWeight
) {
}
