package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushCsvParserPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushRecipientHasher;
import com.svedentsov.qa.pushquality.application.PushExportPorts.ExportRepository;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvRow;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.CorrectedSelection;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRow;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSnapshot;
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
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

@Service
public final class PushExportCsvWriter {

    private static final String[] ANNOTATED_HEADER = {
            "user_id",
            "title",
            "description",
            "system_verdict",
            "effective_verdict",
            "quality_score",
            "max_severity",
            "issue_codes",
            "evidence",
            "recommendation_codes",
            "recommendation_summary",
            "claim_types",
            "cluster_id",
            "requires_human_review",
            "initial_row_evaluation_id",
            "evaluation_profile_version",
            "model_capability_profile_version",
            "model_fingerprint",
            "calibration_profile_version",
            "recommendation_policy_version"
    };
    private static final String[] CORRECTED_HEADER = {
            "user_id",
            "title",
            "description",
            "row_evaluation_id",
            "content_revision_id",
            "evaluation_profile_version",
            "model_capability_profile_version",
            "model_fingerprint",
            "calibration_profile_version",
            "recommendation_policy_version"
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
                                snapshot.context().columnMapping()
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
                                snapshot.context().columnMapping()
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

    private void printAnnotated(
            ExportSnapshot snapshot,
            CsvRow source,
            ExportRow row,
            CSVPrinter printer
    ) {
        verifySource(snapshot, source, row);
        print(printer, List.of(
                safe(source.userId()),
                safe(source.title()),
                safe(source.description()),
                safe(row.systemVerdict()),
                safe(row.effectiveVerdict()),
                decimal(row.qualityScore()),
                safe(row.maximumSeverity()),
                safe(String.join("|", row.issueCodes())),
                safe(row.evidenceJson()),
                safe(String.join("|", row.recommendationCodes())),
                safe(row.recommendationSummary()),
                safe(String.join("|", row.claimTypes())),
                row.clusterId() == null ? "" : row.clusterId().toString(),
                Boolean.toString(row.requiresHumanReview()),
                row.rowEvaluationId().toString(),
                Integer.toString(row.profileVersion()),
                safe(row.modelCapabilityProfileVersion()),
                safe(row.modelFingerprint()),
                safe(row.calibrationProfileVersion()),
                safe(row.recommendationPolicyVersion())
        ));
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
                ? source.title()
                : replacement.title();
        String description = replacement == null
                ? source.description()
                : replacement.description();
        print(printer, List.of(
                safe(source.userId()),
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
                        : selection.modelFingerprint()),
                safe(selection == null
                        ? row.calibrationProfileVersion()
                        : selection.calibrationProfileVersion()),
                safe(selection == null
                        ? row.recommendationPolicyVersion()
                        : selection.recommendationPolicyVersion())
        ));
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
                Normalizer.normalize(source.title(), Normalizer.Form.NFC),
                Normalizer.normalize(source.description(), Normalizer.Form.NFC)
        );
        String contentHash = PushContentFingerprints.normalizedContentHash(normalized);
        String userIdHmac = recipientHasher.hash(
                snapshot.context().projectId(),
                source.userId()
        );
        if (!expectedRowId.equals(row.rowId())
                || source.rowNumber() != row.rowNumber()
                || !contentHash.equals(row.contentHash())
                || !userIdHmac.equals(row.userIdHmac())) {
            throw new IllegalStateException(
                    "Push Quality export source snapshot mismatch"
            );
        }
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

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private record AnnotatedLine(CsvRow source, ExportRow row) {
    }

    private record CorrectedLine(
            CsvRow source,
            ExportRow row,
            CorrectedSelection selection,
            NormalizedContent replacement
    ) {
    }
}
