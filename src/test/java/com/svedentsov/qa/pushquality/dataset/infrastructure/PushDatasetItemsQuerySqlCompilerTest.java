package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.svedentsov.qa.pushquality.dataset.application.PushDatasetItemsCursorCodec;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetItemsCursorCodec.CursorPosition;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Decision;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.LabelStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.CursorPage;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.OffsetPage;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

class PushDatasetItemsQuerySqlCompilerTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "22000000-0000-4000-8000-000000000001"
    );
    private static final UUID DATASET_ID = UUID.fromString(
        "22000000-0000-4000-8000-000000000002"
    );
    private static final UUID ITEM_ID = UUID.fromString(
        "22000000-0000-4000-8000-000000000003"
    );
    private static final Instant UPDATED_AT = Instant.parse(
        "2026-09-23T00:00:00Z"
    );

    private final PushDatasetItemsQuerySqlCompiler compiler =
        new PushDatasetItemsQuerySqlCompiler();

    @Test
    void compilesEveryCanonicalPredicateAsBoundSqlWithAStableTieBreaker() {
        PushDatasetItemsQuery query = query(
            new OffsetPage(1, PushDatasetItemsQuery.MAX_PAGE_SIZE),
            PushDatasetItemsQuery.SortField.ITEM_KEY,
            PushDatasetItemsQuery.SortDirection.ASC,
            new PushDatasetItemsQuery.Selection(
                PushDatasetItemsQuery.SelectionMode.MATCHING,
                Set.of(),
                Set.of(ITEM_ID)
            )
        );

        PushDatasetItemsQuerySqlCompiler.CompiledQuery compiled =
            compiler.compile(
                query,
                17,
                PushDatasetItemsQuerySqlCompiler.OracleVisibility.VISIBLE
            );

        assertThat(compiled.whereClause()).contains(
            "i.project_id = :projectId",
            "d.current_revision >= :resolvedRevision",
            "v.valid_from_revision <= :resolvedRevision",
            "to_tsvector('simple', v.normalized_search_text)",
            "v.lifecycle = ANY(:lifecycleStatuses)",
            "v.label_status = ANY(:labelStatuses)",
            "v.oracle_payload ->> 'overallVerdict' = ANY(:expectedVerdicts)",
            "expectation ->> 'evaluatorCode'",
            "= ANY(:evaluatorCodes)",
            "?| :slices",
            "v.source_type = ANY(:sourceTypes)",
            "NOT (i.id = ANY(:excludedIds))"
        );
        assertThat(compiled.whereClause()).doesNotContain("search-term");
        assertThat(compiled.orderByClause()).isEqualTo(
            "ORDER BY COALESCE(lower(i.item_key), '') ASC NULLS LAST, i.id ASC"
        );
        assertThat(compiled.paginationClause()).isEqualTo(
            "LIMIT :pageLimit OFFSET :pageOffset"
        );
        assertThat(compiled.bindings()).containsKeys(
            "projectId",
            "datasetId",
            "resolvedRevision",
            "searchExact",
            "searchText",
            "lifecycleStatuses",
            "labelStatuses",
            "expectedVerdicts",
            "evaluatorCodes",
            "slices",
            "sourceTypes",
            "excludedIds",
            "pageLimit",
            "pageOffset"
        );
        assertThat(compiled.fetchLimit()).isEqualTo(101);
        assertThat(compiled.offset()).isEqualTo(100L);
        assertThat(compiled.queryFingerprint()).isEqualTo(query.fingerprint(17));
    }

    @Test
    void compilesAQueryBoundCursorAndRejectsAChangedSort() {
        PushDatasetItemsQuery initial = query(
            new OffsetPage(0, 25),
            PushDatasetItemsQuery.SortField.UPDATED_AT,
            PushDatasetItemsQuery.SortDirection.DESC,
            PushDatasetItemsQuery.Selection.matching()
        );
        String token = PushDatasetItemsCursorCodec.encode(new CursorPosition(
            initial.fingerprint(17),
            PushDatasetItemsQuery.SortField.UPDATED_AT,
            PushDatasetItemsQuery.SortDirection.DESC,
            UPDATED_AT.toString(),
            ITEM_ID
        ));
        PushDatasetItemsQuery cursorQuery = query(
            new CursorPage(token, 25),
            PushDatasetItemsQuery.SortField.UPDATED_AT,
            PushDatasetItemsQuery.SortDirection.DESC,
            PushDatasetItemsQuery.Selection.matching()
        );

        PushDatasetItemsQuerySqlCompiler.CompiledQuery compiled =
            compiler.compile(
                cursorQuery,
                17,
                PushDatasetItemsQuerySqlCompiler.OracleVisibility.VISIBLE
            );

        assertThat(compiled.whereClause()).contains(
            "v.created_at < :cursorSortValue",
            "i.id < :cursorItemId"
        );
        assertThat(compiled.paginationClause()).isEqualTo("LIMIT :pageLimit");
        assertThat(compiled.offset()).isNull();
        assertThat(compiled.bindings().get("cursorSortValue")).isEqualTo(UPDATED_AT);

        PushDatasetItemsQuery changedSort = query(
            new CursorPage(token, 25),
            PushDatasetItemsQuery.SortField.ITEM_KEY,
            PushDatasetItemsQuery.SortDirection.DESC,
            PushDatasetItemsQuery.Selection.matching()
        );
        assertInvalid(
            () -> compiler.compile(
                changedSort,
                17,
                PushDatasetItemsQuerySqlCompiler.OracleVisibility.VISIBLE
            ),
            "PUSH_DATASET_QUERY_CURSOR_MISMATCH"
        );
    }

    @Test
    void failsClosedWhenAnOracleDependentQueryIsCompiledForRedactedAccess() {
        PushDatasetItemsQuery query = query(
            new OffsetPage(0, 25),
            PushDatasetItemsQuery.SortField.EXPECTED_VERDICT,
            PushDatasetItemsQuery.SortDirection.ASC,
            PushDatasetItemsQuery.Selection.matching()
        );

        assertInvalid(
            () -> compiler.compile(
                query,
                17,
                PushDatasetItemsQuerySqlCompiler.OracleVisibility.REDACTED
            ),
            "PUSH_DATASET_QUERY_ORACLE_FILTER_FORBIDDEN"
        );
    }

    private static PushDatasetItemsQuery query(
        PushDatasetItemsQuery.Pagination pagination,
        PushDatasetItemsQuery.SortField sortField,
        PushDatasetItemsQuery.SortDirection sortDirection,
        PushDatasetItemsQuery.Selection selection
    ) {
        return new PushDatasetItemsQuery(
            PROJECT_ID,
            DATASET_ID,
            17L,
            "search-term",
            Set.of(
                PushDatasetItemsQuery.LifecycleStatus.ACTIVE,
                PushDatasetItemsQuery.LifecycleStatus.ARCHIVED
            ),
            Set.of(LabelStatus.LABELED),
            Set.of(Decision.BLOCK),
            Set.of("ALPHA"),
            Set.of("slice-a"),
            Set.of(PushDatasetItemsQuery.SourceType.MANUAL),
            Instant.parse("2026-09-01T00:00:00Z"),
            Instant.parse("2026-09-02T00:00:00Z"),
            sortField,
            sortDirection,
            pagination,
            selection
        );
    }

    private static void assertInvalid(Runnable operation, String code) {
        try {
            operation.run();
            fail("Expected PushDatasetItemsQuery.ValidationException");
        } catch (PushDatasetItemsQuery.ValidationException error) {
            assertThat(error.code()).isEqualTo(code);
        }
    }
}
