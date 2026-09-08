package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.List;

/**
 * Fail-closed public projection of persisted evaluator result envelopes.
 */
public final class PushEvaluatorResultExportProjection {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_RESULTS = 1_000;
    private static final int MAX_EVIDENCE = 4;
    private static final int MAX_REASON_LENGTH = 1_000;
    private static final int MAX_QUOTE_LENGTH = 1_024;
    private static final List<String> TEXT_FIELDS = List.of(
        "evaluatorCode",
        "evaluatorName",
        "evaluatorDescription",
        "evaluatorVersionId",
        "definitionDigest",
        "familyCode",
        "taskType",
        "status",
        "resultSchemaVersion",
        "outcomeCode",
        "safeSummaryCode",
        "decisionAuthority",
        "reason",
        "scoreScaleVersion",
        "applicability",
        "executionStatus",
        "scoreGroupId"
    );
    private static final List<String> NUMBER_FIELDS = List.of(
        "evaluatorVersion",
        "score",
        "scoreContribution",
        "penaltyContribution",
        "rawScore",
        "configuredFormulaWeight",
        "effectiveFormulaWeight",
        "weightedFormulaContribution"
    );

    private PushEvaluatorResultExportProjection() {
    }

    static String safeJson(String rawResults) {
        if (rawResults == null) {
            return null;
        }
        try {
            JsonNode source = JSON.readTree(rawResults);
            if (source == null || !source.isArray()
                || source.size() > MAX_RESULTS) {
                throw new IllegalArgumentException(
                    "Evaluator export results must be a bounded array"
                );
            }
            ArrayNode projection = JSON.createArrayNode();
            for (JsonNode result : source) {
                projection.add(project(result));
            }
            return JSON.writeValueAsString(projection);
        } catch (IllegalArgumentException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalArgumentException(
                "Evaluator export results are invalid",
                exception
            );
        }
    }

    /** Reusable allowlist for public normalized results, never raw trace data. */
    public static ObjectNode project(JsonNode source) {
        if (!source.isObject()) {
            throw new IllegalArgumentException(
                "Evaluator export result must be an object"
            );
        }
        ObjectNode target = JSON.createObjectNode();
        copy(source, target, TEXT_FIELDS, ScalarType.TEXT);
        copy(source, target, NUMBER_FIELDS, ScalarType.NUMBER);
        copy(source, target, List.of("applicable"), ScalarType.BOOLEAN);
        validateBoundedText(target, "reason", MAX_REASON_LENGTH);
        validateBoundedText(target, "evaluatorName", 200);
        validateBoundedText(target, "evaluatorDescription", 2_000);
        projectEvidence(source, target);
        return target;
    }

    private static void projectEvidence(JsonNode source, ObjectNode target) {
        JsonNode evidence = source.get("evidence");
        if (evidence == null) {
            return;
        }
        if (evidence.isNull()) {
            target.set("evidence", evidence.deepCopy());
            return;
        }
        if (!evidence.isArray() || evidence.size() > MAX_EVIDENCE) {
            throw new IllegalArgumentException(
                "Evaluator export evidence must be a bounded array"
            );
        }
        ArrayNode safe = JSON.createArrayNode();
        for (JsonNode item : evidence) {
            if (!item.isObject()) {
                throw new IllegalArgumentException(
                    "Evaluator export evidence must be an object"
                );
            }
            ObjectNode projected = JSON.createObjectNode();
            copy(
                item,
                projected,
                List.of("field", "quote"),
                ScalarType.TEXT
            );
            copy(
                item,
                projected,
                List.of("occurrence"),
                ScalarType.NUMBER
            );
            validateBoundedText(projected, "field", 32);
            validateBoundedText(projected, "quote", MAX_QUOTE_LENGTH);
            safe.add(projected);
        }
        target.set("evidence", safe);
    }

    private static void validateBoundedText(
        ObjectNode node,
        String field,
        int maximumLength
    ) {
        JsonNode value = node.get(field);
        if (value != null && !value.isNull()
            && (value.textValue().isBlank()
                || value.textValue().codePointCount(
                    0,
                    value.textValue().length()
                ) > maximumLength)) {
            throw new IllegalArgumentException(
                "Evaluator export field exceeds its bound: " + field
            );
        }
    }

    private static void copy(
        JsonNode source,
        ObjectNode target,
        List<String> names,
        ScalarType expectedType
    ) {
        for (String name : names) {
            JsonNode value = source.get(name);
            if (value == null) {
                continue;
            }
            if (!value.isNull() && !expectedType.matches(value)) {
                throw new IllegalArgumentException(
                    "Evaluator export field has invalid type: " + name
                );
            }
            target.set(name, value.deepCopy());
        }
    }

    private enum ScalarType {
        TEXT {
            @Override
            boolean matches(JsonNode value) {
                return value.isTextual();
            }
        },
        NUMBER {
            @Override
            boolean matches(JsonNode value) {
                return value.isNumber();
            }
        },
        BOOLEAN {
            @Override
            boolean matches(JsonNode value) {
                return value.isBoolean();
            }
        };

        abstract boolean matches(JsonNode value);
    }
}
