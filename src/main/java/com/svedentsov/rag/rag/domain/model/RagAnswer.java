package com.svedentsov.rag.rag.domain.model;

import com.svedentsov.rag.evaluation.model.ValidationReport;
import com.svedentsov.rag.optimization.model.TrustScoreReport;

import java.util.List;

public record RagAnswer(
        String answer,
        List<SourceCitation> sourceCitations,
        List<QueryFormationStep> queryFormationHistory,
        String finalPrompt,
        TrustScoreReport trustScoreReport,
        ValidationReport validationReport,
        Integer totalTokens,
        Long durationMs,
        String modelName
) {
    public RagAnswer(String answer, List<SourceCitation> sourceCitations, List<QueryFormationStep> queryFormationHistory, String finalPrompt) {
        this(answer, sourceCitations, queryFormationHistory, finalPrompt, null, null, null, null, null);
    }

    public RagAnswer(String answer, List<SourceCitation> sourceCitations, List<QueryFormationStep> queryFormationHistory, String finalPrompt, TrustScoreReport trustScoreReport, ValidationReport validationReport) {
        this(answer, sourceCitations, queryFormationHistory, finalPrompt, trustScoreReport, validationReport, null, null, null);
    }
}
