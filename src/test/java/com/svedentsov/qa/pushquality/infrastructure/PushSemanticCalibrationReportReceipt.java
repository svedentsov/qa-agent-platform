package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness.CalibrationReport;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationStatus;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Durable, privacy-minimal receipt for replaying calibration publication.
 */
final class PushSemanticCalibrationReportReceipt {

    static final String VERSION =
            "push-semantic-calibration-report-receipt-v1";
    private static final long MAX_RECEIPT_BYTES = 262_144L;

    private final ObjectMapper mapper;

    PushSemanticCalibrationReportReceipt() {
        this(new ObjectMapper().findAndRegisterModules());
    }

    PushSemanticCalibrationReportReceipt(ObjectMapper mapper) {
        this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    Path write(Path directory, CalibrationReport report) {
        Path requiredDirectory = Objects.requireNonNull(
                directory,
                "directory"
        ).toAbsolutePath().normalize();
        CalibrationReport requiredReport = eligible(report);
        try {
            Files.createDirectories(requiredDirectory);
            Path target = requiredDirectory.resolve(fileName(
                    requiredReport
            ));
            byte[] reportJson = mapper.writeValueAsBytes(
                    requiredReport
            );
            var receipt = new Receipt(
                    VERSION,
                    Instant.now(),
                    requiredReport.reportDigest(),
                    digest(reportJson),
                    requiredReport
            );
            byte[] receiptJson = mapper.writerWithDefaultPrettyPrinter()
                    .writeValueAsBytes(receipt);
            if (receiptJson.length > MAX_RECEIPT_BYTES) {
                throw new IllegalStateException(
                        "calibration receipt exceeds its size boundary"
                );
            }
            Path temporary = Files.createTempFile(
                    requiredDirectory,
                    ".pcqg-calibration-",
                    ".tmp"
            );
            try {
                Files.write(
                        temporary,
                        receiptJson,
                        StandardOpenOption.TRUNCATE_EXISTING
                );
                moveAtomically(temporary, target);
            } finally {
                Files.deleteIfExists(temporary);
            }
            if (!read(target).equals(requiredReport)) {
                throw new IllegalStateException(
                        "calibration receipt round-trip failed"
                );
            }
            return target;
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "could not persist calibration receipt",
                    exception
            );
        }
    }

    CalibrationReport read(Path path) {
        Path requiredPath = Objects.requireNonNull(
                path,
                "path"
        ).toAbsolutePath().normalize();
        try {
            if (!Files.isRegularFile(requiredPath)
                    || Files.size(requiredPath) > MAX_RECEIPT_BYTES) {
                throw new IllegalArgumentException(
                        "calibration receipt is missing or oversized"
                );
            }
            Receipt receipt = mapper.readValue(
                    Files.readAllBytes(requiredPath),
                    Receipt.class
            );
            if (!VERSION.equals(receipt.receiptVersion())
                    || receipt.writtenAt() == null
                    || receipt.reportDigest() == null
                    || receipt.reportJsonDigest() == null
                    || receipt.report() == null) {
                throw new IllegalArgumentException(
                        "calibration receipt envelope is invalid"
                );
            }
            CalibrationReport report = eligible(receipt.report());
            String reportJsonDigest = digest(
                    mapper.writeValueAsBytes(report)
            );
            if (!receipt.reportDigest().equals(report.reportDigest())
                    || !receipt.reportJsonDigest()
                    .equals(reportJsonDigest)) {
                throw new IllegalArgumentException(
                        "calibration receipt integrity check failed"
                );
            }
            return report;
        } catch (IOException exception) {
            throw new IllegalArgumentException(
                    "could not read calibration receipt",
                    exception
            );
        }
    }

    private static CalibrationReport eligible(CalibrationReport report) {
        CalibrationReport required = Objects.requireNonNull(
                report,
                "report"
        );
        if (required.status() != CalibrationStatus.CALIBRATED
                || !required.failures().isEmpty()) {
            throw new IllegalArgumentException(
                    "only calibrated reports can have a receipt"
            );
        }
        return required;
    }

    private static String fileName(CalibrationReport report) {
        return report.profile().taskType().name().toLowerCase(
                java.util.Locale.ROOT
        ) + "-" + report.reportDigest() + ".json";
    }

    private static void moveAtomically(Path source, Path target)
            throws IOException {
        try {
            Files.move(
                    source,
                    target,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
            );
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(
                    source,
                    target,
                    StandardCopyOption.REPLACE_EXISTING
            );
        }
    }

    private static String digest(byte[] value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256")
                            .digest(value)
            );
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(
                    "SHA-256 is unavailable",
                    exception
            );
        }
    }

    private record Receipt(
            String receiptVersion,
            Instant writtenAt,
            String reportDigest,
            String reportJsonDigest,
            CalibrationReport report
    ) {
    }
}
