package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushExportContracts.CorrectedSelection;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRow;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.EvaluatorExportRow;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRunContext;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportType;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushExportContracts.MANIFEST_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushExportContracts.ANNOTATED_CSV_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushExportContracts.CORRECTED_CSV_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushExportContracts.FORMULA_ESCAPE_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushExportContracts.NO_FORMULA_ESCAPE_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushExportContracts.SUMMARY_TEXT_SCHEMA_VERSION;

/**
 * Canonical logical manifest digest. Transport bytes, BOM, line endings,
 * compression, download timestamps and HTTP metadata never enter this digest.
 */
public final class PushReportFingerprint {

    private static final String CURRENT_SNAPSHOT = "CURRENT_RUN_PROJECTION";
    private static final String ALL_ROWS_FILTER = "ALL_ROWS";

    private PushReportFingerprint() {
    }

    public static String selectionFingerprint(
        UUID projectId,
        UUID runId,
        List<PushExportContracts.ExportSelection> selections
    ) {
        MessageDigest digest = sha256();
        value(digest, "push-export-selection-v1");
        value(digest, projectId);
        value(digest, runId);
        List<PushExportContracts.ExportSelection> ordered =
            (selections == null ? List.<PushExportContracts.ExportSelection>of() : selections)
                .stream()
                .sorted(Comparator
                    .comparing(PushExportContracts.ExportSelection::rowId)
                    .thenComparing(
                        PushExportContracts.ExportSelection::rowEvaluationId
                    ))
                .toList();
        integer(digest, ordered.size());
        ordered.forEach(selection -> {
            value(digest, selection.rowId());
            value(digest, selection.rowEvaluationId());
        });
        return hex(digest);
    }

    public static String reportFingerprint(
        ExportType type,
        ExportRunContext context,
        List<ExportRow> rows,
        List<CorrectedSelection> selections,
        String selectionFingerprint
    ) {
        Accumulator accumulator = accumulator(
            type,
            context,
            selections,
            selectionFingerprint
        );
        rows.stream()
            .sorted(Comparator.comparingInt(ExportRow::rowNumber))
            .forEach(accumulator::accept);
        return accumulator.finish();
    }

    public static Accumulator accumulator(
        ExportType type,
        ExportRunContext context,
        List<CorrectedSelection> selections,
        String selectionFingerprint
    ) {
        return new Accumulator(
            type,
            context,
            selections,
            selectionFingerprint,
            null,
            context.totalRows()
        );
    }

    public static Accumulator accumulator(
        ExportType type,
        PushExportContracts.ExportSnapshot snapshot
    ) {
        return new Accumulator(
            type,
            snapshot.context(),
            snapshot.correctedSelections(),
            snapshot.selectionFingerprint(),
            snapshot.rowSelection(),
            snapshot.selectedRowCount()
        );
    }

    public static final class Accumulator {

        private final MessageDigest digest = sha256();
        private final Map<UUID, CorrectedSelection> corrected = new HashMap<>();
        private final int expectedRows;
        private int lastRowNumber;
        private int rowCount;
        private boolean finished;

        private Accumulator(
            ExportType type,
            ExportRunContext context,
            List<CorrectedSelection> selections,
            String selectionFingerprint,
            PushMetricContracts.SnapshotSelection rowSelection,
            int expectedRows
        ) {
            ExportRunContext requiredContext = java.util.Objects.requireNonNull(
                context,
                "context"
            );
            if (expectedRows < 0
                || expectedRows > requiredContext.totalRows()) {
                throw new IllegalArgumentException(
                    "expected export row count is invalid"
                );
            }
            this.expectedRows = expectedRows;
            java.util.Objects.requireNonNull(type, "type");
            if (selectionFingerprint == null
                || !selectionFingerprint.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                    "selectionFingerprint must be lowercase SHA-256"
                );
            }
            for (CorrectedSelection selection :
                selections == null
                    ? List.<CorrectedSelection>of()
                    : selections) {
                if (corrected.put(selection.rowId(), selection) != null) {
                    throw new IllegalArgumentException(
                        "Corrected export selection contains duplicate rows"
                    );
                }
            }
            value(digest, MANIFEST_SCHEMA_VERSION);
            value(digest, type.name());
            value(digest, switch (type) {
                case ANNOTATED_CSV -> ANNOTATED_CSV_SCHEMA_VERSION;
                case EVALUATOR_RESULTS_CSV ->
                    PushExportContracts.EVALUATOR_RESULTS_CSV_SCHEMA_VERSION;
                case CORRECTED_CSV -> CORRECTED_CSV_SCHEMA_VERSION;
                case SUMMARY_TEXT -> SUMMARY_TEXT_SCHEMA_VERSION;
            });
            value(
                digest,
                type == ExportType.ANNOTATED_CSV
                    || type == ExportType.EVALUATOR_RESULTS_CSV
                    || type == ExportType.CORRECTED_CSV
                    ? FORMULA_ESCAPE_VERSION
                    : NO_FORMULA_ESCAPE_VERSION
            );
            value(digest, requiredContext.projectId());
            value(digest, requiredContext.runId());
            value(digest, requiredContext.sourceSha256());
            number(digest, requiredContext.decisionVersion());
            value(digest, requiredContext.configFingerprint());
            if (requiredContext.decisionPolicyVersion() != null) {
                value(digest, "PROFILE_DECISION_POLICY_V1");
                value(digest, requiredContext.decisionPolicyVersion());
                value(
                    digest,
                    requiredContext.decisionPolicySnapshotVersion()
                );
                value(digest, requiredContext.decisionPolicyDigest());
            }
            if (rowSelection == null) {
                value(digest, CURRENT_SNAPSHOT);
                value(digest, ALL_ROWS_FILTER);
            } else {
                value(digest, "IMMUTABLE_DASHBOARD_SNAPSHOT");
                number(digest, rowSelection.decisionVersion());
                value(digest, rowSelection.reviewCutoff().toString());
                value(digest, rowSelection.dataWatermark().toString());
                value(digest, rowSelection.filterFingerprint());
            }
            value(digest, selectionFingerprint);
            integer(digest, requiredContext.totalRows());
            integer(digest, expectedRows);
        }

        public void accept(ExportRow row) {
            if (finished) {
                throw new IllegalStateException(
                    "Report fingerprint is already complete"
                );
            }
            java.util.Objects.requireNonNull(row, "row");
            if (row.rowNumber() <= lastRowNumber) {
                throw new IllegalArgumentException(
                    "Export rows must have unique ascending row numbers"
                );
            }
            lastRowNumber = row.rowNumber();
            rowCount++;
            CorrectedSelection selection = corrected.remove(row.rowId());
            value(digest, row.rowId());
            value(digest, row.originRowId());
            integer(digest, row.rowNumber());
            value(
                digest,
                selection == null ? row.rowEvaluationId() : selection.rowEvaluationId()
            );
            value(
                digest,
                selection == null ? null : selection.contentRevisionId()
            );
            value(
                digest,
                selection == null ? row.contentHash() : selection.contentHash()
            );
            value(
                digest,
                selection == null ? row.systemVerdict() : selection.systemVerdict()
            );
            value(digest, selection == null ? row.effectiveVerdict() : null);
            decimal(
                digest,
                selection == null ? row.qualityScore() : selection.qualityScore()
            );
            value(
                digest,
                selection == null ? row.maximumSeverity() : selection.maximumSeverity()
            );
            values(
                digest,
                selection == null ? row.issueCodes() : selection.issueCodes()
            );
            value(
                digest,
                selection == null ? row.evidenceJson() : null
            );
            values(
                digest,
                selection == null ? row.claimTypes() : List.of()
            );
            value(
                digest,
                selection == null ? row.clusterId() : null
            );
            integer(
                digest,
                selection == null && row.requiresHumanReview() ? 1 : 0
            );
            integer(
                digest,
                selection == null ? row.profileVersion() : selection.profileVersion()
            );
            value(
                digest,
                selection == null ? row.ruleVersion() : selection.ruleVersion()
            );
            value(
                digest,
                selection == null
                    ? row.modelCapabilityProfileVersion()
                    : selection.modelCapabilityProfileVersion()
            );
            value(
                digest,
                selection == null
                    ? row.modelFingerprint()
                    : selection.modelFingerprint()
            );
            if (row.evaluatorResultsJson() != null) {
                value(digest, "EVALUATOR_RESULTS_V1");
                value(digest, row.evaluatorResultsJson());
            }
        }

        public void accept(EvaluatorExportRow row) {
            if (finished) {
                throw new IllegalStateException(
                    "Report fingerprint is already complete"
                );
            }
            java.util.Objects.requireNonNull(row, "row");
            if (!corrected.isEmpty()) {
                throw new IllegalStateException(
                    "Evaluator-results export cannot contain corrections"
                );
            }
            if (row.rowNumber() <= lastRowNumber) {
                throw new IllegalArgumentException(
                    "Export rows must have unique ascending row numbers"
                );
            }
            lastRowNumber = row.rowNumber();
            rowCount++;
            value(digest, row.rowId());
            integer(digest, row.rowNumber());
            value(digest, row.contentHash());
            value(digest, row.rowStatus());
            value(digest, row.effectiveVerdict());
            decimal(digest, row.qualityScore());
            value(digest, "EVALUATOR_RESULTS_V2");
            value(digest, row.evaluatorResultsJson());
        }

        public String finish() {
            if (finished) {
                throw new IllegalStateException(
                    "Report fingerprint is already complete"
                );
            }
            finished = true;
            if (rowCount != expectedRows || !corrected.isEmpty()) {
                throw new IllegalStateException(
                    "Export fingerprint row coverage is incomplete"
                );
            }
            return hex(digest);
        }
    }

    private static void values(MessageDigest digest, List<String> values) {
        integer(digest, values.size());
        values.forEach(value -> value(digest, value));
    }

    private static void decimal(MessageDigest digest, BigDecimal value) {
        value(digest, value == null ? null : value.stripTrailingZeros().toPlainString());
    }

    private static void integer(MessageDigest digest, int value) {
        digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(value).array());
    }

    private static void number(MessageDigest digest, long value) {
        digest.update(ByteBuffer.allocate(Long.BYTES).putLong(value).array());
    }

    private static void value(MessageDigest digest, UUID value) {
        value(digest, value == null ? null : value.toString());
    }

    private static void value(MessageDigest digest, String value) {
        if (value == null) {
            digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(-1).array());
            return;
        }
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
        digest.update(bytes);
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static String hex(MessageDigest digest) {
        return HexFormat.of().formatHex(digest.digest());
    }
}
