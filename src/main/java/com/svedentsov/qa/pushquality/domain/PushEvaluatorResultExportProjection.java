package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.List;

/** Fail-closed public projection of persisted evaluator result envelopes. */
final class PushEvaluatorResultExportProjection {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_RESULTS = 1_000;
    private static final List<String> TEXT_FIELDS = List.of(
            "evaluatorCode",
            "evaluatorVersionId",
            "definitionDigest",
            "familyCode",
            "taskType",
            "status",
            "resultSchemaVersion",
            "outcomeCode",
            "safeSummaryCode",
            "decisionAuthority"
    );
    private static final List<String> NUMBER_FIELDS = List.of(
            "evaluatorVersion",
            "score",
            "scoreContribution",
            "penaltyContribution"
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

    private static ObjectNode project(JsonNode source) {
        if (!source.isObject()) {
            throw new IllegalArgumentException(
                    "Evaluator export result must be an object"
            );
        }
        ObjectNode target = JSON.createObjectNode();
        copy(source, target, TEXT_FIELDS, ScalarType.TEXT);
        copy(source, target, NUMBER_FIELDS, ScalarType.NUMBER);
        copy(source, target, List.of("applicable"), ScalarType.BOOLEAN);
        return target;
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
