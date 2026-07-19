package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J1RequirementContextContracts.ManualCriterion;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J1RequirementContextContracts.ManualRequirementDraft;

/** Принимает только понятные пользовательские поля; область, пользователь и доказательства серверные. */
final class J1RequirementContextApiDtos {

    private static final Set<String> CREATE_FIELDS = Set.of("source", "idempotencyKey");
    private static final Set<String> APPROVED_FIELDS = Set.of("kind", "requirementId");
    private static final Set<String> MANUAL_FIELDS = Set.of(
            "kind", "title", "statement", "acceptanceCriteria",
            "businessRules", "openQuestions", "sourceReferences");
    private static final Set<String> CRITERION_FIELDS = Set.of("statement", "verifiable");
    private static final Pattern IDEMPOTENCY_KEY =
            Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._:/-]{0,159}$");

    private J1RequirementContextApiDtos() {
    }

    static CreateRequest create(JsonNode root) {
        requireObject(root, CREATE_FIELDS, "J1_REQUIREMENT_CAPTURE_REQUEST_INVALID");
        JsonNode source = root.get("source");
        if (source == null || !source.isObject()) {
            throw invalid("J1_REQUIREMENT_SOURCE_INVALID");
        }
        String kind = text(source, "kind", 40);
        SourceInput input = switch (kind) {
            case "APPROVED_REQUIREMENT" -> approved(source);
            case "MANUAL_INPUT" -> manual(source);
            default -> throw invalid("J1_REQUIREMENT_SOURCE_KIND_INVALID");
        };
        String idempotencyKey = text(root, "idempotencyKey", 160);
        if (!IDEMPOTENCY_KEY.matcher(idempotencyKey).matches()) {
            throw invalid("J1_REQUIREMENT_IDEMPOTENCY_KEY_INVALID");
        }
        return new CreateRequest(input, idempotencyKey);
    }

    private static ApprovedSource approved(JsonNode source) {
        requireObject(source, APPROVED_FIELDS, "J1_APPROVED_REQUIREMENT_SOURCE_INVALID");
        try {
            return new ApprovedSource(UUID.fromString(text(source, "requirementId", 36)));
        } catch (IllegalArgumentException error) {
            throw invalid("J1_APPROVED_REQUIREMENT_ID_INVALID", error);
        }
    }

    private static ManualSource manual(JsonNode source) {
        requireObject(source, MANUAL_FIELDS, "J1_MANUAL_REQUIREMENT_SOURCE_INVALID");
        List<ManualCriterion> criteria = criteria(source.get("acceptanceCriteria"));
        ManualRequirementDraft draft = new ManualRequirementDraft(
                text(source, "title", 500),
                text(source, "statement", 20_000),
                criteria,
                textArray(source, "businessRules", 256, 4_000),
                textArray(source, "openQuestions", 128, 4_000),
                textArray(source, "sourceReferences", 256, 1_000));
        return new ManualSource(draft);
    }

    private static List<ManualCriterion> criteria(JsonNode node) {
        if (node == null || !node.isArray() || node.size() > 256) {
            throw invalid("J1_MANUAL_ACCEPTANCE_CRITERIA_INVALID");
        }
        List<ManualCriterion> result = new ArrayList<>();
        Set<String> statements = new LinkedHashSet<>();
        for (JsonNode value : node) {
            requireObject(value, CRITERION_FIELDS, "J1_MANUAL_ACCEPTANCE_CRITERION_INVALID");
            String statement = text(value, "statement", 4_000);
            JsonNode verifiable = value.get("verifiable");
            if (verifiable == null || !verifiable.isBoolean()) {
                throw invalid("J1_MANUAL_ACCEPTANCE_CRITERION_INVALID");
            }
            if (!statements.add(statement)) {
                throw invalid("J1_MANUAL_ACCEPTANCE_CRITERION_DUPLICATED");
            }
            result.add(new ManualCriterion(statement, verifiable.booleanValue()));
        }
        return List.copyOf(result);
    }

    private static List<String> textArray(
            JsonNode parent,
            String field,
            int maximumItems,
            int maximumLength
    ) {
        JsonNode node = parent.get(field);
        if (node == null || !node.isArray() || node.size() > maximumItems) {
            throw invalid("J1_MANUAL_" + field.toUpperCase(java.util.Locale.ROOT) + "_INVALID");
        }
        List<String> result = new ArrayList<>();
        Set<String> unique = new LinkedHashSet<>();
        for (JsonNode value : node) {
            if (!value.isTextual()) {
                throw invalid("J1_MANUAL_" + field.toUpperCase(java.util.Locale.ROOT) + "_INVALID");
            }
            String normalized = value.textValue().trim();
            if (normalized.isEmpty() || normalized.length() > maximumLength || !unique.add(normalized)) {
                throw invalid("J1_MANUAL_" + field.toUpperCase(java.util.Locale.ROOT) + "_INVALID");
            }
            result.add(normalized);
        }
        return List.copyOf(result);
    }

    private static void requireObject(JsonNode node, Set<String> expected, String code) {
        if (node == null || !node.isObject() || !fields(node).equals(expected)) {
            throw invalid(code);
        }
    }

    private static Set<String> fields(JsonNode node) {
        Set<String> result = new LinkedHashSet<>();
        Iterator<String> names = node.fieldNames();
        names.forEachRemaining(result::add);
        return result;
    }

    private static String text(JsonNode node, String field, int maximum) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual()) {
            throw invalid("J1_REQUIREMENT_FIELD_INVALID:" + field);
        }
        String result = value.textValue().trim();
        if (result.isEmpty() || result.length() > maximum) {
            throw invalid("J1_REQUIREMENT_FIELD_INVALID:" + field);
        }
        return result;
    }

    private static IllegalArgumentException invalid(String code) {
        return new IllegalArgumentException(code);
    }

    private static IllegalArgumentException invalid(String code, Throwable cause) {
        return new IllegalArgumentException(code, cause);
    }

    record CreateRequest(SourceInput source, String idempotencyKey) {
    }

    sealed interface SourceInput permits ApprovedSource, ManualSource {
    }

    record ApprovedSource(UUID requirementId) implements SourceInput {
    }

    record ManualSource(ManualRequirementDraft draft) implements SourceInput {
    }
}
