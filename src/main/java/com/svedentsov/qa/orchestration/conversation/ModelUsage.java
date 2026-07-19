package com.svedentsov.qa.orchestration.conversation;

/** Optional model accounting captured with an assistant message. */
public record ModelUsage(
        String modelName,
        Integer inputTokens,
        Integer outputTokens,
        Integer totalTokens,
        Long durationMs
) {

    private static final ModelUsage EMPTY = new ModelUsage(null, null, null, null, null);

    public ModelUsage {
        modelName = normalize(modelName);
        requireNonNegative(inputTokens, "inputTokens");
        requireNonNegative(outputTokens, "outputTokens");
        requireNonNegative(totalTokens, "totalTokens");
        requireNonNegative(durationMs, "durationMs");
    }

    public static ModelUsage empty() {
        return EMPTY;
    }

    private static String normalize(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static void requireNonNegative(Number value, String name) {
        if (value != null && value.longValue() < 0) {
            throw new IllegalArgumentException(name + " must be greater than or equal to zero");
        }
    }
}
