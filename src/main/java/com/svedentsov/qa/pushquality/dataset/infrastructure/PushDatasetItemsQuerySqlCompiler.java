package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.svedentsov.qa.pushquality.dataset.application.PushDatasetItemsCursorCodec;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetItemsCursorCodec.CursorPosition;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.CursorPage;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.LifecycleStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.OffsetPage;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.SortDirection;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.SortField;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * The single SQL selection compiler for temporal item list/count/facet/
 * neighbour/export reads. Values are always R2DBC bindings; only allowlisted
 * fields can contribute SQL fragments.
 */
public final class PushDatasetItemsQuerySqlCompiler {

    public static final String BASE_FROM_CLAUSE = """
        FROM push_quality_dataset_items i
        JOIN push_quality_dataset_item_versions v
          ON v.project_id = i.project_id
         AND v.dataset_id = i.dataset_id
         AND v.item_id = i.id
        JOIN push_quality_datasets d
          ON d.project_id = i.project_id
         AND d.id = i.dataset_id
        """;

    public CompiledQuery compile(
        PushDatasetItemsQuery query,
        long resolvedRevision,
        OracleVisibility oracleVisibility
    ) {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(oracleVisibility, "oracleVisibility");
        if (resolvedRevision < 1
            || query.revision() != null
                && query.revision().longValue() != resolvedRevision) {
            throw invalid("PUSH_DATASET_QUERY_RESOLVED_REVISION_INVALID");
        }
        if (oracleVisibility == OracleVisibility.REDACTED
            && requiresOracleVisibility(query)) {
            throw invalid("PUSH_DATASET_QUERY_ORACLE_FILTER_FORBIDDEN");
        }

        Map<String, Object> bindings = new LinkedHashMap<>();
        List<String> predicates = new ArrayList<>();
        predicates.add("i.project_id = :projectId");
        predicates.add("i.dataset_id = :datasetId");
        predicates.add("d.current_revision >= :resolvedRevision");
        predicates.add("v.valid_from_revision <= :resolvedRevision");
        predicates.add(
            "(v.valid_to_revision IS NULL OR v.valid_to_revision > :resolvedRevision)"
        );
        bindings.put("projectId", query.projectId());
        bindings.put("datasetId", query.datasetId());
        bindings.put("resolvedRevision", resolvedRevision);

        if (query.search() != null) {
            predicates.add("""
                (
                    lower(i.item_key) = lower(:searchExact)
                    OR CAST(i.id AS text) = :searchExact
                    OR to_tsvector('simple', v.normalized_search_text)
                        @@ websearch_to_tsquery('simple', :searchText)
                )
                """.trim());
            bindings.put("searchExact", query.search());
            bindings.put("searchText", query.search());
        }
        enumFilter(
            predicates,
            bindings,
            "v.lifecycle",
            "lifecycleStatuses",
            query.lifecycleStatuses()
        );
        enumFilter(
            predicates,
            bindings,
            "v.label_status",
            "labelStatuses",
            query.labelStatuses()
        );
        enumFilter(
            predicates,
            bindings,
            "v.source_type",
            "sourceTypes",
            query.sourceTypes()
        );
        if (!query.expectedVerdicts().isEmpty()) {
            predicates.add(
                "v.oracle_payload ->> 'overallVerdict' = ANY(:expectedVerdicts)"
            );
            bindings.put(
                "expectedVerdicts",
                query.expectedVerdicts().stream()
                    .map(Enum::name)
                    .sorted()
                    .toArray(String[]::new)
            );
        }
        if (!query.evaluatorCodes().isEmpty()) {
            predicates.add("""
                EXISTS (
                    SELECT 1
                      FROM jsonb_array_elements(
                          COALESCE(
                              v.oracle_payload -> 'evaluatorExpectations',
                              '[]'::jsonb
                          )
                      ) expectation
                     WHERE expectation ->> 'evaluatorCode'
                           = ANY(:evaluatorCodes)
                )
                """.trim());
            bindings.put(
                "evaluatorCodes",
                query.evaluatorCodes().stream().sorted().toArray(String[]::new)
            );
        }
        if (!query.slices().isEmpty()) {
            predicates.add(
                "COALESCE(v.metadata -> 'slices', '[]'::jsonb) ?| :slices"
            );
            bindings.put(
                "slices",
                query.slices().stream().sorted().toArray(String[]::new)
            );
        }
        if (query.updatedFrom() != null) {
            predicates.add("v.created_at >= :updatedFrom");
            bindings.put("updatedFrom", query.updatedFrom());
        }
        if (query.updatedTo() != null) {
            predicates.add("v.created_at <= :updatedTo");
            bindings.put("updatedTo", query.updatedTo());
        }
        if (query.selection().mode()
            == PushDatasetItemsQuery.SelectionMode.EXPLICIT) {
            predicates.add("i.id = ANY(:includedIds)");
            bindings.put(
                "includedIds",
                query.selection().includedIds().stream()
                    .sorted()
                    .toArray(UUID[]::new)
            );
        } else if (!query.selection().excludedIds().isEmpty()) {
            predicates.add("NOT (i.id = ANY(:excludedIds))");
            bindings.put(
                "excludedIds",
                query.selection().excludedIds().stream()
                    .sorted()
                    .toArray(UUID[]::new)
            );
        }

        String fingerprint = query.fingerprint(resolvedRevision);
        String sortExpression = sortExpression(query.sortField());
        Long offset = null;
        if (query.pagination() instanceof CursorPage page) {
            CursorPosition cursor = PushDatasetItemsCursorCodec.decode(
                page.cursor()
            );
            validateCursor(cursor, query, fingerprint);
            String comparison = query.sortDirection() == SortDirection.ASC
                ? ">"
                : "<";
            predicates.add("""
                (%s %s :cursorSortValue
                 OR (%s = :cursorSortValue AND i.id %s :cursorItemId))
                """.formatted(
                sortExpression,
                comparison,
                sortExpression,
                comparison
            ).trim());
            bindings.put(
                "cursorSortValue",
                cursorValue(cursor, query.sortField())
            );
            bindings.put("cursorItemId", cursor.itemId());
        } else {
            OffsetPage page = (OffsetPage) query.pagination();
            offset = Math.multiplyExact(
                (long) page.page(),
                (long) page.pageSize()
            );
            bindings.put("pageOffset", offset);
        }

        int pageSize = query.pagination().pageSize();
        int fetchLimit = pageSize + 1;
        bindings.put("pageLimit", fetchLimit);
        return new CompiledQuery(
            BASE_FROM_CLAUSE,
            String.join("\n  AND ", predicates),
            orderBy(sortExpression, query.sortDirection()),
            offset == null
                ? "LIMIT :pageLimit"
                : "LIMIT :pageLimit OFFSET :pageOffset",
            Collections.unmodifiableMap(new LinkedHashMap<>(bindings)),
            resolvedRevision,
            fingerprint,
            pageSize,
            fetchLimit,
            offset
        );
    }

    private static void enumFilter(
        List<String> predicates,
        Map<String, Object> bindings,
        String column,
        String parameter,
        java.util.Collection<? extends Enum<?>> values
    ) {
        if (values.isEmpty()) {
            return;
        }
        predicates.add(column + " = ANY(:" + parameter + ")");
        bindings.put(
            parameter,
            values.stream().map(Enum::name).sorted().toArray(String[]::new)
        );
    }

    private static boolean requiresOracleVisibility(
        PushDatasetItemsQuery query
    ) {
        return !query.expectedVerdicts().isEmpty()
            || !query.evaluatorCodes().isEmpty()
            || query.sortField() == SortField.EXPECTED_VERDICT;
    }

    private static void validateCursor(
        CursorPosition cursor,
        PushDatasetItemsQuery query,
        String fingerprint
    ) {
        if (!fingerprint.equals(cursor.queryFingerprint())
            || query.sortField() != cursor.sortField()
            || query.sortDirection() != cursor.sortDirection()) {
            throw invalid("PUSH_DATASET_QUERY_CURSOR_MISMATCH");
        }
    }

    private static Object cursorValue(
        CursorPosition cursor,
        SortField sortField
    ) {
        if (sortField != SortField.UPDATED_AT) {
            return cursor.sortValue();
        }
        try {
            return Instant.parse(cursor.sortValue());
        } catch (RuntimeException error) {
            throw invalid("PUSH_DATASET_QUERY_CURSOR_INVALID");
        }
    }

    private static String sortExpression(SortField field) {
        return switch (field) {
            case UPDATED_AT -> "v.created_at";
            case ITEM_KEY -> "COALESCE(lower(i.item_key), '')";
            case LABEL_STATUS -> "v.label_status";
            case LIFECYCLE -> "v.lifecycle";
            case EXPECTED_VERDICT ->
                "COALESCE(v.oracle_payload ->> 'overallVerdict', '')";
            case SOURCE_TYPE -> "v.source_type";
        };
    }

    private static String orderBy(
        String sortExpression,
        SortDirection direction
    ) {
        return "ORDER BY %s %s NULLS LAST, i.id %s".formatted(
            sortExpression,
            direction.name(),
            direction.name()
        );
    }

    public enum OracleVisibility {
        VISIBLE,
        REDACTED
    }

    public record CompiledQuery(
        String fromClause,
        String whereClause,
        String orderByClause,
        String paginationClause,
        Map<String, Object> bindings,
        long resolvedRevision,
        String queryFingerprint,
        int pageSize,
        int fetchLimit,
        Long offset
    ) {
        public CompiledQuery {
            Objects.requireNonNull(fromClause, "fromClause");
            Objects.requireNonNull(whereClause, "whereClause");
            Objects.requireNonNull(orderByClause, "orderByClause");
            Objects.requireNonNull(paginationClause, "paginationClause");
            bindings = Map.copyOf(bindings);
            Objects.requireNonNull(queryFingerprint, "queryFingerprint");
            if (resolvedRevision < 1 || pageSize < 1 || fetchLimit != pageSize + 1) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_QUERY_COMPILED_PAGE_INVALID"
                );
            }
        }

        /**
         * Projection text is owned by the caller; all untrusted selection
         * values remain bound in {@link #bindings()}.
         */
        public String select(String projection) {
            if (projection == null || projection.isBlank()) {
                throw invalid("PUSH_DATASET_QUERY_PROJECTION_INVALID");
            }
            return "SELECT " + projection + "\n"
                + fromClause + "\n"
                + "WHERE " + whereClause + "\n"
                + orderByClause + "\n"
                + paginationClause;
        }
    }

    private static PushDatasetItemsQuery.ValidationException invalid(
        String code
    ) {
        return new PushDatasetItemsQuery.ValidationException(code);
    }
}
