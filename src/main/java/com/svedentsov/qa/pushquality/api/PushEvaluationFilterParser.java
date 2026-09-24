package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.domain.PushMetricContracts.PushEvaluationFilter;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Strict HTTP adapter for the shared dashboard/rows/export typed filter.
 */
@Component
public final class PushEvaluationFilterParser {

    private static final Set<String> FILTER_PARAMETERS = Set.of(
        "systemVerdict",
        "effectiveVerdict",
        "severity",
        "ruleCode",
        "claimType",
        "clusterId",
        "minimumScore",
        "maximumScore",
        "language",
        "duplicate",
        "outlier",
        "semanticState",
        "reviewState"
    );

    public PushEvaluationFilter parse(
        MultiValueMap<String, String> parameters,
        Set<String> allowedNonFilterParameters
    ) {
        MultiValueMap<String, String> source =
            parameters == null
                ? new org.springframework.util.LinkedMultiValueMap<>()
                : parameters;
        for (String parameter : source.keySet()) {
            if (!FILTER_PARAMETERS.contains(parameter)
                && !allowedNonFilterParameters.contains(parameter)) {
                throw badRequest(
                    "UNKNOWN_FILTER_PARAMETER:" + parameter
                );
            }
        }
        try {
            return new PushEvaluationFilter(
                strings(source, "systemVerdict"),
                strings(source, "effectiveVerdict"),
                strings(source, "severity"),
                strings(source, "ruleCode"),
                strings(source, "claimType"),
                uuids(source, "clusterId"),
                decimal(source, "minimumScore"),
                decimal(source, "maximumScore"),
                strings(source, "language"),
                bool(source, "duplicate"),
                bool(source, "outlier"),
                strings(source, "semanticState"),
                strings(source, "reviewState")
            );
        } catch (ResponseStatusException error) {
            throw error;
        } catch (IllegalArgumentException error) {
            throw badRequest(error.getMessage());
        }
    }

    /**
     * Reads the rows-only evaluator attribution predicate. It intentionally
     * stays outside {@link PushEvaluationFilter}: dashboard and export
     * snapshots do not have evaluator attribution semantics.
     */
    public String optionalEvaluatorCode(
        MultiValueMap<String, String> parameters
    ) {
        MultiValueMap<String, String> source =
            parameters == null
                ? new org.springframework.util.LinkedMultiValueMap<>()
                : parameters;
        List<String> values = strings(source, "evaluatorCode");
        if (values.isEmpty()) {
            return null;
        }
        if (values.size() != 1) {
            throw badRequest("MULTIPLE_FILTER_VALUES:evaluatorCode");
        }
        String value = values.getFirst();
        if (!value.matches("[A-Z][A-Z0-9_]{0,119}")) {
            throw badRequest("INVALID_FILTER_VALUE:evaluatorCode");
        }
        return value;
    }

    private static List<String> strings(
        MultiValueMap<String, String> parameters,
        String name
    ) {
        if (!parameters.containsKey(name)) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        for (String raw : parameters.getOrDefault(name, List.of())) {
            if (raw == null || raw.isBlank()) {
                throw badRequest("EMPTY_FILTER_VALUE:" + name);
            }
            for (String value : raw.split(",", -1)) {
                if (value.isBlank()) {
                    throw badRequest("EMPTY_FILTER_VALUE:" + name);
                }
                values.add(value.trim());
            }
        }
        if (values.isEmpty()) {
            throw badRequest("EMPTY_FILTER_VALUE:" + name);
        }
        return List.copyOf(values);
    }

    private static List<UUID> uuids(
        MultiValueMap<String, String> parameters,
        String name
    ) {
        List<String> values = strings(parameters, name);
        try {
            return values.stream().map(UUID::fromString).toList();
        } catch (IllegalArgumentException error) {
            throw badRequest("INVALID_FILTER_VALUE:" + name);
        }
    }

    private static BigDecimal decimal(
        MultiValueMap<String, String> parameters,
        String name
    ) {
        List<String> values = strings(parameters, name);
        if (values.isEmpty()) {
            return null;
        }
        if (values.size() != 1) {
            throw badRequest("MULTIPLE_FILTER_VALUES:" + name);
        }
        try {
            return new BigDecimal(values.getFirst());
        } catch (NumberFormatException error) {
            throw badRequest("INVALID_FILTER_VALUE:" + name);
        }
    }

    private static Boolean bool(
        MultiValueMap<String, String> parameters,
        String name
    ) {
        List<String> values = strings(parameters, name);
        if (values.isEmpty()) {
            return null;
        }
        if (values.size() != 1
            || (!"true".equalsIgnoreCase(values.getFirst())
            && !"false".equalsIgnoreCase(values.getFirst()))) {
            throw badRequest("INVALID_FILTER_VALUE:" + name);
        }
        return Boolean.valueOf(values.getFirst());
    }

    private static ResponseStatusException badRequest(String reason) {
        return new ResponseStatusException(
            HttpStatus.BAD_REQUEST,
            reason == null ? "INVALID_PUSH_FILTER" : reason
        );
    }
}
