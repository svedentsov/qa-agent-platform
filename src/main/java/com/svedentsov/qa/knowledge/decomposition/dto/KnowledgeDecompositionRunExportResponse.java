package com.svedentsov.qa.knowledge.decomposition.dto;

import com.svedentsov.qa.knowledge.analysis.dto.KnowledgeAnalysisFragmentDto;
import com.svedentsov.qa.knowledge.analysis.dto.KnowledgeAnalysisFragmentRelationDto;

import java.util.List;
import java.util.Map;

public record KnowledgeDecompositionRunExportResponse(
        KnowledgeDecompositionRunDto run,
        KnowledgeDecompositionQualitySummaryDto quality,
        List<KnowledgeAnalysisFragmentDto> fragments,
        List<KnowledgeAnalysisFragmentRelationDto> relations,
        List<KnowledgeDecompositionRunEventDto> events,
        Map<String, Object> exportMetadata
) {
}
