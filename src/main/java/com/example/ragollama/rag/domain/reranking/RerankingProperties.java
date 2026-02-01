package com.example.ragollama.rag.domain.reranking;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.reranking")
public record RerankingProperties(
        boolean enabled,
        @NotNull Strategies strategies
) {
    public record Strategies(
            @NotNull KeywordBoost keywordBoost,
            @NotNull Diversity diversity,
            @NotNull ValueBoost valueBoost
    ) {
    }

    public record KeywordBoost(boolean enabled, double boostFactor) {
    }

    public record Diversity(boolean enabled, double lambda) {
    }

    public record ValueBoost(boolean enabled, double boostFactor) {
    }
}
