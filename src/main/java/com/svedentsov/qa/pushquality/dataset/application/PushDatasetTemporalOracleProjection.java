package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Oracle;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Explicit projection from the temporal v3 oracle array to the evaluator
 * runner's typed oracle map. The unprojected source JSON remains persisted in
 * the immutable revision item so rationale and every source field stay intact.
 */
public final class PushDatasetTemporalOracleProjection {

    private static final Set<String> ORACLE_FIELDS = Set.of(
        "overallVerdict", "evaluatorExpectations"
    );
    private static final Set<String> EXPECTATION_FIELDS = Set.of(
        "evaluatorCode", "expectedDecision", "expectedScore",
        "expectedFindingCodes", "rationale"
    );
    private static final Set<String> SCORE_FIELDS = Set.of("min", "max");
    private static final Pattern EVALUATOR_CODE = Pattern.compile(
        "[A-Z][A-Z0-9_]{1,119}"
    );

    private final ObjectMapper mapper;

    public PushDatasetTemporalOracleProjection(ObjectMapper mapper) {
        this.mapper = java.util.Objects.requireNonNull(mapper, "mapper");
    }

    public Oracle project(JsonNode source) {
        try {
            return mapper.treeToValue(projectJson(source), Oracle.class);
        } catch (Exception error) {
            throw new IllegalStateException(
                "PUSH_DATASET_TEMPORAL_ORACLE_PROJECTION_INVALID", error
            );
        }
    }

    public ObjectNode projectJson(JsonNode source) {
        if (source == null || !source.isObject()
            || !fields(source).equals(ORACLE_FIELDS)
            || !source.path("overallVerdict").isTextual()) {
            throw invalid();
        }
        JsonNode sourceExpectations = source.get("evaluatorExpectations");
        if (sourceExpectations == null || !sourceExpectations.isArray()
            || sourceExpectations.size() > 1) {
            throw invalid();
        }

        ObjectNode projected = mapper.createObjectNode();
        projected.set(
            "overallVerdict", source.get("overallVerdict").deepCopy()
        );
        ObjectNode expectations = mapper.createObjectNode();
        for (JsonNode expectation : sourceExpectations) {
            if (!expectation.isObject()
                || !EXPECTATION_FIELDS.containsAll(fields(expectation))
                || !fields(expectation).containsAll(Set.of(
                    "evaluatorCode", "expectedDecision", "expectedFindingCodes"
                ))) {
                throw invalid();
            }
            String evaluatorCode = expectation.path("evaluatorCode").asText();
            if (!EVALUATOR_CODE.matcher(evaluatorCode).matches()
                || !expectation.path("expectedDecision").isTextual()) {
                throw invalid();
            }
            JsonNode rationale = expectation.get("rationale");
            if (rationale != null && !rationale.isNull()
                && !rationale.isTextual()) {
                throw invalid();
            }
            JsonNode findingCodes = expectation.get("expectedFindingCodes");
            if (!findingCodes.isArray()) {
                throw invalid();
            }
            for (JsonNode findingCode : findingCodes) {
                if (!findingCode.isTextual()) {
                    throw invalid();
                }
            }

            ObjectNode projectedExpectation = mapper.createObjectNode();
            projectedExpectation.set(
                "decision", expectation.get("expectedDecision").deepCopy()
            );
            JsonNode score = expectation.get("expectedScore");
            if (score != null && !score.isNull()) {
                if (!score.isObject() || !SCORE_FIELDS.containsAll(fields(score))) {
                    throw invalid();
                }
                copyIfPresent(score, "min", projectedExpectation, "minimumScore");
                copyIfPresent(score, "max", projectedExpectation, "maximumScore");
            }
            projectedExpectation.set("findingCodes", findingCodes.deepCopy());
            if (expectations.has(evaluatorCode)) {
                throw invalid();
            }
            expectations.set(evaluatorCode, projectedExpectation);
        }
        projected.set("evaluatorExpectations", expectations);
        return projected;
    }

    private static Set<String> fields(JsonNode object) {
        Set<String> result = new HashSet<>();
        Iterator<String> names = object.fieldNames();
        names.forEachRemaining(result::add);
        return Set.copyOf(result);
    }

    private static void copyIfPresent(
        JsonNode source,
        String sourceField,
        ObjectNode target,
        String targetField
    ) {
        JsonNode value = source.get(sourceField);
        if (value != null && !value.isNull()) {
            if (!value.isNumber()) {
                throw invalid();
            }
            target.set(targetField, value.deepCopy());
        }
    }

    private static IllegalStateException invalid() {
        return new IllegalStateException(
            "PUSH_DATASET_TEMPORAL_ORACLE_PROJECTION_INVALID"
        );
    }
}
