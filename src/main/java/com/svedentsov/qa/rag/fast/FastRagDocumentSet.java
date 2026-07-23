package com.svedentsov.qa.rag.fast;

import org.springframework.ai.document.Document;

import java.util.List;

public record FastRagDocumentSet(
    List<Document> documents,
    Mode mode,
    boolean truncated
) {
    public FastRagDocumentSet(List<Document> documents, Mode mode) {
        this(documents, mode, false);
    }

    public boolean isIndexed() {
        return mode == Mode.INDEXED || mode == Mode.EXPLICIT_INDEXED;
    }

    public boolean isExplicit() {
        return mode == Mode.EXPLICIT || mode == Mode.EXPLICIT_INDEXED;
    }

    public boolean isFileInventory() {
        return mode == Mode.FILE_INVENTORY;
    }

    public enum Mode {
        EXPLICIT,
        EXPLICIT_INDEXED,
        INDEXED,
        FILE_INVENTORY
    }
}
