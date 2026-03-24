package com.svedentsov.rag.ingestion.splitter;

import org.springframework.ai.document.Document;
import org.springframework.core.Ordered;

import java.util.List;

public interface DocumentSplitterStrategy extends Ordered {
    boolean supports(Document document);

    List<Document> split(Document document, SplitterConfig config);

    @Override
    default int getOrder() {
        return 0;
    }
}
