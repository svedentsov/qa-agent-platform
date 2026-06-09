package com.svedentsov.qa.knowledge.decomposition.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record KnowledgeDecompositionCategoryVersionDto(
        String versionId,
        UUID runId,
        String source,
        String label,
        String specVersion,
        String specHash,
        OffsetDateTime capturedAt,
        Map<String, Object> spec,
        List<KnowledgeDecompositionCategoryDiffDto> diffFromCurrent
) {
}
