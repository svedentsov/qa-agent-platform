package com.svedentsov.qa.agentops.api.dto.request;

import java.math.BigDecimal;
import java.util.UUID;

public record MetricGroupUpsertRequest(
        String code,
        String name,
        String displayNameRu,
        String displayNameEn,
        String description,
        UUID parentGroupId,
        Integer sortOrder,
        String color,
        String icon,
        Boolean active,
        BigDecimal riskWeight,
        String changedBy
) {
}
