package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;

/** Strict request parsing keeps scope, actor, repository and evidence server-owned. */
final class QaAssistantChangeSetCaptureApiDtos {

    private static final Set<String> CREATE_FIELDS = Set.of(
            "baseRef", "headRef", "idempotencyKey");

    private QaAssistantChangeSetCaptureApiDtos() {
    }

    static CreateRequest create(JsonNode root) {
        if (root == null || !root.isObject() || !fields(root).equals(CREATE_FIELDS)) {
            throw new IllegalArgumentException("QA_ASSISTANT_CHANGE_SET_CAPTURE_REQUEST_INVALID");
        }
        return new CreateRequest(
                text(root, "baseRef"),
                text(root, "headRef"),
                text(root, "idempotencyKey"));
    }

    record CreateRequest(String baseRef, String headRef, String idempotencyKey) {
    }

    private static Set<String> fields(JsonNode node) {
        Set<String> result = new LinkedHashSet<>();
        Iterator<String> names = node.fieldNames();
        names.forEachRemaining(result::add);
        return result;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.textValue().isBlank()) {
            throw new IllegalArgumentException(
                    "QA_ASSISTANT_CHANGE_SET_CAPTURE_FIELD_INVALID:" + field);
        }
        return value.textValue();
    }
}
