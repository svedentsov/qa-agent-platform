package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.ContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.ReviewState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SemanticState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorSummaryStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.TriageMatrixCell;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.TriageMatrixColumn;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.TriageMatrixPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.TriageMatrixRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.TriageResultPresence;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluatorRunSummaryContractsTest {

    private static final Instant NOW = Instant.parse("2026-08-28T08:00:00Z");

    @Test
    void triagePageKeepsSourceRowPaginationAndFrozenColumnOrder() {
        UUID runId = UUID.randomUUID();
        RowItem sourceRow = row(7);
        RowsPage rows = new RowsPage(
            runId,
            0,
            25,
            1,
            1,
            List.of(sourceRow)
        );
        TriageMatrixColumn column = column(1, "M-01");
        TriageMatrixCell cell = new TriageMatrixCell(
            1,
            "M-01",
            TriageResultPresence.PRESENT,
            EvaluatorRowStatus.COMPLETED,
            BigDecimal.valueOf(93),
            true
        );

        TriageMatrixPage page = new TriageMatrixPage(
            rows,
            null,
            List.of(column),
            List.of(new TriageMatrixRow(
                sourceRow,
                1,
                BigDecimal.valueOf(93),
                List.of(cell)
            ))
        );

        assertThat(page.rows().page()).isZero();
        assertThat(page.items()).extracting(item -> item.row().rowNumber())
            .containsExactly(7);
        assertThat(page.items().getFirst().cells())
            .extracting(TriageMatrixCell::evaluatorCode)
            .containsExactly("M-01");
        assertThat(page.statusCounts()).hasSize(EvaluatorRowStatus.values().length);
    }

    @Test
    void absentResultCannotMasqueradeAsACompletedOrEvidenceBearingCell() {
        assertThatThrownBy(() -> new TriageMatrixCell(
            1,
            "M-01",
            TriageResultPresence.ABSENT,
            EvaluatorRowStatus.COMPLETED,
            BigDecimal.ZERO,
            true
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("absent triage result");
    }

    @Test
    void evaluatorRowRejectsNegativeExecutionUsage() {
        assertThatThrownBy(() -> new EvaluatorRowItem(
            UUID.randomUUID(),
            UUID.randomUUID(),
            1,
            EvaluatorRowStatus.COMPLETED,
            BigDecimal.valueOf(90),
            "Проверка выполнена.",
            BigDecimal.valueOf(0.1),
            1,
            -1,
            20,
            900,
            true
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("evaluator row usage must not be negative");
    }

    @Test
    void pageRejectsCellsThatDoNotFollowFrozenEvaluatorOrder() {
        RowItem sourceRow = row(1);
        RowsPage rows = new RowsPage(
            UUID.randomUUID(),
            0,
            25,
            1,
            1,
            List.of(sourceRow)
        );

        assertThatThrownBy(() -> new TriageMatrixPage(
            rows,
            null,
            List.of(column(1, "M-01"), column(2, "M-02")),
            List.of(new TriageMatrixRow(
                sourceRow,
                0,
                null,
                List.of(
                    absentCell(2, "M-02"),
                    absentCell(1, "M-01")
                )
            ))
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("frozen column order");
    }

    private static TriageMatrixColumn column(int ordinal, String code) {
        return new TriageMatrixColumn(
            ordinal,
            code,
            "Evaluator " + code,
            null,
            "BRAND",
            "marketing",
            1,
            1,
            1,
            0,
            0,
            0,
            BigDecimal.valueOf(100),
            BigDecimal.valueOf(99),
            EvaluatorSummaryStatus.COMPLETED
        );
    }

    @Test
    void triageColumnRejectsInconsistentCompletenessCounters() {
        assertThatThrownBy(() -> new TriageMatrixColumn(
            1,
            "M-01",
            "Evaluator M-01",
            null,
            "BRAND",
            "marketing",
            2,
            1,
            1,
            0,
            0,
            0,
            BigDecimal.valueOf(50),
            BigDecimal.valueOf(99),
            EvaluatorSummaryStatus.PARTIAL
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("counters are inconsistent");
    }

    private static TriageMatrixCell absentCell(int ordinal, String code) {
        return new TriageMatrixCell(
            ordinal,
            code,
            TriageResultPresence.ABSENT,
            EvaluatorRowStatus.NOT_CALCULATED,
            null,
            false
        );
    }

    private static RowItem row(int rowNumber) {
        return new RowItem(
            UUID.randomUUID(),
            rowNumber,
            null,
            null,
            null,
            null,
            false,
            SemanticState.NOT_REQUESTED,
            ReviewState.UNREVIEWED,
            SourceState.AVAILABLE,
            ContentVisibility.AVAILABLE,
            0,
            0,
            null,
            null,
            null,
            null,
            NOW
        );
    }
}
