package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.FieldType;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J6TestDataContextContracts.FieldDefinition;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.TestDataStrategy;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Строгая граница: строки, SQL, адреса и реквизиты доступа API не принимает. */
final class J6TestDataContextApiDtos {

    private static final Set<String> CREATE_FIELDS = Set.of(
            "purpose", "strategy", "requestedRows", "retentionHours",
            "fields", "testId", "idempotencyKey");
    private static final Set<String> FIELD_FIELDS = Set.of(
            "name", "type", "required", "sensitive");

    private J6TestDataContextApiDtos() {
    }

    static CreateRequest create(JsonNode request) {
        if (request == null || !request.isObject() || !fields(request).equals(CREATE_FIELDS)) {
            throw new IllegalArgumentException("J6_CONTEXT_REQUEST_SHAPE_INVALID");
        }
        JsonNode requestedRows = integral(request, "requestedRows");
        JsonNode retentionHours = integral(request, "retentionHours");
        List<FieldDefinition> definitions = definitions(request.get("fields"));
        TestDataStrategy strategy;
        try {
            strategy = TestDataStrategy.valueOf(text(request, "strategy", 32));
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("J6_CONTEXT_STRATEGY_INVALID", error);
        }
        if (strategy != TestDataStrategy.SYNTHETIC) {
            throw new IllegalArgumentException("J6_REAL_DATA_STRATEGY_UNAVAILABLE");
        }
        return new CreateRequest(
                J6TestDataContextContracts.safePurpose(text(request, "purpose", 2_000)),
                strategy,
                requestedRows.intValue(),
                retentionHours.intValue(),
                definitions,
                token(request, "testId", 200),
                token(request, "idempotencyKey", 160));
    }

    record CreateRequest(
            String purpose,
            TestDataStrategy strategy,
            int requestedRows,
            int retentionHours,
            List<FieldDefinition> fields,
            String testId,
            String idempotencyKey
    ) {
    }

    private static List<FieldDefinition> definitions(JsonNode array) {
        if (array == null || !array.isArray() || array.isEmpty() || array.size() > 64) {
            throw new IllegalArgumentException("J6_CONTEXT_FIELDS_INVALID");
        }
        List<FieldDefinition> result = new ArrayList<>();
        array.forEach(value -> {
            if (!value.isObject() || !fields(value).equals(FIELD_FIELDS)
                    || !value.path("required").isBoolean()
                    || !value.path("sensitive").isBoolean()) {
                throw new IllegalArgumentException("J6_CONTEXT_FIELD_SHAPE_INVALID");
            }
            FieldType type;
            try {
                type = FieldType.valueOf(text(value, "type", 32));
            } catch (IllegalArgumentException error) {
                throw new IllegalArgumentException("J6_CONTEXT_FIELD_TYPE_INVALID", error);
            }
            result.add(new FieldDefinition(
                    text(value, "name", 128), type,
                    value.path("required").booleanValue(),
                    value.path("sensitive").booleanValue()));
        });
        if (result.stream().map(FieldDefinition::name).distinct().count() != result.size()) {
            throw new IllegalArgumentException("J6_CONTEXT_FIELD_DUPLICATED");
        }
        return List.copyOf(result);
    }

    private static JsonNode integral(JsonNode request, String field) {
        JsonNode value = request.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()) {
            throw new IllegalArgumentException("J6_CONTEXT_" + field + "_INVALID");
        }
        return value;
    }

    private static String token(JsonNode request, String field, int maximumLength) {
        String value = text(request, field, maximumLength);
        if (!value.matches("[A-Za-z0-9][A-Za-z0-9._:/-]{0,199}")) {
            throw new IllegalArgumentException("J6_CONTEXT_" + field + "_INVALID");
        }
        return value;
    }

    private static String text(JsonNode request, String field, int maximumLength) {
        JsonNode value = request.get(field);
        if (value == null || !value.isTextual()) {
            throw new IllegalArgumentException("J6_CONTEXT_" + field + "_INVALID");
        }
        String result = value.textValue().strip();
        if (result.isEmpty() || result.length() > maximumLength || result.indexOf('\0') >= 0
                || result.chars().anyMatch(character -> Character.isISOControl(character)
                && character != '\n' && character != '\r' && character != '\t')) {
            throw new IllegalArgumentException("J6_CONTEXT_" + field + "_INVALID");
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
