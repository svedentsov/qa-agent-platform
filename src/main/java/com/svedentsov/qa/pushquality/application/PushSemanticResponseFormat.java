package com.svedentsov.qa.pushquality.application;

import java.util.Map;

/**
 * The exact structured-output schema owned by one semantic task.
 */
public record PushSemanticResponseFormat(
    String name,
    Map<String, Object> schema,
    boolean strict
) {
    public boolean isUsable() {
        return name != null && !name.isBlank() && schema != null && !schema.isEmpty();
    }
}
