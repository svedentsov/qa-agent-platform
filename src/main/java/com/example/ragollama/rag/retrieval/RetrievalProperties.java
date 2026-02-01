package com.example.ragollama.rag.retrieval;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.rag.retrieval")
public record RetrievalProperties(Hybrid hybrid) {
    public record Hybrid(
            VectorSearch vectorSearch,
            Fts fts,
            @Min(1) @Max(10) int expansionMinDocsThreshold) {
        public record VectorSearch(
                @Min(1) @Max(20) int topK,
                @DecimalMin("0.0") @DecimalMax("1.0") double similarityThreshold) {
        }

        public record Fts(@Min(1) @Max(20) int topK) {
        }
    }
}
