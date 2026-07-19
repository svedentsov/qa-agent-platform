package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;

final class J3RunContextApiDtos {

    private static final Set<String> CREATE_FIELDS = Set.of("runRef", "idempotencyKey");

    private J3RunContextApiDtos() {
    }

    static CreateRequest create(JsonNode root) {
        if (root == null || !root.isObject() || !fields(root).equals(CREATE_FIELDS)) {
            throw new IllegalArgumentException("J3_RUN_CONTEXT_REQUEST_SHAPE_INVALID");
        }
        return new CreateRequest(token(root, "runRef", 256),
                token(root, "idempotencyKey", 160));
    }

    record CreateRequest(String runRef, String idempotencyKey) {
    }

    private static String token(JsonNode root, String field, int maximum) {
        JsonNode value = root.get(field);
        String result = value != null && value.isTextual() ? value.textValue().strip() : "";
        if (result.isEmpty() || result.length() > maximum
                || !result.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,255}")) {
            throw new IllegalArgumentException("J3_RUN_CONTEXT_FIELD_INVALID:" + field);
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
