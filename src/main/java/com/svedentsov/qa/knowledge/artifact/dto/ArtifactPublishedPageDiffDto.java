package com.svedentsov.qa.knowledge.artifact.dto;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record ArtifactPublishedPageDiffDto(
        UUID artifactId,
        UUID knowledgePageId,
        Boolean titleChanged,
        Boolean markdownChanged,
        Boolean payloadChanged,
        List<String> payloadAddedKeys,
        List<String> payloadRemovedKeys,
        List<String> payloadChangedKeys,
        Map<String, Object> summary
) {
}
