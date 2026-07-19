package com.svedentsov.qa.audit.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Publishes an identifier-free run report and a deliberately separate restricted
 * resume checkpoint. The aggregate report is moved last and therefore acts as the
 * publication marker for the pair.
 */
@Component
public class IamAuditBackfillArtifactWriter {

    private static final Set<PosixFilePermission> OWNER_READ_WRITE =
            PosixFilePermissions.fromString("rw-------");

    private final ObjectMapper objectMapper;

    public IamAuditBackfillArtifactWriter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public void write(
            Path reportOutputPath,
            Path checkpointOutputPath,
            IamAuditBackfillRequest request,
            IamAuditBackfillReport report
    ) {
        if (reportOutputPath == null || checkpointOutputPath == null
                || request == null || report == null) {
            throw new IllegalArgumentException("IAM Audit backfill artifact inputs are required");
        }
        Path reportTarget = reportOutputPath.toAbsolutePath().normalize();
        Path checkpointTarget = checkpointOutputPath.toAbsolutePath().normalize();
        if (reportTarget.equals(checkpointTarget)) {
            throw new IllegalArgumentException(
                    "IAM Audit backfill report and checkpoint paths must be different"
            );
        }
        rejectSymlink(reportTarget, "report");
        rejectSymlink(checkpointTarget, "checkpoint");

        Path reportParent = requiredParent(reportTarget, "report");
        Path checkpointParent = requiredParent(checkpointTarget, "checkpoint");
        try {
            Files.createDirectories(reportParent);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to create IAM Audit backfill report directory", exception);
        }
        if (!Files.isDirectory(checkpointParent, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalStateException(
                    "IAM Audit backfill checkpoint directory must be pre-provisioned"
            );
        }

        Path reportTemporary = null;
        Path checkpointTemporary = null;
        try {
            reportTemporary = Files.createTempFile(reportParent, ".iam-audit-backfill-report-", ".tmp");
            checkpointTemporary = Files.createTempFile(
                    checkpointParent, ".iam-audit-backfill-checkpoint-", ".tmp"
            );
            restrictToOwner(checkpointTemporary);
            objectMapper.writerWithDefaultPrettyPrinter()
                    .writeValue(reportTemporary.toFile(), aggregate(request, report));
            objectMapper.writerWithDefaultPrettyPrinter()
                    .writeValue(checkpointTemporary.toFile(), checkpoint(report));
            restrictToOwner(checkpointTemporary);

            moveAtomically(checkpointTemporary, checkpointTarget);
            checkpointTemporary = null;
            restrictToOwner(checkpointTarget);
            moveAtomically(reportTemporary, reportTarget);
            reportTemporary = null;
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to publish IAM Audit backfill artifacts", exception);
        } finally {
            deleteQuietly(reportTemporary);
            deleteQuietly(checkpointTemporary);
        }
    }

    private ObjectNode aggregate(IamAuditBackfillRequest request, IamAuditBackfillReport report) {
        validateCheckpointConsistency(report);
        ObjectNode root = objectMapper.createObjectNode();
        root.put("schemaVersion", 1);
        root.put("evidenceType", "AUDIT_IAM_BACKFILL_RUN_REPORT");
        root.put("generatedAt", report.generatedAt().toString());
        root.put("dryRun", report.dryRun());
        root.put("explicitSnapshotBound", request.checkpoint() != null);
        root.put("snapshotAvailable", report.snapshotUpperBound() != null);
        root.put("exhausted", report.exhausted());
        root.put("healthy", report.healthy());
        root.put("resumeRequired", !report.exhausted());
        root.put("batchSize", request.batchSize());
        root.put("maxBatches", request.maxBatches());
        root.put("batches", report.batches());
        root.put("scannedRows", report.scannedRows());
        root.put("mappedEvents", report.mappedEvents());
        root.put("eligibleEvents", report.eligibleEvents());
        root.put("writtenEvents", report.writtenEvents());
        root.put("skippedNativeEvents", report.skippedNativeEvents());
        root.put("skippedExistingBackfillEvents", report.skippedExistingBackfillEvents());
        root.put("skippedOtherExistingEvents", report.skippedOtherExistingEvents());
        root.put("conflictingEvents", report.conflictingEvents());
        root.put("unmappableRows", report.unmappableRows());
        ObjectNode unmappable = root.putObject("unmappableByCode");
        for (Map.Entry<String, Long> entry : new TreeMap<>(report.unmappableByCode()).entrySet()) {
            unmappable.put(entry.getKey(), entry.getValue());
        }
        root.put("expectedEvents", report.expectedEvents());
        root.put("actualEvents", report.actualEvents());
        root.put("missingEvents", report.missingEvents());
        root.put("coverageKnown", report.coverageKnown());
        root.put("coverageComplete", report.coverageComplete());
        root.put("containsIdentifiers", false);
        return root;
    }

    private ObjectNode checkpoint(IamAuditBackfillReport report) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("schemaVersion", 1);
        root.put("checkpointType", "AUDIT_IAM_BACKFILL_RESUME_CHECKPOINT");
        root.put("generatedAt", report.generatedAt().toString());
        root.put("exhausted", report.exhausted());
        position(root, "snapshotUpperBound", report.snapshotUpperBound());
        position(
                root,
                "resumeCursor",
                report.nextCheckpoint() == null ? null : report.nextCheckpoint().lastProcessed()
        );
        root.put("containsIdentifiers", true);
        root.put("releaseEvidence", false);
        return root;
    }

    private void position(ObjectNode root, String field, IamAuditBackfillPosition value) {
        if (value == null) {
            root.putNull(field);
            return;
        }
        ObjectNode position = root.putObject(field);
        position.put("occurredAt", value.occurredAt().toString());
        position.put("eventId", value.eventId().toString());
    }

    private void validateCheckpointConsistency(IamAuditBackfillReport report) {
        if (report.nextCheckpoint() != null
                && !report.nextCheckpoint().upperBound().equals(report.snapshotUpperBound())) {
            throw new IllegalArgumentException(
                    "IAM Audit backfill report checkpoint does not match its snapshot upper bound"
            );
        }
    }

    private static Path requiredParent(Path path, String kind) {
        Path parent = path.getParent();
        if (parent == null) {
            throw new IllegalArgumentException("IAM Audit backfill " + kind + " path has no parent");
        }
        return parent;
    }

    private static void rejectSymlink(Path path, String kind) {
        if (Files.isSymbolicLink(path)) {
            throw new IllegalArgumentException(
                    "IAM Audit backfill " + kind + " path must not be a symbolic link"
            );
        }
    }

    private static void restrictToOwner(Path path) throws IOException {
        if (Files.getFileStore(path).supportsFileAttributeView("posix")) {
            Files.setPosixFilePermissions(path, OWNER_READ_WRITE);
            return;
        }
        AclFileAttributeView acl = Files.getFileAttributeView(
                path, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS
        );
        if (acl != null) {
            UserPrincipal owner = Files.getOwner(path, LinkOption.NOFOLLOW_LINKS);
            AclEntry ownerOnly = AclEntry.newBuilder()
                    .setType(AclEntryType.ALLOW)
                    .setPrincipal(owner)
                    .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                    .build();
            acl.setAcl(List.of(ownerOnly));
            return;
        }
        throw new IOException("Unable to restrict IAM Audit backfill checkpoint to its owner");
    }

    private static void moveAtomically(Path source, Path target) throws IOException {
        try {
            Files.move(
                    source,
                    target,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
            );
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // Preserve the original publication failure; the temporary path contains no log output.
        }
    }
}
