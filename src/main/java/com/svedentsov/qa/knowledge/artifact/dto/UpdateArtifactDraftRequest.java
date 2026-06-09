package com.svedentsov.qa.knowledge.artifact.dto;

import java.util.Map;

public record UpdateArtifactDraftRequest(
        String title,
        Map<String, Object> payload,
        String renderedMarkdown,
        String changeDescription
) {
}
