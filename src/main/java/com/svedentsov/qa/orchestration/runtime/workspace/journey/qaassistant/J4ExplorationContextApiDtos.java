package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Strict JSON boundary for the J4 user charter. */
final class J4ExplorationContextApiDtos {

    private static final Set<String> CREATE_FIELDS = Set.of(
            "objective", "startUrl", "expectedChecks", "stopConditions",
            "timeboxMinutes", "idempotencyKey");

    private J4ExplorationContextApiDtos() {
    }

    static CreateRequest create(JsonNode request) {
        if (request == null || !request.isObject() || !fields(request).equals(CREATE_FIELDS)) {
            throw new IllegalArgumentException("J4_EXPLORATION_CONTEXT_REQUEST_SHAPE_INVALID");
        }
        JsonNode timebox = request.get("timeboxMinutes");
        if (timebox == null || !timebox.isIntegralNumber() || !timebox.canConvertToInt()) {
            throw new IllegalArgumentException("J4_EXPLORATION_CONTEXT_TIMEBOX_INVALID");
        }
        return new CreateRequest(
                text(request, "objective", 2_000),
                text(request, "startUrl", 2_048),
                texts(request, "expectedChecks", 20, 1_000),
                texts(request, "stopConditions", 20, 1_000),
                timebox.intValue(),
                token(request, "idempotencyKey", 160));
    }

    record CreateRequest(
            String objective,
            String startUrl,
            List<String> expectedChecks,
            List<String> stopConditions,
            int timeboxMinutes,
            String idempotencyKey
    ) {
    }

    private static List<String> texts(
            JsonNode request,
            String field,
            int maximumItems,
            int maximumLength
    ) {
        JsonNode array = request.get(field);
        if (array == null || !array.isArray() || array.isEmpty()
                || array.size() > maximumItems) {
            throw new IllegalArgumentException("J4_EXPLORATION_CONTEXT_" + field + "_INVALID");
        }
        List<String> result = new ArrayList<>();
        array.forEach(value -> {
            if (!value.isTextual()) {
                throw new IllegalArgumentException(
                        "J4_EXPLORATION_CONTEXT_" + field + "_INVALID");
            }
            result.add(clean(value.textValue(), field, maximumLength));
        });
        if (new LinkedHashSet<>(result).size() != result.size()) {
            throw new IllegalArgumentException("J4_EXPLORATION_CONTEXT_" + field + "_DUPLICATED");
        }
        return List.copyOf(result);
    }

    private static String text(JsonNode request, String field, int maximumLength) {
        JsonNode value = request.get(field);
        if (value == null || !value.isTextual()) {
            throw new IllegalArgumentException("J4_EXPLORATION_CONTEXT_" + field + "_INVALID");
        }
        return clean(value.textValue(), field, maximumLength);
    }

    private static String token(JsonNode request, String field, int maximumLength) {
        String value = text(request, field, maximumLength);
        if (!value.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,159}")) {
            throw new IllegalArgumentException("J4_EXPLORATION_CONTEXT_" + field + "_INVALID");
        }
        return value;
    }

    private static String clean(String value, String field, int maximumLength) {
        String result = value == null ? "" : value.strip();
        if (result.isEmpty() || result.length() > maximumLength || result.indexOf('\0') >= 0
                || result.chars().anyMatch(character -> Character.isISOControl(character)
                && character != '\n' && character != '\r' && character != '\t')) {
            throw new IllegalArgumentException("J4_EXPLORATION_CONTEXT_" + field + "_INVALID");
        }
        return result;
    }

    private static Set<String> fields(JsonNode node) {
        Set<String> result = new LinkedHashSet<>();
        Iterator<String> names = node.fieldNames();
        names.forEachRemaining(result::add);
        return result;
    }
}
