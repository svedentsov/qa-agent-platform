package com.example.ragollama.rag.strategy;

import org.springframework.ai.document.Document;

import java.util.List;

@FunctionalInterface
public interface ContextArrangementStrategy {
    List<Document> arrange(List<Document> documents);
}
