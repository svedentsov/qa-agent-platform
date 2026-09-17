package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.shared.exception.PayloadTooLargeException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_GOLDEN_CURATE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PushGoldenDatasetTransportServiceTest {

    private static final int TARGET_COUNT = 60;

    private static final UUID PROJECT = UUID.fromString(
        "76960000-0000-4000-8000-000000000001"
    );
    private static final UUID PROGRAM = UUID.fromString(
        "76960000-0000-4000-8000-000000000002"
    );
    private static final UUID ACTOR = UUID.fromString(
        "76960000-0000-4000-8000-000000000003"
    );
    private static final Instant SOURCE_CREATED = Instant.parse(
        "2026-09-06T01:00:00Z"
    );
    private static final Instant NOW = Instant.parse(
        "2026-09-06T02:00:00Z"
    );

    private PushGoldenDatasetPort datasets;
    private PushGoldenDatasetCorpusService corpus;
    private PushGoldenDatasetTransportService service;
    private List<PushGoldenDatasetPort.DatasetSummary> registry;
    private List<PushGoldenDatasetTransportService.TransportManifestEntry>
        entries;
    private List<PushGoldenDatasetTransportService.TransportFile> files;
    private Map<UUID, PushGoldenDatasetTransportService.TransportManifestEntry>
        entryByDataset;

    @BeforeEach
    void setUp() {
        PushProjectScopeAuthorizer projects = mock(
            PushProjectScopeAuthorizer.class
        );
        PermissionDecisionService permissions = mock(
            PermissionDecisionService.class
        );
        datasets = mock(PushGoldenDatasetPort.class);
        corpus = mock(PushGoldenDatasetCorpusService.class);
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(
            new PushActor(ACTOR.toString(), Optional.of("curator"), PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require(PUSH_QUALITY_GOLDEN_CURATE))
            .thenReturn(Mono.empty());
        service = new PushGoldenDatasetTransportService(
            projects, permissions, datasets, corpus,
            new ObjectMapper().findAndRegisterModules(),
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
        prepareEnvelope();
        when(datasets.progress(PROJECT, PROGRAM)).thenReturn(Mono.just(
            new PushGoldenDatasetPort.Progress(
                PROJECT,
                PROGRAM,
                0,
                0,
                0,
                TARGET_COUNT,
                TARGET_COUNT,
                false,
                "READINESS",
                "RUNNING",
                0,
                TARGET_COUNT,
                0,
                0,
                0,
                0,
                0,
                0,
                0,
                0,
                0,
                0,
                null,
                Instant.parse("2026-09-13T08:00:00Z"),
                Instant.parse("2026-09-13T08:01:00Z"),
                false,
                900,
                null
            )
        ));
        when(datasets.list(PROJECT, PROGRAM))
            .thenReturn(Flux.fromIterable(registry));
        stubSuccessfulImports(null);
    }

    @Test
    void validatesAndOrchestratesEveryFrozenProgramTarget() {
        StepVerifier.create(service.importEnvelope(
                PROJECT, PROGRAM,
                PushGoldenDatasetTransportService.MANIFEST_VERSION,
                entries, files, "golden-transport-envelope-key-0001", null
            ))
            .assertNext(result -> {
                assertThat(result.entryCount()).isEqualTo(TARGET_COUNT);
                assertThat(result.importedCount()).isEqualTo(TARGET_COUNT);
                assertThat(result.failedCount()).isZero();
                assertThat(result.envelopeHash()).matches("[0-9a-f]{64}");
                assertThat(result.entries()).hasSize(TARGET_COUNT)
                    .allSatisfy(entry -> {
                        assertThat(entry.status()).isEqualTo("IMPORTED");
                        assertThat(entry.importId()).isNotNull();
                        assertThat(entry.artifactSha256())
                            .matches("[0-9a-f]{64}");
                        assertThat(entry.errorCode()).isNull();
                    });
                assertThat(result.toString())
                    .doesNotContain("push_title")
                    .doesNotContain("oracle");
            })
            .verifyComplete();

        verify(corpus, times(TARGET_COUNT)).importCorpus(
            eq(PROJECT), any(UUID.class), eq(2L), eq(SOURCE_CREATED),
            any(), anyString(), eq(null)
        );
    }

    @Test
    void rejectsAnEnvelopeMissingOneFrozenRegistryTargetBeforeAnyImport() {
        List<PushGoldenDatasetTransportService.TransportManifestEntry>
            incompleteEntries = entries.subList(0, TARGET_COUNT - 1);
        List<PushGoldenDatasetTransportService.TransportFile>
            incompleteFiles = files.subList(0, TARGET_COUNT - 1);

        StepVerifier.create(service.importEnvelope(
                PROJECT, PROGRAM,
                PushGoldenDatasetTransportService.MANIFEST_VERSION,
                incompleteEntries, incompleteFiles,
                "golden-transport-envelope-key-incomplete", null
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code()).isEqualTo(
                    "GOLDEN_DATASET_TRANSPORT_REGISTRY_INCOMPLETE"
                );
            })
            .verify();

        verify(corpus, never()).importCorpus(
            any(), any(), anyLong(), any(), any(), anyString(), any()
        );
    }

    @Test
    void rejectsAnySourceAtOrBeforeItsDatasetCutoffBeforeAnyImport() {
        List<PushGoldenDatasetTransportService.TransportManifestEntry>
            altered = new ArrayList<>(entries);
        var first = altered.getFirst();
        altered.set(0, new PushGoldenDatasetTransportService
            .TransportManifestEntry(
            first.goldenDatasetId(), first.evaluatorCode(),
            first.expectedRevision(), first.filename(),
            first.artifactSha256(), SOURCE_CREATED.minusSeconds(2)
        ));

        StepVerifier.create(service.importEnvelope(
                PROJECT, PROGRAM,
                PushGoldenDatasetTransportService.MANIFEST_VERSION,
                altered, files, "golden-transport-envelope-key-cutoff", null
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code()).isEqualTo(
                    "GOLDEN_DATASET_TRANSPORT_SOURCE_NOT_AFTER_CUTOFF"
                );
            })
            .verify();

        verify(corpus, never()).importCorpus(
            any(), any(), anyLong(), any(), any(), anyString(), any()
        );
    }

    @Test
    void rejectsAnyChecksumMismatchBeforeStartingOneImport() {
        List<PushGoldenDatasetTransportService.TransportManifestEntry>
            altered = new ArrayList<>(entries);
        var first = altered.getFirst();
        altered.set(0, new PushGoldenDatasetTransportService
            .TransportManifestEntry(
            first.goldenDatasetId(), first.evaluatorCode(),
            first.expectedRevision(), first.filename(),
            "f".repeat(64), first.sourceCreatedAt()
        ));

        StepVerifier.create(service.importEnvelope(
                PROJECT, PROGRAM,
                PushGoldenDatasetTransportService.MANIFEST_VERSION,
                altered, files, "golden-transport-envelope-key-0002", null
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo("GOLDEN_DATASET_TRANSPORT_HASH_MISMATCH");
            })
            .verify();

        verify(corpus, never()).importCorpus(
            any(), any(), anyLong(), any(), any(), anyString(), any()
        );
    }

    @Test
    void rejectsOneArtifactAddressedToTwoDatasetsBeforeAnyImport() {
        byte[] duplicateContent = sourceContent(1);
        var second = entries.get(1);
        List<PushGoldenDatasetTransportService.TransportManifestEntry>
            alteredEntries = new ArrayList<>(entries);
        alteredEntries.set(1, new PushGoldenDatasetTransportService
            .TransportManifestEntry(
            second.goldenDatasetId(), second.evaluatorCode(),
            second.expectedRevision(), second.filename(),
            sha256(duplicateContent), second.sourceCreatedAt()
        ));
        List<PushGoldenDatasetTransportService.TransportFile>
            alteredFiles = new ArrayList<>(files);
        alteredFiles.set(1, new PushGoldenDatasetTransportService
            .TransportFile(
            second.filename(), duplicateContent
        ));

        StepVerifier.create(service.importEnvelope(
                PROJECT, PROGRAM,
                PushGoldenDatasetTransportService.MANIFEST_VERSION,
                alteredEntries, alteredFiles,
                "golden-transport-envelope-key-duplicate", null
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code()).isEqualTo(
                    "GOLDEN_DATASET_TRANSPORT_ARTIFACT_DUPLICATE"
                );
            })
            .verify();

        verify(corpus, never()).importCorpus(
            any(), any(), anyLong(), any(), any(), anyString(), any()
        );
    }

    @Test
    void rejectsAnOversizedInMemoryArtifactBeforeAnyImport() {
        List<PushGoldenDatasetTransportService.TransportFile> alteredFiles =
            new ArrayList<>(files);
        alteredFiles.set(0, new PushGoldenDatasetTransportService.TransportFile(
            entries.getFirst().filename(),
            new byte[PushGoldenDatasetTransportService.MAX_ARTIFACT_BYTES + 1]
        ));

        StepVerifier.create(service.importEnvelope(
                PROJECT, PROGRAM,
                PushGoldenDatasetTransportService.MANIFEST_VERSION,
                entries, alteredFiles,
                "golden-transport-envelope-key-too-large", null
            ))
            .expectError(PayloadTooLargeException.class)
            .verify();

        verify(corpus, never()).importCorpus(
            any(), any(), anyLong(), any(), any(), anyString(), any()
        );
    }

    @Test
    void returnsOneFailureAndContinuesEveryOtherDataset() {
        UUID failedDataset = entries.get(17).goldenDatasetId();
        stubSuccessfulImports(failedDataset);

        StepVerifier.create(service.importEnvelope(
                PROJECT, PROGRAM,
                PushGoldenDatasetTransportService.MANIFEST_VERSION,
                entries, files, "golden-transport-envelope-key-0003", null
            ))
            .assertNext(result -> {
                assertThat(result.importedCount())
                    .isEqualTo(TARGET_COUNT - 1);
                assertThat(result.failedCount()).isOne();
                assertThat(result.idempotentReplay()).isFalse();
                assertThat(result.entries())
                    .filteredOn(entry -> "FAILED".equals(entry.status()))
                    .singleElement()
                    .satisfies(entry -> {
                        assertThat(entry.goldenDatasetId())
                            .isEqualTo(failedDataset);
                        assertThat(entry.errorCode()).isEqualTo(
                            "GOLDEN_DATASET_IMPORT_EXACT_OVERLAP"
                        );
                        assertThat(entry.importId()).isNull();
                    });
            })
            .verifyComplete();

        verify(corpus, times(TARGET_COUNT)).importCorpus(
            eq(PROJECT), any(UUID.class), eq(2L), eq(SOURCE_CREATED),
            any(), anyString(), eq(null)
        );
    }

    private void stubSuccessfulImports(UUID failedDataset) {
        when(corpus.importCorpus(
            eq(PROJECT), any(UUID.class), anyLong(), any(Instant.class),
            any(), anyString(), eq(null)
        )).thenAnswer(call -> {
            UUID datasetId = call.getArgument(1);
            if (datasetId.equals(failedDataset)) {
                return Mono.error(new PushQualityFailure(
                    CONFLICT, "GOLDEN_DATASET_IMPORT_EXACT_OVERLAP"
                ));
            }
            var entry = entryByDataset.get(datasetId);
            return Mono.just(new PushGoldenDatasetPort.CorpusImportReceipt(
                UUID.nameUUIDFromBytes(
                    ("import:" + datasetId).getBytes(StandardCharsets.UTF_8)
                ), datasetId, PROJECT, entry.evaluatorCode(),
                "CORPUS_IMPORTED", entry.artifactSha256(), 120, 120,
                0, 0, sha256("manifest:" + datasetId), 3, NOW, false
            ));
        });
    }

    private void prepareEnvelope() {
        registry = new ArrayList<>();
        entries = new ArrayList<>();
        files = new ArrayList<>();
        entryByDataset = new HashMap<>();
        for (int index = 1; index <= TARGET_COUNT; index++) {
            String code = "TOV_TRANSPORT_CHECK_" + index;
            UUID datasetId = UUID.nameUUIDFromBytes(
                ("dataset:" + index).getBytes(StandardCharsets.UTF_8)
            );
            String filename = code + ".csv";
            byte[] content = sourceContent(index);
            var entry = new PushGoldenDatasetTransportService
                .TransportManifestEntry(
                datasetId, code, 2, filename, sha256(content),
                SOURCE_CREATED
            );
            entries.add(entry);
            entryByDataset.put(datasetId, entry);
            files.add(new PushGoldenDatasetTransportService.TransportFile(
                filename, content
            ));
            registry.add(summary(datasetId, code, index));
        }
    }

    private static byte[] sourceContent(int index) {
        return (
            "id,insight_title,insight_description,push_title,push_text\n"
                + "row-" + index + ",,,Title " + index
                + ",Independent body " + index + "\n"
        ).getBytes(StandardCharsets.UTF_8);
    }

    private static PushGoldenDatasetPort.DatasetSummary summary(
        UUID datasetId,
        String evaluatorCode,
        int index
    ) {
        return new PushGoldenDatasetPort.DatasetSummary(
            datasetId,
            PROGRAM,
            UUID.nameUUIDFromBytes(
                ("plan:" + index).getBytes(StandardCharsets.UTF_8)
            ),
            PROJECT,
            evaluatorCode,
            UUID.nameUUIDFromBytes(
                ("version:" + index).getBytes(StandardCharsets.UTF_8)
            ),
            index,
            "a".repeat(64),
            "b".repeat(64),
            "HUMAN_INDEPENDENT",
            null,
            "REGISTRY_FROZEN",
            SOURCE_CREATED.minusSeconds(1),
            5,
            0,
            0,
            120,
            600,
            0,
            "PENDING",
            0,
            null,
            "PENDING",
            null,
            null,
            null,
            null,
            null,
            2,
            NOW
        );
    }

    private static String sha256(String value) {
        return sha256(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(value)
            );
        } catch (Exception impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
