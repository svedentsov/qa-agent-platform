package com.svedentsov.qa.rag.fast;

import org.springframework.ai.document.Document;

import java.util.List;

public record FastRagDocumentSet(
        List<Document> documents,
        Mode mode
) {
    public boolean isIndexed() {
        return mode == Mode.INDEXED || mode == Mode.EXPLICIT_INDEXED;
    }

    public boolean isExplicit() {
        return mode == Mode.EXPLICIT || mode == Mode.EXPLICIT_INDEXED;
    }

    public enum Mode {
        EXPLICIT,
        EXPLICIT_INDEXED,
        INDEXED
    }
}
