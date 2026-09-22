package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Decision;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.LabelStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.CursorPage;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.LifecycleStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.OffsetPage;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.Pagination;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.Selection;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.SelectionMode;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.SortDirection;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.SortField;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.SourceType;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Parses untrusted HTTP-style parameters into the sole bounded query contract.
 * It deliberately does not trust project or dataset coordinates from query
 * parameters; callers provide those only from the scoped route.
 */
public final class PushDatasetItemsQueryParser {

    private static final Set<String> ALLOWED = Set.of(
        "revision",
        "search",
        "lifecycleStatuses",
        "labelStatuses",
        "expectedVerdicts",
        "evaluatorCodes",
        "slices",
        "sourceTypes",
        "updatedFrom",
        "updatedTo",
        "sortField",
        "sortDirection",
        "cursor",
        "page",
        "pageSize",
        "selectionMode",
        "includedIds",
        "excludedIds"
    );

    public PushDatasetItemsQuery parse(
        UUID projectId,
        UUID datasetId,
        Map<String, ? extends List<String>> parameters
    ) {
        Map<String, ? extends List<String>> safe = parameters == null
            ? Map.of()
            : parameters;
        safe.keySet().forEach(key -> {
            if (key == null || !ALLOWED.contains(key)) {
                throw invalid("PUSH_DATASET_QUERY_PARAMETER_UNSUPPORTED");
            }
        });

        Long revision = positiveLong(
            scalar(safe, "revision"),
            "PUSH_DATASET_QUERY_REVISION_INVALID"
        );
        String rawPage = scalar(safe, "page");
        String cursor = scalar(safe, "cursor");
        if (rawPage != null && cursor != null) {
            throw invalid("PUSH_DATASET_QUERY_PAGINATION_MODE_INVALID");
        }
        int pageSize = optionalInt(
            scalar(safe, "pageSize"),
            PushDatasetItemsQuery.DEFAULT_PAGE_SIZE,
            "PUSH_DATASET_QUERY_PAGE_SIZE_INVALID"
        );
        Pagination pagination = cursor == null
            ? new OffsetPage(
                optionalInt(
                    rawPage,
                    0,
                    "PUSH_DATASET_QUERY_PAGE_INVALID"
                ),
                pageSize
            )
            : new CursorPage(cursor, pageSize);

        return new PushDatasetItemsQuery(
            projectId,
            datasetId,
            revision,
            scalar(safe, "search"),
            enumSet(
                values(safe, "lifecycleStatuses"),
                LifecycleStatus.class,
                "PUSH_DATASET_QUERY_LIFECYCLE_FILTER_INVALID"
            ),
            enumSet(
                values(safe, "labelStatuses"),
                LabelStatus.class,
                "PUSH_DATASET_QUERY_LABEL_FILTER_INVALID"
            ),
            enumSet(
                values(safe, "expectedVerdicts"),
                Decision.class,
                "PUSH_DATASET_QUERY_VERDICT_FILTER_INVALID"
            ),
            new LinkedHashSet<>(values(safe, "evaluatorCodes")),
            new LinkedHashSet<>(values(safe, "slices")),
            enumSet(
                values(safe, "sourceTypes"),
                SourceType.class,
                "PUSH_DATASET_QUERY_SOURCE_FILTER_INVALID"
            ),
            instant(
                scalar(safe, "updatedFrom"),
                "PUSH_DATASET_QUERY_UPDATED_FROM_INVALID"
            ),
            instant(
                scalar(safe, "updatedTo"),
                "PUSH_DATASET_QUERY_UPDATED_TO_INVALID"
            ),
            enumValue(
                scalar(safe, "sortField"),
                SortField.class,
                "PUSH_DATASET_QUERY_SORT_FIELD_INVALID"
            ),
            enumValue(
                scalar(safe, "sortDirection"),
                SortDirection.class,
                "PUSH_DATASET_QUERY_SORT_DIRECTION_INVALID"
            ),
            pagination,
            selection(safe)
        );
    }

    private static Selection selection(
        Map<String, ? extends List<String>> parameters
    ) {
        Set<UUID> included = uuidSet(
            values(parameters, "includedIds"),
            "PUSH_DATASET_QUERY_INCLUDED_IDS_INVALID"
        );
        Set<UUID> excluded = uuidSet(
            values(parameters, "excludedIds"),
            "PUSH_DATASET_QUERY_EXCLUDED_IDS_INVALID"
        );
        String rawMode = scalar(parameters, "selectionMode");
        if (rawMode == null && (!included.isEmpty() || !excluded.isEmpty())) {
            throw invalid("PUSH_DATASET_QUERY_SELECTION_MODE_REQUIRED");
        }
        SelectionMode mode = rawMode == null
            ? SelectionMode.MATCHING
            : requiredEnum(
                rawMode,
                SelectionMode.class,
                "PUSH_DATASET_QUERY_SELECTION_MODE_INVALID"
            );
        return new Selection(mode, included, excluded);
    }

    private static Set<UUID> uuidSet(
        List<String> values,
        String failureCode
    ) {
        if (values.size() > PushDatasetItemsQuery.MAX_SELECTION_IDS) {
            throw invalid(failureCode);
        }
        Set<UUID> result = new LinkedHashSet<>();
        for (String value : values) {
            try {
                result.add(UUID.fromString(value));
            } catch (IllegalArgumentException error) {
                throw invalid(failureCode);
            }
        }
        return result;
    }

    private static <E extends Enum<E>> Set<E> enumSet(
        List<String> values,
        Class<E> type,
        String failureCode
    ) {
        if (values.size() > PushDatasetItemsQuery.MAX_FILTER_VALUES) {
            throw invalid(failureCode);
        }
        EnumSet<E> result = EnumSet.noneOf(type);
        for (String value : values) {
            result.add(requiredEnum(value, type, failureCode));
        }
        return result;
    }

    private static <E extends Enum<E>> E enumValue(
        String value,
        Class<E> type,
        String failureCode
    ) {
        return value == null ? null : requiredEnum(value, type, failureCode);
    }

    private static <E extends Enum<E>> E requiredEnum(
        String value,
        Class<E> type,
        String failureCode
    ) {
        try {
            return Enum.valueOf(type, value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException | NullPointerException error) {
            throw invalid(failureCode);
        }
    }

    private static Instant instant(String value, String failureCode) {
        if (value == null) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (RuntimeException error) {
            throw invalid(failureCode);
        }
    }

    private static Long positiveLong(String value, String failureCode) {
        if (value == null) {
            return null;
        }
        try {
            long parsed = Long.parseLong(value);
            if (parsed < 1) {
                throw invalid(failureCode);
            }
            return parsed;
        } catch (NumberFormatException error) {
            throw invalid(failureCode);
        }
    }

    private static int optionalInt(
        String value,
        int defaultValue,
        String failureCode
    ) {
        if (value == null) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException error) {
            throw invalid(failureCode);
        }
    }

    private static String scalar(
        Map<String, ? extends List<String>> parameters,
        String name
    ) {
        if (!parameters.containsKey(name)) {
            return null;
        }
        List<String> values = parameters.get(name);
        if (values == null || values.size() != 1 || values.get(0) == null) {
            throw invalid("PUSH_DATASET_QUERY_PARAMETER_CARDINALITY_INVALID");
        }
        return values.get(0);
    }

    private static List<String> values(
        Map<String, ? extends List<String>> parameters,
        String name
    ) {
        if (!parameters.containsKey(name)) {
            return List.of();
        }
        List<String> source = parameters.get(name);
        if (source == null) {
            throw invalid("PUSH_DATASET_QUERY_PARAMETER_CARDINALITY_INVALID");
        }
        List<String> result = new ArrayList<>();
        for (String raw : source) {
            if (raw == null) {
                throw invalid("PUSH_DATASET_QUERY_PARAMETER_CARDINALITY_INVALID");
            }
            for (String value : raw.split(",", -1)) {
                if (value.isBlank()) {
                    throw invalid("PUSH_DATASET_QUERY_PARAMETER_VALUE_INVALID");
                }
                result.add(value);
            }
        }
        return result;
    }

    private static PushDatasetItemsQuery.ValidationException invalid(
        String code
    ) {
        return new PushDatasetItemsQuery.ValidationException(code);
    }
}
