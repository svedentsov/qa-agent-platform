package com.example.ragollama.rag.domain.reranking;

import org.springframework.ai.document.Document;

import java.util.List;

@FunctionalInterface
public interface RerankingStrategy {
    List<Document> apply(List<Document> documents, String originalQuery);
}
