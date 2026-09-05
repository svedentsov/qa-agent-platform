package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushExportPorts.ExportRepository;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRow;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSnapshot;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .BatchDecisionProvenance;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .FloorEvaluation;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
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
                    if (snapshot.context().decisionPolicyVersion() != null) {
                        line(writer, "decisionPolicyVersion: "
                            + snapshot.context().decisionPolicyVersion());
                        line(writer, "decisionPolicyDigest: "
                            + snapshot.context().decisionPolicyDigest());
                    }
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
                    section(
                        writer,
                        "Источники решения policy",
                        summary.decisionSources
                    );
                    policyFloorSection(
                        writer,
                        summary.policyFloors
                    );
                    batchPolicySection(
                        writer,
                        snapshot.context().batchDecisionPolicyOutcome()
                    );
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

    private static void policyFloorSection(
        OutputStreamWriter writer,
        Map<String, FloorSummary> values
    ) throws Exception {
        line(writer, "");
        line(writer, "Сработавшие floor-правила policy:");
        if (values.isEmpty()) {
            line(writer, "- нет");
            return;
        }
        for (Map.Entry<String, FloorSummary> entry : values.entrySet()) {
            FloorSummary value = entry.getValue();
            line(writer, "- " + entry.getKey()
                + "; rows=" + value.count
                + "; observedMin=" + nullable(value.minimumObserved)
                + "; observedMax=" + nullable(value.maximumObserved));
        }
    }

    private static String nullable(BigDecimal value) {
        return value == null ? "N/A" : value.toPlainString();
    }

    private static void batchPolicySection(
        OutputStreamWriter writer,
        BatchDecisionProvenance outcome
    ) throws Exception {
        line(writer, "");
        line(writer, "Решение batch policy:");
        if (outcome == null) {
            line(writer, "- нет");
            return;
        }
        line(writer, "- policySnapshotVersion: "
            + outcome.policySnapshotVersion());
        line(writer, "- policyDigest: " + outcome.policyDigest());
        line(writer, "- observedScore: "
            + nullable(outcome.observedScore()));
        line(writer, "- minimumScore: "
            + outcome.minimumScore().toPlainString());
        line(writer, "- inheritedWorstRowVerdict: "
            + outcome.inheritedWorstRowVerdict());
        line(writer, "- policyVerdict: " + outcome.policyVerdict());
        line(writer, "- firedSources: " + outcome.decisionSources());
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static final class Summary {

        private final Map<String, Integer> verdicts = new TreeMap<>();
        private final Map<String, Integer> severities = new TreeMap<>();
        private final Map<String, Integer> issueCodes = new TreeMap<>();
        private final Map<String, Integer> decisionSources = new TreeMap<>();
        private final Map<String, FloorSummary> policyFloors = new TreeMap<>();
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
            if (row.decisionPolicyOutcome() != null) {
                row.decisionPolicyOutcome().decisionSources().forEach(
                    value -> increment(decisionSources, value.name())
                );
                row.decisionPolicyOutcome().firedFloors().forEach(
                    this::acceptFloor
                );
            }
        }

        private void acceptFloor(FloorEvaluation floor) {
            String key = floor.scope().name()
                + ':' + floor.target()
                + "; evaluatorVersionId="
                + (floor.evaluatorVersionId() == null
                    ? "N/A"
                    : floor.evaluatorVersionId())
                + "; minimum=" + floor.minimumScore().toPlainString()
                + "; operator=" + floor.operator().name()
                + "; action=" + floor.action().name()
                + "; state=" + floor.state().name()
                + "; advisory=" + floor.advisory()
                + "; hardGate=" + floor.hardGate();
            policyFloors.computeIfAbsent(
                key,
                ignored -> new FloorSummary()
            ).accept(floor.observedScore());
        }

        private static void increment(
            Map<String, Integer> values,
            String key
        ) {
            values.merge(key, 1, Integer::sum);
        }
    }

    private static final class FloorSummary {

        private int count;
        private BigDecimal minimumObserved;
        private BigDecimal maximumObserved;

        private void accept(BigDecimal observed) {
            count++;
            if (observed == null) {
                return;
            }
            minimumObserved = minimumObserved == null
                || observed.compareTo(minimumObserved) < 0
                ? observed
                : minimumObserved;
            maximumObserved = maximumObserved == null
                || observed.compareTo(maximumObserved) > 0
                ? observed
                : maximumObserved;
        }
    }
}
