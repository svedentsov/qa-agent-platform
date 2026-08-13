package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptArtifactPort;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptArtifactPort.EvaluatorPromptArtifactCoordinate;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptArtifactPort.StoredEvaluatorPromptArtifact;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Completes the filesystem half of the one-time PCQG-E11 V606 purge.
 *
 * <p>The database migration owns target discovery and records exact immutable
 * coordinates before deleting relational rows. Startup is deliberately
 * fail-closed: the application is not marked ready while a recorded artifact
 * cannot be safely removed from the configured storage boundary.</p>
 */
@Component
public final class PushNumericCutoverArtifactCleanup
    implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(
        PushNumericCutoverArtifactCleanup.class
    );
    private static final Duration CLEANUP_TIMEOUT = Duration.ofMinutes(15);
    private static final String MIGRATION_VERSION = "V606";

    private final DatabaseClient database;
    private final PushEvaluatorPromptArtifactPort promptArtifacts;
    private final PushQualityStorageProperties storage;

    public PushNumericCutoverArtifactCleanup(
        DatabaseClient database,
        PushEvaluatorPromptArtifactPort promptArtifacts,
        PushQualityStorageProperties storage
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.promptArtifacts = Objects.requireNonNull(
            promptArtifacts,
            "promptArtifacts"
        );
        this.storage = Objects.requireNonNull(storage, "storage");
    }

    @Override
    public void run(ApplicationArguments args) {
        List<PendingArtifact> pending = database.sql("""
                SELECT artifact.artifact_kind,
                       artifact.project_id,
                       artifact.run_id,
                       artifact.evaluator_code,
                       artifact.artifact_id,
                       artifact.artifact_locator,
                       artifact.plaintext_sha256,
                       artifact.plaintext_bytes
                  FROM push_numeric_cutover_purge_artifacts artifact
                  JOIN push_numeric_cutover_purge_manifests manifest
                    ON manifest.id = artifact.purge_id
                 WHERE manifest.migration_version = :migrationVersion
                   AND artifact.deletion_state = 'PENDING'
                 ORDER BY artifact.artifact_kind, artifact.id
                """)
            .bind("migrationVersion", MIGRATION_VERSION)
            .map((row, metadata) -> new PendingArtifact(
                row.get("artifact_kind", String.class),
                row.get("project_id", UUID.class),
                row.get("run_id", UUID.class),
                row.get("evaluator_code", String.class),
                row.get("artifact_id", UUID.class),
                row.get("artifact_locator", String.class),
                row.get("plaintext_sha256", String.class),
                row.get("plaintext_bytes", Integer.class)
            ))
            .all()
            .collectList()
            .block(CLEANUP_TIMEOUT);

        if (pending == null || pending.isEmpty()) {
            return;
        }
        for (PendingArtifact artifact : pending) {
            delete(artifact);
        }
        Long updated = database.sql("""
                UPDATE push_numeric_cutover_purge_artifacts artifact
                   SET deletion_state = 'DELETED',
                       deleted_at = clock_timestamp(),
                       error_text = NULL
                  FROM push_numeric_cutover_purge_manifests manifest
                 WHERE manifest.id = artifact.purge_id
                   AND manifest.migration_version = :migrationVersion
                   AND artifact.deletion_state = 'PENDING'
                """)
            .bind("migrationVersion", MIGRATION_VERSION)
            .fetch()
            .rowsUpdated()
            .block(CLEANUP_TIMEOUT);
        if (updated == null || updated != pending.size()) {
            throw new IllegalStateException(
                "Numeric cutover artifact cleanup ledger count drift"
            );
        }
        log.info(
            "Completed PCQG-E11 filesystem purge for {} artifacts",
            updated
        );
    }

    private void delete(PendingArtifact artifact) {
        switch (artifact.kind()) {
            case "PROMPT_ARTIFACT" -> promptArtifacts.delete(
                    new EvaluatorPromptArtifactCoordinate(
                        artifact.projectId(),
                        artifact.evaluatorCode(),
                        artifact.artifactId()
                    ),
                    new StoredEvaluatorPromptArtifact(
                        artifact.locator(),
                        artifact.plaintextSha256(),
                        artifact.plaintextBytes()
                    )
                )
                .block(CLEANUP_TIMEOUT);
            case "RUN_DIRECTORY" -> deleteRunDirectory(
                storage.root(),
                artifact.projectId(),
                artifact.runId(),
                artifact.locator()
            );
            default -> throw new IllegalStateException(
                "Unsupported numeric cutover artifact kind"
            );
        }
    }

    static void deleteRunDirectory(
        Path root,
        UUID projectId,
        UUID runId,
        String locator
    ) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(runId, "runId");
        String expected = "pushquality://projects/" + projectId
            + "/runs/" + runId;
        if (!expected.equals(locator)) {
            throw new IllegalArgumentException(
                "Numeric cutover run artifact locator mismatch"
            );
        }
        Path normalizedRoot = root.toAbsolutePath().normalize();
        Path sourceTarget = normalizedRoot.resolve(projectId.toString())
            .resolve(runId.toString())
            .normalize();
        Path semanticTarget = normalizedRoot.resolve("projects")
            .resolve(projectId.toString())
            .resolve("runs")
            .resolve(runId.toString())
            .normalize();
        deleteExactDirectory(normalizedRoot, sourceTarget);
        deleteExactDirectory(normalizedRoot, semanticTarget);
    }

    private static void deleteExactDirectory(Path root, Path target) {
        PushQualityFilesystemPath.confined(
            root,
            target,
            "Numeric cutover run directory"
        );
        if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        PushQualityFilesystemPath.rejectSymlinkChain(
            target,
            "Numeric cutover run directory"
        );
        try {
            Files.walkFileTree(target, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(
                    Path file,
                    BasicFileAttributes attributes
                ) throws IOException {
                    if (attributes.isSymbolicLink()
                        || Files.isSymbolicLink(file)) {
                        throw new IOException(
                            "Numeric cutover artifact symlink is forbidden"
                        );
                    }
                    Files.delete(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(
                    Path directory,
                    IOException error
                ) throws IOException {
                    if (error != null) {
                        throw error;
                    }
                    Files.delete(directory);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException error) {
            throw new IllegalStateException(
                "Numeric cutover run artifact cleanup failed",
                error
            );
        }
    }

    private record PendingArtifact(
        String kind,
        UUID projectId,
        UUID runId,
        String evaluatorCode,
        UUID artifactId,
        String locator,
        String plaintextSha256,
        Integer plaintextBytes
    ) {

        private PendingArtifact {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(locator, "locator");
        }
    }
}
