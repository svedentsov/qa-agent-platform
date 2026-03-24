package com.svedentsov.rag.rag.strategy;

import org.springframework.ai.document.Document;

import java.util.List;

@FunctionalInterface
public interface ContextArrangementStrategy {
    List<Document> arrange(List<Document> documents);
}
