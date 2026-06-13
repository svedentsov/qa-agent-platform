package com.svedentsov.qa.knowledge.artifact.dto;

import java.util.List;

public record ArtifactAgentReadinessReportDto(
        ArtifactAgentReadinessSummaryDto summary,
        List<ArtifactAgentTemplateReadinessDto> templates
) {
}
