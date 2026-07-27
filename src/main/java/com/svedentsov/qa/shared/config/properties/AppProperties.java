package com.svedentsov.qa.shared.config.properties;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties(prefix = "app")
public record AppProperties(
        @NotNull Prompt prompt,
        @NotNull Tokenization tokenization,
        @NotNull Context context,
        @NotNull Chat chat,
        @NotNull HttpClient httpClient,
        @NotNull VectorStoreProperties vectorStore,
        @NotNull Expansion expansion,
        @NotNull Rag rag
) {
    public record Prompt(@NotBlank String ragTemplatePath) {
    }

    public record Tokenization(@NotBlank String encodingModel) {
    }

    public record Context(@Min(512) @Max(16384) int maxTokens) {
    }

    public record Chat(
            @NotNull History history,
            @Min(128) @Max(16384) int maxOutputTokens
    ) {
        public record History(@Min(1) @Max(50) int maxMessages) {
        }
    }

    @Validated
    public record HttpClient(
            @NotNull Duration connectTimeout,
            @NotNull Duration responseTimeout,
            @NotNull Duration readWriteTimeout,
            @NotNull Ollama ollama
    ) {
        @Validated
        public record Ollama(@NotNull Duration responseTimeout, @NotNull Duration readWriteTimeout) {
        }
    }

    @Validated
    public record VectorStoreProperties(@NotNull Index index) {
        @Validated
        public record Index(int m, int efConstruction, int efSearch) {
        }
    }

    @Validated
    public record Expansion(@NotNull Graph graph) {
        public record Graph(boolean enabled) {
        }
    }

    @Validated
    public record Rag(
            @NotBlank String noContextStrategy,
            @NotBlank String arrangementStrategy,
            @NotNull Summarizer summarizer,
            @NotNull Validation validation,
            @NotNull Cache cache
    ) {
        public record Cache(boolean enabled, double similarityThreshold) {
        }
    }

    public record Summarizer(boolean enabled) {
    }

    public record Validation(boolean enabled) {
    }
}
