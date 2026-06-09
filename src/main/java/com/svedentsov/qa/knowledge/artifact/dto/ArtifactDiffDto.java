package com.svedentsov.qa.knowledge.artifact.dto;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record ArtifactDiffDto(
        UUID artifactId,
        Integer fromRevision,
        Integer toRevision,
        Boolean titleChanged,
        Boolean markdownChanged,
        List<String> payloadAddedKeys,
        List<String> payloadRemovedKeys,
        List<String> payloadChangedKeys,
        Map<String, Object> summary
) {
}
