package com.svedentsov.qa.assistant.contract;

/** Framework-neutral OpenAPI source selected for one assistant turn. */
public sealed interface AssistantOpenApiSource {

    record ByUrl(String value) implements AssistantOpenApiSource {
        public ByUrl {
            value = requireValue(value);
        }
    }

    record ByContent(String value) implements AssistantOpenApiSource {
        public ByContent {
            value = requireValue(value);
        }
    }

    private static String requireValue(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("OpenAPI source value is required");
        }
        return value;
    }
}
