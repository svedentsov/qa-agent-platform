package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.InputField;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.SchemaReference;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.VersionedSubjectSchema;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityCanonicalizer;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The only P1 validator and canonical serializer for a temporal dataset item.
 * It resolves the registered subject schema exactly, accepts no generic JSON
 * fallback and never infers a Held-out evaluator from item content.
 */
@Service
public final class PushDatasetItemCanonicalizationService {

    private static final Pattern EVALUATOR_CODE = Pattern.compile(
        "[A-Z][A-Z0-9_]{1,119}"
    );
    private static final Pattern FINDING_CODE = Pattern.compile(
        "[A-Z][A-Z0-9_]{0,119}"
    );
    private static final Set<String> DECISIONS = Set.of(
        "PASS", "WARN", "REVIEW", "BLOCK"
    );
    private static final Set<String> ORACLE_FIELDS = Set.of(
        "overallVerdict", "evaluatorExpectations"
    );
    private static final Set<String> EXPECTATION_FIELDS = Set.of(
        "evaluatorCode",
        "expectedDecision",
        "expectedScore",
        "expectedFindingCodes",
        "rationale"
    );
    private static final Set<String> SCORE_FIELDS = Set.of("min", "max");
    private static final int MAX_RATIONALE_CODE_POINTS = 2_000;
    private static final int MAX_FINDING_CODES = 120;

    private final VersionedDatasetSubjectAdapterRegistry subjects;
    private final PushDatasetEvaluatorCodeReadPort evaluators;
    private final ObjectMapper mapper;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;

    public PushDatasetItemCanonicalizationService(
            VersionedDatasetSubjectAdapterRegistry subjects,
            PushDatasetEvaluatorCodeReadPort evaluators,
            ObjectMapper mapper
    ) {
        this.subjects = Objects.requireNonNull(subjects, "subjects");
        this.evaluators = Objects.requireNonNull(evaluators, "evaluators");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.canonicalizer = new PushEvaluatorQualityCanonicalizer(mapper);
    }

    /**
     * Produces canonical PostgreSQL payloads and hashes only for structurally
     * valid content. An unknown evaluator remains a safe validation violation
     * rather than being silently accepted or substituted.
     */
    public Mono<ValidationResult> validateAndCanonicalize(
            ValidationRequest request
    ) {
        Objects.requireNonNull(request, "request");
        return Mono.defer(() -> {
            Candidate candidate;
            try {
                candidate = validateStructure(request);
            } catch (ValidationException failure) {
                return Mono.just(ValidationResult.invalid(failure.violation()));
            }
            if (candidate.evaluatorCode() == null) {
                return Mono.just(ValidationResult.valid(candidate.item()));
            }
            return evaluators.exists(candidate.evaluatorCode())
                .map(known -> Boolean.TRUE.equals(known)
                    ? ValidationResult.valid(candidate.item())
                    : ValidationResult.invalid(new Violation(
                        "PUSH_DATASET_EVALUATOR_CODE_UNKNOWN",
                        "oracle.evaluatorExpectations[0].evaluatorCode"
                    )))
                .switchIfEmpty(Mono.just(ValidationResult.invalid(new Violation(
                    "PUSH_DATASET_EVALUATOR_CATALOG_UNAVAILABLE",
                    "oracle.evaluatorExpectations[0].evaluatorCode"
                ))))
                .onErrorMap(error -> new IllegalStateException(
                    "PUSH_DATASET_EVALUATOR_CATALOG_UNAVAILABLE",
                    error
                ));
        });
    }

    private Candidate validateStructure(ValidationRequest request) {
        VersionedSubjectSchema schema;
        try {
            schema = subjects.require(
                request.subjectType(),
                request.adapterVersion()
            );
        } catch (IllegalArgumentException error) {
            throw invalid(
                "PUSH_DATASET_SUBJECT_SCHEMA_UNSUPPORTED",
                "subjectType"
            );
        }
        requireExactSchemaBundle(schema, request);
        String target = validateTarget(request);

        ObjectNode input = object(request.input(), "input").deepCopy();
        validateInput(input, schema);

        ObjectNode oracle = object(request.oracle(), "oracle").deepCopy();
        String evaluatorCode = validateOracle(oracle, request.purpose(), target);
        return new Candidate(
            new CanonicalItem(
                canonicalNode(input),
                canonicalNode(oracle),
                canonicalizer.sha256(input),
                canonicalizer.sha256(oracle)
            ),
            evaluatorCode
        );
    }

    private static void requireExactSchemaBundle(
            VersionedSubjectSchema schema,
            ValidationRequest request
    ) {
        if (!schema.inputSchema().equals(request.inputSchema())
            || !schema.expectedOutputSchema().equals(
                request.expectedOutputSchema()
            )
            || !schema.oracleSchema().equals(request.oracleSchema())
            || !schema.metricSet().equals(request.metricSet())) {
            throw invalid(
                "PUSH_DATASET_SCHEMA_REFERENCE_MISMATCH",
                "schemaBundle"
            );
        }
    }

    private static String validateTarget(ValidationRequest request) {
        if (request.purpose() == DatasetPurpose.HELD_OUT) {
            return exactEvaluatorCode(
                request.targetEvaluatorCode(),
                "targetEvaluatorCode"
            );
        }
        if (request.targetEvaluatorCode() != null) {
            throw invalid(
                "PUSH_DATASET_NON_GOLDEN_TARGET_FORBIDDEN",
                "targetEvaluatorCode"
            );
        }
        return null;
    }

    private void validateInput(
            ObjectNode input,
            VersionedSubjectSchema schema
    ) {
        Set<String> allowed = new HashSet<>();
        for (InputField field : schema.inputFields()) {
            allowed.add(field.key());
        }
        rejectUnknownFields(input, allowed, "input");
        for (InputField field : schema.inputFields()) {
            JsonNode value = input.get(field.key());
            if (value == null) {
                if (field.required()) {
                    throw invalid(
                        "PUSH_DATASET_INPUT_REQUIRED_FIELD_MISSING",
                        "input." + field.key()
                    );
                }
                continue;
            }
            if (!value.isTextual()) {
                throw invalid(
                    "PUSH_DATASET_INPUT_FIELD_TYPE_INVALID",
                    "input." + field.key()
                );
            }
            String normalized = Normalizer.normalize(
                value.textValue(),
                Normalizer.Form.NFC
            );
            if (normalized.codePointCount(0, normalized.length())
                    > field.maxLength()
                || field.required() && normalized.isBlank()) {
                throw invalid(
                    "PUSH_DATASET_INPUT_FIELD_VALUE_INVALID",
                    "input." + field.key()
                );
            }
        }
    }

    private String validateOracle(
            ObjectNode oracle,
            DatasetPurpose purpose,
            String targetEvaluatorCode
    ) {
        rejectUnknownFields(oracle, ORACLE_FIELDS, "oracle");
        decision(
            oracle.get("overallVerdict"),
            "oracle.overallVerdict"
        );
        ArrayNode expectations = array(
            oracle.get("evaluatorExpectations"),
            "oracle.evaluatorExpectations"
        );
        if (expectations.size() > 1) {
            throw invalid(
                "PUSH_DATASET_ORACLE_EXPECTATION_CARDINALITY_INVALID",
                "oracle.evaluatorExpectations"
            );
        }
        if (purpose == DatasetPurpose.HELD_OUT && expectations.size() != 1) {
            throw invalid(
                "PUSH_DATASET_HELD_OUT_ORACLE_TARGET_REQUIRED",
                "oracle.evaluatorExpectations"
            );
        }
        if (expectations.size() == 0) {
            return null;
        }

        ObjectNode expectation = object(
            expectations.get(0),
            "oracle.evaluatorExpectations[0]"
        );
        rejectUnknownFields(
            expectation,
            EXPECTATION_FIELDS,
            "oracle.evaluatorExpectations[0]"
        );
        String evaluatorCode = exactEvaluatorCode(
            textual(
                expectation.get("evaluatorCode"),
                "oracle.evaluatorExpectations[0].evaluatorCode"
            ),
            "oracle.evaluatorExpectations[0].evaluatorCode"
        );
        if (purpose == DatasetPurpose.HELD_OUT
            && !evaluatorCode.equals(targetEvaluatorCode)) {
            throw invalid(
                "PUSH_DATASET_HELD_OUT_ORACLE_TARGET_MISMATCH",
                "oracle.evaluatorExpectations[0].evaluatorCode"
            );
        }
        decision(
            expectation.get("expectedDecision"),
            "oracle.evaluatorExpectations[0].expectedDecision"
        );
        validateScore(expectation);
        normalizeFindingCodes(expectation);
        validateRationale(expectation);
        return evaluatorCode;
    }

    private void validateScore(ObjectNode expectation) {
        JsonNode score = expectation.get("expectedScore");
        if (score == null || score.isNull()) {
            return;
        }
        ObjectNode bounds = object(
            score,
            "oracle.evaluatorExpectations[0].expectedScore"
        );
        rejectUnknownFields(
            bounds,
            SCORE_FIELDS,
            "oracle.evaluatorExpectations[0].expectedScore"
        );
        BigDecimal minimum = bound(
            bounds.get("min"),
            "oracle.evaluatorExpectations[0].expectedScore.min"
        );
        BigDecimal maximum = bound(
            bounds.get("max"),
            "oracle.evaluatorExpectations[0].expectedScore.max"
        );
        if (minimum == null && maximum == null
            || minimum != null && maximum != null
                && minimum.compareTo(maximum) > 0) {
            throw invalid(
                "PUSH_DATASET_ORACLE_SCORE_RANGE_INVALID",
                "oracle.evaluatorExpectations[0].expectedScore"
            );
        }
    }

    private void normalizeFindingCodes(ObjectNode expectation) {
        ArrayNode codes = array(
            expectation.get("expectedFindingCodes"),
            "oracle.evaluatorExpectations[0].expectedFindingCodes"
        );
        if (codes.size() > MAX_FINDING_CODES) {
            throw invalid(
                "PUSH_DATASET_ORACLE_FINDING_CODES_INVALID",
                "oracle.evaluatorExpectations[0].expectedFindingCodes"
            );
        }
        List<String> normalized = new ArrayList<>();
        Set<String> unique = new HashSet<>();
        for (JsonNode code : codes) {
            String value = textual(
                code,
                "oracle.evaluatorExpectations[0].expectedFindingCodes"
            );
            if (!FINDING_CODE.matcher(value).matches() || !unique.add(value)) {
                throw invalid(
                    "PUSH_DATASET_ORACLE_FINDING_CODES_INVALID",
                    "oracle.evaluatorExpectations[0].expectedFindingCodes"
                );
            }
            normalized.add(value);
        }
        normalized.sort(Comparator.naturalOrder());
        ArrayNode canonicalCodes = mapper.createArrayNode();
        normalized.forEach(canonicalCodes::add);
        expectation.set("expectedFindingCodes", canonicalCodes);
    }

    private static void validateRationale(ObjectNode expectation) {
        JsonNode rationale = expectation.get("rationale");
        if (rationale == null) {
            return;
        }
        String normalized = Normalizer.normalize(
            textual(
                rationale,
                "oracle.evaluatorExpectations[0].rationale"
            ),
            Normalizer.Form.NFC
        );
        if (normalized.isBlank()
            || normalized.codePointCount(0, normalized.length())
                > MAX_RATIONALE_CODE_POINTS) {
            throw invalid(
                "PUSH_DATASET_ORACLE_RATIONALE_INVALID",
                "oracle.evaluatorExpectations[0].rationale"
            );
        }
    }

    private JsonNode canonicalNode(JsonNode value) {
        try {
            return mapper.readTree(canonicalizer.canonicalJson(value));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException(
                "PUSH_DATASET_CANONICAL_JSON_INVALID",
                error
            );
        }
    }

    private static BigDecimal bound(JsonNode value, String field) {
        if (value == null) {
            return null;
        }
        if (!value.isNumber()) {
            throw invalid("PUSH_DATASET_ORACLE_SCORE_RANGE_INVALID", field);
        }
        BigDecimal result = value.decimalValue();
        if (result.compareTo(BigDecimal.ZERO) < 0
            || result.compareTo(BigDecimal.ONE) > 0) {
            throw invalid("PUSH_DATASET_ORACLE_SCORE_RANGE_INVALID", field);
        }
        return result;
    }

    private static void decision(JsonNode value, String field) {
        String decision = textual(value, field);
        if (!DECISIONS.contains(decision)) {
            throw invalid("PUSH_DATASET_ORACLE_DECISION_INVALID", field);
        }
    }

    private static String exactEvaluatorCode(String value, String field) {
        if (value == null || !EVALUATOR_CODE.matcher(value).matches()) {
            throw invalid("PUSH_DATASET_EVALUATOR_CODE_INVALID", field);
        }
        return value;
    }

    private static ObjectNode object(JsonNode value, String field) {
        if (value == null || !value.isObject()) {
            throw invalid("PUSH_DATASET_JSON_OBJECT_REQUIRED", field);
        }
        return (ObjectNode) value;
    }

    private static ArrayNode array(JsonNode value, String field) {
        if (value == null || !value.isArray()) {
            throw invalid("PUSH_DATASET_JSON_ARRAY_REQUIRED", field);
        }
        return (ArrayNode) value;
    }

    private static String textual(JsonNode value, String field) {
        if (value == null || !value.isTextual()) {
            throw invalid("PUSH_DATASET_JSON_TEXT_REQUIRED", field);
        }
        return value.textValue();
    }

    private static void rejectUnknownFields(
            ObjectNode value,
            Set<String> allowed,
            String field
    ) {
        value.fieldNames().forEachRemaining(name -> {
            if (!allowed.contains(name)) {
                throw invalid(
                    "PUSH_DATASET_JSON_UNKNOWN_FIELD",
                    field + "." + name
                );
            }
        });
    }

    private static ValidationException invalid(String code, String field) {
        return new ValidationException(new Violation(code, field));
    }

    public enum DatasetPurpose {
        REGRESSION,
        CALIBRATION,
        HELD_OUT
    }

    public record ValidationRequest(
        DatasetPurpose purpose,
        String targetEvaluatorCode,
        String subjectType,
        int adapterVersion,
        SchemaReference inputSchema,
        SchemaReference expectedOutputSchema,
        SchemaReference oracleSchema,
        SchemaReference metricSet,
        JsonNode input,
        JsonNode oracle
    ) {
        public ValidationRequest {
            Objects.requireNonNull(purpose, "purpose");
            Objects.requireNonNull(subjectType, "subjectType");
            Objects.requireNonNull(inputSchema, "inputSchema");
            Objects.requireNonNull(expectedOutputSchema, "expectedOutputSchema");
            Objects.requireNonNull(oracleSchema, "oracleSchema");
            Objects.requireNonNull(metricSet, "metricSet");
            Objects.requireNonNull(input, "input");
            Objects.requireNonNull(oracle, "oracle");
        }
    }

    public record CanonicalItem(
        JsonNode input,
        JsonNode oracle,
        String inputSha256,
        String oracleSha256
    ) {
        public CanonicalItem {
            Objects.requireNonNull(input, "input");
            Objects.requireNonNull(oracle, "oracle");
            requireHash(inputSha256, "inputSha256");
            requireHash(oracleSha256, "oracleSha256");
        }
    }

    public record Violation(String code, String field) {
        public Violation {
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(field, "field");
        }
    }

    public record ValidationResult(
        CanonicalItem canonicalItem,
        List<Violation> violations
    ) {
        public ValidationResult {
            violations = List.copyOf(Objects.requireNonNull(
                violations,
                "violations"
            ));
            if (canonicalItem == null && violations.isEmpty()
                || canonicalItem != null && !violations.isEmpty()) {
                throw new IllegalArgumentException(
                    "Validation result must be exclusively valid or invalid"
                );
            }
        }

        public boolean valid() {
            return violations.isEmpty();
        }

        private static ValidationResult valid(CanonicalItem item) {
            return new ValidationResult(
                Objects.requireNonNull(item, "item"),
                List.of()
            );
        }

        private static ValidationResult invalid(Violation violation) {
            return new ValidationResult(
                null,
                List.of(Objects.requireNonNull(violation, "violation"))
            );
        }
    }

    private record Candidate(CanonicalItem item, String evaluatorCode) {
    }

    private static final class ValidationException extends RuntimeException {
        private final Violation violation;

        private ValidationException(Violation violation) {
            super(violation.code());
            this.violation = violation;
        }

        private Violation violation() {
            return violation;
        }
    }

    private static void requireHash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " must be SHA-256");
        }
    }
}
