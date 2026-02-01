package com.example.ragollama.rag.domain.model;

import com.example.ragollama.evaluation.model.ValidationReport;
import com.example.ragollama.optimization.model.TrustScoreReport;
import io.swagger.v3.oas.annotations.media.Schema;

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
