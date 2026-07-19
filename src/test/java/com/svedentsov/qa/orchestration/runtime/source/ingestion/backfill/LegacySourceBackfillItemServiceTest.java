package com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill;

import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.web.application.storage.ArtifactStorage;
import com.svedentsov.qa.web.application.storage.ArtifactWriteResult;
import com.svedentsov.qa.web.infrastructure.config.FileManagerProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.file.NoSuchFileException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LegacySourceBackfillItemServiceTest {

    private static final UUID ARTIFACT_ID = UUID.fromString("71000000-0000-0000-0000-000000000001");

    @Mock
    private LegacySourceBackfillPersistence persistence;
    @Mock
    private ArtifactStorage artifactStorage;

    private LegacySourceBackfillItemService service;
    private FileManagerProperties properties;

    @BeforeEach
    void setUp() {
        properties = new FileManagerProperties();
        service = new LegacySourceBackfillItemService(
                persistence,
                artifactStorage,
                properties,
                namespace -> ARTIFACT_ID
        );
    }

    @Test
    void verifiedRawUsesActualArtifactStorageReaderResult() {
        LegacyFileRecord file = file();
        UUID runId = UUID.randomUUID();
        String snapshotLocation = "C:/uploads/snapshot.artifact";
        LegacyRawArtifact raw = new LegacyRawArtifact(
                snapshotLocation, "file:///verified.txt", 13, "a".repeat(64)
        );
        LegacyFileBackfillOutcome expected = new LegacyFileBackfillOutcome(
                file.fileId(), UUID.randomUUID(), UUID.randomUUID(), true, 0, false, false, null
        );
        when(persistence.findLinkedPages(file.fileId())).thenReturn(Flux.empty());
        when(artifactStorage.allocate(any())).thenReturn(snapshotLocation);
        when(artifactStorage.snapshot(
                eq(file.storageLocation()), eq(snapshotLocation), eq(properties.getMaxFileSizeBytes())
        )).thenReturn(Mono.just(new ArtifactWriteResult(
                snapshotLocation, raw.storageUri(), raw.byteSize(), raw.sha256()
        )));
        when(persistence.migrateVerifiedRaw(file, raw, List.of(), runId)).thenReturn(Mono.just(expected));

        StepVerifier.create(service.backfill(file, runId))
                .assertNext(result -> assertThat(result).isEqualTo(expected))
                .verifyComplete();

        verify(persistence, never()).quarantine(any(), any(), any(), any(), any());
        verify(artifactStorage).allocate(
                "legacy-source-" + file.fileId() + "-" + ARTIFACT_ID + ".artifact"
        );
    }

    @Test
    void missingRawCreatesTypedQuarantineInsteadOfVersion() {
        LegacyFileRecord file = file();
        UUID runId = UUID.randomUUID();
        LegacyFileBackfillOutcome quarantined = new LegacyFileBackfillOutcome(
                file.fileId(), UUID.randomUUID(), null, false, 0,
                true, false, SourceFailureCode.SOURCE_GONE
        );
        when(persistence.findLinkedPages(file.fileId())).thenReturn(Flux.empty());
        when(artifactStorage.allocate(any())).thenReturn("C:/uploads/missing-snapshot.artifact");
        when(artifactStorage.snapshot(eq(file.storageLocation()), any(), eq(properties.getMaxFileSizeBytes())))
                .thenReturn(Mono.error(new NoSuchFileException(file.storageLocation())));
        when(persistence.quarantine(
                eq(file), eq(List.of()), eq(runId), eq(SourceFailureCode.SOURCE_GONE), any()
        )).thenReturn(Mono.just(quarantined));

        StepVerifier.create(service.backfill(file, runId))
                .assertNext(result -> {
                    assertThat(result.quarantined()).isTrue();
                    assertThat(result.versionId()).isNull();
                    assertThat(result.failureCode()).isEqualTo(SourceFailureCode.SOURCE_GONE);
                })
                .verifyComplete();

        verify(persistence, never()).migrateVerifiedRaw(any(), any(), any(), any());
    }

    @Test
    void outsideRootRawUsesOpaqueForbiddenQuarantine() {
        LegacyFileRecord file = file();
        UUID runId = UUID.randomUUID();
        LegacyFileBackfillOutcome quarantined = new LegacyFileBackfillOutcome(
                file.fileId(), UUID.randomUUID(), null, false, 0,
                true, false, SourceFailureCode.SOURCE_FORBIDDEN
        );
        when(persistence.findLinkedPages(file.fileId())).thenReturn(Flux.empty());
        when(artifactStorage.allocate(any())).thenReturn("C:/uploads/outside-snapshot.artifact");
        when(artifactStorage.snapshot(eq(file.storageLocation()), any(), eq(properties.getMaxFileSizeBytes())))
                .thenReturn(Mono.error(new IllegalArgumentException("outside root: C:/secret.txt")));
        when(persistence.quarantine(
                eq(file), eq(List.of()), eq(runId), eq(SourceFailureCode.SOURCE_FORBIDDEN), any()
        )).thenReturn(Mono.just(quarantined));

        StepVerifier.create(service.backfill(file, runId))
                .assertNext(result -> assertThat(result.failureCode())
                        .isEqualTo(SourceFailureCode.SOURCE_FORBIDDEN))
                .verifyComplete();
    }

    private LegacyFileRecord file() {
        Instant now = Instant.now();
        return new LegacyFileRecord(
                UUID.randomUUID(), "owner", "guide.txt", "C:/uploads/guide.txt",
                "text/plain", 10, now.minusSeconds(10), now, null, null
        );
    }
}
