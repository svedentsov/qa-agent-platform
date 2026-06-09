package com.svedentsov.qa.knowledge.artifact.dto;

import java.util.Map;

public record UpdateArtifactAgentFeatureFlagRequest(
        Boolean enabled,
        Map<String, Object> metadata
) {
}
