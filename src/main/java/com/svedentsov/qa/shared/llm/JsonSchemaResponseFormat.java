package com.svedentsov.qa.shared.llm;

import java.util.Map;

public record JsonSchemaResponseFormat(
        String name,
        Map<String, Object> schema,
        boolean strict
) {
    public boolean isUsable() {
        return name != null && !name.isBlank() && schema != null && !schema.isEmpty();
    }
}
