package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.StaleBackgroundAuthorizationException;
import com.svedentsov.qa.pushquality.application.PushExportFailure;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.ClaimedExport;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.ExportCompletion;
import com.svedentsov.qa.pushquality.dataset.application
    .PushDatasetExportPort.WorkerAuthorization;
import org.springframework.stereotype.Service;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * Internal processor for a fenced asynchronous dataset export claim.
 *
 * <p>It accepts only a job already admitted by the public request boundary,
 * preserves its resolved query/revision binding, and writes the resulting
 * artifact solely through the PostgreSQL artifact port.</p>
 */
@Service
public final class PushDatasetExportProcessor {

    private final PushDatasetExportPort exports;
    private final PushDatasetExportService materializer;
    private final PushArtifactStorePort artifacts;
    private final BackgroundAuthorizationService authorizations;

    public PushDatasetExportProcessor(
        PushDatasetExportPort exports,
        PushDatasetExportService materializer,
        PushArtifactStorePort artifacts,
        BackgroundAuthorizationService authorizations
    ) {
        this.exports = Objects.requireNonNull(exports, "exports");
        this.materializer = Objects.requireNonNull(
            materializer,
            "materializer"
        );
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.authorizations = Objects.requireNonNull(
            authorizations,
            "authorizations"
        );
    }

    public Mono<Boolean> process(ClaimedExport claimed) {
        Objects.requireNonNull(claimed, "claimed");
        WorkerAuthorization authorization =
            claimed.job().workerAuthorization();
        if (authorization == null) {
            return Mono.error(new PushExportFailure(
                "PUSH_DATASET_EXPORT_AUTHORIZATION_EVIDENCE_REQUIRED",
                false,
                "Dataset export has no worker authorization evidence"
            ));
        }
        return authorizeStreaming(
                authorization,
                () -> materializer.materializeForWorker(claimed.job())
            )
            .flatMap(encoded -> authorize(
                authorization,
                () -> artifacts.storeDatasetExportArtifact(
                    claimed.job().projectId(),
                    claimed.job().datasetId(),
                    claimed.job().exportJobId(),
                    encoded.payload(),
                    claimed.job().retentionExpiresAt()
                )
            ).flatMap(artifact -> authorize(
                authorization,
                () -> exports.complete(
                    claimed,
                    new ExportCompletion(
                        encoded.rowCount(),
                        artifact.plaintextSha256(),
                        artifact.plaintextBytes(),
                        encoded.manifestSha256(),
                        java.time.Instant.now()
                    )
                )
            )))
            .onErrorMap(this::workerFailure);
    }

    private <T> Mono<T> authorize(
        WorkerAuthorization authorization,
        Supplier<Mono<T>> sideEffect
    ) {
        return authorizations.authorizeSideEffect(
            authorization.readAuthorization(),
            () -> authorization.oracleAuthorization() == null
                ? sideEffect.get()
                : authorizations.authorizeSideEffect(
                    authorization.oracleAuthorization(),
                    sideEffect
                )
        );
    }

    private <T> Mono<T> authorizeStreaming(
        WorkerAuthorization authorization,
        Supplier<? extends Publisher<T>> sideEffect
    ) {
        return authorizations.authorizeStreamingSideEffect(
                authorization.readAuthorization(),
                () -> authorization.oracleAuthorization() == null
                    ? sideEffect.get()
                    : authorizations.authorizeStreamingSideEffect(
                        authorization.oracleAuthorization(),
                        sideEffect
                    )
            )
            .singleOrEmpty();
    }

    private Throwable workerFailure(Throwable error) {
        if (error instanceof PushExportFailure) {
            return error;
        }
        if (error instanceof StaleBackgroundAuthorizationException) {
            return new PushExportFailure(
                "PUSH_DATASET_EXPORT_AUTHORIZATION_REVOKED",
                false,
                "Dataset export authorization is no longer valid"
            );
        }
        return new PushExportFailure(
            "PUSH_DATASET_EXPORT_GENERATION_FAILED",
            true,
            "Dataset export processor failed"
        );
    }
}
