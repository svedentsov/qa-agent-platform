package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsSortField;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsSortOrder;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ContentProjection;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.DetailContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts.PushSourceRowSummaryPage;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts.SourceRowSummary;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushSourceSortRankingTest {

    @Test
    void preservesCaseInsensitiveTiesNullsLastAndIndependentSourceOrders() {
        UUID runId = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID expired = UUID.randomUUID();
        var page = page(runId, List.of(
            row(second, 1, "alpha", "bbb"),
            row(first, 2, "Alpha", "aaa"),
            row(expired, 3, null, null)
        ));

        var ranks = PushSourceSortRanking.build(
            List.of(page),
            List.of(
                new AllEvaluatorRowsSortOrder(
                    AllEvaluatorRowsSortField.TITLE,
                    false
                ),
                new AllEvaluatorRowsSortOrder(
                    AllEvaluatorRowsSortField.DESCRIPTION,
                    true
                )
            )
        );

        assertThat(ranks.get(AllEvaluatorRowsSortField.TITLE))
            .containsEntry(first, 1L)
            .containsEntry(second, 1L)
            .containsEntry(expired, 2L);
        assertThat(ranks.get(AllEvaluatorRowsSortField.DESCRIPTION))
            .containsEntry(second, 1L)
            .containsEntry(first, 2L)
            .containsEntry(expired, 3L);
    }

    private static PushSourceRowSummaryPage page(
        UUID runId,
        List<RowAndSummary> values
    ) {
        var rows = new RowsPage(
            runId,
            0,
            values.size(),
            values.size(),
            1,
            values.stream().map(RowAndSummary::row).toList()
        );
        return new PushSourceRowSummaryPage(
            rows,
            values.stream().map(RowAndSummary::summary).toList()
        );
    }

    private static RowAndSummary row(
        UUID rowId,
        int rowNumber,
        String title,
        String description
    ) {
        RowItem row = mock(RowItem.class);
        when(row.rowId()).thenReturn(rowId);
        when(row.rowNumber()).thenReturn(rowNumber);
        SourceRowSummary summary = new SourceRowSummary(
            rowId,
            null,
            null,
            SourceState.AVAILABLE,
            title == null
                ? DetailContentVisibility.EXPIRED
                : DetailContentVisibility.FULL,
            title == null ? null : new ContentProjection(title, description)
        );
        return new RowAndSummary(row, summary);
    }

    private record RowAndSummary(RowItem row, SourceRowSummary summary) {
    }
}
