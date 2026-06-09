package com.svedentsov.qa.knowledge.artifact.dto;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record ArtifactRunComparisonDto(
        UUID fromRunId,
        UUID toRunId,
        UUID fromArtifactId,
        UUID toArtifactId,
        Boolean titleChanged,
        Boolean markdownChanged,
        List<String> payloadAddedKeys,
        List<String> payloadRemovedKeys,
        List<String> payloadChangedKeys,
        List<String> validationChangedKeys,
        List<String> newValidationIssueKeys,
        List<String> resolvedValidationIssueKeys,
        List<String> skillSnapshotChangedKeys,
        List<String> validatorSnapshotChangedKeys,
        Map<String, Object> summary
) {
}
