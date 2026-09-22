package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Decision;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.LabelStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.OffsetPage;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

class PushDatasetItemsQueryParserTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "21000000-0000-4000-8000-000000000001"
    );
    private static final UUID DATASET_ID = UUID.fromString(
        "21000000-0000-4000-8000-000000000002"
    );
    private static final UUID EXCLUDED_ID = UUID.fromString(
        "21000000-0000-4000-8000-000000000003"
    );

    private final PushDatasetItemsQueryParser parser =
        new PushDatasetItemsQueryParser();

    @Test
    void canonicalizesRepeatedFilterValuesAndKeepsFingerprintIndependentOfPage() {
        PushDatasetItemsQuery first = parser.parse(
            PROJECT_ID,
            DATASET_ID,
            firstParameters()
        );
        PushDatasetItemsQuery second = parser.parse(
            PROJECT_ID,
            DATASET_ID,
            secondParameters()
        );

        assertThat(first.lifecycleStatuses()).containsExactlyInAnyOrder(
            PushDatasetItemsQuery.LifecycleStatus.ACTIVE,
            PushDatasetItemsQuery.LifecycleStatus.ARCHIVED
        );
        assertThat(first.labelStatuses()).containsExactlyInAnyOrder(
            LabelStatus.LABELED,
            LabelStatus.REVIEWED
        );
        assertThat(first.expectedVerdicts()).containsExactly(Decision.BLOCK);
        assertThat(first.evaluatorCodes()).containsExactlyInAnyOrder(
            "ALPHA",
            "BETA"
        );
        assertThat(first.slices()).containsExactlyInAnyOrder(
            "slice-a",
            "slice-b"
        );
        assertThat(first.selection().excludedIds()).containsExactly(EXCLUDED_ID);
        assertThat(((OffsetPage) first.pagination()).page()).isEqualTo(3);
        assertThat(((OffsetPage) first.pagination()).pageSize()).isEqualTo(25);
        assertThat(first.fingerprint(17)).isEqualTo(second.fingerprint(17));
    }

    @Test
    void appliesBoundedDefaultsWhenParametersAreAbsent() {
        PushDatasetItemsQuery query = parser.parse(
            PROJECT_ID,
            DATASET_ID,
            Map.of()
        );

        assertThat(query.revision()).isNull();
        assertThat(query.search()).isNull();
        assertThat(query.sortField()).isEqualTo(
            PushDatasetItemsQuery.SortField.UPDATED_AT
        );
        assertThat(query.sortDirection()).isEqualTo(
            PushDatasetItemsQuery.SortDirection.DESC
        );
        assertThat(query.pagination()).isInstanceOf(OffsetPage.class);
        assertThat(((OffsetPage) query.pagination()).pageSize()).isEqualTo(25);
        assertThat(query.selection().mode()).isEqualTo(
            PushDatasetItemsQuery.SelectionMode.MATCHING
        );
    }

    @Test
    void rejectsUnknownAmbiguousAndBeyondBoundParameters() {
        assertInvalid(
            () -> parser.parse(
                PROJECT_ID,
                DATASET_ID,
                Map.of("unknown", List.of("value"))
            ),
            "PUSH_DATASET_QUERY_PARAMETER_UNSUPPORTED"
        );
        assertInvalid(
            () -> parser.parse(
                PROJECT_ID,
                DATASET_ID,
                Map.of("cursor", List.of("opaque"), "page", List.of("1"))
            ),
            "PUSH_DATASET_QUERY_PAGINATION_MODE_INVALID"
        );
        assertInvalid(
            () -> parser.parse(
                PROJECT_ID,
                DATASET_ID,
                Map.of("pageSize", List.of("101"))
            ),
            "PUSH_DATASET_QUERY_PAGE_SIZE_INVALID"
        );
        assertInvalid(
            () -> parser.parse(
                PROJECT_ID,
                DATASET_ID,
                Map.of("includedIds", List.of(EXCLUDED_ID.toString()))
            ),
            "PUSH_DATASET_QUERY_SELECTION_MODE_REQUIRED"
        );
        assertInvalid(
            () -> parser.parse(
                PROJECT_ID,
                DATASET_ID,
                Map.of(
                    "updatedFrom", List.of("2026-09-03T00:00:00Z"),
                    "updatedTo", List.of("2026-09-02T00:00:00Z")
                )
            ),
            "PUSH_DATASET_QUERY_UPDATED_RANGE_INVALID"
        );
    }

    private Map<String, List<String>> firstParameters() {
        Map<String, List<String>> parameters = new LinkedHashMap<>();
        parameters.put("revision", List.of("17"));
        parameters.put("search", List.of("query"));
        parameters.put("lifecycleStatuses", List.of("archived,active"));
        parameters.put("labelStatuses", List.of("labeled", "reviewed"));
        parameters.put("expectedVerdicts", List.of("block"));
        parameters.put("evaluatorCodes", List.of("alpha,beta"));
        parameters.put("slices", List.of("slice-a", "slice-b"));
        parameters.put("sourceTypes", List.of("manual,api"));
        parameters.put("updatedFrom", List.of("2026-09-01T00:00:00Z"));
        parameters.put("updatedTo", List.of("2026-09-02T00:00:00Z"));
        parameters.put("sortField", List.of("item_key"));
        parameters.put("sortDirection", List.of("asc"));
        parameters.put("page", List.of("3"));
        parameters.put("pageSize", List.of("25"));
        parameters.put("selectionMode", List.of("matching"));
        parameters.put("excludedIds", List.of(EXCLUDED_ID.toString()));
        return parameters;
    }

    private Map<String, List<String>> secondParameters() {
        Map<String, List<String>> parameters = new LinkedHashMap<>();
        parameters.put("revision", List.of("17"));
        parameters.put("search", List.of("query"));
        parameters.put("lifecycleStatuses", List.of("ACTIVE", "ARCHIVED"));
        parameters.put("labelStatuses", List.of("REVIEWED,LABELED"));
        parameters.put("expectedVerdicts", List.of("BLOCK"));
        parameters.put("evaluatorCodes", List.of("BETA,ALPHA"));
        parameters.put("slices", List.of("slice-b,slice-a"));
        parameters.put("sourceTypes", List.of("API", "MANUAL"));
        parameters.put("updatedFrom", List.of("2026-09-01T00:00:00Z"));
        parameters.put("updatedTo", List.of("2026-09-02T00:00:00Z"));
        parameters.put("sortField", List.of("ITEM_KEY"));
        parameters.put("sortDirection", List.of("ASC"));
        parameters.put("page", List.of("4"));
        parameters.put("pageSize", List.of("25"));
        parameters.put("selectionMode", List.of("MATCHING"));
        parameters.put("excludedIds", List.of(EXCLUDED_ID.toString()));
        return parameters;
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
