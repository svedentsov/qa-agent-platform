package com.svedentsov.qa.pushquality.application.port.artifact;

import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.ArtifactCleanupPage;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.ArtifactOrphanCandidate;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.ArtifactOrphanCutoff;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.ArtifactReader;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.ArtifactRunCoordinate;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.ArtifactWriter;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.DatabaseCleanupConfirmation;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.ReactiveArtifactWriter;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.SourceArtifactKind;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.StagedLeaseCoordinate;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.StoredArtifact;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import org.reactivestreams.Publisher;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferFactory;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Project-scoped PostgreSQL storage for Push Quality payloads.
 *
 * <p>Shared artifact value objects remain in {@code PushEvaluationPorts}; this
 * vertical role is the only behavioral artifact-store boundary used by
 * application callers and adapters.</p>
 */
public interface PushArtifactStorePort {

    /** Versioned private intake envelope, distinct from the independent Golden corpus. */
    Mono<StoredArtifact> storeGoldenExecutionCandidate(
        UUID projectId,
        UUID goldenDatasetId,
        UUID candidateId,
        byte[] envelope
    );

    Mono<byte[]> readGoldenExecutionCandidate(
        UUID projectId,
        UUID goldenDatasetId,
        UUID candidateId,
        String locator
    );

    /** Only for an unreferenced, caller-owned candidate artifact after confirmed rollback/deduplication.
     * Never compensate an uncertain database commit by deleting its artifact. */
    Mono<Void> deleteUnreferencedGoldenExecutionCandidate(
        UUID projectId,
        UUID goldenDatasetId,
        UUID candidateId,
        String locator
    );

    Mono<StoredArtifact> storeSource(
        UUID projectId,
        UUID runId,
        Publisher<DataBuffer> content
    );

    <T> Mono<T> readSource(
        UUID projectId,
        UUID runId,
        ArtifactReader<T> reader
    );

    Flux<DataBuffer> streamSource(
        UUID projectId,
        UUID runId,
        DataBufferFactory buffers
    );

    Mono<Void> deleteSource(UUID projectId, UUID runId);

    /** Publish complete bytes once in PostgreSQL, or verify the exact existing value. */
    Mono<StoredArtifact> storeExactSource(
        UUID projectId,
        UUID runId,
        byte[] content
    );

    Mono<StoredArtifact> cloneSource(
        UUID projectId,
        UUID sourceRunId,
        UUID targetRunId
    );

    Mono<StoredArtifact> storeNormalizedRow(
        UUID projectId,
        UUID runId,
        UUID rowId,
        NormalizedContent content
    );

    Mono<StoredArtifact> stageNormalizedRow(
        UUID projectId,
        UUID runId,
        UUID leaseToken,
        UUID rowId,
        NormalizedContent content
    );

    Mono<Set<UUID>> promoteStagedNormalizedRows(
        UUID projectId,
        UUID runId,
        UUID leaseToken,
        List<UUID> rowIds
    );

    Mono<Void> deleteNormalizedRows(
        UUID projectId,
        UUID runId,
        List<UUID> rowIds
    );

    Mono<Void> deleteStagedNormalizedRows(
        UUID projectId,
        UUID runId,
        UUID leaseToken,
        List<UUID> rowIds
    );

    Mono<ArtifactCleanupPage> deleteNormalizedArtifactPage(
        ArtifactRunCoordinate run,
        int limit,
        DatabaseCleanupConfirmation confirmation
    );

    Mono<ArtifactCleanupPage> deleteRunStaging(
        StagedLeaseCoordinate lease,
        int limit,
        DatabaseCleanupConfirmation confirmation
    );

    Mono<Void> deleteSourceArtifact(
        ArtifactRunCoordinate run,
        SourceArtifactKind kind,
        DatabaseCleanupConfirmation confirmation
    );

    Mono<List<ArtifactOrphanCandidate>> findOrphanCandidates(
        ArtifactOrphanCutoff cutoff
    );

    Mono<Boolean> isRunStorageEmpty(
        ArtifactRunCoordinate run,
        DatabaseCleanupConfirmation confirmation
    );

    Mono<NormalizedContent> readNormalizedRow(
        UUID projectId,
        UUID runId,
        UUID rowId
    );

    Mono<NormalizedContent> readContentRevision(
        UUID projectId,
        UUID runId,
        String artifactLocator
    );

    Mono<StoredArtifact> storeGoldenDatasetImport(
        UUID projectId,
        UUID goldenDatasetId,
        UUID importId,
        byte[] plaintext
    );

    Mono<byte[]> readGoldenDatasetImport(
        UUID projectId,
        UUID goldenDatasetId,
        UUID importId,
        String artifactLocator
    );

    /**
     * Stores one bounded raw CSV body in the dedicated PostgreSQL import
     * staging relation.  Implementations must never spool it to the filesystem.
     */
    Mono<StoredArtifact> storeDatasetImportStagingSource(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        byte[] content,
        Instant expiresAt
    );

    Mono<byte[]> readDatasetImportStagingSource(
        UUID projectId,
        UUID datasetId,
        UUID importJobId
    );

    /** Stores the bounded, protected, payload-free validation report in PostgreSQL. */
    Mono<StoredArtifact> storeDatasetImportFailureReport(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        byte[] content,
        Instant expiresAt
    );

    Mono<byte[]> readDatasetImportFailureReport(
        UUID projectId,
        UUID datasetId,
        UUID importJobId
    );

    /**
     * Stores one completed bounded dataset export in PostgreSQL only.  The
     * corresponding durable job controls authorization and retention.
     */
    Mono<StoredArtifact> storeDatasetExportArtifact(
        UUID projectId,
        UUID datasetId,
        UUID exportJobId,
        byte[] content,
        Instant expiresAt
    );

    Mono<byte[]> readDatasetExportArtifact(
        UUID projectId,
        UUID datasetId,
        UUID exportJobId
    );

    Mono<StoredArtifact> storeGoldenDatasetSource(
        UUID projectId,
        UUID goldenDatasetId,
        UUID sourceItemId,
        NormalizedContent content
    );

    Mono<NormalizedContent> readGoldenDatasetSource(
        UUID projectId,
        UUID goldenDatasetId,
        UUID sourceItemId,
        String artifactLocator
    );

    Mono<StoredArtifact> writeExport(
        UUID projectId,
        UUID runId,
        UUID exportId,
        ArtifactWriter writer
    );

    Mono<StoredArtifact> writeExportReactive(
        UUID projectId,
        UUID runId,
        UUID exportId,
        ReactiveArtifactWriter writer
    );

    Flux<DataBuffer> streamExport(
        UUID projectId,
        UUID runId,
        UUID exportId,
        DataBufferFactory buffers
    );

    Mono<Void> deleteExport(UUID projectId, UUID runId, UUID exportId);

    Mono<StoredArtifact> writeEphemeralExport(
        UUID projectId,
        UUID runId,
        UUID spoolId,
        ArtifactWriter writer
    );

    Mono<StoredArtifact> writeEphemeralExportReactive(
        UUID projectId,
        UUID runId,
        UUID spoolId,
        ReactiveArtifactWriter writer
    );

    Flux<DataBuffer> streamEphemeralExport(
        UUID projectId,
        UUID runId,
        UUID spoolId,
        DataBufferFactory buffers
    );

    Mono<Void> deleteEphemeralExport(
        UUID projectId,
        UUID runId,
        UUID spoolId
    );

    Mono<Integer> deleteExpiredEphemeralExports(
        Instant createdBefore,
        int limit
    );
}
