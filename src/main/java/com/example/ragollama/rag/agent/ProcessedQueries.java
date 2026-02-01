package com.example.ragollama.rag.agent;

import com.example.ragollama.rag.domain.model.QueryFormationStep;

import java.util.List;

public record ProcessedQueries(
        String primaryQuery,
        List<String> expansionQueries,
        List<QueryFormationStep> formationHistory
) {
    public ProcessedQueries(String primaryQuery, List<String> expansionQueries) {
        this(primaryQuery, expansionQueries, List.of());
    }
}
