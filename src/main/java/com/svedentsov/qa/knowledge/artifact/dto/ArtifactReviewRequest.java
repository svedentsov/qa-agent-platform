package com.svedentsov.qa.knowledge.artifact.dto;

import java.util.Map;

public record ArtifactReviewRequest(
        String comment,
        Map<String, Object> metadata
) {
}
