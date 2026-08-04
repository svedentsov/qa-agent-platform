package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushExportPorts.ExportRepository;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRow;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSnapshot;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static com.svedentsov.qa.pushquality.domain.PushExportContracts.MANIFEST_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushExportContracts.STRUCTURED_JSON_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushExportContracts.SUMMARY_TEXT_SCHEMA_VERSION;

/**
 * Bounded, page-wise writers for the non-CSV product export contracts.
 */
@Service
public final class PushExportStructuredWriter {

    private final PushExportRowSource rows;
    private final ObjectMapper json;

    public PushExportStructuredWriter(
            ExportRepository repository,
            ObjectMapper json
    ) {
        this.rows = new PushExportRowSource(repository);
        this.json = json;
    }

    public Mono<Void> writeStructuredJson(
            ExportSnapshot snapshot,
            String reportFingerprint,
            OutputStream output
    ) {
        return Mono.using(
                        () -> json.getFactory().createGenerator(output),
                        generator -> writeStructuredHeader(
                                        generator,
                                        snapshot,
                                        reportFingerprint
                                )
                                .then(rows.rows(snapshot)
                                        .publishOn(
                                                Schedulers.boundedElastic(),
                                                1
                                        )
                                        .handle((row, sink) -> {
                                            try {
                                                writeRow(generator, row);
                                                sink.next(row);
                                            } catch (Exception error) {
                                                sink.error(error);
                                            }
                                        })
                                        .count())
                                .flatMap(written -> io(() -> {
                                    requireCoverage(snapshot, written);
                                    generator.writeEndArray();
                                    generator.writeNumberField(
                                            "rowCount",
                                            written
                                    );
                                    generator.writeBooleanField(
                                            "generatedRewriteAvailable",
                                            false
                                    );
                                    generator.writeEndObject();
                                }))
                                .then(rows.requireCurrentSnapshot(snapshot)),
                        PushExportStructuredWriter::closeGenerator
                )
                .subscribeOn(Schedulers.boundedElastic());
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
                        section(
                                writer,
                                "Рекомендуемые действия",
                                summary.actions
                        );
                        line(writer, "generatedRewriteAvailable: false");
                    }
                }))
                .then(rows.requireCurrentSnapshot(snapshot));
    }

    private Mono<Void> writeStructuredHeader(
            JsonGenerator generator,
            ExportSnapshot snapshot,
            String reportFingerprint
    ) {
        return io(() -> {
            generator.writeStartObject();
            generator.writeStringField(
                    "schemaVersion",
                    STRUCTURED_JSON_SCHEMA_VERSION
            );
            generator.writeStringField(
                    "manifestSchemaVersion",
                    MANIFEST_SCHEMA_VERSION
            );
            generator.writeStringField(
                    "reportFingerprint",
                    reportFingerprint
            );
            generator.writeObjectFieldStart("run");
            generator.writeStringField(
                    "projectId",
                    snapshot.context().projectId().toString()
            );
            generator.writeStringField(
                    "runId",
                    snapshot.context().runId().toString()
            );
            generator.writeStringField(
                    "sourceSha256",
                    snapshot.context().sourceSha256()
            );
            generator.writeNumberField(
                    "decisionVersion",
                    snapshot.context().decisionVersion()
            );
            generator.writeNumberField(
                    "evaluationProfileVersion",
                    snapshot.context().profileVersion()
            );
            generator.writeStringField(
                    "configFingerprint",
                    snapshot.context().configFingerprint()
            );
            generator.writeNumberField(
                    "selectedRowCount",
                    snapshot.selectedRowCount()
            );
            generator.writeEndObject();
            generator.writeArrayFieldStart("rows");
        });
    }

    private void writeRow(
            JsonGenerator generator,
            ExportRow row
    ) throws Exception {
        generator.writeStartObject();
        generator.writeStringField("rowId", row.rowId().toString());
        generator.writeStringField(
                "originRowId",
                row.originRowId().toString()
        );
        generator.writeStringField(
                "rowEvaluationId",
                row.rowEvaluationId().toString()
        );
        generator.writeNumberField("rowNumber", row.rowNumber());
        generator.writeStringField("contentHash", row.contentHash());
        generator.writeStringField(
                "systemVerdict",
                row.systemVerdict()
        );
        generator.writeStringField(
                "effectiveVerdict",
                row.effectiveVerdict()
        );
        generator.writeNumberField("qualityScore", row.qualityScore());
        nullableString(generator, "maxSeverity", row.maximumSeverity());
        generator.writeObjectField("issueCodes", row.issueCodes());
        generator.writeFieldName("evidence");
        generator.writeTree(array(row.evidenceJson(), "evidence"));
        generator.writeFieldName("remediations");
        generator.writeTree(array(
                row.remediationsJson(),
                "remediations"
        ));
        generator.writeObjectField(
                "recommendationCodes",
                row.recommendationCodes()
        );
        nullableString(
                generator,
                "recommendationSummary",
                row.recommendationSummary()
        );
        generator.writeObjectField("claimTypes", row.claimTypes());
        nullableString(
                generator,
                "clusterId",
                row.clusterId() == null
                        ? null
                        : row.clusterId().toString()
        );
        generator.writeBooleanField(
                "requiresHumanReview",
                row.requiresHumanReview()
        );
        generator.writeNumberField(
                "evaluationProfileVersion",
                row.profileVersion()
        );
        generator.writeStringField("ruleVersion", row.ruleVersion());
        nullableString(
                generator,
                "modelCapabilityProfileVersion",
                row.modelCapabilityProfileVersion()
        );
        nullableString(
                generator,
                "modelFingerprint",
                row.modelFingerprint()
        );
        generator.writeStringField(
                "recommendationPolicyVersion",
                row.recommendationPolicyVersion()
        );
        if (row.evaluatorResultsJson() != null) {
            JsonNode evaluatorResults = json.readTree(
                    row.evaluatorResultsJson()
            );
            if (evaluatorResults == null || !evaluatorResults.isArray()) {
                throw new IllegalStateException(
                        "Export evaluator results must be a JSON array"
                );
            }
            generator.writeFieldName("evaluatorResults");
            generator.writeTree(evaluatorResults);
        }
        generator.writeBooleanField(
                "generatedRewriteAvailable",
                false
        );
        generator.writeEndObject();
    }

    private JsonNode array(String value, String field) throws Exception {
        JsonNode node = json.readTree(value);
        if (node == null || !node.isArray()) {
            throw new IllegalStateException(
                    "Export " + field + " must be a JSON array"
            );
        }
        return node;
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

    private static void closeGenerator(JsonGenerator generator) {
        try {
            generator.close();
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Failed to close Push Quality export generator",
                    error
            );
        }
    }

    private static void nullableString(
            JsonGenerator generator,
            String field,
            String value
    ) throws Exception {
        if (value == null) {
            generator.writeNullField(field);
        } else {
            generator.writeStringField(field, value);
        }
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
        private final Map<String, Integer> actions = new TreeMap<>();
        private int requiresHumanReview;

        private void accept(ExportRow row) {
            increment(verdicts, row.effectiveVerdict());
            increment(
                    severities,
                    row.maximumSeverity() == null
                            ? "NONE"
                            : row.maximumSeverity()
            );
            row.issueCodes().forEach(value ->
                    increment(issueCodes, value));
            row.recommendationCodes().forEach(value ->
                    increment(actions, value));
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
