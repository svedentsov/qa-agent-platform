package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushCsvParserPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushRecipientHasher;
import com.svedentsov.qa.pushquality.application.PushExportPorts.ExportRepository;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushCandidateInputContract;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvRow;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.CorrectedSelection;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRow;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSnapshot;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.EvaluatorExportRow;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .RowDecisionProvenance;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

@Service
public final class PushExportCsvWriter {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String[] ANNOTATED_HEADER = {
        "id",
        "insight_title",
        "insight_description",
        "push_title",
        "push_text",
        "system_verdict",
        "effective_verdict",
        "quality_score",
        "max_severity",
        "issue_codes",
        "evidence",
        "claim_types",
        "cluster_id",
        "requires_human_review",
        "initial_row_evaluation_id",
        "evaluation_profile_version",
        "model_capability_profile_version",
        "model_fingerprint",
        "decision_policy_outcome"
    };
    private static final String[] CORRECTED_HEADER = {
        "id",
        "insight_title",
        "insight_description",
        "push_title",
        "push_text",
        "row_evaluation_id",
        "content_revision_id",
        "evaluation_profile_version",
        "model_capability_profile_version",
        "model_fingerprint"
    };
    private static final String[] EVALUATOR_RESULTS_HEADER = {
        "аудит_id",
        "номер_строки",
        "получатель",
        "заголовок_инсайта",
        "описание_инсайта",
        "заголовок_пуша",
        "содержимое_пуша",
        "статус_строки",
        "итоговый_вердикт_строки",
        "оценка_строки",
        "оценка_проверки",
        "код_проверки",
        "название_проверки",
        "описание_проверки",
        "группа_проверки",
        "группа_формулы",
        "применимость",
        "статус",
        "технический_статус",
        "балл_0_1",
        "балл_0_100",
        "итог",
        "доказательства",
        "код_итога",
        "код_результата",
        "версия_проверки",
        "версия_проверки_id",
        "версия_шкалы",
        "вес_в_формуле",
        "эффективный_вес",
        "взвешенный_вклад",
        "вклад_в_оценку",
        "тип_задачи",
        "версия_схемы_результата"
    };

    private final PushArtifactStorePort artifacts;
    private final PushCsvParserPort parser;
    private final PushRecipientHasher recipientHasher;
    private final PushCsvSpreadsheetSanitizer sanitizer;
    private final PushExportRowSource rows;

    public PushExportCsvWriter(
        PushArtifactStorePort artifacts,
        PushCsvParserPort parser,
        PushRecipientHasher recipientHasher,
        PushCsvSpreadsheetSanitizer sanitizer,
        ExportRepository repository
    ) {
        this.artifacts = artifacts;
        this.parser = parser;
        this.recipientHasher = recipientHasher;
        this.sanitizer = sanitizer;
        this.rows = new PushExportRowSource(repository);
    }

    public Mono<Void> writeAnnotated(
        ExportSnapshot snapshot,
        OutputStream output
    ) {
        PagedRows pagedRows = new PagedRows(snapshot);
        AtomicLong parsed = new AtomicLong();
        return Mono.fromCallable(() -> printer(output, ANNOTATED_HEADER))
            .subscribeOn(Schedulers.boundedElastic())
            .flatMap(printer -> parser.rows(
                    artifacts.streamSource(
                        snapshot.context().projectId(),
                        snapshot.context().runId(),
                        DefaultDataBufferFactory.sharedInstance
                    ),
                    snapshot.context().inputSchema().columnMapping()
                )
                .concatMap(source -> {
                    parsed.incrementAndGet();
                    return pagedRows.nextIfSelected(source.rowNumber())
                        .flatMap(selected -> selected
                            .map(row -> Mono.just(
                                new AnnotatedLine(
                                    source,
                                    row
                                )
                            ))
                            .orElseGet(Mono::empty));
                }, 1)
                .publishOn(Schedulers.boundedElastic(), 1)
                .doOnNext(line -> printAnnotated(
                    snapshot,
                    line.source(),
                    line.row(),
                    printer
                ))
                .then(Mono.defer(() -> {
                    requireCoverage(snapshot, parsed.get());
                    pagedRows.requireComplete(parsed.get());
                    return rows.requireCurrentSnapshot(snapshot)
                        .then(io(printer::flush));
                })));
    }

    public Mono<Void> writeCorrected(
        ExportSnapshot snapshot,
        OutputStream output
    ) {
        PagedRows pagedRows = new PagedRows(snapshot);
        Map<UUID, CorrectedSelection> corrected = correctedSelections(snapshot);
        AtomicLong parsed = new AtomicLong();
        return Mono.fromCallable(() -> printer(output, CORRECTED_HEADER))
            .subscribeOn(Schedulers.boundedElastic())
            .flatMap(printer -> parser.rows(
                    artifacts.streamSource(
                        snapshot.context().projectId(),
                        snapshot.context().runId(),
                        DefaultDataBufferFactory.sharedInstance
                    ),
                    snapshot.context().inputSchema().columnMapping()
                )
                .concatMap(source -> {
                    parsed.incrementAndGet();
                    return pagedRows.next(source.rowNumber())
                        .flatMap(row -> {
                            CorrectedSelection selection =
                                corrected.remove(row.rowId());
                            Mono<NormalizedContent> replacement =
                                selection == null
                                    ? Mono.empty()
                                    : correctedContent(
                                    snapshot,
                                    selection
                                );
                            return replacement
                                .map(Optional::of)
                                .defaultIfEmpty(
                                    Optional.empty()
                                )
                                .map(content ->
                                    new CorrectedLine(
                                        source,
                                        row,
                                        selection,
                                        content.orElse(
                                            null
                                        )
                                    ));
                        });
                }, 1)
                .publishOn(Schedulers.boundedElastic(), 1)
                .doOnNext(line -> printCorrected(
                    snapshot,
                    line.source(),
                    line.row(),
                    line.selection(),
                    line.replacement(),
                    printer
                ))
                .then(Mono.defer(() -> {
                    requireCoverage(snapshot, parsed.get());
                    pagedRows.requireComplete(parsed.get());
                    if (!corrected.isEmpty()) {
                        return Mono.error(new IllegalStateException(
                            "Corrected export selection coverage "
                                + "is incomplete"
                        ));
                    }
                    return rows.requireCurrentSnapshot(snapshot)
                        .then(io(printer::flush));
                })));
    }

    public Mono<Void> writeEvaluatorResults(
        ExportSnapshot snapshot,
        OutputStream output
    ) {
        PagedEvaluatorRows pagedRows = new PagedEvaluatorRows(snapshot);
        AtomicLong parsed = new AtomicLong();
        return Mono.fromCallable(() -> printer(
                output,
                EVALUATOR_RESULTS_HEADER
            ))
            .subscribeOn(Schedulers.boundedElastic())
            .flatMap(printer -> parser.rows(
                    artifacts.streamSource(
                        snapshot.context().projectId(),
                        snapshot.context().runId(),
                        DefaultDataBufferFactory.sharedInstance
                    ),
                    snapshot.context().inputSchema().columnMapping()
                )
                .concatMap(source -> {
                    parsed.incrementAndGet();
                    return pagedRows.nextIfSelected(source.rowNumber())
                        .flatMap(selected -> selected
                            .map(row -> Mono.just(new EvaluatorLine(
                                source,
                                row
                            )))
                            .orElseGet(Mono::empty));
                }, 1)
                .publishOn(Schedulers.boundedElastic(), 1)
                .doOnNext(line -> printEvaluatorResults(
                    snapshot,
                    line.source(),
                    line.row(),
                    printer
                ))
                .then(Mono.defer(() -> {
                    requireCoverage(snapshot, parsed.get());
                    pagedRows.requireComplete(parsed.get());
                    return rows.requireCurrentReportableSnapshot(snapshot)
                        .then(io(printer::flush));
                })));
    }

    private void printAnnotated(
        ExportSnapshot snapshot,
        CsvRow source,
        ExportRow row,
        CSVPrinter printer
    ) {
        verifySource(snapshot, source, row);
        print(printer, List.of(
            safe(publicSubject(snapshot, source)),
            safe(source.insightTitle()),
            safe(source.insightDescription()),
            safe(source.pushTitle()),
            safe(source.pushText()),
            safe(row.systemVerdict()),
            safe(row.effectiveVerdict()),
            decimal(row.qualityScore()),
            safe(row.maximumSeverity()),
            safe(String.join("|", row.issueCodes())),
            safe(row.evidenceJson()),
            safe(String.join("|", row.claimTypes())),
            row.clusterId() == null ? "" : row.clusterId().toString(),
            Boolean.toString(row.requiresHumanReview()),
            row.rowEvaluationId().toString(),
            Integer.toString(row.profileVersion()),
            safe(row.modelCapabilityProfileVersion()),
            safe(row.modelFingerprint()),
            safe(decisionPolicyOutcome(row.decisionPolicyOutcome()))
        ));
    }

    private static String decisionPolicyOutcome(
        RowDecisionProvenance outcome
    ) {
        if (outcome == null) {
            return "";
        }
        try {
            return JSON.writeValueAsString(outcome);
        } catch (Exception error) {
            throw new IllegalStateException(
                "Decision policy outcome cannot be exported",
                error
            );
        }
    }

    private void printCorrected(
        ExportSnapshot snapshot,
        CsvRow source,
        ExportRow row,
        CorrectedSelection selection,
        NormalizedContent replacement,
        CSVPrinter printer
    ) {
        verifySource(snapshot, source, row);
        String title = replacement == null
            ? source.pushTitle()
            : replacement.title();
        String description = replacement == null
            ? source.pushText()
            : replacement.description();
        String insightTitle = replacement == null
            ? source.insightTitle()
            : replacement.insightTitle();
        String insightDescription = replacement == null
            ? source.insightDescription()
            : replacement.insightDescription();
        print(printer, List.of(
            safe(publicSubject(snapshot, source)),
            safe(insightTitle),
            safe(insightDescription),
            safe(title),
            safe(description),
            selection == null
                ? ""
                : selection.rowEvaluationId().toString(),
            selection == null
                ? ""
                : selection.contentRevisionId().toString(),
            Integer.toString(selection == null
                ? row.profileVersion()
                : selection.profileVersion()),
            safe(selection == null
                ? row.modelCapabilityProfileVersion()
                : selection.modelCapabilityProfileVersion()),
            safe(selection == null
                ? row.modelFingerprint()
                : selection.modelFingerprint())
        ));
    }

    private void printEvaluatorResults(
        ExportSnapshot snapshot,
        CsvRow source,
        EvaluatorExportRow row,
        CSVPrinter printer
    ) {
        verifySource(snapshot, source, row);
        JsonNode results = evaluatorResults(row.evaluatorResultsJson());
        for (JsonNode result : results) {
            print(printer, List.of(
                snapshot.context().runId().toString(),
                Long.toString(source.rowNumber()),
                safe(publicSubject(snapshot, source)),
                safe(source.insightTitle()),
                safe(source.insightDescription()),
                safe(source.pushTitle()),
                safe(source.pushText()),
                safe(row.rowStatus()),
                safe(row.effectiveVerdict()),
                decimal(row.qualityScore()),
                safe(value(result, "score")),
                safe(value(result, "evaluatorCode")),
                safe(value(result, "evaluatorName")),
                safe(value(result, "evaluatorDescription")),
                safe(value(result, "familyCode")),
                safe(value(result, "scoreGroupId")),
                safe(value(result, "applicability")),
                safe(value(result, "status")),
                safe(value(result, "executionStatus")),
                safe(value(result, "rawScore")),
                safe(value(result, "score")),
                safe(value(result, "reason")),
                safe(json(result.get("evidence"))),
                safe(value(result, "safeSummaryCode")),
                safe(value(result, "outcomeCode")),
                safe(value(result, "evaluatorVersion")),
                safe(value(result, "evaluatorVersionId")),
                safe(value(result, "scoreScaleVersion")),
                safe(value(result, "configuredFormulaWeight")),
                safe(value(result, "effectiveFormulaWeight")),
                safe(value(result, "weightedFormulaContribution")),
                safe(value(result, "scoreContribution")),
                safe(value(result, "taskType")),
                safe(value(result, "resultSchemaVersion"))
            ));
        }
    }

    private static JsonNode evaluatorResults(String rawResults) {
        if (rawResults == null || rawResults.isBlank()) {
            throw new IllegalStateException(
                "Detailed evaluator export requires evaluator results"
            );
        }
        try {
            JsonNode results = JSON.readTree(rawResults);
            if (results == null || !results.isArray()) {
                throw new IllegalStateException(
                    "Detailed evaluator export results must be an array"
                );
            }
            return results;
        } catch (java.io.IOException exception) {
            throw new IllegalStateException(
                "Detailed evaluator export results are invalid",
                exception
            );
        }
    }

    private static String value(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? "" : value.asText();
    }

    private static String json(JsonNode value) {
        return value == null || value.isNull() ? "" : value.toString();
    }

    private void verifySource(
        ExportSnapshot snapshot,
        CsvRow source,
        ExportRow row
    ) {
        UUID expectedRowId = PushStableIds.forRunRow(
            snapshot.context().runId(),
            source.rowNumber(),
            "row"
        );
        NormalizedContent normalized = new NormalizedContent(
            Normalizer.normalize(source.pushTitle(), Normalizer.Form.NFC),
            Normalizer.normalize(source.pushText(), Normalizer.Form.NFC),
            PushCandidateInputContract.normalizedOptionalText(
                source.insightTitle()
            ),
            PushCandidateInputContract.normalizedOptionalText(
                source.insightDescription()
            )
        );
        String contentHash = PushContentFingerprints.normalizedContentHash(normalized);
        String userIdHmac = recipientHasher.hash(
            snapshot.context().projectId(),
            source.id()
        );
        if (!expectedRowId.equals(row.rowId())
            || source.rowNumber() != row.rowNumber()
            || !contentHash.equals(row.contentHash())
            || !Objects.equals(userIdHmac, row.userIdHmac())) {
            throw new IllegalStateException(
                "Push Quality export source snapshot mismatch"
            );
        }
    }

    private void verifySource(
        ExportSnapshot snapshot,
        CsvRow source,
        EvaluatorExportRow row
    ) {
        UUID expectedRowId = PushStableIds.forRunRow(
            snapshot.context().runId(),
            source.rowNumber(),
            "row"
        );
        NormalizedContent normalized = new NormalizedContent(
            Normalizer.normalize(source.pushTitle(), Normalizer.Form.NFC),
            Normalizer.normalize(source.pushText(), Normalizer.Form.NFC),
            PushCandidateInputContract.normalizedOptionalText(
                source.insightTitle()
            ),
            PushCandidateInputContract.normalizedOptionalText(
                source.insightDescription()
            )
        );
        String contentHash = PushContentFingerprints.normalizedContentHash(
            normalized
        );
        String userIdHmac = recipientHasher.hash(
            snapshot.context().projectId(),
            source.id()
        );
        if (!expectedRowId.equals(row.rowId())
            || source.rowNumber() != row.rowNumber()
            || !contentHash.equals(row.contentHash())
            || !Objects.equals(userIdHmac, row.userIdHmac())) {
            throw new IllegalStateException(
                "Push Quality evaluator export source snapshot mismatch"
            );
        }
    }

    private String publicSubject(ExportSnapshot snapshot, CsvRow source) {
        return source.id() == null ? "" : source.id();
    }

    private Map<UUID, CorrectedSelection> correctedSelections(
        ExportSnapshot snapshot
    ) {
        Map<UUID, CorrectedSelection> corrected = new HashMap<>();
        for (CorrectedSelection selection : snapshot.correctedSelections()) {
            CorrectedSelection previous = corrected.put(
                selection.rowId(),
                selection
            );
            if (previous != null) {
                throw new IllegalStateException(
                    "Corrected export row was selected more than once"
                );
            }
        }
        return corrected;
    }

    private Mono<NormalizedContent> correctedContent(
        ExportSnapshot snapshot,
        CorrectedSelection selection
    ) {
        return artifacts.readNormalizedRow(
                snapshot.context().projectId(),
                snapshot.context().runId(),
                selection.artifactId()
            )
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Corrected content artifact is missing"
            )))
            .map(content -> {
                if (!PushContentFingerprints.normalizedContentHash(content)
                    .equals(selection.contentHash())) {
                    throw new IllegalStateException(
                        "Corrected content artifact hash mismatch"
                    );
                }
                return content;
            });
    }

    private static CSVPrinter printer(OutputStream output, String[] header)
        throws Exception {
        CSVFormat format = CSVFormat.DEFAULT.builder()
            .setHeader(header)
            .setRecordSeparator("\r\n")
            .get();
        return new CSVPrinter(
            new OutputStreamWriter(output, StandardCharsets.UTF_8),
            format
        );
    }

    private void print(CSVPrinter printer, List<String> values) {
        try {
            printer.printRecord(values);
        } catch (java.io.IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private String safe(String value) {
        String normalized = value == null ? "" : value;
        return sanitizer.sanitize(normalized);
    }

    private static String decimal(BigDecimal value) {
        return value == null ? "" : value.stripTrailingZeros().toPlainString();
    }

    private static void requireCoverage(ExportSnapshot snapshot, long parsed) {
        if (parsed != snapshot.context().totalRows()) {
            throw new IllegalStateException(
                "Push Quality export row coverage mismatch"
            );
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

    private final class PagedRows {

        private final ExportSnapshot snapshot;
        private List<ExportRow> page = List.of();
        private int pageOffset;
        private int afterRowNumber;
        private long delivered;
        private boolean exhausted;

        private PagedRows(ExportSnapshot snapshot) {
            this.snapshot = snapshot;
        }

        private Mono<ExportRow> next(long sourceRowNumber) {
            return nextIfSelected(sourceRowNumber)
                .flatMap(selected -> selected
                    .map(Mono::just)
                    .orElseGet(() -> Mono.error(
                        new IllegalStateException(
                            "Export row projection ended "
                                + "before source"
                        )
                    )));
        }

        private Mono<Optional<ExportRow>> nextIfSelected(
            long sourceRowNumber
        ) {
            return ensurePage().map(available -> {
                if (!available) {
                    return Optional.empty();
                }
                ExportRow row = page.get(pageOffset);
                if (row.rowNumber() < sourceRowNumber) {
                    throw new IllegalStateException(
                        "Export source and row projection are misaligned"
                    );
                }
                if (row.rowNumber() > sourceRowNumber) {
                    return Optional.empty();
                }
                pageOffset++;
                delivered++;
                return Optional.of(row);
            });
        }

        private Mono<Boolean> ensurePage() {
            if (pageOffset < page.size()) {
                return Mono.just(true);
            }
            if (exhausted) {
                return Mono.just(false);
            }
            return rows.loadRows(snapshot, afterRowNumber)
                .map(nextPage -> {
                    page = nextPage;
                    pageOffset = 0;
                    if (page.isEmpty()) {
                        exhausted = true;
                        return false;
                    }
                    afterRowNumber = page.getLast().rowNumber();
                    return true;
                });
        }

        private void requireComplete(long parsed) {
            long expected = snapshot.selectedRowCount();
            if (delivered != expected
                || parsed != snapshot.context().totalRows()
                || pageOffset != page.size()) {
                throw new IllegalStateException(
                    "Export row projection coverage is incomplete"
                );
            }
        }
    }

    private final class PagedEvaluatorRows {

        private final ExportSnapshot snapshot;
        private List<EvaluatorExportRow> page = List.of();
        private int pageOffset;
        private int afterRowNumber;
        private long delivered;
        private boolean exhausted;

        private PagedEvaluatorRows(ExportSnapshot snapshot) {
            this.snapshot = snapshot;
        }

        private Mono<Optional<EvaluatorExportRow>> nextIfSelected(
            long sourceRowNumber
        ) {
            return ensurePage().map(available -> {
                if (!available) {
                    return Optional.empty();
                }
                EvaluatorExportRow row = page.get(pageOffset);
                if (row.rowNumber() < sourceRowNumber) {
                    throw new IllegalStateException(
                        "Evaluator export source and row projection are misaligned"
                    );
                }
                if (row.rowNumber() > sourceRowNumber) {
                    return Optional.empty();
                }
                pageOffset++;
                delivered++;
                return Optional.of(row);
            });
        }

        private Mono<Boolean> ensurePage() {
            if (pageOffset < page.size()) {
                return Mono.just(true);
            }
            if (exhausted) {
                return Mono.just(false);
            }
            return rows.loadEvaluatorRows(snapshot, afterRowNumber)
                .map(nextPage -> {
                    page = nextPage;
                    pageOffset = 0;
                    if (page.isEmpty()) {
                        exhausted = true;
                        return false;
                    }
                    afterRowNumber = page.getLast().rowNumber();
                    return true;
                });
        }

        private void requireComplete(long parsed) {
            long expected = snapshot.selectedRowCount();
            if (delivered != expected
                || parsed != snapshot.context().totalRows()
                || pageOffset != page.size()) {
                throw new IllegalStateException(
                    "Evaluator export row projection coverage is incomplete"
                );
            }
        }
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private record AnnotatedLine(CsvRow source, ExportRow row) {
    }

    private record EvaluatorLine(
        CsvRow source,
        EvaluatorExportRow row
    ) {
    }

    private record CorrectedLine(
        CsvRow source,
        ExportRow row,
        CorrectedSelection selection,
        NormalizedContent replacement
    ) {
    }
}
