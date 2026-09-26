package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationPageLimits;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsSortField;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsSortOrder;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowStatus;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts.RowSelection;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts.SourceRowSummary;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.IntStream;

/** Coordinates evaluator-result pages and their authorized source summaries. */
@Service
public final class PushEvaluatorResultsQueryService {

    private static final int SOURCE_SORT_PAGE_SIZE =
        PushEvaluationPageLimits.ROWS_MAX_PAGE_SIZE;

    private final PushEvaluationLifecycleService lifecycle;
    private final PushSourceRowSummaryService rowSummaries;

    public PushEvaluatorResultsQueryService(
        PushEvaluationLifecycleService lifecycle,
        PushSourceRowSummaryService rowSummaries
    ) {
        this.lifecycle = Objects.requireNonNull(lifecycle, "lifecycle");
        this.rowSummaries = Objects.requireNonNull(rowSummaries, "rowSummaries");
    }

    public Mono<Result> allEvaluatorRows(
        UUID runId,
        String query,
        List<String> evaluatorCodes,
        List<String> excludedEvaluatorCodes,
        List<EvaluatorRowStatus> statuses,
        BigDecimal minimumScore,
        BigDecimal maximumScore,
        List<AllEvaluatorRowsSortOrder> sortOrders,
        int page,
        int size
    ) {
        return sourceSortRanks(runId, sortOrders)
            .flatMap(ranks -> lifecycle.allEvaluatorRows(
                runId,
                query,
                evaluatorCodes,
                excludedEvaluatorCodes,
                statuses,
                minimumScore,
                maximumScore,
                sortOrders,
                ranks,
                page,
                size
            ))
            .flatMap(value -> rowSummaries.loadSelections(
                    runId,
                    sourceSelections(value),
                    null
                )
                .map(summaries -> new Result(value, summaries)));
    }

    private Mono<Map<AllEvaluatorRowsSortField, Map<UUID, Long>>>
    sourceSortRanks(
        UUID runId,
        List<AllEvaluatorRowsSortOrder> sortOrders
    ) {
        List<AllEvaluatorRowsSortOrder> sourceOrders = sortOrders.stream()
            .filter(order -> order.field().requiresSourceContent())
            .toList();
        if (sourceOrders.isEmpty()) {
            return Mono.just(Map.of());
        }
        return lifecycle.rows(runId, null, 0, SOURCE_SORT_PAGE_SIZE)
            .flatMap(firstPage -> {
                int totalPages = Math.toIntExact(firstPage.totalPages());
                if (totalPages == 0) {
                    return Mono.just(Map.of());
                }
                return Flux.range(0, totalPages)
                    .concatMap(index -> index == 0
                        ? Mono.just(firstPage)
                        : lifecycle.rows(
                            runId,
                            null,
                            index,
                            SOURCE_SORT_PAGE_SIZE
                        ))
                    .flatMapSequential(
                        rows -> rowSummaries.load(rows, null),
                        2,
                        1
                    )
                    .collectList()
                    .map(pages -> PushSourceSortRanking.build(
                        pages,
                        sourceOrders
                    ));
            });
    }

    private static List<RowSelection> sourceSelections(
        AllEvaluatorRowsPage value
    ) {
        LinkedHashMap<UUID, UUID> uniqueRows = new LinkedHashMap<>();
        value.items().forEach(item -> {
            if (uniqueRows.containsKey(item.rowId())) {
                if (!Objects.equals(
                    uniqueRows.get(item.rowId()),
                    item.rowEvaluationId()
                )) {
                    throw new IllegalArgumentException(
                        "all-evaluator row revisions are inconsistent"
                    );
                }
            } else {
                uniqueRows.put(item.rowId(), item.rowEvaluationId());
            }
        });
        List<Map.Entry<UUID, UUID>> entries = List.copyOf(
            uniqueRows.entrySet()
        );
        return IntStream.range(0, entries.size())
            .mapToObj(index -> new RowSelection(
                index,
                entries.get(index).getKey(),
                entries.get(index).getValue()
            ))
            .toList();
    }

    public record Result(
        AllEvaluatorRowsPage page,
        List<SourceRowSummary> summaries
    ) {
    }
}
