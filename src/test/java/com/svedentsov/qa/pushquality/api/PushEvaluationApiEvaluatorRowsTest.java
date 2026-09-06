package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.ContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.ReviewState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowEvaluationStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SemanticState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowsPage;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ContentProjection;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.DetailContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts.PushSourceRowSummaryPage;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts.SourceRowSummary;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushEvaluationApiEvaluatorRowsTest {

    @Test
    void evaluatorRowsResponsePreservesAttributedExecutionUsage() {
        UUID runId = UUID.randomUUID();
        UUID rowId = UUID.randomUUID();
        UUID evaluationId = UUID.randomUUID();
        RowItem row = new RowItem(
            rowId,
            3,
            null,
            null,
            null,
            null,
            false,
            null,
            0,
            false,
            SemanticState.COMPLETED,
            ReviewState.UNREVIEWED,
            SourceState.AVAILABLE,
            ContentVisibility.AVAILABLE,
            1,
            1,
            evaluationId,
            evaluationId,
            1,
            RowEvaluationStatus.COMPLETED,
            0,
            0,
            0,
            1,
            1,
            Instant.parse("2026-09-01T08:00:00Z")
        );
        RowsPage rows = new RowsPage(
            runId,
            0,
            20,
            1,
            1,
            List.of(row)
        );
        EvaluatorRowsPage evaluatorRows = new EvaluatorRowsPage(
            rows,
            List.of(new EvaluatorRowItem(
                rowId,
                evaluationId,
                3,
                EvaluatorRowStatus.COMPLETED,
                BigDecimal.valueOf(91),
                "Проверка выполнена.",
                BigDecimal.valueOf(0.1),
                1,
                120,
                24,
                900,
                true
            ))
        );
        PushSourceRowSummaryPage summaries = new PushSourceRowSummaryPage(
            rows,
            List.of(new SourceRowSummary(
                rowId,
                evaluationId,
                "user-3",
                SourceState.AVAILABLE,
                DetailContentVisibility.FULL,
                new ContentProjection("Заголовок", "Текст")
            ))
        );

        var response = PushEvaluatorResultsApiContracts.EvaluatorRowsResponse.from(
            evaluatorRows,
            summaries
        );

        assertThat(response.items()).singleElement().satisfies(item -> {
            assertThat(item.rowNumber()).isEqualTo(3);
            assertThat(item.inputTokens()).isEqualTo(120);
            assertThat(item.outputTokens()).isEqualTo(24);
            assertThat(item.processingDurationMillis()).isEqualTo(900);
            assertThat(item.usageAvailable()).isTrue();
            assertThat(item.detailUrl()).isEqualTo(
                "/api/v1/push-evaluations/" + runId + "/rows/" + rowId
            );
        });
    }
}
