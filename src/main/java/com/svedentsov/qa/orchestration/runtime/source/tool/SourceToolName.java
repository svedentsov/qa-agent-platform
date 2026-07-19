package com.svedentsov.qa.orchestration.runtime.source.tool;

import java.util.Locale;

/** Stable model-facing names for the source tools that are always available to the runtime. */
public enum SourceToolName {
    SOURCE_LIST("source_list"),
    SOURCE_RESOLVE("source_resolve"),
    SOURCE_READ("source_read"),
    SOURCE_SEARCH("source_search");

    private final String providerName;

    SourceToolName(String providerName) {
        this.providerName = providerName;
    }

    public String providerName() {
        return providerName;
    }

    public String runtimeDecisionType() {
        return name();
    }

    public static SourceToolName from(String value) {
        if (value == null || value.isBlank()) {
            throw SourceToolException.invalidArguments("tool", "A source tool name is required.");
        }
        String normalized = value.trim()
                .replace('-', '_')
                .replace(' ', '_')
                .toUpperCase(Locale.ROOT);
        try {
            return valueOf(normalized);
        } catch (IllegalArgumentException error) {
            throw SourceToolException.invalidArguments("tool", "Unknown source tool.");
        }
    }
}
