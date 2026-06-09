package com.svedentsov.qa.knowledge.artifact.dto;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record ArtifactRunPreviewRequest(
        List<UUID> sourcePageIds,
        List<UUID> sourceFileIds,
        String sourceMode,
        Map<String, Object> options
) {
}
