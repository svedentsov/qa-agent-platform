package com.svedentsov.qa.orchestration.conversation;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

final class ConversationContractSupport {

    private static final UUID NIL_UUID = new UUID(0L, 0L);

    private ConversationContractSupport() {
    }

    static UUID requireId(UUID value, String name) {
        UUID id = Objects.requireNonNull(value, name);
        if (NIL_UUID.equals(id)) {
            throw new IllegalArgumentException(name + " must not be the nil UUID");
        }
        return id;
    }

    static UUID optionalId(UUID value, String name) {
        return value == null ? null : requireId(value, name);
    }

    static <T> List<T> immutableList(List<T> values, String name) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        ArrayList<T> snapshot = new ArrayList<>(values.size());
        for (T value : values) {
            snapshot.add(Objects.requireNonNull(value, name + " must not contain null values"));
        }
        return Collections.unmodifiableList(snapshot);
    }

    static List<Map<String, Object>> immutableTrace(List<Map<String, Object>> trace) {
        if (trace == null || trace.isEmpty()) {
            return List.of();
        }
        ArrayList<Map<String, Object>> snapshot = new ArrayList<>(trace.size());
        for (Map<String, Object> event : trace) {
            snapshot.add(event == null ? null : immutableStringMap(event));
        }
        return Collections.unmodifiableList(snapshot);
    }

    static Map<String, Object> immutableMap(Map<String, Object> values, String name) {
        if (values == null || values.isEmpty()) {
            return Map.of();
        }
        Objects.requireNonNull(name, "name");
        return immutableStringMap(values);
    }

    private static Map<String, Object> immutableStringMap(Map<String, Object> source) {
        LinkedHashMap<String, Object> snapshot = new LinkedHashMap<>();
        source.forEach((key, value) -> snapshot.put(key, immutableValue(value)));
        return Collections.unmodifiableMap(snapshot);
    }

    private static Object immutableValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            LinkedHashMap<Object, Object> snapshot = new LinkedHashMap<>();
            map.forEach((key, nestedValue) -> snapshot.put(key, immutableValue(nestedValue)));
            return Collections.unmodifiableMap(snapshot);
        }
        if (value instanceof List<?> list) {
            ArrayList<Object> snapshot = new ArrayList<>(list.size());
            list.forEach(item -> snapshot.add(immutableValue(item)));
            return Collections.unmodifiableList(snapshot);
        }
        if (value != null && value.getClass().isArray()) {
            int length = Array.getLength(value);
            ArrayList<Object> snapshot = new ArrayList<>(length);
            for (int index = 0; index < length; index++) {
                snapshot.add(immutableValue(Array.get(value, index)));
            }
            return Collections.unmodifiableList(snapshot);
        }
        return value;
    }
}
