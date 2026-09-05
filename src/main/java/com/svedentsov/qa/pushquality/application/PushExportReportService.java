package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushExportPorts.ExportRepository;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.EvaluatorExportRow;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSnapshot;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportType;
import com.svedentsov.qa.pushquality.domain.PushReportFingerprint;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;

@Service
public final class PushExportReportService {

    static final int ROW_PAGE_SIZE = 250;

    private final ExportRepository repository;
    private final PushExportRowSource rows;

    public PushExportReportService(ExportRepository repository) {
        this.repository = repository;
        this.rows = new PushExportRowSource(repository);
    }

    public Mono<String> fingerprint(
        ExportType type,
        ExportSnapshot snapshot
    ) {
        if (type == ExportType.EVALUATOR_RESULTS_CSV) {
            return evaluatorResultsFingerprint(snapshot);
        }
        PushReportFingerprint.Accumulator accumulator =
            PushReportFingerprint.accumulator(type, snapshot);
        return appendPage(snapshot, accumulator, 0)
            .flatMap(fingerprint -> rows.requireCurrentSnapshot(snapshot)
                .thenReturn(fingerprint));
    }

    private Mono<String> evaluatorResultsFingerprint(
        ExportSnapshot snapshot
    ) {
        PushReportFingerprint.Accumulator accumulator =
            PushReportFingerprint.accumulator(
                ExportType.EVALUATOR_RESULTS_CSV,
                snapshot
            );
        return appendEvaluatorPage(snapshot, accumulator, 0)
            .flatMap(fingerprint -> repository.findReportableRun(
                    snapshot.context().runId()
                )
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
                .thenReturn(fingerprint));
    }

    private Mono<String> appendEvaluatorPage(
        ExportSnapshot snapshot,
        PushReportFingerprint.Accumulator accumulator,
        int afterRowNumber
    ) {
        Mono<List<EvaluatorExportRow>> page = snapshot.rowSelection() == null
            ? repository.loadEvaluatorResultRowPage(
                snapshot.context().projectId(),
                snapshot.context().runId(),
                afterRowNumber,
                ROW_PAGE_SIZE
            )
            : repository.loadEvaluatorResultRowPage(
                snapshot.rowSelection(),
                afterRowNumber,
                ROW_PAGE_SIZE
            );
        return page.flatMap(rows -> {
            if (rows.isEmpty()) {
                return Mono.just(accumulator.finish());
            }
            requireEvaluatorPageProgress(rows, afterRowNumber);
            rows.forEach(accumulator::accept);
            return appendEvaluatorPage(
                snapshot,
                accumulator,
                rows.getLast().rowNumber()
            );
        });
    }

    private Mono<String> appendPage(
        ExportSnapshot snapshot,
        PushReportFingerprint.Accumulator accumulator,
        int afterRowNumber
    ) {
        return rows.loadRows(snapshot, afterRowNumber)
            .flatMap(rows -> {
                if (rows.isEmpty()) {
                    return Mono.just(accumulator.finish());
                }
                rows.forEach(accumulator::accept);
                int next = rows.getLast().rowNumber();
                return appendPage(snapshot, accumulator, next);
            });
    }

    private static void requireEvaluatorPageProgress(
        List<EvaluatorExportRow> rows,
        int afterRowNumber
    ) {
        int previous = afterRowNumber;
        for (EvaluatorExportRow row : rows) {
            if (row.rowNumber() <= previous) {
                throw new IllegalStateException(
                    "Evaluator export repository returned an unstable row page"
                );
            }
            previous = row.rowNumber();
        }
    }
}
