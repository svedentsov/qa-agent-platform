package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushExportPorts.ExportRepository;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRunContext;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSelection;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSnapshot;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.CorrectedSelection;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotSelection;
import com.svedentsov.qa.pushquality.domain.PushReportFingerprint;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;

@Service
public final class PushExportSnapshotService {

    private final ExportRepository repository;

    public PushExportSnapshotService(ExportRepository repository) {
        this.repository = repository;
    }

    public Mono<ExportSnapshot> load(
            ExportRunContext context,
            List<ExportSelection> selections
    ) {
        return load(context, selections, null);
    }

    public Mono<ExportSnapshot> load(
            ExportRunContext context,
            List<ExportSelection> selections,
            SnapshotSelection rowSelection
    ) {
        List<ExportSelection> requested = List.copyOf(
                selections == null ? List.of() : selections
        );
        String selectionFingerprint = PushReportFingerprint.selectionFingerprint(
                context.projectId(),
                context.runId(),
                requested
        );
        if (rowSelection != null) {
            if (!requested.isEmpty()) {
                return Mono.error(new IllegalArgumentException(
                        "Filtered annotated export cannot select corrections"
                ));
            }
            selectionFingerprint = rowSelection.filterFingerprint();
        }
        String finalSelectionFingerprint = selectionFingerprint;
        Mono<List<CorrectedSelection>> corrected = requested.isEmpty()
                ? Mono.just(List.of())
                : repository.validateCorrectedSelections(context, requested);
        return corrected.flatMap(validated -> repository.findCompletedRun(
                                context.runId()
                        )
                        .filter(current -> rowSelection == null
                                ? sameSnapshot(context, current)
                                : sameSourceSnapshot(context, current))
                        .switchIfEmpty(Mono.error(
                                new PushExportSnapshotChangedException()
                        ))
                        .map(ignored -> new ExportSnapshot(
                                context,
                                validated,
                                finalSelectionFingerprint,
                                rowSelection
                        )));
    }

    static boolean sameSnapshot(
            ExportRunContext expected,
            ExportRunContext current
    ) {
        return expected.projectId().equals(current.projectId())
                && expected.runId().equals(current.runId())
                && expected.sourceSha256().equals(current.sourceSha256())
                && expected.sourceState().equals(current.sourceState())
                && expected.columnMapping().equals(current.columnMapping())
                && expected.decisionVersion() == current.decisionVersion()
                && expected.totalRows() == current.totalRows()
                && expected.profileVersion() == current.profileVersion()
                && expected.configFingerprint().equals(
                current.configFingerprint()
        );
    }

    static boolean sameSourceSnapshot(
            ExportRunContext expected,
            ExportRunContext current
    ) {
        return expected.projectId().equals(current.projectId())
                && expected.runId().equals(current.runId())
                && expected.sourceSha256().equals(current.sourceSha256())
                && expected.sourceState().equals(current.sourceState())
                && expected.columnMapping().equals(current.columnMapping())
                && expected.totalRows() == current.totalRows()
                && expected.profileVersion() == current.profileVersion()
                && expected.configFingerprint().equals(
                current.configFingerprint()
        );
    }
}
