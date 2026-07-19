package com.svedentsov.qa.orchestration.runtime.source;

import java.util.List;

public record SourceToolRegistryPage(
        List<SourceToolRegistryItem> items,
        String nextCursor
) {
    public SourceToolRegistryPage {
        items = List.copyOf(items == null ? List.of() : items);
        nextCursor = nextCursor == null || nextCursor.isBlank() ? null : nextCursor.trim();
    }
}
