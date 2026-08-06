package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushEvaluatorCatalogQuery;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
        .Applicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
        .RuleAuthorityStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
        .RuleMechanism;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Converts only the documented evaluator query parameters. */
@Component
public final class PushEvaluatorCatalogFilterParser {

    private static final Set<String> ALLOWED = Set.of(
            "q",
            "familyCode",
            "mechanism",
            "authority",
            "applicability",
            "referenceRequired",
            "lifecycle",
            "sort",
            "limit",
            "offset"
    );

    public PushEvaluatorCatalogQuery parse(
            MultiValueMap<String, String> parameters
    ) {
        for (Map.Entry<String, java.util.List<String>> entry
                : parameters.entrySet()) {
            if (!ALLOWED.contains(entry.getKey())
                    || entry.getValue().size() != 1) {
                throw invalid();
            }
        }
        try {
            return new PushEvaluatorCatalogQuery(
                    value(parameters, "q"),
                    value(parameters, "familyCode"),
                    enumValue(
                            RuleMechanism.class,
                            parameters,
                            "mechanism"
                    ),
                    enumValue(
                            RuleAuthorityStatus.class,
                            parameters,
                            "authority"
                    ),
                    enumValue(
                            Applicability.class,
                            parameters,
                            "applicability"
                    ),
                    booleanValue(parameters, "referenceRequired"),
                    enumValue(
                            PushEvaluatorCatalogQuery.LifecycleScope.class,
                            parameters,
                            "lifecycle"
                    ),
                    enumValue(
                            PushEvaluatorCatalogQuery.Sort.class,
                            parameters,
                            "sort"
                    ),
                    integerValue(
                            parameters,
                            "limit",
                            PushEvaluatorCatalogQuery.DEFAULT_LIMIT
                    ),
                    integerValue(parameters, "offset", 0)
            );
        } catch (IllegalArgumentException error) {
            throw invalid();
        }
    }

    private static String value(
            MultiValueMap<String, String> parameters,
            String key
    ) {
        String value = parameters.getFirst(key);
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static <E extends Enum<E>> E enumValue(
            Class<E> type,
            MultiValueMap<String, String> parameters,
            String key
    ) {
        String value = value(parameters, key);
        if (value == null) {
            return null;
        }
        return Enum.valueOf(type, value.toUpperCase(Locale.ROOT));
    }

    private static Boolean booleanValue(
            MultiValueMap<String, String> parameters,
            String key
    ) {
        String value = value(parameters, key);
        if (value == null) {
            return null;
        }
        if ("true".equals(value)) {
            return true;
        }
        if ("false".equals(value)) {
            return false;
        }
        throw invalid();
    }

    private static int integerValue(
            MultiValueMap<String, String> parameters,
            String key,
            int defaultValue
    ) {
        String value = value(parameters, key);
        return value == null ? defaultValue : Integer.parseInt(value);
    }

    private static PushQualityFailure invalid() {
        return new PushQualityFailure(
                PushQualityFailure.FailureKind.BAD_REQUEST,
                "PUSH_EVALUATOR_FILTER_INVALID"
        );
    }
}
