package com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill;

import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.shared.exception.PayloadTooLargeException;
import com.svedentsov.qa.web.application.storage.ArtifactStorage;
import com.svedentsov.qa.web.application.storage.ArtifactWriteResult;
import com.svedentsov.qa.web.infrastructure.config.FileManagerProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Signal;

import java.nio.file.NoSuchFileException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class LegacySourceBackfillItemService {

    private final LegacySourceBackfillPersistence persistence;
    private final ArtifactStorage artifactStorage;
    private final FileManagerProperties fileManagerProperties;
    private final OrchestrationIdSource idSource;

    public LegacySourceBackfillItemService(
            LegacySourceBackfillPersistence persistence,
            ArtifactStorage artifactStorage,
            FileManagerProperties fileManagerProperties
    ) {
        this(persistence, artifactStorage, fileManagerProperties, new SystemOrchestrationIdSource());
    }

    @Autowired
    public LegacySourceBackfillItemService(
            LegacySourceBackfillPersistence persistence,
            ArtifactStorage artifactStorage,
            FileManagerProperties fileManagerProperties,
            OrchestrationIdSource idSource
    ) {
        this.persistence = Objects.requireNonNull(persistence, "persistence");
        this.artifactStorage = Objects.requireNonNull(artifactStorage, "artifactStorage");
        this.fileManagerProperties = Objects.requireNonNull(fileManagerProperties, "fileManagerProperties");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
    }

    @Transactional
    public Mono<LegacyFileBackfillOutcome> backfill(LegacyFileRecord file, UUID backfillRunId) {
        LegacyFileRecord legacyFile = Objects.requireNonNull(file, "file");
        UUID runId = Objects.requireNonNull(backfillRunId, "backfillRunId");
        return persistence.findLinkedPages(legacyFile.fileId())
                .collectList()
                .flatMap(pages -> snapshot(legacyFile)
                        .materialize()
                        .flatMap(signal -> handleRawRead(signal, legacyFile, pages, runId)));
    }

    private Mono<LegacyRawArtifact> snapshot(LegacyFileRecord file) {
        String destination = artifactStorage.allocate(
                "legacy-source-" + file.fileId() + "-" + idSource.next("legacy-source-backfill-artifact") + ".artifact"
        );
        return artifactStorage.snapshot(
                        file.storageLocation(),
                        destination,
                        fileManagerProperties.getMaxFileSizeBytes()
                )
                .map(this::toRawArtifact);
    }

    private Mono<LegacyFileBackfillOutcome> handleRawRead(
            Signal<LegacyRawArtifact> signal,
            LegacyFileRecord file,
            List<LegacyKnowledgePageRecord> pages,
        UUID runId
    ) {
        if (signal.hasValue()) {
            LegacyRawArtifact raw = signal.get();
            return persistence.migrateVerifiedRaw(file, raw, pages, runId)
                    .flatMap(outcome -> outcome.versionCreated()
                            ? Mono.just(outcome)
                            : artifactStorage.delete(raw.storageLocation()).thenReturn(outcome))
                    .onErrorResume(error -> cleanupSnapshot(raw.storageLocation(), error));
        }
        Throwable error = signal.getThrowable();
        if (hasCause(error, NoSuchFileException.class)) {
            return persistence.quarantine(
                    file,
                    pages,
                    runId,
                    SourceFailureCode.SOURCE_GONE,
                    "Legacy raw artifact is missing."
            );
        }
        if (hasCause(error, IllegalArgumentException.class)
                || hasCause(error, SecurityException.class)
                || hasCause(error, java.nio.file.AccessDeniedException.class)) {
            return persistence.quarantine(
                    file,
                    pages,
                    runId,
                    SourceFailureCode.SOURCE_FORBIDDEN,
                    "Legacy raw artifact is outside the configured storage boundary."
            );
        }
        if (hasCause(error, PayloadTooLargeException.class)) {
            return persistence.quarantine(
                    file,
                    pages,
                    runId,
                    SourceFailureCode.PAYLOAD_TOO_LARGE,
                    "Legacy raw artifact exceeds the configured size limit."
            );
        }
        return persistence.markFailed(
                file,
                pages,
                runId,
                "Legacy raw artifact could not be verified."
        );
    }

    private LegacyRawArtifact toRawArtifact(ArtifactWriteResult result) {
        return new LegacyRawArtifact(
                result.storageLocation(),
                result.storageUri(),
                result.byteSize(),
                result.sha256()
        );
    }

    private Mono<LegacyFileBackfillOutcome> cleanupSnapshot(String storageLocation, Throwable originalError) {
        return artifactStorage.delete(storageLocation)
                .onErrorResume(cleanupError -> {
                    originalError.addSuppressed(cleanupError);
                    return Mono.empty();
                })
                .then(Mono.error(originalError));
    }

    private static boolean hasCause(Throwable error, Class<? extends Throwable> type) {
        Throwable current = error;
        while (current != null) {
            if (type.isInstance(current)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
