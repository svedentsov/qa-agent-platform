package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.NotApplicableCoverage;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReviewPolicy;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Decodes the one current version of the descriptor's readiness policy.
 *
 * <p>New descriptors intentionally persist empty policy objects. Those objects
 * mean the v1 defaults below; they are not a legacy-read path. Unknown or
 * malformed policy members fail closed before review or readiness decisions.</p>
 */
@Component
public final class PushDatasetReadinessPolicyCodec {

    public static final String REVIEW_POLICY_VERSION =
        "PUSH_DATASET_REVIEW_POLICY_V1";
    public static final String COVERAGE_POLICY_VERSION =
        "PUSH_DATASET_COVERAGE_POLICY_V1";

    private static final Set<String> REVIEW_FIELDS = Set.of(
        "version",
        "dualReview"
    );
    private static final Set<String> COVERAGE_FIELDS = Set.of(
        "version",
        "requiredCoverageSlices",
        "notApplicableCoverage"
    );
    private static final Set<String> NOT_APPLICABLE_FIELDS = Set.of(
        "reasonCode",
        "acceptedBy",
        "acceptedAt"
    );

    public PolicyBundle decode(
        ObjectNode reviewPolicy,
        ObjectNode coveragePolicy
    ) {
        try {
            ObjectNode review = Objects.requireNonNull(
                reviewPolicy,
                "reviewPolicy"
            );
            ObjectNode coverage = Objects.requireNonNull(
                coveragePolicy,
                "coveragePolicy"
            );
            requireOnly(review, REVIEW_FIELDS);
            requireOnly(coverage, COVERAGE_FIELDS);

            String reviewVersion = version(
                review,
                REVIEW_POLICY_VERSION,
                "version"
            );
            if (!REVIEW_POLICY_VERSION.equals(reviewVersion)) {
                throw invalid();
            }
            String coverageVersion = version(
                coverage,
                COVERAGE_POLICY_VERSION,
                "version"
            );
            if (!COVERAGE_POLICY_VERSION.equals(coverageVersion)) {
                throw invalid();
            }

            Set<String> requiredSlices = codeArray(
                coverage.get("requiredCoverageSlices")
            );
            Map<String, NotApplicableCoverage> notApplicable =
                notApplicableCoverage(
                    coverage.get("notApplicableCoverage"),
                    requiredSlices
                );
            return new PolicyBundle(
                new ReviewPolicy(
                    optionalBoolean(review.get("dualReview")),
                    requiredSlices,
                    notApplicable
                ),
                reviewVersion,
                coverageVersion
            );
        } catch (IllegalArgumentException failure) {
            if ("PUSH_DATASET_READINESS_POLICY_INVALID".equals(
                failure.getMessage()
            )) {
                throw failure;
            }
            throw invalid(failure);
        }
    }

    private static String version(
        ObjectNode source,
        String defaultValue,
        String field
    ) {
        JsonNode value = source.get(field);
        if (value == null) {
            return defaultValue;
        }
        if (!value.isTextual() || !value.textValue().matches(
            "[A-Z][A-Z0-9_]{0,119}"
        )) {
            throw invalid();
        }
        return value.textValue();
    }

    private static boolean optionalBoolean(JsonNode value) {
        if (value == null) {
            return false;
        }
        if (!value.isBoolean()) {
            throw invalid();
        }
        return value.booleanValue();
    }

    private static Set<String> codeArray(JsonNode value) {
        if (value == null) {
            return Set.of();
        }
        if (!value.isArray()) {
            throw invalid();
        }
        Set<String> result = new LinkedHashSet<>();
        for (JsonNode entry : (ArrayNode) value) {
            String code = code(entry);
            if (!result.add(code)) {
                throw invalid();
            }
        }
        return Set.copyOf(result);
    }

    private static Map<String, NotApplicableCoverage> notApplicableCoverage(
        JsonNode value,
        Set<String> requiredSlices
    ) {
        if (value == null) {
            return Map.of();
        }
        if (!value.isObject()) {
            throw invalid();
        }
        Map<String, NotApplicableCoverage> result = new LinkedHashMap<>();
        ObjectNode entries = (ObjectNode) value;
        entries.fields().forEachRemaining(entry -> {
            String sliceId = code(entry.getKey());
            if (!requiredSlices.contains(sliceId)
                || !entry.getValue().isObject()) {
                throw invalid();
            }
            ObjectNode exception = (ObjectNode) entry.getValue();
            requireOnly(exception, NOT_APPLICABLE_FIELDS);
            String reasonCode = code(exception.get("reasonCode"));
            String acceptedBy = actor(exception.get("acceptedBy"));
            Instant acceptedAt = timestamp(exception.get("acceptedAt"));
            result.put(
                sliceId,
                new NotApplicableCoverage(
                    sliceId,
                    reasonCode,
                    acceptedBy,
                    acceptedAt
                )
            );
        });
        return Map.copyOf(result);
    }

    private static void requireOnly(
        ObjectNode source,
        Set<String> allowed
    ) {
        source.fieldNames().forEachRemaining(field -> {
            if (!allowed.contains(field)) {
                throw invalid();
            }
        });
    }

    private static String code(JsonNode value) {
        if (value == null || !value.isTextual()) {
            throw invalid();
        }
        return code(value.textValue());
    }

    private static String code(String value) {
        if (value == null || !value.matches("[A-Z][A-Z0-9_]{0,119}")) {
            throw invalid();
        }
        return value;
    }

    private static String actor(JsonNode value) {
        if (value == null || !value.isTextual()
            || value.textValue().isBlank()
            || value.textValue().length() > 255) {
            throw invalid();
        }
        return value.textValue();
    }

    private static Instant timestamp(JsonNode value) {
        if (value == null || !value.isTextual()) {
            throw invalid();
        }
        try {
            return Instant.parse(value.textValue());
        } catch (DateTimeParseException failure) {
            throw invalid(failure);
        }
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException(
            "PUSH_DATASET_READINESS_POLICY_INVALID"
        );
    }

    private static IllegalArgumentException invalid(Throwable cause) {
        return new IllegalArgumentException(
            "PUSH_DATASET_READINESS_POLICY_INVALID",
            cause
        );
    }

    public record PolicyBundle(
        ReviewPolicy reviewPolicy,
        String reviewPolicyVersion,
        String coveragePolicyVersion
    ) {
        public PolicyBundle {
            Objects.requireNonNull(reviewPolicy, "reviewPolicy");
            Objects.requireNonNull(reviewPolicyVersion, "reviewPolicyVersion");
            Objects.requireNonNull(
                coveragePolicyVersion,
                "coveragePolicyVersion"
            );
        }
    }
}
