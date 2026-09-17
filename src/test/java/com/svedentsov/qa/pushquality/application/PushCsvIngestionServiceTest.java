package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushCsvParserPort;
import com.svedentsov.qa.pushquality.application.port.ingestion.PushIngestionRepositoryPort;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.IngestionArtifactBatch;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenIsolationEvidence;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.InputSchemaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .SelectedCorrection;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.IngestedRow;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.IngestionContext;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
        .NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import com.svedentsov.qa.pushquality.infrastructure.ApacheCommonsPushCsvParser;
import com.svedentsov.qa.pushquality.infrastructure.InMemoryPushArtifactStore;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityStorageProperties;
import com.svedentsov.qa.pushquality.infrastructure.PushRecipientIdentityHasher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushCsvIngestionServiceTest {

    private static final Instant NOW = Instant.parse("2026-07-28T05:00:00Z");

    @TempDir
    Path tempDir;

    @Test
    void keepsExactIdsDerivesInternalSubjectKeysAndMaterializesReplaySafeRows() {
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID rootRunId = UUID.randomUUID();
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 11);
        PushQualityStorageProperties properties = new PushQualityStorageProperties("isolated-test-integrity-secret-0123456789");
        var artifacts = new InMemoryPushArtifactStore();
        var repository = new InMemoryIngestionRepository(new IngestionContext(
                runId,
                projectId,
                rootRunId,
                RunType.FULL_RESCORE,
                "owner-1",
                "pushquality://source",
                InputSchemaSnapshot.v2(),
                2,
                1,
                "a".repeat(64),
                NOW.minusSeconds(10)
        ));
        var service = new PushCsvIngestionService(
                artifacts,
                new ApacheCommonsPushCsvParser(),
                repository,
                new PushRecipientIdentityHasher(properties)
        );
        byte[] csv = (
                "id,insight_title,insight_description,push_title,push_text\n"
                        + "recipient-secret-1,Любит кофе,Выбирает кофе по утрам,"
                        + "Cafe\u0301,Первое описание\n"
                        + "recipient-secret-2,Любит прогулки,Часто гуляет,"
                        + "Второй заголовок,Второе описание\n"
        ).getBytes(StandardCharsets.UTF_8);
        artifacts.storeSource(
                projectId,
                runId,
                Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(csv))
        ).block();

        var outcome = service.process(job(projectId, runId)).block();

        assertThat(outcome).isNotNull();
        assertThat(outcome.reasonCode()).isEqualTo("CSV_INGESTED");
        assertThat(outcome.checkpointRowNumber()).isEqualTo(2);
        assertThat(repository.rows.values())
                .extracting(IngestedRow::rowNumber)
                .containsExactlyInAnyOrder(1, 2);
        assertThat(repository.rows.values())
                .extracting(IngestedRow::userIdHmac)
                .allMatch(value -> value.matches("[0-9a-f]{64}"))
                .doesNotContain("recipient-secret-1", "recipient-secret-2");
        assertThat(repository.rows.values())
                .extracting(IngestedRow::retentionDeadline)
                .containsOnlyNulls();
        IngestedRow first = repository.rows.values().stream()
                .filter(row -> row.rowNumber() == 1)
                .findFirst()
                .orElseThrow();
        assertThat(first.userId()).isEqualTo("recipient-secret-1");
        assertThat(first.originRowId()).isEqualTo(
                com.svedentsov.qa.pushquality.domain.PushStableIds.forRunRow(
                        rootRunId,
                        1,
                        "origin"
                )
        );
        assertThat(first.contentRevisionId()).isEqualTo(
                com.svedentsov.qa.pushquality.domain.PushStableIds.forRunRow(
                        rootRunId,
                        1,
                        "content-revision"
                )
        );
        assertThat(first.rowId()).isEqualTo(
                com.svedentsov.qa.pushquality.domain.PushStableIds.forRunRow(
                        runId,
                        1,
                        "row"
                )
        );
        var restored = artifacts.readNormalizedRow(
                projectId,
                runId,
                first.originRowId()
        ).block();
        assertThat(restored).isNotNull();
        assertThat(restored.insightTitle()).isEqualTo("Любит кофе");
        assertThat(restored.insightDescription())
                .isEqualTo("Выбирает кофе по утрам");
        assertThat(restored.title()).isEqualTo("Café");
        assertThat(restored.description()).isEqualTo("Первое описание");

        service.process(job(projectId, runId)).block();
        assertThat(repository.rows).hasSize(2);
    }

    @Test
    void materializesPushOnlyRowWithoutSyntheticSubjectOrInsightHash() {
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 12);
        PushQualityStorageProperties properties = new PushQualityStorageProperties("isolated-test-integrity-secret-0123456789");
        var artifacts = new InMemoryPushArtifactStore();
        var parser = new ApacheCommonsPushCsvParser();
        byte[] csv = "push_title,push_text\nOffer,Body\n"
                .getBytes(StandardCharsets.UTF_8);
        var preflight = parser.preflight(new java.io.ByteArrayInputStream(csv));
        var repository = new InMemoryIngestionRepository(new IngestionContext(
                runId,
                projectId,
                runId,
                RunType.INITIAL,
                "owner-1",
                "pushquality://source",
                preflight.inputSchema(),
                1,
                1,
                "a".repeat(64),
                NOW.minusSeconds(10)
        ));
        var service = new PushCsvIngestionService(
                artifacts,
                parser,
                repository,
                new PushRecipientIdentityHasher(properties)
        );
        artifacts.storeSource(
                projectId,
                runId,
                Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(csv))
        ).block();

        var outcome = service.process(job(projectId, runId)).block();

        assertThat(outcome).isNotNull();
        assertThat(repository.rows.values()).singleElement().satisfies(row -> {
            assertThat(row.userId()).isNull();
            assertThat(row.userIdHmac()).isNull();
            assertThat(row.insightHash()).isNull();
            var content = artifacts.readNormalizedRow(
                    projectId,
                    runId,
                    row.originRowId()
            ).block();
            assertThat(content).isNotNull();
            assertThat(content.title()).isEqualTo("Offer");
            assertThat(content.description()).isEqualTo("Body");
            assertThat(content.insightTitle()).isNull();
            assertThat(content.insightDescription()).isNull();
        });
    }

    @Test
    void resumesFromNonzeroDurableCheckpointWithoutReprocessingCommittedRows() {
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 23);
        var properties = new PushQualityStorageProperties("isolated-test-integrity-secret-0123456789");
        var artifacts = new InMemoryPushArtifactStore();
        var repository = new InMemoryIngestionRepository(context(projectId, runId, 2));
        IngestedRow committed = new IngestedRow(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                "user-1",
                "a".repeat(64),
                "b".repeat(64),
                "c".repeat(64),
                "pushquality://already-committed",
                "owner-1",
                NOW,
                null
        );
        repository.rows.put(committed.rowId(), committed);
        var service = new PushCsvIngestionService(
                artifacts,
                new ApacheCommonsPushCsvParser(),
                repository,
                new PushRecipientIdentityHasher(properties)
        );
        byte[] csv = (
                "id,insight_title,insight_description,push_title,push_text\n"
                        + "recipient-1,First insight,First context,"
                        + "First title,First body\n"
                        + "recipient-2,Second insight,Second context,"
                        + "Second title,Second body\n"
        ).getBytes(StandardCharsets.UTF_8);
        artifacts.storeSource(
                projectId,
                runId,
                Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(csv))
        ).block();

        var outcome = service.process(job(projectId, runId, 1)).block();

        assertThat(outcome).isNotNull();
        assertThat(outcome.checkpointRowNumber()).isEqualTo(2);
        assertThat(repository.persistedRowNumbers).containsExactly(2);
        assertThat(repository.rows.values())
                .extracting(IngestedRow::rowNumber)
                .containsExactlyInAnyOrder(1, 2);
    }

    @Test
    void cancellationKeepsCommittedCheckpointAndRestartProcessesOnlyRemainder() {
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        int totalRows = 501;
        PushArtifactStorePort artifacts = mock(
                PushArtifactStorePort.class
        );
        List<UUID> staged = new ArrayList<>();
        when(artifacts.streamSource(any(), any(), any()))
                .thenReturn(Flux.empty());
        when(artifacts.stageNormalizedRow(
                any(),
                any(),
                any(),
                any(),
                any()
        )).thenAnswer(invocation -> {
            UUID rowId = invocation.getArgument(3);
            staged.add(rowId);
            return Mono.just(new PushEvaluationPorts.StoredArtifact(
                    "pushquality://staged/" + rowId,
                    "a".repeat(64),
                    1
            ));
        });
        when(artifacts.promoteStagedNormalizedRows(
                any(),
                any(),
                any(),
                any()
        )).thenAnswer(invocation -> Mono.just(new java.util.LinkedHashSet<>(
                invocation.<List<UUID>>getArgument(3)
        )));
        when(artifacts.deleteNormalizedRows(any(), any(), any()))
                .thenReturn(Mono.empty());
        when(artifacts.deleteStagedNormalizedRows(
                any(),
                any(),
                any(),
                any()
        )).thenReturn(Mono.empty());
        var repository = new InMemoryIngestionRepository(
                context(projectId, runId, totalRows)
        );
        PushCsvParserPort parser = mock(
                PushCsvParserPort.class
        );
        Flux<com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvRow>
                firstAttempt = Flux.range(1, 500)
                .map(PushCsvIngestionServiceTest::csvRow)
                .concatWith(Mono.never());
        Flux<com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvRow>
                restart = Flux.range(1, totalRows)
                .map(PushCsvIngestionServiceTest::csvRow);
        when(parser.rows(any(), any())).thenReturn(firstAttempt, restart);
        var service = new PushCsvIngestionService(
                artifacts,
                parser,
                repository,
                (ignored, raw) -> "a".repeat(64)
        );

        AtomicReference<Throwable> failure = new AtomicReference<>();
        Disposable running = service.process(job(projectId, runId))
                .subscribe(ignored -> { }, failure::set);
        await().atMost(Duration.ofSeconds(10))
                .until(() -> repository.rows.size() == 500
                        || failure.get() != null);
        assertThat(failure.get()).isNull();
        assertThat(repository.rows).hasSize(500);

        running.dispose();

        assertThat(repository.persistedRowNumbers)
                .containsExactlyElementsOf(
                        java.util.stream.IntStream.rangeClosed(1, 500)
                                .boxed()
                                .toList()
                );
        UUID remainderArtifact = PushStableIds.forRunRow(
                runId,
                totalRows,
                "origin"
        );
        assertThat(staged).doesNotContain(remainderArtifact);

        var resumed = service.process(
                job(projectId, runId, 500)
        ).block();

        assertThat(resumed).isNotNull();
        assertThat(resumed.checkpointRowNumber()).isEqualTo(totalRows);
        assertThat(repository.rows).hasSize(totalRows);
        assertThat(staged).contains(remainderArtifact);
        assertThat(repository.persistedRowNumbers.subList(
                500,
                repository.persistedRowNumbers.size()
        )).containsExactly(totalRows);
    }

    @Test
    void overlaysExactlyTheSelectedEditedRevisionForACorrectedRun() {
        UUID projectId = UUID.randomUUID();
        UUID childRunId = UUID.randomUUID();
        UUID parentRunId = UUID.randomUUID();
        UUID rootRunId = UUID.randomUUID();
        UUID contentRevisionId = UUID.randomUUID();
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 31);
        var properties = new PushQualityStorageProperties("isolated-test-integrity-secret-0123456789");
        var artifacts = new InMemoryPushArtifactStore();
        var recipientHasher = new PushRecipientIdentityHasher(properties);
        NormalizedContent edited = new NormalizedContent(
                "Edited title",
                "Edited body",
                "Edited insight",
                "Edited insight description"
        );
        var storedRevision = artifacts.storeNormalizedRow(
                projectId,
                childRunId,
                contentRevisionId,
                edited
        ).block();
        assertThat(storedRevision).isNotNull();
        SelectedCorrection correction = new SelectedCorrection(
                parentRunId,
                PushStableIds.forRunRow(parentRunId, 1, "row"),
                PushStableIds.forRunRow(rootRunId, 1, "origin"),
                UUID.randomUUID(),
                contentRevisionId,
                1,
                recipientHasher.hash(projectId, "recipient-1"),
                PushContentFingerprints.normalizedContentHash(edited),
                storedRevision.locator()
        );
        var repository = new InMemoryIngestionRepository(
                new IngestionContext(
                        childRunId,
                        projectId,
                        rootRunId,
                        RunType.ROW_CORRECTION,
                        "owner-1",
                        "pushquality://source",
                        InputSchemaSnapshot.v2(),
                        2,
                        1,
                        "a".repeat(64),
                        NOW.minusSeconds(10),
                        correction
                )
        );
        byte[] csv = (
                "id,insight_title,insight_description,push_title,push_text\n"
                        + "recipient-1,Original insight,Original context,"
                        + "Original title,Original body\n"
                        + "recipient-2,Second insight,Second context,"
                        + "Second title,Second body\n"
        ).getBytes(StandardCharsets.UTF_8);
        artifacts.storeSource(
                projectId,
                childRunId,
                Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(csv))
        ).block();
        var service = new PushCsvIngestionService(
                artifacts,
                new ApacheCommonsPushCsvParser(),
                repository,
                recipientHasher
        );

        var outcome = service.process(job(projectId, childRunId)).block();

        assertThat(outcome).isNotNull();
        assertThat(repository.rows).hasSize(2);
        IngestedRow corrected = repository.rows.values().stream()
                .filter(row -> row.rowNumber() == 1)
                .findFirst()
                .orElseThrow();
        assertThat(corrected.contentRevisionId())
                .isEqualTo(contentRevisionId);
        assertThat(corrected.contentHash())
                .isEqualTo(correction.contentHash());
        assertThat(artifacts.readNormalizedRow(
                projectId,
                childRunId,
                correction.originRowId()
        ).block()).isEqualTo(edited);
        IngestedRow unchanged = repository.rows.values().stream()
                .filter(row -> row.rowNumber() == 2)
                .findFirst()
                .orElseThrow();
        assertThat(unchanged.contentRevisionId()).isEqualTo(
                PushStableIds.forRunRow(
                        rootRunId,
                        2,
                        "content-revision"
                )
        );

        artifacts.deleteNormalizedRows(
                projectId,
                childRunId,
                List.of(contentRevisionId)
        ).block();
        var resumed = service.process(
                job(projectId, childRunId, 1)
        ).block();
        assertThat(resumed).isNotNull();
        assertThat(resumed.checkpointRowNumber()).isEqualTo(2);
    }

    @Test
    void checkpointsEveryFiveHundredRowsOrThirtySeconds() {
        assertThat(PushCsvIngestionService.checkpointDue(
                499,
                Duration.ofSeconds(30).toNanos() - 1
        )).isFalse();
        assertThat(PushCsvIngestionService.checkpointDue(500, 0)).isTrue();
        assertThat(PushCsvIngestionService.checkpointDue(
                1,
                Duration.ofSeconds(30).toNanos()
        )).isTrue();
    }

    @Test
    void reportsMachineReadableContractFailureWithoutRawRowText() {
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        byte[] key = new byte[32];
        var properties = new PushQualityStorageProperties("isolated-test-integrity-secret-0123456789");
        var artifacts = new InMemoryPushArtifactStore();
        var repository = new InMemoryIngestionRepository(context(projectId, runId, 1));
        var service = new PushCsvIngestionService(
                artifacts,
                new ApacheCommonsPushCsvParser(),
                repository,
                new PushRecipientIdentityHasher(properties)
        );
        byte[] csv = ("id,insight_title,insight_description,push_title,push_text\n"
                + "secret-user,private insight,raw private context,,raw secret body\n")
                .getBytes(StandardCharsets.UTF_8);
        artifacts.storeSource(
                projectId,
                runId,
                Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(csv))
        ).block();

        StepVerifier.create(service.process(job(projectId, runId)))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(
                            com.svedentsov.qa.pushquality.domain
                                    .PushEvaluationWorkContracts.StageFailure.class
                    );
                    var failure = (com.svedentsov.qa.pushquality.domain
                            .PushEvaluationWorkContracts.StageFailure) error;
                    assertThat(failure.failureCode()).isEqualTo("CSV_REQUIRED_VALUE");
                    assertThat(failure.getMessage())
                            .doesNotContain("secret-user")
                            .doesNotContain("raw secret body");
                })
                .verify();
    }

    @Test
    void fencedPersistenceDiscardsLeaseStagingWithoutPublishingFinalArtifact() {
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 29);
        var properties = new PushQualityStorageProperties("isolated-test-integrity-secret-0123456789");
        var artifacts = new InMemoryPushArtifactStore();
        var repository = new InMemoryIngestionRepository(
                context(projectId, runId, 1),
                new IllegalStateException("worker lease was lost")
        );
        var service = new PushCsvIngestionService(
                artifacts,
                new ApacheCommonsPushCsvParser(),
                repository,
                new PushRecipientIdentityHasher(properties)
        );
        ClaimedJob claim = job(projectId, runId);
        byte[] csv = (
                "id,insight_title,insight_description,push_title,push_text\n"
                        + "recipient-1,First insight,First context,"
                        + "First title,First body\n"
        ).getBytes(StandardCharsets.UTF_8);
        artifacts.storeSource(
                projectId,
                runId,
                Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(csv))
        ).block();

        StepVerifier.create(service.process(claim))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(
                            com.svedentsov.qa.pushquality.domain
                                    .PushEvaluationWorkContracts.StageFailure.class
                    );
                    var failure = (com.svedentsov.qa.pushquality.domain
                            .PushEvaluationWorkContracts.StageFailure) error;
                    assertThat(failure.failureCode())
                            .isEqualTo("INGESTION_STORAGE_FAILURE");
                })
                .verify();

        UUID artifactId = com.svedentsov.qa.pushquality.domain.PushStableIds
                .forRunRow(runId, 1, "origin");
        assertThat(tempDir.resolve(projectId.toString())
                .resolve(runId.toString())
                .resolve("rows")
                .resolve(artifactId + ".pqga")).doesNotExist();
        assertThat(tempDir.resolve(projectId.toString())
                .resolve(runId.toString())
                .resolve("rows-staging")
                .resolve(claim.leaseToken().toString())
                .resolve(artifactId + ".pqga")).doesNotExist();
    }

    private IngestionContext context(UUID projectId, UUID runId, int rows) {
        return new IngestionContext(
                runId,
                projectId,
                "owner-1",
                "pushquality://source",
                InputSchemaSnapshot.v2(),
                rows,
                1,
                "a".repeat(64),
                NOW.minusSeconds(10)
        );
    }

    private static com.svedentsov.qa.pushquality.domain
            .PushEvaluationContracts.CsvRow csvRow(int rowNumber) {
        return new com.svedentsov.qa.pushquality.domain
                .PushEvaluationContracts.CsvRow(
                rowNumber,
                "recipient-" + rowNumber,
                "insight-" + rowNumber,
                "insight-description-" + rowNumber,
                "title-" + rowNumber,
                "description-" + rowNumber
        );
    }

    private ClaimedJob job(UUID projectId, UUID runId) {
        return job(projectId, runId, 0);
    }

    private ClaimedJob job(UUID projectId, UUID runId, int checkpoint) {
        return new ClaimedJob(
                runId,
                projectId,
                RunStatus.VALIDATING,
                checkpoint,
                1,
                "worker-1",
                UUID.randomUUID(),
                NOW.plus(Duration.ofMinutes(2))
        );
    }

    private static final class InMemoryIngestionRepository
            implements PushIngestionRepositoryPort {

        private final IngestionContext context;
        private final Map<UUID, IngestedRow> rows = new LinkedHashMap<>();
        private final List<Integer> persistedRowNumbers = new ArrayList<>();
        private final RuntimeException rejection;

        private InMemoryIngestionRepository(IngestionContext context) {
            this(context, null);
        }

        private InMemoryIngestionRepository(
                IngestionContext context,
                RuntimeException rejection
        ) {
            this.context = context;
            this.rejection = rejection;
        }

        @Override
        public Mono<IngestionContext> loadContext(UUID projectId, UUID runId) {
            return context.projectId().equals(projectId) && context.runId().equals(runId)
                    ? Mono.just(context)
                    : Mono.empty();
        }

        @Override
        public Mono<Boolean> requiresIsolationEvidence(UUID projectId) {
            return Mono.just(false);
        }

        @Override
        public Mono<Boolean> verifyPersistedCorrection(
                IngestionContext ignored
        ) {
            SelectedCorrection correction = context.selectedCorrection();
            if (correction == null) {
                return Mono.just(false);
            }
            IngestedRow persisted = rows.get(PushStableIds.forRunRow(
                    context.runId(),
                    correction.rowNumber(),
                    "row"
            ));
            return Mono.just(persisted != null
                    && persisted.originRowId().equals(
                            correction.originRowId()
                    )
                    && persisted.contentRevisionId().equals(
                            correction.contentRevisionId()
                    )
                    && persisted.userIdHmac().equals(
                            correction.userIdHmac()
                    )
                    && persisted.contentHash().equals(
                            correction.contentHash()
                    ));
        }

        @Override
        public Mono<Void> persistRows(
                ClaimedJob ignoredJob,
                IngestionContext ignored,
                List<IngestedRow> incoming,
                IngestionArtifactBatch artifacts
        ) {
            if (rejection != null) {
                return Mono.error(rejection);
            }
            return artifacts.promote()
                    .then(Mono.fromRunnable(() -> {
                        incoming.forEach(row ->
                                persistedRowNumbers.add(row.rowNumber()));
                        incoming.forEach(row ->
                                rows.putIfAbsent(row.rowId(), row));
                    }))
                    .then(artifacts.discardStaging());
        }

        @Override
        public Mono<Void> persistRows(
                ClaimedJob ignoredJob,
                IngestionContext ignored,
                List<IngestedRow> incoming,
                IngestionArtifactBatch artifacts,
                Map<UUID, PushGoldenIsolationEvidence> evidenceByRevision
        ) {
            if (evidenceByRevision == null || !evidenceByRevision.isEmpty()) {
                return Mono.error(new IllegalStateException(
                        "INGESTION_ISOLATION_CAPTURE_UNEXPECTED"
                ));
            }
            return persistRows(ignoredJob, ignored, incoming, artifacts);
        }

        @Override
        public Mono<Long> countRows(UUID projectId, UUID runId) {
            return Mono.just((long) rows.size());
        }

    }
}
