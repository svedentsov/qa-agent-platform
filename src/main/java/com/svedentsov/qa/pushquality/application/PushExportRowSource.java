package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushExportPorts.ExportRepository;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRow;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSnapshot;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.EvaluatorExportRow;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Objects;

/**
 * Demand-aware, keyset-paged export projection source.
 */
final class PushExportRowSource {

    private final ExportRepository repository;

    PushExportRowSource(ExportRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    Flux<ExportRow> rows(ExportSnapshot snapshot) {
        return Mono.defer(() -> loadPage(snapshot, 0))
            .expandDeep(page -> page.rows().isEmpty()
                ? Mono.empty()
                : loadPage(snapshot, page.afterRowNumber()))
            .takeWhile(page -> !page.rows().isEmpty())
            .concatMapIterable(Page::rows, 1);
    }

    Mono<Void> requireCurrentSnapshot(ExportSnapshot snapshot) {
        return repository.findCompletedRun(snapshot.context().runId())
            .filter(current -> snapshot.rowSelection() == null
                ? PushExportSnapshotService.sameSnapshot(
                snapshot.context(),
                current
            )
                : PushExportSnapshotService.sameSourceSnapshot(
                snapshot.context(),
                current
            ))
            .switchIfEmpty(Mono.error(
                new PushExportSnapshotChangedException()
            ))
            .then();
    }

    Mono<Void> requireCurrentReportableSnapshot(ExportSnapshot snapshot) {
        return repository.findReportableRun(snapshot.context().runId())
            .filter(current -> snapshot.rowSelection() == null
                ? PushExportSnapshotService.sameSnapshot(
                snapshot.context(),
                current
            )
                : PushExportSnapshotService.sameSourceSnapshot(
                snapshot.context(),
                current
            ))
            .switchIfEmpty(Mono.error(
                new PushExportSnapshotChangedException()
            ))
            .then();
    }

    Mono<List<ExportRow>> loadRows(
        ExportSnapshot snapshot,
        int afterRowNumber
    ) {
        return loadPage(snapshot, afterRowNumber).map(Page::rows);
    }

    Mono<List<EvaluatorExportRow>> loadEvaluatorRows(
        ExportSnapshot snapshot,
        int afterRowNumber
    ) {
        return snapshot.rowSelection() == null
            ? repository.loadEvaluatorResultRowPage(
                snapshot.context().projectId(),
                snapshot.context().runId(),
                afterRowNumber,
                PushExportReportService.ROW_PAGE_SIZE
            )
            : repository.loadEvaluatorResultRowPage(
                snapshot.rowSelection(),
                afterRowNumber,
                PushExportReportService.ROW_PAGE_SIZE
            );
    }

    private Mono<Page> loadPage(
        ExportSnapshot snapshot,
        int afterRowNumber
    ) {
        Mono<List<ExportRow>> source = snapshot.rowSelection() == null
            ? repository.loadRowPage(
            snapshot.context().projectId(),
            snapshot.context().runId(),
            afterRowNumber,
            PushExportReportService.ROW_PAGE_SIZE
        )
            : repository.loadRowPage(
            snapshot.rowSelection(),
            afterRowNumber,
            PushExportReportService.ROW_PAGE_SIZE
        );
        return source.map(rows -> {
            List<ExportRow> copy = List.copyOf(rows);
            int previous = afterRowNumber;
            for (ExportRow row : copy) {
                if (row.rowNumber() <= previous) {
                    throw new IllegalStateException(
                        "Export repository returned an unstable row page"
                    );
                }
                previous = row.rowNumber();
            }
            return new Page(copy, previous);
        });
    }

    private record Page(List<ExportRow> rows, int afterRowNumber) {
    }
}
