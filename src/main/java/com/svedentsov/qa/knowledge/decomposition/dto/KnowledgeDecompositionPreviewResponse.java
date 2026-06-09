package com.svedentsov.qa.knowledge.decomposition.dto;

import com.svedentsov.qa.knowledge.analysis.dto.KnowledgeAnalysisFragmentDto;

import java.util.List;

public record KnowledgeDecompositionPreviewResponse(
        KnowledgeDecompositionRunDto run,
        KnowledgeDecompositionQualitySummaryDto quality,
        KnowledgeDecompositionQualityVerdictDto verdict,
        KnowledgeDecompositionPerformanceGuardrailsDto performanceGuardrails,
        KnowledgeDecompositionAgentEvaluationSummaryDto agentEvaluation,
        KnowledgeDecompositionGoldenDatasetEvaluationDto goldenDatasetEvaluation,
        List<KnowledgeAnalysisFragmentDto> fragments,
        List<KnowledgeDecompositionRunEventDto> events
) {
}
