package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushExportPorts.ExportRepository;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRow;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSnapshot;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;

import static com.svedentsov.qa.pushquality.domain.PushExportContracts.MANIFEST_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushExportContracts.SUMMARY_TEXT_SCHEMA_VERSION;

/**
 * Bounded, page-wise writer for the human-readable summary export.
 */
@Service
public final class PushExportSummaryWriter {

    private final PushExportRowSource rows;

    public PushExportSummaryWriter(ExportRepository repository) {
        this.rows = new PushExportRowSource(repository);
    }

    public Mono<Void> writeHumanSummary(
        ExportSnapshot snapshot,
        String reportFingerprint,
        OutputStream output
    ) {
        Summary summary = new Summary();
        return rows.rows(snapshot)
            .doOnNext(summary::accept)
            .count()
            .flatMap(written -> io(() -> {
                requireCoverage(snapshot, written);
                try (OutputStreamWriter writer = new OutputStreamWriter(
                    output,
                    StandardCharsets.UTF_8
                )) {
                    line(writer, "Отчёт по качеству push-контента");
                    line(writer, "schemaVersion: "
                        + SUMMARY_TEXT_SCHEMA_VERSION);
                    line(writer, "manifestSchemaVersion: "
                        + MANIFEST_SCHEMA_VERSION);
                    line(writer, "reportFingerprint: "
                        + reportFingerprint);
                    line(writer, "runId: "
                        + snapshot.context().runId());
                    line(writer, "projectId: "
                        + snapshot.context().projectId());
                    line(writer, "decisionVersion: "
                        + snapshot.context().decisionVersion());
                    line(writer, "evaluationProfileVersion: "
                        + snapshot.context().profileVersion());
                    line(writer, "rows: " + written);
                    line(writer, "requiresHumanReview: "
                        + summary.requiresHumanReview);
                    section(writer, "Вердикты", summary.verdicts);
                    section(
                        writer,
                        "Максимальная критичность",
                        summary.severities
                    );
                    section(writer, "Правила", summary.issueCodes);
                }
            }))
            .then(rows.requireCurrentSnapshot(snapshot));
    }

    private static void requireCoverage(
        ExportSnapshot snapshot,
        long written
    ) {
        if (written != snapshot.selectedRowCount()) {
            throw new PushExportSnapshotChangedException();
        }
    }

    private static Mono<Void> io(ThrowingRunnable action) {
        return Mono.fromCallable(() -> {
                action.run();
                return Boolean.TRUE;
            })
            .subscribeOn(Schedulers.boundedElastic())
            .then();
    }

    private static void line(
        OutputStreamWriter writer,
        String value
    ) throws Exception {
        writer.write(value);
        writer.write('\n');
    }

    private static void section(
        OutputStreamWriter writer,
        String title,
        Map<String, Integer> values
    ) throws Exception {
        line(writer, "");
        line(writer, title + ":");
        if (values.isEmpty()) {
            line(writer, "- нет");
            return;
        }
        for (Map.Entry<String, Integer> entry : values.entrySet()) {
            line(writer, "- " + entry.getKey() + ": " + entry.getValue());
        }
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static final class Summary {

        private final Map<String, Integer> verdicts = new TreeMap<>();
        private final Map<String, Integer> severities = new TreeMap<>();
        private final Map<String, Integer> issueCodes = new TreeMap<>();
        private int requiresHumanReview;

        private void accept(ExportRow row) {
            increment(verdicts, row.effectiveVerdict());
            increment(
                severities,
                row.maximumSeverity() == null
                    ? "NONE"
                    : row.maximumSeverity()
            );
            row.issueCodes().forEach(value -> increment(issueCodes, value));
            if (row.requiresHumanReview()) {
                requiresHumanReview++;
            }
        }

        private static void increment(
            Map<String, Integer> values,
            String key
        ) {
            values.merge(key, 1, Integer::sum);
        }
    }
}
