package com.svedentsov.qa.evaluation.model;

import java.util.Set;
import java.util.UUID;

public record GoldenRecord(
        UUID projectId,
        String queryId,
        String queryText,
        Set<String> expectedDocumentIds
) {
}
