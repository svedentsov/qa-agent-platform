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
import java.util.Objects;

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
        return load(context, selections, null, false);
    }

    public Mono<ExportSnapshot> load(
        ExportRunContext context,
        List<ExportSelection> selections,
        SnapshotSelection rowSelection
    ) {
        return load(context, selections, rowSelection, false);
    }

    public Mono<ExportSnapshot> loadReportable(
        ExportRunContext context,
        SnapshotSelection rowSelection
    ) {
        return load(context, List.of(), rowSelection, true);
    }

    private Mono<ExportSnapshot> load(
        ExportRunContext context,
        List<ExportSelection> selections,
        SnapshotSelection rowSelection,
        boolean reportable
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
        Mono<ExportRunContext> currentRun = reportable
            ? repository.findReportableRun(context.runId())
            : repository.findCompletedRun(context.runId());
        return corrected.flatMap(validated -> currentRun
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
            && expected.inputSchema().equals(current.inputSchema())
            && expected.decisionVersion() == current.decisionVersion()
            && expected.totalRows() == current.totalRows()
            && expected.profileVersion() == current.profileVersion()
            && expected.configFingerprint().equals(
            current.configFingerprint()
        )
            && sameDecisionPolicySnapshot(expected, current);
    }

    static boolean sameSourceSnapshot(
        ExportRunContext expected,
        ExportRunContext current
    ) {
        return expected.projectId().equals(current.projectId())
            && expected.runId().equals(current.runId())
            && expected.sourceSha256().equals(current.sourceSha256())
            && expected.sourceState().equals(current.sourceState())
            && expected.inputSchema().equals(current.inputSchema())
            && expected.totalRows() == current.totalRows()
            && expected.profileVersion() == current.profileVersion()
            && expected.configFingerprint().equals(
            current.configFingerprint()
        )
            && sameDecisionPolicySnapshot(expected, current);
    }

    private static boolean sameDecisionPolicySnapshot(
        ExportRunContext expected,
        ExportRunContext current
    ) {
        return Objects.equals(
            expected.decisionPolicyVersion(),
            current.decisionPolicyVersion()
        )
            && Objects.equals(
                expected.decisionPolicyDigest(),
                current.decisionPolicyDigest()
            )
            && Objects.equals(
                expected.decisionPolicySnapshotVersion(),
                current.decisionPolicySnapshotVersion()
            )
            && Objects.equals(
                expected.batchDecisionPolicyOutcome(),
                current.batchDecisionPolicyOutcome()
            );
    }
}
