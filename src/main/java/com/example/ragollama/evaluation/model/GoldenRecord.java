package com.example.ragollama.evaluation.model;

import java.util.Set;

public record GoldenRecord(
        String queryId,
        String queryText,
        Set<String> expectedDocumentIds
) {
}
