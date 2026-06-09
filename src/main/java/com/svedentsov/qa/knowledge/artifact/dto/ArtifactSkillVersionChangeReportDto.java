package com.svedentsov.qa.knowledge.artifact.dto;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record ArtifactSkillVersionChangeReportDto(
        UUID skillId,
        UUID fromVersionId,
        UUID toVersionId,
        String fromVersion,
        String toVersion,
        Boolean instructionChanged,
        Boolean examplesChanged,
        Boolean testsChanged,
        Boolean statusChanged,
        Boolean changelogChanged,
        List<String> changeCategories,
        Map<String, Object> summary
) {
}
