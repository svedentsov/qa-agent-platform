package com.svedentsov.qa.shared.llm;

import java.util.Objects;

/**
 * Explicit Ollama generation settings that override provider/global defaults
 * for a single request.
 */
public record OllamaRuntimeOptions(
        double temperature,
        int seed,
        int numContextTokens,
        double topP,
        int topK,
        double minP,
        double repeatPenalty,
        ReasoningLevel reasoningLevel
) {

    public OllamaRuntimeOptions {
        if (!Double.isFinite(temperature) || temperature < 0.0d) {
            throw new IllegalArgumentException(
                    "temperature must be finite and non-negative"
            );
        }
        if (numContextTokens <= 0) {
            throw new IllegalArgumentException("numContextTokens must be positive");
        }
        if (!probability(topP) || !probability(minP)) {
            throw new IllegalArgumentException("sampling probabilities must be between zero and one");
        }
        if (topK < 0) {
            throw new IllegalArgumentException("topK must be non-negative");
        }
        if (!Double.isFinite(repeatPenalty) || repeatPenalty <= 0.0d) {
            throw new IllegalArgumentException("repeatPenalty must be finite and positive");
        }
        reasoningLevel = Objects.requireNonNull(reasoningLevel, "reasoningLevel");
    }

    public static OllamaRuntimeOptions deterministic(
            int numContextTokens,
            int seed,
            ReasoningLevel reasoningLevel
    ) {
        return new OllamaRuntimeOptions(
                0.0d,
                seed,
                numContextTokens,
                1.0d,
                0,
                0.0d,
                1.0d,
                reasoningLevel
        );
    }

    public String canonicalFingerprintInput() {
        return "temperature=" + Double.toString(temperature)
                + "|seed=" + seed
                + "|num_ctx=" + numContextTokens
                + "|top_p=" + Double.toString(topP)
                + "|top_k=" + topK
                + "|min_p=" + Double.toString(minP)
                + "|repeat_penalty=" + Double.toString(repeatPenalty)
                + "|reasoning=" + reasoningLevel.name();
    }

    private static boolean probability(double value) {
        return Double.isFinite(value) && value >= 0.0d && value <= 1.0d;
    }

    public enum ReasoningLevel {
        LOW,
        MEDIUM,
        HIGH
    }
}
