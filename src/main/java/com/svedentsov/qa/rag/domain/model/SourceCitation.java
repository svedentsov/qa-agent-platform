package com.svedentsov.qa.rag.domain.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record SourceCitation(
        String sourceName,
        String textSnippet,
        Map<String, Object> metadata,
        String chunkId,
        Float similarityScore
) {
    public SourceCitation {
        metadata = immutableMetadata(metadata);
    }

    private static Map<String, Object> immutableMetadata(Map<String, Object> values) {
        if (values == null) {
            return null;
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        values.forEach((key, value) -> snapshot.put(key, immutableJsonValue(value)));
        return Collections.unmodifiableMap(snapshot);
    }

    private static Object immutableJsonValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<Object, Object> snapshot = new LinkedHashMap<>();
            map.forEach((key, nestedValue) -> snapshot.put(key, immutableJsonValue(nestedValue)));
            return Collections.unmodifiableMap(snapshot);
        }
        if (value instanceof List<?> list) {
            List<Object> snapshot = new ArrayList<>(list.size());
            for (Object item : list) {
                snapshot.add(immutableJsonValue(item));
            }
            return Collections.unmodifiableList(snapshot);
        }
        return value;
    }
}
