package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.ArtifactOrphanCutoff;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.ArtifactRunCoordinate;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.DatabaseCleanupConfirmation;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.SourceArtifactCandidate;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.SourceArtifactKind;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.StagedLeaseArtifactCandidate;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.StagedLeaseCoordinate;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.awaitility.Awaitility.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EncryptedFilesystemPushQualityArtifactStoreTest {

    @TempDir
    Path tempDir;

    @Test
    void springSelectsTheProductionConstructor() {
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 7);
        var properties = new PushQualityStorageProperties(
                tempDir.toString(),
                Base64.getEncoder().encodeToString(key)
        );

        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(
                    PushQualityStorageProperties.class,
                    () -> properties
            );
            context.register(
                    EncryptedFilesystemPushQualityArtifactStore.class
            );
            context.refresh();

            assertThat(context.getBean(
                    EncryptedFilesystemPushQualityArtifactStore.class
            )).isNotNull();
        }
    }

    @Test
    void storesStreamingPlaintextAsAesGcmAndReturnsOnlyOpaqueLocator() throws Exception {
        var store = store();
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        byte[] plaintext = "user_id,title,description\nu-1,Hello,World\n"
                .getBytes(StandardCharsets.UTF_8);

        var stored = store.storeSource(
                projectId,
                runId,
                Flux.just(
                        buffer(plaintext, 0, 12),
                        buffer(plaintext, 12, plaintext.length)
                )
        ).block();

        assertThat(stored).isNotNull();
        assertThat(stored.locator())
                .isEqualTo("pushquality://projects/" + projectId + "/runs/" + runId + "/source");
        assertThat(stored.plaintextBytes()).isEqualTo(plaintext.length);
        assertThat(stored.plaintextSha256()).matches("[0-9a-f]{64}");

        Path encrypted = tempDir.resolve(projectId.toString())
                .resolve(runId.toString())
                .resolve("source.pqga");
        assertThat(indexOf(Files.readAllBytes(encrypted), plaintext)).isNegative();

        String restored = store.readSource(
                projectId,
                runId,
                input -> new String(input.readAllBytes(), StandardCharsets.UTF_8)
        ).block();
        assertThat(restored).isEqualTo(new String(plaintext, StandardCharsets.UTF_8));

        ByteArrayOutputStream streamed = new ByteArrayOutputStream();
        store.streamSource(
                        projectId,
                        runId,
                        DefaultDataBufferFactory.sharedInstance
                )
                .doOnNext(buffer -> {
                    byte[] bytes = new byte[buffer.readableByteCount()];
                    buffer.read(bytes);
                    streamed.writeBytes(bytes);
                    org.springframework.core.io.buffer.DataBufferUtils.release(
                            buffer
                    );
                })
                .blockLast();
        assertThat(streamed.toByteArray()).isEqualTo(plaintext);
    }

    @Test
    void clonesSourceByDecryptingAndRebindingItToTheChildRun() throws Exception {
        var store = store();
        UUID projectId = UUID.randomUUID();
        UUID parentRunId = UUID.randomUUID();
        UUID childRunId = UUID.randomUUID();
        byte[] plaintext =
                "user_id,title,description\nu-1,Hello,World\n"
                        .getBytes(StandardCharsets.UTF_8);
        var parent = store.storeSource(
                projectId,
                parentRunId,
                Flux.just(buffer(plaintext, 0, plaintext.length))
        ).block();

        var child = store.cloneSource(
                projectId,
                parentRunId,
                childRunId
        ).block();

        assertThat(child).isNotNull();
        assertThat(child.plaintextSha256())
                .isEqualTo(parent.plaintextSha256());
        assertThat(child.plaintextBytes())
                .isEqualTo(parent.plaintextBytes());
        assertThat(child.locator()).endsWith(
                "/runs/" + childRunId + "/source"
        );
        byte[] restored = store.readSource(
                projectId,
                childRunId,
                java.io.InputStream::readAllBytes
        ).block();
        assertThat(restored).isEqualTo(plaintext);

        Path parentEncrypted = tempDir.resolve(projectId.toString())
                .resolve(parentRunId.toString())
                .resolve("source.pqga");
        Path childEncrypted = tempDir.resolve(projectId.toString())
                .resolve(childRunId.toString())
                .resolve("source.pqga");
        assertThat(Files.readAllBytes(childEncrypted))
                .isNotEqualTo(Files.readAllBytes(parentEncrypted));
    }

    @Test
    void storesGoldenSourceInSeparateImmutableAadBoundNamespace()
        throws Exception {
        var store = store();
        UUID projectId = UUID.randomUUID();
        UUID programId = UUID.randomUUID();
        UUID sourceItemId = UUID.randomUUID();
        NormalizedContent content = new NormalizedContent(
            "Закрытый заголовок", "Закрытый текст", "Инсайт", "Описание инсайта"
        );

        var stored = store.storeGoldenSource(
            projectId, programId, sourceItemId, content
        ).block();

        assertThat(stored).isNotNull();
        assertThat(stored.locator()).isEqualTo(
            "pushquality://projects/" + projectId + "/golden/"
                + programId + "/source/" + sourceItemId
        );
        Path encrypted = tempDir.resolve(projectId.toString())
            .resolve("golden").resolve(programId.toString())
            .resolve("source").resolve(sourceItemId + ".pqga");
        assertThat(Files.readString(encrypted, StandardCharsets.ISO_8859_1))
            .doesNotContain(content.title(), content.description());
        assertThat(store.readGoldenSource(
            projectId, programId, sourceItemId, stored.locator()
        ).block()).isEqualTo(content);

        StepVerifier.create(store.readGoldenSource(
                projectId, UUID.randomUUID(), sourceItemId, stored.locator()
            ))
            .expectError(IllegalArgumentException.class)
            .verify();
        StepVerifier.create(store.storeGoldenSource(
                projectId, programId, sourceItemId,
                new NormalizedContent("Другой", "Текст")
            ))
            .expectErrorMatches(error -> error.getMessage()
                .contains("Golden source artifact is immutable"))
            .verify();

        store.deleteGoldenSource(projectId, programId, sourceItemId).block();
        assertThat(encrypted).doesNotExist();
    }

    @Test
    void projectAndRunAreCryptographicallyBoundAndTamperingFailsClosed() throws Exception {
        var store = store();
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        byte[] plaintext = "user_id,title,description\nu-1,Hello,World\n"
                .getBytes(StandardCharsets.UTF_8);
        store.storeSource(projectId, runId, Flux.just(buffer(plaintext, 0, plaintext.length))).block();

        Path original = tempDir.resolve(projectId.toString())
                .resolve(runId.toString())
                .resolve("source.pqga");
        UUID copiedRunId = UUID.randomUUID();
        Path copied = tempDir.resolve(projectId.toString())
                .resolve(copiedRunId.toString())
                .resolve("source.pqga");
        Files.createDirectories(copied.getParent());
        Files.copy(original, copied);

        StepVerifier.create(store.readSource(projectId, copiedRunId, InputStream -> InputStream.readAllBytes()))
                .expectError()
                .verify();

        byte[] encrypted = Files.readAllBytes(original);
        encrypted[encrypted.length - 1] ^= 0x01;
        Files.write(original, encrypted);
        StepVerifier.create(store.readSource(projectId, runId, InputStream -> InputStream.readAllBytes()))
                .expectError()
                .verify();
    }

    @Test
    void missingKeyFailsBeforeAnyArtifactIsCreated() {
        var properties = new PushQualityStorageProperties(tempDir.toString(), "");
        var store = new EncryptedFilesystemPushQualityArtifactStore(properties);

        StepVerifier.create(store.storeSource(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        Flux.just(buffer(new byte[]{1}, 0, 1))
                ))
                .expectErrorMessage(
                        "PUSHQUALITY_STORAGE_ENCRYPTION_KEY must be configured before using Push Quality"
                )
                .verify();
        assertThat(tempDir).isEmptyDirectory();
    }

    @Test
    void normalizedRowsAreIndividuallyEncryptedAndBoundToTheirRowIdentity() throws Exception {
        var store = store();
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID rowId = UUID.randomUUID();
        NormalizedContent content = new NormalizedContent(
                "Заголовок",
                "Описание",
                "Инсайт",
                "Пользователь давно не открывал приложение"
        );

        var stored = store.storeNormalizedRow(projectId, runId, rowId, content).block();

        assertThat(stored).isNotNull();
        assertThat(stored.locator()).endsWith("/normalized/" + rowId);
        Path encrypted = tempDir.resolve(projectId.toString())
                .resolve(runId.toString())
                .resolve("rows")
                .resolve(rowId + ".pqga");
        assertThat(new String(Files.readAllBytes(encrypted), StandardCharsets.UTF_8))
                .doesNotContain(content.title())
                .doesNotContain(content.description())
                .doesNotContain(content.insightTitle())
                .doesNotContain(content.insightDescription());
        assertThat(store.readNormalizedRow(projectId, runId, rowId).block())
                .isEqualTo(content);

        UUID otherRow = UUID.randomUUID();
        Path copied = encrypted.resolveSibling(otherRow + ".pqga");
        Files.copy(encrypted, copied);
        StepVerifier.create(store.readNormalizedRow(projectId, runId, otherRow))
                .expectError()
                .verify();

        UUID otherRunId = UUID.randomUUID();
        Path rebound = tempDir.resolve(projectId.toString())
                .resolve(otherRunId.toString())
                .resolve("rows")
                .resolve(rowId + ".pqga");
        Files.createDirectories(rebound.getParent());
        Files.copy(encrypted, rebound);
        StepVerifier.create(store.readNormalizedRow(
                        projectId,
                        otherRunId,
                        rowId
                ))
                .expectError()
                .verify();
    }

    @Test
    void normalizedV2CodecRejectsLegacyTwoFieldPayload() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            writeLegacyString(output, "Legacy title");
            writeLegacyString(output, "Legacy body");
        }

        assertThatThrownBy(() ->
                EncryptedFilesystemPushQualityArtifactStore
                        .decodeNormalizedV2(new ByteArrayInputStream(
                                bytes.toByteArray()
                        )))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Normalized row artifact schema is not v2");
    }

    @Test
    void leaseStagingQuarantinesRowsUntilPromotionAndPreservesExactReplayArtifact() {
        var store = store();
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID rowId = UUID.randomUUID();
        UUID firstLease = UUID.randomUUID();
        NormalizedContent content = new NormalizedContent("Title", "Description");

        store.stageNormalizedRow(
                projectId,
                runId,
                firstLease,
                rowId,
                content
        ).block();

        StepVerifier.create(store.readNormalizedRow(projectId, runId, rowId))
                .expectError()
                .verify();
        Set<UUID> firstPromotion = store.promoteStagedNormalizedRows(
                projectId,
                runId,
                firstLease,
                List.of(rowId)
        ).block();
        assertThat(firstPromotion).containsExactly(rowId);
        assertThat(store.readNormalizedRow(projectId, runId, rowId).block())
                .isEqualTo(content);

        UUID replayLease = UUID.randomUUID();
        store.stageNormalizedRow(
                projectId,
                runId,
                replayLease,
                rowId,
                content
        ).block();
        Set<UUID> replayPromotion = store.promoteStagedNormalizedRows(
                projectId,
                runId,
                replayLease,
                List.of(rowId)
        ).block();
        assertThat(replayPromotion).isEmpty();

        store.deleteNormalizedRows(
                projectId,
                runId,
                List.copyOf(replayPromotion)
        ).block();
        store.deleteStagedNormalizedRows(
                projectId,
                runId,
                replayLease,
                List.of(rowId)
        ).block();
        assertThat(store.readNormalizedRow(projectId, runId, rowId).block())
                .isEqualTo(content);
    }

    @Test
    void generatedExportsAreEncryptedStreamedAndBoundToLeaseArtifactIdentity()
            throws Exception {
        var store = store();
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID exportId = UUID.randomUUID();
        byte[] csv = "user_id,title,description\r\nu-1,'=safe,World\r\n"
                .getBytes(StandardCharsets.UTF_8);

        var stored = store.writeExport(
                projectId,
                runId,
                exportId,
                output -> {
                    output.write(csv, 0, 17);
                    output.write(csv, 17, csv.length - 17);
                }
        ).block();

        assertThat(stored).isNotNull();
        assertThat(stored.locator()).endsWith("/exports/" + exportId);
        assertThat(stored.plaintextBytes()).isEqualTo(csv.length);
        Path encrypted = tempDir.resolve(projectId.toString())
                .resolve(runId.toString())
                .resolve("exports")
                .resolve(exportId + ".pqga");
        assertThat(indexOf(Files.readAllBytes(encrypted), csv)).isNegative();

        ByteArrayOutputStream restored = new ByteArrayOutputStream();
        store.streamExport(
                        projectId,
                        runId,
                        exportId,
                        DefaultDataBufferFactory.sharedInstance
                )
                .doOnNext(buffer -> {
                    byte[] bytes = new byte[buffer.readableByteCount()];
                    buffer.read(bytes);
                    restored.writeBytes(bytes);
                    org.springframework.core.io.buffer.DataBufferUtils.release(
                            buffer
                    );
                })
                .blockLast();
        assertThat(restored.toByteArray()).isEqualTo(csv);

        UUID copiedId = UUID.randomUUID();
        Path copied = encrypted.resolveSibling(copiedId + ".pqga");
        Files.copy(encrypted, copied);
        StepVerifier.create(store.streamExport(
                        projectId,
                        runId,
                        copiedId,
                        DefaultDataBufferFactory.sharedInstance
                ))
                .expectError()
                .verify();

        Path abandonedPartial = encrypted.getParent()
                .resolve(exportId + "-crash.part");
        Files.write(abandonedPartial, new byte[]{1, 2, 3});
        store.deleteExport(projectId, runId, exportId).block();
        assertThat(encrypted).doesNotExist();
        assertThat(abandonedPartial).doesNotExist();
    }

    @Test
    void reactiveGeneratedExportIsByteExactAndEncrypted() throws Exception {
        var store = store();
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID exportId = UUID.randomUUID();
        byte[] expected = "header\r\nfirst\r\nsecond\r\n"
                .getBytes(StandardCharsets.UTF_8);

        var stored = store.writeExportReactive(
                projectId,
                runId,
                exportId,
                output -> Mono.fromCallable(() -> {
                            output.write(expected, 0, 9);
                            output.write(expected, 9, expected.length - 9);
                            return Boolean.TRUE;
                        })
                        .subscribeOn(Schedulers.boundedElastic())
                        .then()
        ).block();

        assertThat(stored).isNotNull();
        assertThat(stored.plaintextBytes()).isEqualTo(expected.length);
        assertThat(stored.plaintextSha256()).isEqualTo(sha256(expected));
        Path encrypted = tempDir.resolve(projectId.toString())
                .resolve(runId.toString())
                .resolve("exports")
                .resolve(exportId + ".pqga");
        assertThat(indexOf(Files.readAllBytes(encrypted), expected))
                .isNegative();
        ByteArrayOutputStream restored = new ByteArrayOutputStream();
        store.streamExport(
                        projectId,
                        runId,
                        exportId,
                        DefaultDataBufferFactory.sharedInstance
                )
                .doOnNext(buffer -> {
                    byte[] bytes = new byte[buffer.readableByteCount()];
                    buffer.read(bytes);
                    restored.writeBytes(bytes);
                    org.springframework.core.io.buffer.DataBufferUtils.release(
                            buffer
                    );
                })
                .blockLast();
        assertThat(restored.toByteArray()).isEqualTo(expected);
    }

    @Test
    void cancellingReactiveGeneratedExportRemovesPartialArtifact()
            throws Exception {
        var store = store();
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID exportId = UUID.randomUUID();
        CountDownLatch writerStarted = new CountDownLatch(1);
        Path exportDirectory = tempDir.resolve(projectId.toString())
                .resolve(runId.toString())
                .resolve("exports");
        Path completed = exportDirectory.resolve(exportId + ".pqga");

        Disposable subscription = store.writeExportReactive(
                projectId,
                runId,
                exportId,
                output -> Mono.fromRunnable(() -> {
                            try {
                                output.write("partial".getBytes(
                                        StandardCharsets.UTF_8
                                ));
                            } catch (IOException error) {
                                throw new java.io.UncheckedIOException(error);
                            }
                            writerStarted.countDown();
                        })
                        .then(Mono.never())
        ).subscribe();

        assertThat(writerStarted.await(5, TimeUnit.SECONDS)).isTrue();
        subscription.dispose();

        await().atMost(java.time.Duration.ofSeconds(5))
                .untilAsserted(() -> {
                    assertThat(completed).doesNotExist();
                    if (Files.isDirectory(exportDirectory)) {
                        try (var entries = Files.list(exportDirectory)) {
                            assertThat(entries
                                    .filter(path -> path.getFileName()
                                            .toString()
                                            .endsWith(".part"))
                                    .toList()).isEmpty();
                        }
                    }
                });
    }

    @Test
    void ephemeralExportsUseSeparateEncryptedIdentityBoundSpoolAndCleanPartials()
            throws Exception {
        var store = store();
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID spoolId = UUID.randomUUID();
        byte[] csv = "user_id,title,description\r\nu-1,Ephemeral,Secret\r\n"
                .getBytes(StandardCharsets.UTF_8);

        var stored = store.writeEphemeralExport(
                projectId,
                runId,
                spoolId,
                output -> output.write(csv)
        ).block();

        Path encrypted = ephemeralPath(projectId, runId, spoolId);
        assertThat(stored).isNotNull();
        assertThat(stored.locator()).isEqualTo(
                "pushquality://projects/" + projectId + "/runs/" + runId
                        + "/ephemeral-exports/" + spoolId
        );
        assertThat(encrypted).isRegularFile();
        assertThat(indexOf(Files.readAllBytes(encrypted), csv)).isNegative();
        assertThat(readEphemeral(store, projectId, runId, spoolId))
                .isEqualTo(csv);

        UUID copiedId = UUID.randomUUID();
        Path copied = ephemeralPath(projectId, runId, copiedId);
        Files.copy(encrypted, copied);
        StepVerifier.create(store.streamEphemeralExport(
                        projectId,
                        runId,
                        copiedId,
                        DefaultDataBufferFactory.sharedInstance
                ))
                .expectError()
                .verify();

        UUID copiedRunId = UUID.randomUUID();
        Path copiedRun = ephemeralPath(projectId, copiedRunId, spoolId);
        Files.createDirectories(copiedRun.getParent());
        Files.copy(encrypted, copiedRun);
        StepVerifier.create(store.streamEphemeralExport(
                        projectId,
                        copiedRunId,
                        spoolId,
                        DefaultDataBufferFactory.sharedInstance
                ))
                .expectError()
                .verify();

        Path abandonedPartial = encrypted.getParent()
                .resolve(spoolId + "-crash.part");
        Files.write(abandonedPartial, new byte[]{1, 2, 3});
        byte[] replacement = "replacement".getBytes(StandardCharsets.UTF_8);
        store.writeEphemeralExport(
                projectId,
                runId,
                spoolId,
                output -> output.write(replacement)
        ).block();
        assertThat(abandonedPartial).doesNotExist();
        assertThat(readEphemeral(store, projectId, runId, spoolId))
                .isEqualTo(replacement);

        Path deletePartial = encrypted.getParent()
                .resolve(spoolId + "-delete-crash.part");
        Files.write(deletePartial, new byte[]{4, 5, 6});
        store.deleteEphemeralExport(projectId, runId, spoolId).block();
        assertThat(encrypted).doesNotExist();
        assertThat(deletePartial).doesNotExist();
    }

    @Test
    void scavengerDeletesOnlyEphemeralFilesAtOrBeforeCutoff() throws Exception {
        var store = store();
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        Instant cutoff = Instant.parse("2026-07-28T09:00:00Z");
        UUID staleId = writeEphemeral(store, projectId, runId, "stale");
        UUID boundaryId = writeEphemeral(store, projectId, runId, "boundary");
        UUID freshId = writeEphemeral(store, projectId, runId, "fresh");
        UUID durableId = UUID.randomUUID();
        store.writeExport(
                projectId,
                runId,
                durableId,
                output -> output.write("durable".getBytes(StandardCharsets.UTF_8))
        ).block();
        Path stale = ephemeralPath(projectId, runId, staleId);
        Path boundary = ephemeralPath(projectId, runId, boundaryId);
        Path fresh = ephemeralPath(projectId, runId, freshId);
        Path stalePartial = stale.getParent()
                .resolve(UUID.randomUUID() + "-crashed.part");
        Path freshPartial = stale.getParent()
                .resolve(UUID.randomUUID() + "-in-progress.part");
        Files.write(stalePartial, new byte[]{1, 2, 3});
        Files.write(freshPartial, new byte[]{4, 5, 6});
        Path durable = tempDir.resolve(projectId.toString())
                .resolve(runId.toString())
                .resolve("exports")
                .resolve(durableId + ".pqga");
        Files.setLastModifiedTime(
                stale,
                FileTime.from(cutoff.minusSeconds(1))
        );
        Files.setLastModifiedTime(boundary, FileTime.from(cutoff));
        Files.setLastModifiedTime(
                fresh,
                FileTime.from(cutoff.plusSeconds(1))
        );
        Files.setLastModifiedTime(
                stalePartial,
                FileTime.from(cutoff.minusSeconds(2))
        );
        Files.setLastModifiedTime(
                freshPartial,
                FileTime.from(cutoff.plusSeconds(2))
        );
        Files.setLastModifiedTime(
                durable,
                FileTime.from(cutoff.minusSeconds(60))
        );

        assertThat(store.deleteExpiredEphemeralExports(cutoff, 10).block())
                .isEqualTo(3);
        assertThat(stale).doesNotExist();
        assertThat(boundary).doesNotExist();
        assertThat(stalePartial).doesNotExist();
        assertThat(fresh).isRegularFile();
        assertThat(freshPartial).isRegularFile();
        assertThat(durable).isRegularFile();
    }

    @Test
    void scavengerHonorsDeletionLimit() throws Exception {
        var store = store();
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        Instant cutoff = Instant.parse("2026-07-28T09:00:00Z");
        List<Path> candidates = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            UUID spoolId = writeEphemeral(
                    store,
                    projectId,
                    runId,
                    "stale-" + index
            );
            Path candidate = ephemeralPath(projectId, runId, spoolId);
            Files.setLastModifiedTime(
                    candidate,
                    FileTime.from(cutoff.minusSeconds(index + 1L))
            );
            candidates.add(candidate);
        }

        assertThat(store.deleteExpiredEphemeralExports(cutoff, 2).block())
                .isEqualTo(2);
        assertThat(candidates.stream().filter(Files::exists).count())
                .isEqualTo(1);
        assertThat(store.deleteExpiredEphemeralExports(cutoff, 2).block())
                .isEqualTo(1);
        assertThat(candidates).noneMatch(Files::exists);
    }

    @Test
    void scavengerContinuesAfterDeleteFailureThenReturnsSafeError()
            throws Exception {
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 7);
        AtomicInteger attempts = new AtomicInteger();
        AtomicReference<Path> failedCandidate = new AtomicReference<>();
        AtomicReference<Path> deletedCandidate = new AtomicReference<>();
        var store = new EncryptedFilesystemPushQualityArtifactStore(
                new PushQualityStorageProperties(
                        tempDir.toString(),
                        Base64.getEncoder().encodeToString(key)
                ),
                candidate -> {
                    if (attempts.incrementAndGet() == 1) {
                        failedCandidate.set(candidate);
                        throw new IOException("simulated delete failure");
                    }
                    deletedCandidate.set(candidate);
                    return Files.deleteIfExists(candidate);
                }
        );
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID firstId = writeEphemeral(
                store,
                projectId,
                runId,
                "first-stale"
        );
        UUID secondId = writeEphemeral(
                store,
                projectId,
                runId,
                "second-stale"
        );
        Path first = ephemeralPath(projectId, runId, firstId);
        Path second = ephemeralPath(projectId, runId, secondId);
        Instant cutoff = Instant.parse("2026-07-28T09:00:00Z");
        Files.setLastModifiedTime(
                first,
                FileTime.from(cutoff.minusSeconds(2))
        );
        Files.setLastModifiedTime(
                second,
                FileTime.from(cutoff.minusSeconds(1))
        );

        StepVerifier.create(store.deleteExpiredEphemeralExports(cutoff, 2))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage(
                                "One or more Push Quality ephemeral exports "
                                        + "could not be deleted; remaining "
                                        + "candidates were still processed"
                        )
                        .hasCauseInstanceOf(IOException.class))
                .verify();

        assertThat(attempts).hasValue(2);
        assertThat(Set.of(
                failedCandidate.get(),
                deletedCandidate.get()
        )).containsExactlyInAnyOrder(first, second);
        assertThat(failedCandidate.get()).isRegularFile();
        assertThat(deletedCandidate.get()).doesNotExist();
    }

    @Test
    void scavengerRejectsLimitAboveHardMaximum() {
        StepVerifier.create(store().deleteExpiredEphemeralExports(
                        Instant.parse("2026-07-28T09:00:00Z"),
                        501
                ))
                .expectErrorMessage(
                        "Ephemeral export cleanup limit must be within [1, 500]"
                )
                .verify();
    }

    @Test
    void scavengerDoesNotFollowSymbolicLinkCandidatesWhenSupported()
            throws Exception {
        var store = store();
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID linkedId = UUID.randomUUID();
        Path runDirectory = tempDir.resolve("ephemeral-exports")
                .resolve(projectId.toString())
                .resolve(runId.toString());
        Files.createDirectories(runDirectory);
        Path external = tempDir.resolve("external-stale.pqga");
        byte[] sentinel = "must-survive".getBytes(StandardCharsets.UTF_8);
        Files.write(external, sentinel);
        Files.setLastModifiedTime(
                external,
                FileTime.from(Instant.parse("2026-07-28T08:00:00Z"))
        );
        Path link = runDirectory.resolve(linkedId + ".pqga");
        boolean symlinkCreated;
        try {
            Files.createSymbolicLink(link, external.toAbsolutePath());
            symlinkCreated = true;
        } catch (UnsupportedOperationException
                 | java.io.IOException
                 | SecurityException unavailable) {
            symlinkCreated = false;
        }
        if (!symlinkCreated) {
            assertThat(link).doesNotExist();
            assertThat(Files.readAllBytes(external)).isEqualTo(sentinel);
            return;
        }

        assertThat(store.deleteExpiredEphemeralExports(
                Instant.parse("2026-07-28T09:00:00Z"),
                10
        ).block()).isZero();
        assertThat(Files.exists(link, LinkOption.NOFOLLOW_LINKS)).isTrue();
        assertThat(Files.readAllBytes(external)).isEqualTo(sentinel);
    }

    @Test
    void confirmedCleanupDeletesExactSourceRowsAndLeaseButPreservesSiblings()
            throws Exception {
        var store = store();
        UUID projectId = UUID.randomUUID();
        UUID siblingProjectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID siblingRunId = UUID.randomUUID();
        UUID rowId = UUID.randomUUID();
        UUID leaseToken = UUID.randomUUID();
        UUID siblingLeaseToken = UUID.randomUUID();
        UUID stagedRowId = UUID.randomUUID();
        byte[] source = "source".getBytes(StandardCharsets.UTF_8);
        store.storeSource(
                projectId,
                runId,
                Flux.just(buffer(source, 0, source.length))
        ).block();
        store.storeNormalizedRow(
                projectId,
                runId,
                rowId,
                new NormalizedContent("title", "body")
        ).block();
        store.stageNormalizedRow(
                projectId,
                runId,
                leaseToken,
                stagedRowId,
                new NormalizedContent("staged", "body")
        ).block();
        store.stageNormalizedRow(
                projectId,
                runId,
                siblingLeaseToken,
                UUID.randomUUID(),
                new NormalizedContent("sibling staged", "body")
        ).block();
        store.storeSource(
                projectId,
                siblingRunId,
                Flux.just(buffer(source, 0, source.length))
        ).block();
        store.storeSource(
                siblingProjectId,
                runId,
                Flux.just(buffer(source, 0, source.length))
        ).block();
        Path runDirectory = tempDir.resolve(projectId.toString())
                .resolve(runId.toString());
        Path uploadPartial = runDirectory.resolve("source.pqga.part");
        Files.write(uploadPartial, new byte[]{1, 2, 3});
        ArtifactRunCoordinate run = new ArtifactRunCoordinate(
                projectId,
                runId
        );
        DatabaseCleanupConfirmation confirmation = confirmation();

        store.deleteSourceArtifact(
                run,
                SourceArtifactKind.COMMITTED_SOURCE,
                confirmation
        ).block();
        store.deleteSourceArtifact(
                run,
                SourceArtifactKind.UPLOAD_PARTIAL,
                confirmation
        ).block();
        var normalized = store.deleteNormalizedArtifactPage(
                run,
                500,
                confirmation
        ).block();
        var staging = store.deleteRunStaging(
                new StagedLeaseCoordinate(run, leaseToken),
                500,
                confirmation
        ).block();

        assertThat(normalized).isNotNull();
        assertThat(normalized.deleted()).isOne();
        assertThat(normalized.complete()).isTrue();
        assertThat(staging).isNotNull();
        assertThat(staging.deleted()).isOne();
        assertThat(staging.complete()).isTrue();
        assertThat(runDirectory.resolve("source.pqga")).doesNotExist();
        assertThat(uploadPartial).doesNotExist();
        assertThat(runDirectory.resolve("rows")).doesNotExist();
        assertThat(runDirectory.resolve("rows-staging")
                .resolve(siblingLeaseToken.toString())).isDirectory();
        assertThat(tempDir.resolve(projectId.toString())
                .resolve(siblingRunId.toString())
                .resolve("source.pqga")).isRegularFile();
        assertThat(tempDir.resolve(siblingProjectId.toString())
                .resolve(runId.toString())
                .resolve("source.pqga")).isRegularFile();
        assertThat(store.deleteEmptyRunDirectories(
                run,
                confirmation
        ).block()).isFalse();
        assertThat(store.deleteRunStaging(
                new StagedLeaseCoordinate(run, siblingLeaseToken),
                500,
                confirmation
        ).block()).satisfies(page -> {
            assertThat(page.deleted()).isOne();
            assertThat(page.complete()).isTrue();
        });
        assertThat(store.deleteEmptyRunDirectories(
                run,
                confirmation
        ).block()).isTrue();
        assertThat(runDirectory).doesNotExist();
        assertThat(tempDir.resolve(projectId.toString())
                .resolve(siblingRunId.toString())).isDirectory();

        assertThat(store.deleteNormalizedArtifactPage(
                run,
                500,
                confirmation
        ).block()).satisfies(page -> {
            assertThat(page.deleted()).isZero();
            assertThat(page.complete()).isTrue();
        });
        store.deleteSourceArtifact(
                run,
                SourceArtifactKind.COMMITTED_SOURCE,
                confirmation
        ).block();
        assertThat(store.deleteEmptyRunDirectories(
                run,
                confirmation
        ).block()).isTrue();
    }

    @Test
    void normalizedNamespaceCleanupIsBoundedToFiveHundredPerPage()
            throws Exception {
        var store = store();
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        Path rows = tempDir.resolve(projectId.toString())
                .resolve(runId.toString())
                .resolve("rows");
        Files.createDirectories(rows);
        for (int index = 0; index < 501; index++) {
            Files.write(
                    rows.resolve(UUID.randomUUID() + ".pqga"),
                    new byte[]{1}
            );
        }
        ArtifactRunCoordinate run = new ArtifactRunCoordinate(
                projectId,
                runId
        );

        var first = store.deleteNormalizedArtifactPage(
                run,
                500,
                confirmation()
        ).block();
        assertThat(first).isNotNull();
        assertThat(first.deleted()).isEqualTo(500);
        assertThat(first.complete()).isFalse();
        try (var remaining = Files.list(rows)) {
            assertThat(remaining.count()).isOne();
        }

        var second = store.deleteNormalizedArtifactPage(
                run,
                500,
                confirmation()
        ).block();
        assertThat(second).isNotNull();
        assertThat(second.deleted()).isOne();
        assertThat(second.complete()).isTrue();
        assertThat(rows).doesNotExist();

        StepVerifier.create(store.deleteNormalizedArtifactPage(
                        run,
                        0,
                        confirmation()
                ))
                .expectErrorMessage(
                        "Artifact cleanup limit must be within [1, 500]"
                )
                .verify();
        StepVerifier.create(store.deleteNormalizedArtifactPage(
                        run,
                        501,
                        confirmation()
                ))
                .expectErrorMessage(
                        "Artifact cleanup limit must be within [1, 500]"
                )
                .verify();
    }

    @Test
    void discoveryIsBoundedReadOnlyAndCleanupRequiresDatabaseConfirmation()
            throws Exception {
        var store = store();
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID leaseToken = UUID.randomUUID();
        byte[] source = "source".getBytes(StandardCharsets.UTF_8);
        store.storeSource(
                projectId,
                runId,
                Flux.just(buffer(source, 0, source.length))
        ).block();
        store.stageNormalizedRow(
                projectId,
                runId,
                leaseToken,
                UUID.randomUUID(),
                new NormalizedContent("staged", "row")
        ).block();
        Path runDirectory = tempDir.resolve(projectId.toString())
                .resolve(runId.toString());
        Path sourcePath = runDirectory.resolve("source.pqga");
        Path partialPath = runDirectory.resolve("source.pqga.part");
        Path leaseDirectory = runDirectory.resolve("rows-staging")
                .resolve(leaseToken.toString());
        Files.write(partialPath, new byte[]{1});
        Instant cutoff = Instant.parse("2026-07-28T09:00:00Z");
        FileTime stale = FileTime.from(cutoff.minusSeconds(1));
        Files.setLastModifiedTime(sourcePath, stale);
        Files.setLastModifiedTime(partialPath, stale);
        Files.setLastModifiedTime(leaseDirectory, stale);

        var firstPage = store.findOrphanCandidates(
                new ArtifactOrphanCutoff(cutoff, 2)
        ).block();
        assertThat(firstPage).hasSize(2);
        assertThat(firstPage)
                .allMatch(SourceArtifactCandidate.class::isInstance);
        assertThat(firstPage.stream()
                .map(candidate -> candidate.cursor().value()))
                .isSorted();
        assertThat(sourcePath).isRegularFile();
        assertThat(partialPath).isRegularFile();
        assertThat(leaseDirectory).isDirectory();

        var continuation = store.findOrphanCandidates(
                new ArtifactOrphanCutoff(
                        cutoff,
                        2,
                        firstPage.getLast().cursor()
                )
        ).block();
        assertThat(continuation)
                .singleElement()
                .isInstanceOf(StagedLeaseArtifactCandidate.class);

        var all = store.findOrphanCandidates(
                new ArtifactOrphanCutoff(cutoff, 500)
        ).block();
        assertThat(all).hasSize(3);
        assertThat(all.stream()
                .filter(SourceArtifactCandidate.class::isInstance)
                .map(SourceArtifactCandidate.class::cast)
                .map(SourceArtifactCandidate::kind))
                .containsExactlyInAnyOrder(
                        SourceArtifactKind.COMMITTED_SOURCE,
                        SourceArtifactKind.UPLOAD_PARTIAL
                );
        assertThat(all).anyMatch(StagedLeaseArtifactCandidate.class::isInstance);
        assertThatThrownBy(() -> new DatabaseCleanupConfirmation(
                false,
                Instant.now()
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessage(
                        "Artifact cleanup requires database confirmation"
                );
        assertThatThrownBy(() -> new ArtifactOrphanCutoff(cutoff, 501))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(
                        "Artifact orphan discovery limit must be within [1, 500]"
                );
    }

    @Test
    void pageCleanupContinuesAfterOneDeleteFailureAndRetryCompletes()
            throws Exception {
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 7);
        AtomicInteger attempts = new AtomicInteger();
        var store = new EncryptedFilesystemPushQualityArtifactStore(
                new PushQualityStorageProperties(
                        tempDir.toString(),
                        Base64.getEncoder().encodeToString(key)
                ),
                candidate -> {
                    if (attempts.incrementAndGet() == 1) {
                        throw new IOException("simulated lock");
                    }
                    return Files.deleteIfExists(candidate);
                }
        );
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        Path rows = tempDir.resolve(projectId.toString())
                .resolve(runId.toString())
                .resolve("rows");
        Files.createDirectories(rows);
        Files.write(rows.resolve(UUID.randomUUID() + ".pqga"), new byte[]{1});
        Files.write(rows.resolve(UUID.randomUUID() + ".pqga"), new byte[]{2});
        ArtifactRunCoordinate run = new ArtifactRunCoordinate(
                projectId,
                runId
        );

        StepVerifier.create(store.deleteNormalizedArtifactPage(
                        run,
                        2,
                        confirmation()
                ))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining(
                                "remaining page entries were still processed"
                        )
                        .hasCauseInstanceOf(IOException.class))
                .verify();
        assertThat(attempts).hasValue(2);
        try (var remaining = Files.list(rows)) {
            assertThat(remaining.count()).isOne();
        }

        assertThat(store.deleteNormalizedArtifactPage(
                run,
                2,
                confirmation()
        ).block()).satisfies(page -> {
            assertThat(page.deleted()).isOne();
            assertThat(page.complete()).isTrue();
        });
        assertThat(rows).doesNotExist();
    }

    @Test
    void confirmedCleanupDoesNotFollowNormalizedArtifactSymlink()
            throws Exception {
        var store = store();
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        Path rows = tempDir.resolve(projectId.toString())
                .resolve(runId.toString())
                .resolve("rows");
        Files.createDirectories(rows);
        Path external = tempDir.resolve("outside-normalized.pqga");
        byte[] sentinel = "must-survive".getBytes(StandardCharsets.UTF_8);
        Files.write(external, sentinel);
        Path link = rows.resolve(UUID.randomUUID() + ".pqga");
        boolean symlinkCreated;
        try {
            Files.createSymbolicLink(link, external.toAbsolutePath());
            symlinkCreated = true;
        } catch (UnsupportedOperationException
                 | IOException
                 | SecurityException unavailable) {
            symlinkCreated = false;
        }
        if (!symlinkCreated) {
            assertThat(link).doesNotExist();
            assertThat(Files.readAllBytes(external)).isEqualTo(sentinel);
            return;
        }

        StepVerifier.create(store.deleteNormalizedArtifactPage(
                        new ArtifactRunCoordinate(projectId, runId),
                        500,
                        confirmation()
                ))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining(
                                "remaining page entries were still processed"
                        ))
                .verify();
        assertThat(Files.exists(link, LinkOption.NOFOLLOW_LINKS)).isTrue();
        assertThat(Files.readAllBytes(external)).isEqualTo(sentinel);
    }

    private static DatabaseCleanupConfirmation confirmation() {
        return new DatabaseCleanupConfirmation(true, Instant.now());
    }

    private EncryptedFilesystemPushQualityArtifactStore store() {
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 7);
        return new EncryptedFilesystemPushQualityArtifactStore(
                new PushQualityStorageProperties(
                        tempDir.toString(),
                        Base64.getEncoder().encodeToString(key)
                )
        );
    }

    private UUID writeEphemeral(
            EncryptedFilesystemPushQualityArtifactStore store,
            UUID projectId,
            UUID runId,
            String plaintext
    ) {
        UUID spoolId = UUID.randomUUID();
        store.writeEphemeralExport(
                projectId,
                runId,
                spoolId,
                output -> output.write(plaintext.getBytes(StandardCharsets.UTF_8))
        ).block();
        return spoolId;
    }

    private Path ephemeralPath(UUID projectId, UUID runId, UUID spoolId) {
        return tempDir.resolve("ephemeral-exports")
                .resolve(projectId.toString())
                .resolve(runId.toString())
                .resolve(spoolId + ".pqga");
    }

    private static byte[] readEphemeral(
            EncryptedFilesystemPushQualityArtifactStore store,
            UUID projectId,
            UUID runId,
            UUID spoolId
    ) {
        ByteArrayOutputStream restored = new ByteArrayOutputStream();
        store.streamEphemeralExport(
                        projectId,
                        runId,
                        spoolId,
                        DefaultDataBufferFactory.sharedInstance
                )
                .doOnNext(buffer -> {
                    byte[] bytes = new byte[buffer.readableByteCount()];
                    buffer.read(bytes);
                    restored.writeBytes(bytes);
                    org.springframework.core.io.buffer.DataBufferUtils.release(
                            buffer
                    );
                })
                .blockLast();
        return restored.toByteArray();
    }

    private static org.springframework.core.io.buffer.DataBuffer buffer(
            byte[] source,
            int start,
            int end
    ) {
        return DefaultDataBufferFactory.sharedInstance.wrap(
                java.util.Arrays.copyOfRange(source, start, end)
        );
    }

    private static int indexOf(byte[] source, byte[] pattern) {
        outer:
        for (int start = 0; start <= source.length - pattern.length; start++) {
            for (int offset = 0; offset < pattern.length; offset++) {
                if (source[start + offset] != pattern[offset]) {
                    continue outer;
                }
            }
            return start;
        }
        return -1;
    }

    private static void writeLegacyString(
            DataOutputStream output,
            String value
    ) throws IOException {
        byte[] valueBytes = value.getBytes(StandardCharsets.UTF_8);
        output.writeInt(valueBytes.length);
        output.write(valueBytes);
    }

    private static String sha256(byte[] value) throws Exception {
        return java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256")
                        .digest(value)
        );
    }
}
