package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushExportContracts.ClaimedExport;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.CorrectedSelection;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportJob;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRow;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRunContext;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSelection;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSnapshot;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotSelection;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.StoredArtifact;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class PushExportPorts {

    private PushExportPorts() {
    }

    public interface ExportRepository {

        Mono<Instant> databaseTime();

        Mono<ExportRunContext> findCompletedRun(UUID runId);

        Mono<ExportRunContext> findReportableRun(UUID runId);

        Mono<List<ExportRow>> loadRowPage(
            UUID projectId,
            UUID runId,
            int afterRowNumber,
            int limit
        );

        Mono<List<ExportRow>> loadRowPage(
            SnapshotSelection selection,
            int afterRowNumber,
            int limit
        );

        Mono<List<com.svedentsov.qa.pushquality.domain.PushExportContracts.EvaluatorExportRow>>
        loadEvaluatorResultRowPage(
            UUID projectId,
            UUID runId,
            int afterRowNumber,
            int limit
        );

        Mono<List<com.svedentsov.qa.pushquality.domain.PushExportContracts.EvaluatorExportRow>>
        loadEvaluatorResultRowPage(
            SnapshotSelection selection,
            int afterRowNumber,
            int limit
        );

        Mono<List<CorrectedSelection>> validateCorrectedSelections(
            ExportRunContext context,
            List<ExportSelection> selections
        );

        Mono<ExportJob> createOrReplay(
            ExportJob draft,
            List<CorrectedSelection> selections
        );

        default Mono<ExportJob> createOrReplay(
            ExportJob draft,
            List<CorrectedSelection> selections,
            long operationGeneration
        ) {
            if (operationGeneration != 0L) {
                return Mono.error(new UnsupportedOperationException(
                    "Versioned export operation generation is unsupported"
                ));
            }
            return createOrReplay(draft, selections);
        }

        Mono<ExportJob> findById(UUID exportId);

        Mono<ExportJob> findByIdempotency(
            UUID projectId,
            String requestedBy,
            String idempotencyKeyHash
        );

        Mono<List<ExportSelection>> loadSelections(UUID exportId);

        Mono<List<ExportJob>> findExpiredCompleted(Instant now, int limit);

        Mono<Boolean> markExpired(UUID exportId, Instant occurredAt);

        Mono<Boolean> renewLease(
            ClaimedExport claimed,
            Instant now,
            Duration leaseDuration
        );

        Mono<PushWorkerLeaseMetricsPort.QueueSnapshot> queueSnapshot();

        Mono<ClaimedExport> claimNext(
            String leaseOwner,
            Instant now,
            Duration leaseDuration
        );

        Mono<Boolean> complete(
            ClaimedExport claimed,
            StoredArtifact artifact,
            String reportFingerprint,
            int rowCount,
            Map<String, Object> manifestMetadata,
            Instant completedAt,
            Instant expiresAt
        );

        Mono<Boolean> retry(
            ClaimedExport claimed,
            String failureCode,
            Instant nextAttemptAt,
            Instant occurredAt
        );

        Mono<Boolean> fail(
            ClaimedExport claimed,
            String failureCode,
            Instant occurredAt
        );
    }

    /**
     * Signals that a source-derived operation crossed the database-owned source
     * retention boundary. Callers expose this as HTTP 410 and must not retry it.
     */
    public static final class ExportSourceUnavailableException
        extends RuntimeException {

        public ExportSourceUnavailableException() {
            super("Push Quality source artifact is unavailable");
        }
    }

    public interface ExportTokenCodec {

        String token(
            UUID projectId,
            String requesterId,
            String idempotencyKeyHash
        );

        String hash(String rawToken);
    }

    @FunctionalInterface
    public interface ExportSnapshotLoader {
        Mono<ExportSnapshot> load(
            ExportRunContext context,
            List<ExportSelection> selections
        );
    }
}
