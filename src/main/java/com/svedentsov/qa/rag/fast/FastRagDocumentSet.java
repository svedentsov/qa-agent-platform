package com.svedentsov.qa.rag.fast;

import org.springframework.ai.document.Document;

import java.util.List;

public record FastRagDocumentSet(
        List<Document> documents,
        Mode mode
) {
    public boolean isIndexed() {
        return mode == Mode.INDEXED;
    }

    public enum Mode {
        EXPLICIT,
        INDEXED
    }
}
