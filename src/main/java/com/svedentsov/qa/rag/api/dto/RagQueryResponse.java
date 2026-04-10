package com.svedentsov.qa.rag.api.dto;

import com.svedentsov.qa.evaluation.model.ValidationReport;
import com.svedentsov.qa.optimization.model.TrustScoreReport;
import com.svedentsov.qa.rag.domain.model.QueryFormationStep;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.UUID;

@Schema(description = "DTO ответа на RAG-запрос")
public record RagQueryResponse(
        String answer,
        List<SourceCitation> sourceCitations,
        UUID sessionId,
        List<QueryFormationStep> queryFormationHistory,
        String finalPrompt,
        TrustScoreReport trustScoreReport,
        ValidationReport validationReport,
        Integer totalTokens,
        Long durationMs,
        String modelName
) {
}
