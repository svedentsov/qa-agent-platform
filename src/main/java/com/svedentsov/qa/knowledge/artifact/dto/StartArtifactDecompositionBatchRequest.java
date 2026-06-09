package com.svedentsov.qa.knowledge.artifact.dto;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record StartArtifactDecompositionBatchRequest(
        UUID sourcePageId,
        List<UUID> templateIds,
        Map<String, Object> options
) {
}
