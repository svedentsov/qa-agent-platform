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
 * Owner-specific port for encrypted Push Quality artifacts.
 *
 * <p>Shared artifact value objects remain in {@code PushEvaluationPorts}; this
 * vertical role is the only behavioral artifact-store boundary used by
 * application callers and adapters.</p>
 */
public interface PushArtifactStorePort {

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

    default Mono<StoredArtifact> cloneSource(
        UUID projectId,
        UUID sourceRunId,
        UUID targetRunId
    ) {
        return Mono.error(new UnsupportedOperationException(
            "Source artifact cloning is not supported"
        ));
    }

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

    Mono<Boolean> deleteEmptyRunDirectories(
        ArtifactRunCoordinate run,
        DatabaseCleanupConfirmation confirmation
    );

    Mono<NormalizedContent> readNormalizedRow(
        UUID projectId,
        UUID runId,
        UUID rowId
    );

    default Mono<NormalizedContent> readContentRevision(
        UUID projectId,
        UUID runId,
        String encryptedArtifactLocator
    ) {
        return Mono.error(new UnsupportedOperationException(
            "Content revision reads are not supported"
        ));
    }

    default Mono<StoredArtifact> storeGoldenSource(
        UUID projectId,
        UUID programId,
        UUID sourceItemId,
        NormalizedContent content
    ) {
        return Mono.error(new UnsupportedOperationException(
            "Golden source storage is not supported"
        ));
    }

    default Mono<NormalizedContent> readGoldenSource(
        UUID projectId,
        UUID programId,
        UUID sourceItemId,
        String encryptedArtifactLocator
    ) {
        return Mono.error(new UnsupportedOperationException(
            "Golden source reads are not supported"
        ));
    }

    default Mono<Void> deleteGoldenSource(
        UUID projectId,
        UUID programId,
        UUID sourceItemId
    ) {
        return Mono.error(new UnsupportedOperationException(
            "Golden source cleanup is not supported"
        ));
    }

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
