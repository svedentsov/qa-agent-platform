package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsSortField;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsSortOrder;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ContentProjection;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts.PushSourceRowSummaryPage;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts.SourceRowSummary;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

/** Pure source-content ranking used by the evaluator-results query. */
public final class PushSourceSortRanking {

    private PushSourceSortRanking() {
    }

    public static Map<AllEvaluatorRowsSortField, Map<UUID, Long>> build(
        List<PushSourceRowSummaryPage> pages,
        List<AllEvaluatorRowsSortOrder> sourceOrders
    ) {
        List<SourceSortRow> rows = pages.stream()
            .flatMap(page -> sourceSortRows(page).stream())
            .toList();
        LinkedHashMap<AllEvaluatorRowsSortField, Map<UUID, Long>> result =
            new LinkedHashMap<>();
        for (AllEvaluatorRowsSortOrder order : sourceOrders) {
            Comparator<String> textOrder = order.descending()
                ? String.CASE_INSENSITIVE_ORDER.reversed()
                : String.CASE_INSENSITIVE_ORDER;
            Comparator<SourceSortRow> rowOrder = Comparator
                .<SourceSortRow, String>comparing(
                    row -> sourceSortValue(row.summary(), order.field()),
                    Comparator.nullsLast(textOrder)
                )
                .thenComparingInt(SourceSortRow::rowNumber)
                .thenComparing(SourceSortRow::rowId);
            List<SourceSortRow> sortedRows = rows.stream()
                .sorted(rowOrder)
                .toList();
            LinkedHashMap<UUID, Long> ranks = new LinkedHashMap<>();
            String previousValue = null;
            boolean hasPrevious = false;
            long rank = 0;
            for (SourceSortRow row : sortedRows) {
                String value = sourceSortValue(row.summary(), order.field());
                if (!hasPrevious || !sameSourceSortValue(previousValue, value)) {
                    rank++;
                    previousValue = value;
                    hasPrevious = true;
                }
                ranks.put(row.rowId(), rank);
            }
            result.put(order.field(), Map.copyOf(ranks));
        }
        return Map.copyOf(result);
    }

    private static boolean sameSourceSortValue(String left, String right) {
        if (left == null || right == null) return left == right;
        return String.CASE_INSENSITIVE_ORDER.compare(left, right) == 0;
    }

    private static List<SourceSortRow> sourceSortRows(
        PushSourceRowSummaryPage page
    ) {
        return IntStream.range(0, page.summaries().size())
            .mapToObj(index -> new SourceSortRow(
                page.rows().items().get(index).rowId(),
                page.rows().items().get(index).rowNumber(),
                page.summaries().get(index)
            ))
            .toList();
    }

    private static String sourceSortValue(
        SourceRowSummary summary,
        AllEvaluatorRowsSortField sort
    ) {
        ContentProjection content = summary.content();
        if (content == null) {
            return null;
        }
        return switch (sort) {
            case TITLE -> content.title();
            case DESCRIPTION -> content.description();
            case INSIGHT_TITLE -> content.insightTitle();
            case INSIGHT_DESCRIPTION -> content.insightDescription();
            default -> throw new IllegalArgumentException(
                "source content is not required for " + sort
            );
        };
    }

    private record SourceSortRow(
        UUID rowId,
        int rowNumber,
        SourceRowSummary summary
    ) {
    }
}
