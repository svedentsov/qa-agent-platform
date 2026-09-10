package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluationPorts
    .StoredArtifact;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
    .NormalizedContent;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.io.ByteArrayInputStream;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Canonical database storage for every persisted Golden dataset value and
 * import payload, including source-derived artifacts of dataset test runs.
 */
@Component
public final class PostgresPushQualityDatasetArtifactStore
    extends PostgresPushDatasetRunArtifactStore {

    private static final int MAX_EXECUTION_CANDIDATE_BYTES = 65_536;
    private static final Set<String> DATASET_PARTITIONS = Set.of(
        "imports", "source", "execution-candidates"
    );

    private record StoredPayload(
        byte[] payload,
        String sha256,
        String referenceSha256,
        long size
    ) {
        private StoredPayload {
            payload = payload.clone();
        }
    }

    private final DatabaseClient database;

    public PostgresPushQualityDatasetArtifactStore(
        DatabaseClient database
    ) {
        super(database);
        this.database = Objects.requireNonNull(database, "database");
    }

    @Override
    public Mono<StoredArtifact> storeGoldenSource(
        UUID projectId,
        UUID programId,
        UUID sourceItemId,
        NormalizedContent content
    ) {
        Objects.requireNonNull(content, "content");
        return encode(content).flatMap(payload -> store(
            projectId, "GOLDEN_PROGRAM_SOURCE", programId, sourceItemId,
            goldenSourceLocator(projectId, programId, sourceItemId), payload,
            PushContentFingerprints.normalizedContentHash(content)
        ));
    }

    @Override
    public Mono<NormalizedContent> readGoldenSource(
        UUID projectId,
        UUID programId,
        UUID sourceItemId,
        String locator
    ) {
        return requireLocator(
            goldenSourceLocator(projectId, programId, sourceItemId), locator,
            "Golden source locator does not match its project/program/item"
        ).then(read(
            projectId, "GOLDEN_PROGRAM_SOURCE", programId, sourceItemId
        )).flatMap(this::decode);
    }

    @Override
    public Mono<Void> deleteGoldenSource(
        UUID projectId,
        UUID programId,
        UUID sourceItemId
    ) {
        return delete(
            projectId, "GOLDEN_PROGRAM_SOURCE", programId, sourceItemId
        );
    }

    @Override
    public Mono<StoredArtifact> storeGoldenDatasetImport(
        UUID projectId,
        UUID goldenDatasetId,
        UUID importId,
        byte[] plaintext
    ) {
        Objects.requireNonNull(plaintext, "plaintext");
        String locator = goldenDatasetLocator(
            projectId, goldenDatasetId, "imports", importId
        );
        return store(
            projectId, "GOLDEN_DATASET_IMPORT", goldenDatasetId, importId,
            locator, plaintext
        );
    }

    @Override
    public Mono<byte[]> readGoldenDatasetImport(
        UUID projectId,
        UUID goldenDatasetId,
        UUID importId,
        String locator
    ) {
        return requireLocator(
            goldenDatasetLocator(
                projectId, goldenDatasetId, "imports", importId
            ),
            locator,
            "Golden dataset import locator does not match its owner"
        ).then(read(
            projectId, "GOLDEN_DATASET_IMPORT", goldenDatasetId, importId
        ));
    }

    @Override
    public Mono<StoredArtifact> storeGoldenDatasetSource(
        UUID projectId,
        UUID goldenDatasetId,
        UUID sourceItemId,
        NormalizedContent content
    ) {
        Objects.requireNonNull(content, "content");
        String locator = goldenDatasetLocator(
            projectId, goldenDatasetId, "source", sourceItemId
        );
        return encode(content).flatMap(payload -> store(
            projectId, "GOLDEN_DATASET_SOURCE", goldenDatasetId,
            sourceItemId, locator, payload,
            PushContentFingerprints.normalizedContentHash(content)
        ));
    }

    @Override
    public Mono<NormalizedContent> readGoldenDatasetSource(
        UUID projectId,
        UUID goldenDatasetId,
        UUID sourceItemId,
        String locator
    ) {
        return requireLocator(
            goldenDatasetLocator(
                projectId, goldenDatasetId, "source", sourceItemId
            ),
            locator,
            "Golden dataset source locator does not match its owner"
        ).then(read(
            projectId, "GOLDEN_DATASET_SOURCE", goldenDatasetId, sourceItemId
        )).flatMap(this::decode);
    }

    @Override
    public Mono<StoredArtifact> storeGoldenExecutionCandidate(
        UUID projectId,
        UUID goldenDatasetId,
        UUID candidateId,
        byte[] envelope
    ) {
        Objects.requireNonNull(envelope, "envelope");
        if (envelope.length < 1
            || envelope.length > MAX_EXECUTION_CANDIDATE_BYTES) {
            return Mono.error(new IllegalArgumentException(
                "Golden candidate envelope size is invalid"
            ));
        }
        String locator = goldenDatasetLocator(
            projectId, goldenDatasetId, "execution-candidates", candidateId
        );
        return store(
            projectId, "GOLDEN_EXECUTION_CANDIDATE", goldenDatasetId,
            candidateId, locator, envelope
        );
    }

    @Override
    public Mono<byte[]> readGoldenExecutionCandidate(
        UUID projectId,
        UUID goldenDatasetId,
        UUID candidateId,
        String locator
    ) {
        return requireLocator(
            goldenDatasetLocator(
                projectId, goldenDatasetId, "execution-candidates",
                candidateId
            ),
            locator,
            "Golden candidate locator does not match its owner"
        ).then(read(
            projectId, "GOLDEN_EXECUTION_CANDIDATE", goldenDatasetId,
            candidateId
        ));
    }

    @Override
    public Mono<Void> deleteUnreferencedGoldenExecutionCandidate(
        UUID projectId,
        UUID goldenDatasetId,
        UUID candidateId,
        String locator
    ) {
        return requireLocator(
            goldenDatasetLocator(
                projectId, goldenDatasetId, "execution-candidates",
                candidateId
            ),
            locator,
            "Golden candidate locator does not match its owner"
        ).then(delete(
            projectId, "GOLDEN_EXECUTION_CANDIDATE", goldenDatasetId,
            candidateId
        ));
    }

    private Mono<StoredArtifact> store(
        UUID projectId,
        String artifactKind,
        UUID scopeId,
        UUID artifactId,
        String locator,
        byte[] plaintext
    ) {
        return store(
            projectId, artifactKind, scopeId, artifactId, locator, plaintext,
            sha256(plaintext)
        );
    }

    private Mono<StoredArtifact> store(
        UUID projectId,
        String artifactKind,
        UUID scopeId,
        UUID artifactId,
        String locator,
        byte[] plaintext,
        String referenceSha256
    ) {
        requireCoordinates(projectId, artifactKind, scopeId, artifactId);
        Objects.requireNonNull(plaintext, "plaintext");
        if (plaintext.length == 0) {
            return Mono.error(new IllegalArgumentException(
                "Golden dataset artifact cannot be empty"
            ));
        }
        byte[] snapshot = plaintext.clone();
        String sha256 = sha256(snapshot);
        if (referenceSha256 == null
            || !referenceSha256.matches("[0-9a-f]{64}")) {
            return Mono.error(new IllegalArgumentException(
                "Golden dataset reference hash is invalid"
            ));
        }
        return database.sql("""
                INSERT INTO push_quality_dataset_artifacts (
                    project_id, artifact_kind, scope_id, artifact_id,
                    payload, content_sha256, reference_sha256,
                    content_length, created_at
                ) VALUES (
                    :projectId, :artifactKind, :scopeId, :artifactId,
                    :payload, :contentSha256, :referenceSha256,
                    :contentLength,
                    clock_timestamp()
                )
                ON CONFLICT (project_id, artifact_kind, scope_id, artifact_id)
                DO NOTHING
                """)
            .bind("projectId", projectId)
            .bind("artifactKind", artifactKind)
            .bind("scopeId", scopeId)
            .bind("artifactId", artifactId)
            .bind("payload", snapshot)
            .bind("contentSha256", sha256)
            .bind("referenceSha256", referenceSha256)
            .bind("contentLength", (long) snapshot.length)
            .fetch().rowsUpdated()
            .then(readStored(projectId, artifactKind, scopeId, artifactId))
            .map(stored -> {
                if (!sha256.equals(stored.sha256())
                    || !referenceSha256.equals(stored.referenceSha256())
                    || stored.size() != snapshot.length
                    || !Arrays.equals(snapshot, stored.payload())) {
                    throw new IllegalStateException(
                        "Golden dataset artifact is immutable"
                    );
                }
                return new StoredArtifact(locator, sha256, snapshot.length);
            });
    }

    private Mono<byte[]> read(
        UUID projectId,
        String artifactKind,
        UUID scopeId,
        UUID artifactId
    ) {
        requireCoordinates(projectId, artifactKind, scopeId, artifactId);
        return readStored(projectId, artifactKind, scopeId, artifactId)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Golden dataset artifact is missing from PostgreSQL"
            )))
            .map(stored -> stored.payload().clone());
    }

    private Mono<StoredPayload> readStored(
        UUID projectId,
        String artifactKind,
        UUID scopeId,
        UUID artifactId
    ) {
        return database.sql("""
                SELECT payload, content_sha256, reference_sha256,
                       content_length
                  FROM push_quality_dataset_artifacts
                 WHERE project_id = :projectId
                   AND artifact_kind = :artifactKind
                   AND scope_id = :scopeId
                   AND artifact_id = :artifactId
                """)
            .bind("projectId", projectId)
            .bind("artifactKind", artifactKind)
            .bind("scopeId", scopeId)
            .bind("artifactId", artifactId)
            .map((row, ignored) -> new StoredPayload(
                Objects.requireNonNull(row.get("payload", byte[].class)),
                Objects.requireNonNull(
                    row.get("content_sha256", String.class)
                ),
                Objects.requireNonNull(
                    row.get("reference_sha256", String.class)
                ),
                Objects.requireNonNull(
                    row.get("content_length", Long.class)
                )
            ))
            .one().map(stored -> {
                if (stored.size() != stored.payload().length || !stored.sha256().equals(sha256(stored.payload()))) {
                    throw new IllegalStateException("GOLDEN_DATASET_ARTIFACT_INTEGRITY_MISMATCH");
                }
                return stored;
            });
    }

    private Mono<Void> delete(
        UUID projectId,
        String artifactKind,
        UUID scopeId,
        UUID artifactId
    ) {
        requireCoordinates(projectId, artifactKind, scopeId, artifactId);
        return database.sql("""
                DELETE FROM push_quality_dataset_artifacts
                 WHERE project_id = :projectId
                   AND artifact_kind = :artifactKind
                   AND scope_id = :scopeId
                   AND artifact_id = :artifactId
                """)
            .bind("projectId", projectId)
            .bind("artifactKind", artifactKind)
            .bind("scopeId", scopeId)
            .bind("artifactId", artifactId)
            .fetch().rowsUpdated()
            .then();
    }

    private Mono<byte[]> encode(NormalizedContent content) {
        return Mono.fromCallable(() -> PushNormalizedContentCodec.encode(content));
    }

    private Mono<NormalizedContent> decode(byte[] payload) {
        return Mono.fromCallable(() -> PushNormalizedContentCodec.decode(
            new ByteArrayInputStream(payload)
        ));
    }

    private static Mono<Void> requireLocator(
        String expected,
        String actual,
        String message
    ) {
        return expected.equals(actual)
            ? Mono.empty()
            : Mono.error(new IllegalArgumentException(message));
    }

    private static void requireCoordinates(
        UUID projectId,
        String artifactKind,
        UUID scopeId,
        UUID artifactId
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(artifactKind, "artifactKind");
        Objects.requireNonNull(scopeId, "scopeId");
        Objects.requireNonNull(artifactId, "artifactId");
    }

    private static String goldenSourceLocator(
        UUID projectId,
        UUID programId,
        UUID sourceItemId
    ) {
        requireCoordinates(
            projectId, "GOLDEN_PROGRAM_SOURCE", programId, sourceItemId
        );
        return "pushquality://projects/" + projectId + "/golden/"
            + programId + "/source/" + sourceItemId;
    }

    private static String goldenDatasetLocator(
        UUID projectId,
        UUID goldenDatasetId,
        String partition,
        UUID artifactId
    ) {
        if (!DATASET_PARTITIONS.contains(partition)) {
            throw new IllegalArgumentException(
                "Golden dataset artifact partition is invalid"
            );
        }
        requireCoordinates(
            projectId, "GOLDEN_DATASET_" + partition, goldenDatasetId,
            artifactId
        );
        return "pushquality://projects/" + projectId
            + "/golden-datasets/" + goldenDatasetId + "/" + partition
            + "/" + artifactId;
    }

    private static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(value)
            );
        } catch (Exception exception) {
            throw new IllegalStateException(
                "SHA-256 is unavailable", exception
            );
        }
    }
}
