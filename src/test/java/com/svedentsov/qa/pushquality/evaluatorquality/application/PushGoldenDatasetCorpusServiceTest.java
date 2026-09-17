package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts
    .StoredArtifact;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.artifact
    .PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
    .NormalizedContent;
import com.svedentsov.qa.pushquality.infrastructure.ApacheCommonsPushCsvParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_EVALUATION_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_GOLDEN_CURATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class PushGoldenDatasetCorpusServiceTest {

    private static final UUID PROJECT = UUID.fromString(
        "76950000-0000-4000-8000-000000000001"
    );
    private static final UUID DATASET = UUID.fromString(
        "76950000-0000-4000-8000-000000000002"
    );
    private static final UUID ACTOR = UUID.fromString(
        "76950000-0000-4000-8000-000000000003"
    );
    private static final Instant CUTOFF = Instant.parse(
        "2026-09-06T00:00:00Z"
    );
    private static final Instant SOURCE_CREATED = Instant.parse(
        "2026-09-06T01:00:00Z"
    );
    private static final Instant NOW = Instant.parse(
        "2026-09-06T02:00:00Z"
    );
    private static final String KEY =
        "golden-dataset-import-key-0001";

    private PushGoldenDatasetPort port;
    private PushArtifactStorePort artifacts;
    private PushGoldenDatasetCorpusService service;
    private PushProjectScopeAuthorizer projects;
    private PermissionDecisionService permissions;

    @BeforeEach
    void setUp() {
        projects = mock(
            PushProjectScopeAuthorizer.class
        );
        permissions = mock(
            PermissionDecisionService.class
        );
        port = mock(PushGoldenDatasetPort.class);
        when(port.findStoredCorpusImport(any(), any(), any())).thenReturn(Mono.empty());
        when(port.findFrozenInputBinding(PROJECT, DATASET))
            .thenReturn(Mono.just(inputBinding("TITLE", "DESCRIPTION")));
        artifacts = mock(PushArtifactStorePort.class);
        var isolationEvidence = mock(PushGoldenIsolationEvidencePort.class);
        when(isolationEvidence.find(any(), any(), any())).thenReturn(Mono.empty());
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(
            new PushActor(ACTOR.toString(), Optional.of("curator"), PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require(PUSH_QUALITY_GOLDEN_CURATE))
            .thenReturn(Mono.empty());
        when(permissions.require(PUSH_QUALITY_EVALUATION_READ))
            .thenReturn(Mono.empty());
        service = new PushGoldenDatasetCorpusService(
            projects, permissions, port, artifacts,
            new ApacheCommonsPushCsvParser(),
            new ObjectMapper().findAndRegisterModules(),
            isolationEvidence,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void rejectsEmptyCorpus() {
        when(port.findImportDataset(PROJECT, DATASET))
            .thenReturn(Mono.just(dataset("REGISTRY_FROZEN", 2)));
        byte[] content = new byte[0];
        StepVerifier.create(service.importCorpus(
                PROJECT, DATASET, 2, SOURCE_CREATED,
                new PushGoldenDatasetCorpusService.ImportArtifact("empty.csv", content),
                KEY, null
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).kind())
                    .isEqualTo(PushQualityFailure.FailureKind.BAD_REQUEST);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo("GOLDEN_DATASET_CORPUS_FILE_EMPTY");
            })
            .verify();
        verify(artifacts, never()).storeGoldenDatasetImport(any(), any(), any(), any());
        verify(port, never()).importCorpus(any());
        verify(port, never()).findStoredCorpusImport(any(), any(), any());
    }

    @Test
    void importsHashesAndEncryptedArtifactsIntoOnlyOneDataset() {
        when(port.findImportDataset(PROJECT, DATASET))
            .thenReturn(Mono.just(dataset("REGISTRY_FROZEN", 2)));
        when(port.listIsolationReferences(PROJECT, DATASET, CUTOFF))
            .thenReturn(Flux.empty());
        when(artifacts.storeGoldenDatasetImport(
            eq(PROJECT), eq(DATASET), any(), any()
        )).thenAnswer(call -> {
            UUID importId = call.getArgument(2);
            byte[] bytes = call.getArgument(3);
            return Mono.just(new StoredArtifact(
                "pushquality://projects/" + PROJECT
                    + "/golden-datasets/" + DATASET + "/imports/"
                    + importId,
                sha256(bytes), bytes.length
            ));
        });
        when(artifacts.storeGoldenDatasetSource(
            eq(PROJECT), eq(DATASET), any(), any()
        )).thenAnswer(call -> Mono.just(new StoredArtifact(
            "pushquality://projects/" + PROJECT
                + "/golden-datasets/" + DATASET + "/source/"
                + call.getArgument(2),
            "f".repeat(64), 128
        )));
        when(port.importCorpus(any())).thenAnswer(call -> {
            PushGoldenDatasetPort.ImportCorpus command = call.getArgument(0);
            return Mono.just(new PushGoldenDatasetPort.CorpusImportReceipt(
                command.id(), DATASET, PROJECT,
                "TOV_MESSAGE_SPECIFICITY", "CORPUS_IMPORTED",
                command.artifactSha256(), command.items().size(),
                command.items().size(), 0, command.nearMatches().size(),
                "e".repeat(64), 3, command.importedAt(), false
            ));
        });

        StepVerifier.create(service.importCorpus(
                PROJECT, DATASET, 2, SOURCE_CREATED,
                artifact(validCsv()), KEY, null
            ))
            .assertNext(receipt -> {
                assertThat(receipt.goldenDatasetId()).isEqualTo(DATASET);
                assertThat(receipt.evaluatorCode())
                    .isEqualTo("TOV_MESSAGE_SPECIFICITY");
                assertThat(receipt.rowCount()).isEqualTo(2);
                assertThat(receipt.aggregateRevision()).isEqualTo(3);
            })
            .verifyComplete();

        ArgumentCaptor<PushGoldenDatasetPort.ImportCorpus> command =
            ArgumentCaptor.forClass(
                PushGoldenDatasetPort.ImportCorpus.class
            );
        verify(port).importCorpus(command.capture());
        assertThat(command.getValue().goldenDatasetId()).isEqualTo(DATASET);
        assertThat(command.getValue().items()).hasSize(2)
            .allSatisfy(item -> {
                assertThat(item.contentSha256()).matches("[0-9a-f]{64}");
                assertThat(item.normalizedSha256())
                    .matches("[0-9a-f]{64}");
                assertThat(item.semanticFingerprint())
                    .matches("[0-9a-f]{64}");
                assertThat(item.templateFamilyFingerprint())
                    .matches("[0-9a-f]{64}");
            });
        assertThat(command.getValue().importManifest().toString())
            .contains("push-quality-golden-dataset-import-manifest-v1")
            .contains("TOV_MESSAGE_SPECIFICITY")
            .contains("semanticFingerprint")
            .contains("templateFamilyFingerprint")
            .doesNotContain("Первый уникальный заголовок")
            .doesNotContain("Второе отдельное описание");
    }

    @Test
    void replaysCommittedImportAfterLostResponseWithoutSelfOverlapOrArtifactWrites() {
        var stored = sealImportWithLostResponse(null);
        // A later lifecycle status and revision must not invalidate the original command.
        var prior = dataset("PUBLISHED", 2);
        when(port.findImportDataset(PROJECT, DATASET)).thenReturn(Mono.just(
            new PushGoldenDatasetPort.ImportDataset(DATASET, PROJECT,
                prior.evaluatorCode(), "PUBLISHED", CUTOFF, "e".repeat(64),
                2, 2, 10, "PASS", 0, "CLEAN", UUID.randomUUID(), 19)
        ));
        StepVerifier.create(service.importCorpus(PROJECT, DATASET, 2, SOURCE_CREATED,
                artifact(validCsv()), KEY, null))
            .assertNext(receipt -> {
                assertThat(receipt.idempotentReplay()).isTrue();
                assertThat(receipt.id()).isEqualTo(stored.id());
                assertThat(receipt.rowCount()).isEqualTo(2);
                assertThat(receipt.aggregateRevision()).isEqualTo(3);
            }).verifyComplete();
        assertNoReplayArtifactWork();
    }

    @ParameterizedTest
    @ValueSource(strings = {"artifact", "filename", "createdAt", "revision",
        "receipt", "grant", "trace", "inputHash", "strength", "missingAi", "actor"})
    void rejectsChangedImportReplayBeforeAnyStorageOrHistoryAccess(String change) {
        var original = new PushGoldenAiExecution(UUID.randomUUID(), UUID.randomUUID(),
            "sealed-trace", "a".repeat(64), "DECLARED");
        var stored = sealImportWithLostResponse(original);
        String csv = change.equals("artifact") ? validCsv().replace("Первый", "Измененный") : validCsv();
        var upload = artifact(csv);
        if (change.equals("filename")) {
            upload = new PushGoldenDatasetCorpusService.ImportArtifact("renamed.csv", upload.content());
        }
        PushGoldenAiExecution execution = switch (change) {
            case "receipt" -> new PushGoldenAiExecution(UUID.randomUUID(), original.principalGrantId(),
                original.traceId(), original.inputHash(), original.attestationStrength());
            case "grant" -> new PushGoldenAiExecution(original.receiptId(), UUID.randomUUID(),
                original.traceId(), original.inputHash(), original.attestationStrength());
            case "trace" -> new PushGoldenAiExecution(original.receiptId(), original.principalGrantId(),
                "different-trace", original.inputHash(), original.attestationStrength());
            case "inputHash" -> new PushGoldenAiExecution(original.receiptId(), original.principalGrantId(),
                original.traceId(), "b".repeat(64), original.attestationStrength());
            case "strength" -> new PushGoldenAiExecution(original.receiptId(), original.principalGrantId(),
                original.traceId(), original.inputHash(), "RUNTIME_VERIFIED");
            case "missingAi" -> null;
            default -> original;
        };
        if (change.equals("actor")) {
            when(port.findStoredCorpusImport(any(), any(), any())).thenReturn(Mono.just(
                new PushGoldenDatasetPort.StoredCorpusImport(stored.id(), stored.importManifest(),
                    stored.requestFingerprint(), stored.artifactLocator(), stored.importedBy(),
                    stored.importedByUserId(), UUID.randomUUID(), original)
            ));
        }
        StepVerifier.create(service.importCorpus(PROJECT, DATASET,
                change.equals("revision") ? 3 : 2,
                change.equals("createdAt") ? SOURCE_CREATED.plusNanos(100) : SOURCE_CREATED,
                upload, KEY, null, execution))
            .expectErrorSatisfies(failure -> assertThat(((PushQualityFailure) failure).code())
                .isEqualTo("GOLDEN_DATASET_IMPORT_IDEMPOTENCY_KEY_REUSED"))
            .verify();
        verify(port, never()).importCorpus(any());
        assertNoReplayArtifactWork();
    }

    @Test
    void replaysTheExactSealedAiExecutionWithoutRegeneratingContent() {
        var execution = new PushGoldenAiExecution(UUID.randomUUID(), UUID.randomUUID(),
            "original-ai-trace", "a".repeat(64), "DECLARED");
        sealImportWithLostResponse(execution);
        StepVerifier.create(service.importCorpus(PROJECT, DATASET, 2, SOURCE_CREATED,
                artifact(validCsv()), KEY, null, execution))
            .assertNext(receipt -> assertThat(receipt.idempotentReplay()).isTrue())
            .verifyComplete();
        assertNoReplayArtifactWork();
    }

    @Test
    void newImportKeyStillRejectsAnExactOverlapWithEarlierOwnDatasetRows() {
        sealImportWithLostResponse(null);
        when(port.findStoredCorpusImport(any(), any(), any())).thenReturn(Mono.empty());
        when(port.listIsolationReferences(PROJECT, DATASET, CUTOFF)).thenReturn(Flux.just(
            new PushGoldenDatasetPort.IsolationReference("INLINE", "IMPORT_ARTIFACT",
                "golden-dataset:" + DATASET + ":source:" + UUID.randomUUID(),
                null, null, null, null, DATASET, UUID.randomUUID(), null,
                new NormalizedContent("Первый уникальный заголовок", "Первое самостоятельное описание"))
        ));
        StepVerifier.create(service.importCorpus(PROJECT, DATASET, 2, SOURCE_CREATED,
                artifact(validCsv()), KEY + "-new", null))
            .expectErrorSatisfies(failure -> assertThat(((PushQualityFailure) failure).code())
                .isEqualTo("GOLDEN_DATASET_IMPORT_EXACT_OVERLAP"))
            .verify();
        verify(port, never()).importCorpus(any());
        verify(artifacts, never()).storeGoldenDatasetImport(any(), any(), any(), any());
    }

    private PushGoldenDatasetPort.StoredCorpusImport sealImportWithLostResponse(
        PushGoldenAiExecution execution
    ) {
        when(port.findImportDataset(PROJECT, DATASET))
            .thenReturn(Mono.just(dataset("REGISTRY_FROZEN", 2)));
        when(port.listIsolationReferences(PROJECT, DATASET, CUTOFF)).thenReturn(Flux.empty());
        stubSuccessfulImportStorage();
        var sealed = new AtomicReference<PushGoldenDatasetPort.ImportCorpus>();
        doAnswer(call -> {
            PushGoldenDatasetPort.ImportCorpus command = call.getArgument(0);
            if (!command.items().isEmpty()) {
                sealed.set(command);
                return Mono.error(new IllegalStateException("Committed response was lost."));
            }
            return Mono.just(new PushGoldenDatasetPort.CorpusImportReceipt(command.id(), DATASET,
                PROJECT, command.evaluatorCode(), "CORPUS_IMPORTED", command.artifactSha256(),
                2, 2, 0, 0, "e".repeat(64), 3, NOW, true));
        }).when(port).importCorpus(any());
        StepVerifier.create(service.importCorpus(PROJECT, DATASET, 2, SOURCE_CREATED,
                artifact(validCsv()), KEY, null, execution))
            .expectErrorMessage("Committed response was lost.").verify();
        var command = sealed.get();
        assertThat(command).isNotNull();
        var stored = new PushGoldenDatasetPort.StoredCorpusImport(command.id(),
            command.importManifest(), command.requestFingerprint(), command.artifactLocator(),
            command.actorId(), command.actorUserId(), execution == null ? null : ACTOR, execution);
        when(port.findStoredCorpusImport(any(), any(), any())).thenReturn(Mono.just(stored));
        when(port.findImportDataset(PROJECT, DATASET))
            .thenReturn(Mono.just(dataset("CORPUS_IMPORTED", 2)));
        clearInvocations(port, artifacts);
        return stored;
    }

    private void assertNoReplayArtifactWork() {
        verify(port, never()).findFrozenInputBinding(any(), any());
        verify(port, never()).listIsolationReferences(any(), any(), any());
        verify(artifacts, never()).storeGoldenDatasetImport(any(), any(), any(), any());
        verify(artifacts, never()).storeGoldenDatasetSource(any(), any(), any(), any());
    }

    @Test
    void rejectsSemanticReorderingInsideTransportBeforeArtifactWrites() {
        when(port.findImportDataset(PROJECT, DATASET))
            .thenReturn(Mono.just(dataset("REGISTRY_FROZEN", 2)));
        String csv = canonicalHeader()
            + "row-a,,,Свежий бонус,Получите подарок сегодня\n"
            + "row-b,,,бонус Свежий,сегодня подарок Получите\n";

        StepVerifier.create(service.importCorpus(
                PROJECT, DATASET, 2, SOURCE_CREATED,
                artifact(csv), KEY, null
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo("GOLDEN_DATASET_IMPORT_SEMANTIC_OVERLAP");
            })
            .verify();

        verify(artifacts, never()).storeGoldenDatasetImport(
            any(), any(), any(), any()
        );
        verify(port, never()).importCorpus(any());
    }

    @Test
    void rejectsTemplateFamilyAlreadyOwnedByAnotherDataset() {
        when(port.findImportDataset(PROJECT, DATASET))
            .thenReturn(Mono.just(dataset("REGISTRY_FROZEN", 1)));
        NormalizedContent historical = new NormalizedContent(
            "Скидка 50 процентов", "Заберите товар до 10 сентября"
        );
        when(port.listIsolationReferences(PROJECT, DATASET, CUTOFF))
            .thenReturn(Flux.just(new PushGoldenDatasetPort.IsolationReference(
                "INLINE", "OTHER_GOLDEN_DATASET", "other:source",
                null, null, null, null, UUID.randomUUID(),
                UUID.randomUUID(), null, historical
            )));
        String csv = canonicalHeader()
            + "row-a,,,Скидка 70 процентов,Заберите товар до 12 сентября\n";

        StepVerifier.create(service.importCorpus(
                PROJECT, DATASET, 2, SOURCE_CREATED,
                artifact(csv), KEY, null
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo("GOLDEN_DATASET_IMPORT_TEMPLATE_OVERLAP");
            })
            .verify();

        verify(artifacts, never()).storeGoldenDatasetSource(
            any(), any(), any(), any()
        );
    }

    @Test
    void listsOnlyTheRequestedDatasetsOracleFreeOverlapQueue() {
        UUID candidateId = UUID.fromString(
            "76950000-0000-4000-8000-000000000010"
        );
        UUID sourceId = UUID.fromString(
            "76950000-0000-4000-8000-000000000011"
        );
        var candidate = new PushGoldenDatasetPort.DatasetOverlapCandidate(
            candidateId, DATASET, PROJECT, "TOV_MESSAGE_SPECIFICITY",
            sourceId, 7, "specificity-7", "NEAR", "WORK_SYSTEM",
            "push-run:other:row:7", "a".repeat(64), 0.93,
            "PENDING", 1, NOW
        );
        when(port.findImportDataset(PROJECT, DATASET))
            .thenReturn(Mono.just(dataset("CORPUS_IMPORTED", 120)));
        when(port.listOverlapCandidates(PROJECT, DATASET, true))
            .thenReturn(Flux.just(candidate));

        StepVerifier.create(service.overlapCandidates(
                PROJECT, DATASET, true
            ))
            .expectNext(candidate)
            .verifyComplete();

        verify(port).listOverlapCandidates(PROJECT, DATASET, true);
    }

    @ParameterizedTest
    @MethodSource("projectedOverlapCases")
    void rejectsHistoricalConsumedInputDespiteDifferentUnusedMarkers(
        boolean insightOnly,
        String historicalTitle,
        String historicalBody,
        String sourceTitle,
        String sourceBody,
        String expectedCode,
        boolean storedEvidence
    ) {
        when(port.findImportDataset(PROJECT, DATASET))
            .thenReturn(Mono.just(dataset("REGISTRY_FROZEN", 1)));
        when(port.findFrozenInputBinding(PROJECT, DATASET))
            .thenReturn(Mono.just(insightOnly
                ? inputBinding("INSIGHT_TITLE", "INSIGHT_DESCRIPTION")
                : inputBinding("TITLE", "DESCRIPTION")));
        NormalizedContent historical = contentWithMarker(
            insightOnly, historicalTitle, historicalBody, "ранний"
        );
        NormalizedContent source = contentWithMarker(
            insightOnly, sourceTitle, sourceBody, "новый"
        );
        var historicalReference = storedEvidence
            ? useStoredReference(historical, PushGoldenIsolationEvidenceBuilder.build(PROJECT, historical))
            : reference(historical, null);
        when(port.listIsolationReferences(PROJECT, DATASET, CUTOFF))
            .thenReturn(Flux.just(historicalReference));

        StepVerifier.create(service.importCorpus(
                PROJECT, DATASET, 2, SOURCE_CREATED,
                artifact(csvFor(source)), KEY, null
            ))
            .expectErrorSatisfies(error -> assertThat(
                ((PushQualityFailure) error).code()
            ).isEqualTo(expectedCode))
            .verify();

        verify(artifacts, never()).storeGoldenDatasetImport(
            any(), any(), any(), any()
        );
        verify(port, never()).importCorpus(any());
    }

    static Stream<Arguments> projectedOverlapCases() {
        return Stream.of(false, true).flatMap(insightOnly -> Stream.of(
            Arguments.of(insightOnly, "Свежий бонус", "Заберите подарок",
                "Свежий бонус", "Заберите подарок",
                "GOLDEN_DATASET_IMPORT_EXACT_OVERLAP"),
            Arguments.of(insightOnly, "Свежий бонус", "Заберите подарок",
                "свежий бонус", "заберите подарок",
                "GOLDEN_DATASET_IMPORT_NORMALIZED_OVERLAP"),
            Arguments.of(insightOnly, "Свежий бонус", "Заберите подарок",
                "Бонус свежий", "Подарок заберите",
                "GOLDEN_DATASET_IMPORT_SEMANTIC_OVERLAP"),
            Arguments.of(insightOnly, "Скидка 50 процентов", "До 10 сентября",
                "Скидка 70 процентов", "До 12 сентября",
                "GOLDEN_DATASET_IMPORT_TEMPLATE_OVERLAP")
        )).flatMap(arguments -> Stream.of(false, true).map(storedEvidence -> {
            Object[] values = java.util.Arrays.copyOf(arguments.get(), arguments.get().length + 1);
            values[values.length - 1] = storedEvidence;
            return Arguments.of(values);
        }));
    }

    @Test
    void rejectsRepeatedConsumedInputsInsideOneImportDespiteMarkers() {
        when(port.findImportDataset(PROJECT, DATASET))
            .thenReturn(Mono.just(dataset("REGISTRY_FROZEN", 2)));
        String csv = canonicalHeader()
            + "first,Первый маркер,Ранний контекст,Один заголовок,Один текст\n"
            + "second,Второй маркер,Поздний контекст,Один заголовок,Один текст\n";
        StepVerifier.create(service.importCorpus(
                PROJECT, DATASET, 2, SOURCE_CREATED, artifact(csv), KEY, null
            ))
            .expectErrorSatisfies(error -> assertThat(
                ((PushQualityFailure) error).code()
            ).isEqualTo("GOLDEN_DATASET_IMPORT_EXACT_OVERLAP"))
            .verify();
        verify(port, never()).listIsolationReferences(any(), any(), any());
        verify(artifacts, never()).storeGoldenDatasetImport(
            any(), any(), any(), any()
        );
    }

    @Test
    void verifiesFullHistoricalHashBeforeDiscardingUnusedFields() {
        when(port.findImportDataset(PROJECT, DATASET))
            .thenReturn(Mono.just(dataset("REGISTRY_FROZEN", 1)));
        NormalizedContent historical = contentWithMarker(
            false, "Другой заголовок", "Другой текст", "повреждённый"
        );
        when(port.listIsolationReferences(PROJECT, DATASET, CUTOFF))
            .thenReturn(Flux.just(reference(historical, "a".repeat(64))));
        StepVerifier.create(service.importCorpus(
                PROJECT, DATASET, 2, SOURCE_CREATED,
                artifact(csvFor(contentWithMarker(
                    false, "Новый заголовок", "Новый текст", "новый"
                ))), KEY, null
            ))
            .expectErrorSatisfies(error -> assertThat(
                ((PushQualityFailure) error).code()
            ).isEqualTo("GOLDEN_DATASET_OVERLAP_REFERENCE_HASH_MISMATCH"))
            .verify();
        verify(artifacts, never()).storeGoldenDatasetImport(
            any(), any(), any(), any()
        );
    }

    @Test
    void missingFrozenBindingFailsBeforeArtifactWrites() {
        when(port.findImportDataset(PROJECT, DATASET))
            .thenReturn(Mono.just(dataset("REGISTRY_FROZEN", 2)));
        when(port.findFrozenInputBinding(PROJECT, DATASET))
            .thenReturn(Mono.empty());
        StepVerifier.create(service.importCorpus(
                PROJECT, DATASET, 2, SOURCE_CREATED,
                artifact(validCsv()), KEY, null
            ))
            .expectErrorSatisfies(error -> assertThat(
                ((PushQualityFailure) error).code()
            ).isEqualTo("GOLDEN_DATASET_INPUT_BINDING_UNAVAILABLE"))
            .verify();
        verify(artifacts, never()).storeGoldenDatasetImport(
            any(), any(), any(), any()
        );
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void queuesProjectedNearMatchAndPreservesRawLineageHashes(boolean storedEvidence) {
        when(port.findImportDataset(PROJECT, DATASET))
            .thenReturn(Mono.just(dataset("REGISTRY_FROZEN", 1)));
        String body = "Откройте новую коллекцию зимней одежды для прогулок "
            + "по городу в прохладную погоду и выберите удобную куртку для себя";
        NormalizedContent historical = contentWithMarker(
            false, "Новая коллекция", body, "ранний алый зелёный синий"
        );
        NormalizedContent source = contentWithMarker(
            false, "Новая коллекция", body + " сегодня",
            "поздний белый чёрный жёлтый"
        );
        assertThat(PushGoldenOverlapFingerprint.similarity(source, historical))
            .isLessThan(PushGoldenOverlapFingerprint.NEAR_MATCH_THRESHOLD);
        var historicalReference = storedEvidence
            ? useStoredReference(historical, PushGoldenIsolationEvidenceBuilder.build(PROJECT, historical))
            : reference(historical, null);
        when(port.listIsolationReferences(PROJECT, DATASET, CUTOFF))
            .thenReturn(Flux.just(historicalReference));
        stubSuccessfulImportStorage();

        StepVerifier.create(service.importCorpus(
                PROJECT, DATASET, 2, SOURCE_CREATED,
                artifact(csvFor(source)), KEY, null
            ))
            .expectNextCount(1)
            .verifyComplete();

        var command = ArgumentCaptor.forClass(
            PushGoldenDatasetPort.ImportCorpus.class
        );
        verify(port).importCorpus(command.capture());
        assertThat(command.getValue().nearMatches()).singleElement()
            .satisfies(candidate -> {
                assertThat(candidate.similarity()).isGreaterThanOrEqualTo(0.85);
                assertThat(candidate.candidateHash()).isEqualTo(
                    PushContentFingerprints.normalizedContentHash(historical)
                );
            });
        assertThat(command.getValue().items()).singleElement()
            .satisfies(item -> {
                assertThat(item.nearReviewRequired()).isTrue();
                assertThat(item.contentSha256()).isEqualTo(
                    PushContentFingerprints.normalizedContentHash(source)
                );
                assertThat(item.normalizedSha256()).isEqualTo(
                    PushGoldenOverlapFingerprint.normalizedHash(source)
                );
                assertThat(item.semanticFingerprint()).isEqualTo(
                    PushGoldenIsolationFingerprint.semanticFingerprint(source)
                );
            });
        verify(artifacts).storeGoldenDatasetSource(
            eq(PROJECT), eq(DATASET), any(), eq(source)
        );
    }

    @Test
    void historicalMissingRequiredInsightDoesNotBecomeAnEmptyInputDuplicate() {
        when(port.findImportDataset(PROJECT, DATASET))
            .thenReturn(Mono.just(dataset("REGISTRY_FROZEN", 1)));
        when(port.findFrozenInputBinding(PROJECT, DATASET))
            .thenReturn(Mono.just(inputBinding(
                "INSIGHT_TITLE", "INSIGHT_DESCRIPTION"
            )));
        when(port.listIsolationReferences(PROJECT, DATASET, CUTOFF))
            .thenReturn(Flux.just(reference(new NormalizedContent(
                "Отдельное старое сообщение", "Без исходного контекста"
            ), null)));
        stubSuccessfulImportStorage();
        StepVerifier.create(service.importCorpus(
                PROJECT, DATASET, 2, SOURCE_CREATED,
                artifact(csvFor(contentWithMarker(
                    true, "Новый инсайт", "Новый подробный контекст", "новый"
                ))), KEY, null
            ))
            .expectNextCount(1)
            .verifyComplete();
        var command = ArgumentCaptor.forClass(
            PushGoldenDatasetPort.ImportCorpus.class
        );
        verify(port).importCorpus(command.capture());
        assertThat(command.getValue().nearMatches()).isEmpty();
    }

    @Test
    void sourceMissingRequiredInsightFailsClosed() {
        when(port.findImportDataset(PROJECT, DATASET))
            .thenReturn(Mono.just(dataset("REGISTRY_FROZEN", 2)));
        when(port.findFrozenInputBinding(PROJECT, DATASET))
            .thenReturn(Mono.just(inputBinding(
                "INSIGHT_TITLE", "INSIGHT_DESCRIPTION"
            )));
        StepVerifier.create(service.importCorpus(
                PROJECT, DATASET, 2, SOURCE_CREATED,
                artifact(validCsv()), KEY, null
            ))
            .expectErrorSatisfies(error -> assertThat(
                ((PushQualityFailure) error).code()
            ).isEqualTo("GOLDEN_DATASET_SOURCE_INPUT_INCOMPLETE"))
            .verify();
        verify(artifacts, never()).storeGoldenDatasetImport(
            any(), any(), any(), any()
        );
    }

    private void stubSuccessfulImportStorage() {
        when(artifacts.storeGoldenDatasetImport(
            eq(PROJECT), eq(DATASET), any(), any()
        )).thenAnswer(call -> {
            UUID importId = call.getArgument(2);
            byte[] bytes = call.getArgument(3);
            return Mono.just(new StoredArtifact(
                "pushquality://projects/" + PROJECT + "/golden-datasets/"
                    + DATASET + "/imports/" + importId,
                sha256(bytes), bytes.length
            ));
        });
        when(artifacts.storeGoldenDatasetSource(
            eq(PROJECT), eq(DATASET), any(), any()
        )).thenAnswer(call -> Mono.just(new StoredArtifact(
            "pushquality://projects/" + PROJECT + "/golden-datasets/"
                + DATASET + "/source/" + call.getArgument(2),
            "f".repeat(64), 128
        )));
        when(port.importCorpus(any())).thenAnswer(call -> {
            PushGoldenDatasetPort.ImportCorpus command = call.getArgument(0);
            return Mono.just(new PushGoldenDatasetPort.CorpusImportReceipt(
                command.id(), DATASET, PROJECT, "TOV_MESSAGE_SPECIFICITY",
                "CORPUS_IMPORTED", command.artifactSha256(),
                command.items().size(), command.items().size(), 0,
                command.nearMatches().size(), "e".repeat(64), 3,
                command.importedAt(), false
            ));
        });
    }

    @Test
    void independentControlAuditReturnsOnlyBoundRedactedEvidence() {
        UUID controlDatasetId = UUID.randomUUID();
        UUID controlRevisionId = UUID.randomUUID();
        List<NormalizedContent> controls = controlInputs(false);
        when(port.listControlIsolationReferences(
            PROJECT, DATASET, controlDatasetId, controlRevisionId, CUTOFF
        )).thenReturn(Flux.empty());
        StepVerifier.create(service.auditIndependentControl(
                PROJECT, DATASET, controlDatasetId, controlRevisionId,
                controls, CUTOFF
            ))
            .assertNext(evidence -> {
                assertThat(evidence.path("status").asText()).isEqualTo("PASSED");
                assertThat(evidence.path("sourceCount").asInt()).isEqualTo(120);
                assertThat(evidence.path("referenceCount").asInt()).isZero();
                assertThat(evidence.path("controlRevisionId").asText())
                    .isEqualTo(controlRevisionId.toString());
                var canonicalizer = new PushEvaluatorQualityCanonicalizer(
                    new ObjectMapper()
                );
                assertThat(evidence.path("bindingHash").asText()).isEqualTo(
                    canonicalizer.sha256(inputBinding("TITLE", "DESCRIPTION"))
                );
                assertThat(evidence.path("inputHash").asText()).isEqualTo(
                    canonicalizer.sha256(controls.stream()
                        .map(PushContentFingerprints::normalizedContentHash)
                        .toList())
                );
                assertThat(evidence.path("referenceScopeHash").asText())
                    .isEqualTo(canonicalizer.sha256(List.of()));
                assertThat(evidence.toString())
                    .doesNotContain(controls.getFirst().title())
                    .doesNotContain(controls.getFirst().description());
            })
            .verifyComplete();
        verify(artifacts, never()).storeGoldenDatasetImport(
            any(), any(), any(), any()
        );
        verify(port, never()).importCorpus(any());
    }

    @Test
    void packetScreeningMatchesSequentialScreeningAndRefreshesItsReferenceScope() {
        UUID controlDataset = UUID.randomUUID();
        UUID controlRevision = UUID.randomUUID();
        var controls = controlInputs(false);
        var references = new ArrayList<PushGoldenDatasetPort.IsolationReference>();
        for (int index = 0; index < 2_000; index++) {
            String token = sha256(("screening-reference:" + index).getBytes(StandardCharsets.UTF_8));
            references.add(reference(new NormalizedContent(token.substring(0, 32), token.substring(32)), null));
        }
        references.add(reference(controls.get(100), null));
        when(port.listControlIsolationReferences(PROJECT, DATASET, controlDataset, controlRevision, CUTOFF))
            .thenAnswer(ignored -> Flux.fromIterable(List.copyOf(references)));
        var candidates = List.of(controls.get(1), controls.get(100), controls.get(2), controls.get(2),
            controls.get(3), controls.get(4), controls.get(5), controls.get(6), controls.get(7), controls.get(8));
        var accepted = new ArrayList<>(List.of(controls.getFirst()));
        var expected = new ArrayList<PushGoldenDatasetCorpusService.ControlScreening>();
        long started = System.nanoTime();
        for (int index = 0; index < candidates.size(); index++) {
            var outcome = service.screenIndependentControlCandidates(PROJECT, DATASET,
                    controlDataset, controlRevision, List.copyOf(accepted), List.of(candidates.get(index)), CUTOFF)
                .block().getFirst();
            expected.add(new PushGoldenDatasetCorpusService.ControlScreening(index, outcome.failureCode()));
            if (outcome.failureCode() == null) accepted.add(candidates.get(index));
        }
        long sequential = System.nanoTime();
        var actual = service.screenIndependentControlCandidates(PROJECT, DATASET, controlDataset,
            controlRevision, List.of(controls.getFirst()), candidates, CUTOFF).block();
        long batched = System.nanoTime();
        assertThat(actual).isEqualTo(expected);
        assertThat(actual.stream().filter(outcome -> outcome.failureCode() == null).count()).isEqualTo(8);
        assertThat(actual.get(1).failureCode()).isEqualTo("GOLDEN_DATASET_IMPORT_EXACT_OVERLAP");
        assertThat(actual.get(3).failureCode()).isEqualTo("GOLDEN_DATASET_IMPORT_EXACT_OVERLAP");
        System.out.printf("Golden control screening: references=%d candidates=%d sequentialMs=%d packetMs=%d%n",
            references.size(), candidates.size(), (sequential - started) / 1_000_000, (batched - sequential) / 1_000_000);

        // A subsequent call must include newly committed references, never reuse the old scope.
        references.add(reference(controls.get(1), null));
        StepVerifier.create(service.screenIndependentControlCandidates(PROJECT, DATASET, controlDataset,
                controlRevision, List.of(), List.of(controls.get(1)), CUTOFF))
            .assertNext(result -> assertThat(result.getFirst().failureCode())
                .isEqualTo("GOLDEN_DATASET_IMPORT_EXACT_OVERLAP"))
            .verifyComplete();
    }

    @Test
    void screeningAndFinalAuditRetainEveryReferenceAcrossRepeatedDatabaseValues() {
        UUID controlDataset = UUID.randomUUID();
        UUID controlRevision = UUID.randomUUID();
        var references = new ArrayList<PushGoldenDatasetPort.IsolationReference>();
        for (int index = 0; index < 36_000; index++) {
            String digest = sha256(("project-reference:" + index).getBytes(StandardCharsets.UTF_8));
            String words = java.util.stream.IntStream.range(0, 8)
                .mapToObj(part -> digest.substring(part * 8, (part + 1) * 8))
                .collect(java.util.stream.Collectors.joining(" "));
            for (int copy = 0; copy < 4; copy++) {
                references.add(new PushGoldenDatasetPort.IsolationReference("INLINE", "EXISTING_DATASET",
                    "scope:" + copy + ":item:" + index, null, null, null, null, UUID.randomUUID(), UUID.randomUUID(),
                    null, new NormalizedContent(words, "")));
            }
        }
        when(port.listControlIsolationReferences(PROJECT, DATASET, controlDataset, controlRevision, CUTOFF))
            .thenReturn(Flux.fromIterable(references));
        var controls = controlInputs(false);
        long started = System.nanoTime();
        StepVerifier.create(service.screenIndependentControlCandidates(PROJECT, DATASET, controlDataset,
                controlRevision, List.of(), controls.subList(0, 10), CUTOFF))
            .assertNext(results -> {
                assertThat(results).hasSize(10);
                assertThat(results.stream().allMatch(result -> result.failureCode() == null)).isTrue();
            }).verifyComplete();
        long screened = System.nanoTime();
        StepVerifier.create(service.auditIndependentControl(PROJECT, DATASET, controlDataset, controlRevision,
                controls, CUTOFF))
            .assertNext(evidence -> {
                assertThat(evidence.path("status").asText()).isEqualTo("PASSED");
                assertThat(evidence.path("referenceCount").asInt()).isEqualTo(144_000);
                assertThat(evidence.path("comparableReferenceCount").asInt()).isEqualTo(144_000);
            }).verifyComplete();
        System.out.printf("Golden repeated-reference gate: references=%d uniqueValues=%d screeningMs=%d auditMs=%d%n",
            references.size(), 36_000, (screened - started) / 1_000_000, (System.nanoTime() - screened) / 1_000_000);

        // The same raw value with a corrupt independently recorded hash must fail,
        // even when its valid sibling has already populated the invocation's map.
        var valid = reference(controls.get(119), null);
        var corrupt = reference(controls.get(119), "0".repeat(64));
        when(port.listControlIsolationReferences(PROJECT, DATASET, controlDataset, controlRevision, CUTOFF))
            .thenReturn(Flux.just(valid, corrupt));
        StepVerifier.create(service.screenIndependentControlCandidates(PROJECT, DATASET, controlDataset,
                controlRevision, List.of(), controls.subList(0, 10), CUTOFF))
            .expectErrorSatisfies(error -> assertThat(((PushQualityFailure) error).code())
                .isEqualTo("GOLDEN_DATASET_OVERLAP_REFERENCE_HASH_MISMATCH"))
            .verify();
    }

    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    void controlAuditRejectsHistoricalConsumedInputDespiteUnusedMarkers(
        boolean insightOnly, boolean storedEvidence
    ) {
        UUID controlDatasetId = UUID.randomUUID();
        UUID controlRevisionId = UUID.randomUUID();
        when(port.findFrozenInputBinding(PROJECT, DATASET))
            .thenReturn(Mono.just(insightOnly
                ? inputBinding("INSIGHT_TITLE", "INSIGHT_DESCRIPTION")
                : inputBinding("TITLE", "DESCRIPTION")));
        List<NormalizedContent> controls = controlInputs(insightOnly);
        NormalizedContent first = controls.getFirst();
        NormalizedContent historical = contentWithMarker(insightOnly,
            insightOnly ? first.insightTitle() : first.title(),
            insightOnly ? first.insightDescription() : first.description(),
            "иной исторический контекст"
        );
        var historicalReference = storedEvidence
            ? useStoredReference(historical, PushGoldenIsolationEvidenceBuilder.build(PROJECT, historical))
            : reference(historical, null);
        when(port.listControlIsolationReferences(
            PROJECT, DATASET, controlDatasetId, controlRevisionId, CUTOFF
        )).thenReturn(Flux.just(historicalReference));
        StepVerifier.create(service.auditIndependentControl(
                PROJECT, DATASET, controlDatasetId, controlRevisionId,
                controls, CUTOFF
            ))
            .expectErrorSatisfies(error -> assertThat(
                ((PushQualityFailure) error).code()
            ).isEqualTo("GOLDEN_DATASET_IMPORT_EXACT_OVERLAP"))
            .verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {"DIGEST", "PROJECT", "VERSION"})
    void rejectsInvalidStoredEvidenceWithoutReadingRawOrWritingImport(String defect) {
        var historical = new NormalizedContent("Исторический заголовок", "Историческое описание");
        var valid = PushGoldenIsolationEvidenceBuilder.build(PROJECT, historical);
        var invalid = switch (defect) {
            case "PROJECT" -> PushGoldenIsolationEvidenceBuilder.build(UUID.randomUUID(), historical);
            case "VERSION" -> new PushGoldenIsolationEvidence(PROJECT, valid.fullContentHash(),
                "unknown-v999", valid.evidenceHash(), valid.full(), valid.push(), valid.insight());
            default -> new PushGoldenIsolationEvidence(PROJECT, valid.fullContentHash(),
                valid.algorithmBundleVersion(), "0".repeat(64), valid.full(), valid.push(), valid.insight());
        };
        var reference = useStoredReference(historical, invalid);
        when(port.findImportDataset(PROJECT, DATASET))
            .thenReturn(Mono.just(dataset("REGISTRY_FROZEN", 1)));
        when(port.listIsolationReferences(PROJECT, DATASET, CUTOFF)).thenReturn(Flux.just(reference));
        StepVerifier.create(service.importCorpus(PROJECT, DATASET, 2, SOURCE_CREATED,
                artifact(csvFor(new NormalizedContent("Новый заголовок", "Новый текст"))), KEY, null))
            .expectErrorSatisfies(error -> assertThat(((PushQualityFailure) error).code())
                .isEqualTo(defect.equals("PROJECT") ? "GOLDEN_ISOLATION_EVIDENCE_SCOPE_MISMATCH"
                    : "GOLDEN_ISOLATION_EVIDENCE_INVALID"))
            .verify();
        verify(artifacts, never()).readContentRevision(any(), any(), any());
        verify(artifacts, never()).storeGoldenDatasetImport(any(), any(), any(), any());
        verify(port, never()).importCorpus(any());
    }

    private PushGoldenDatasetPort.IsolationReference useStoredReference(
        NormalizedContent original, PushGoldenIsolationEvidence stored
    ) {
        var evidence = mock(PushGoldenIsolationEvidencePort.class);
        String hash = PushContentFingerprints.normalizedContentHash(original);
        when(evidence.find(PROJECT, hash, PushGoldenIsolationEvidenceBuilder.ALGORITHM_BUNDLE_VERSION))
            .thenReturn(Mono.just(stored));
        service = new PushGoldenDatasetCorpusService(projects, permissions, port, artifacts,
            new ApacheCommonsPushCsvParser(), new ObjectMapper().findAndRegisterModules(), evidence);
        return new PushGoldenDatasetPort.IsolationReference("RUN", "WORK_SYSTEM", "historical:source",
            hash, PushGoldenOverlapFingerprint.normalizedHash(original),
            PushGoldenIsolationFingerprint.semanticFingerprint(original),
            PushGoldenIsolationFingerprint.templateFamilyFingerprint(original),
            UUID.randomUUID(), UUID.randomUUID(), "pushquality://deleted-original", null);
    }

    private static List<NormalizedContent> controlInputs(boolean insightOnly) {
        return java.util.stream.IntStream.range(0, 120).mapToObj(index -> {
            String hash = sha256(("control:" + index)
                .getBytes(StandardCharsets.UTF_8));
            StringBuilder token = new StringBuilder();
            for (char character : hash.substring(0, 24).toCharArray()) {
                token.append((char) ('а' + Character.digit(character, 16)));
            }
            return contentWithMarker(insightOnly,
                "Контроль " + token.substring(0, 12),
                "Самостоятельный сюжет " + token.substring(12),
                "отдельный " + token);
        }).toList();
    }

    private static JsonNode inputBinding(String... sources) {
        var binding = new ObjectMapper().createObjectNode();
        var inputs = binding.putObject("executionConfiguration")
            .putArray("inputs");
        for (String source : sources) {
            inputs.addObject().put("source", source).put("required", true);
        }
        inputs.addObject().put("source", "PROJECT_REFERENCE");
        return binding;
    }

    private static NormalizedContent contentWithMarker(
        boolean insightOnly, String title, String body, String marker
    ) {
        return new NormalizedContent(
            insightOnly ? "Заголовок " + marker : title,
            insightOnly ? "Описание " + marker : body,
            insightOnly ? title : "Контекст " + marker,
            insightOnly ? body : "Материал " + marker
        );
    }

    private static PushGoldenDatasetPort.IsolationReference reference(
        NormalizedContent content, String expectedHash
    ) {
        return new PushGoldenDatasetPort.IsolationReference(
            "INLINE", "WORK_SYSTEM", "historical:source",
            expectedHash == null
                ? PushContentFingerprints.normalizedContentHash(content)
                : expectedHash,
            PushGoldenOverlapFingerprint.normalizedHash(content),
            PushGoldenIsolationFingerprint.semanticFingerprint(content),
            PushGoldenIsolationFingerprint.templateFamilyFingerprint(content),
            UUID.randomUUID(), UUID.randomUUID(), null, content
        );
    }

    private static String csvFor(NormalizedContent content) {
        return canonicalHeader() + "row," + String.join(",",
            content.insightTitle() == null ? "" : content.insightTitle(),
            content.insightDescription() == null ? "" : content.insightDescription(),
            content.title(), content.description()
        ) + "\n";
    }

    @Test
    void reviewsOneCandidateWithExactDatasetAndEvaluatorSnapshot() {
        UUID candidateId = UUID.fromString(
            "76950000-0000-4000-8000-000000000020"
        );
        UUID sourceId = UUID.fromString(
            "76950000-0000-4000-8000-000000000021"
        );
        when(port.findOverlapCandidate(PROJECT, DATASET, candidateId))
            .thenReturn(Mono.just(
                new PushGoldenDatasetPort.DatasetOverlapCandidate(
                    candidateId, DATASET, PROJECT,
                    "TOV_MESSAGE_SPECIFICITY", sourceId, 2,
                    "specificity-2", "NEAR", "OTHER_GOLDEN_DATASET",
                    "golden-dataset:other:source:2", "b".repeat(64),
                    0.91, "PENDING", 1, NOW
                )
            ));
        when(port.reviewOverlap(any())).thenAnswer(call -> {
            PushGoldenDatasetPort.ReviewOverlap command = call.getArgument(0);
            return Mono.just(new PushGoldenDatasetPort
                .DatasetOverlapDecision(
                command.candidateId(), command.goldenDatasetId(),
                sourceId, "TOV_MESSAGE_SPECIFICITY",
                command.decision(), "ELIGIBLE", 0, 0, 2, 4,
                command.reviewedAt(), false
            ));
        });

        StepVerifier.create(service.reviewOverlap(
                PROJECT, DATASET, candidateId, 1,
                "ACCEPT_NOT_DUPLICATE",
                "Сходство проверено: это самостоятельный пример.",
                "golden-dataset-overlap-key-0001", null
            ))
            .assertNext(result -> {
                assertThat(result.goldenDatasetId()).isEqualTo(DATASET);
                assertThat(result.evaluatorCode())
                    .isEqualTo("TOV_MESSAGE_SPECIFICITY");
                assertThat(result.datasetRevision()).isEqualTo(4);
            })
            .verifyComplete();

        ArgumentCaptor<PushGoldenDatasetPort.ReviewOverlap> command =
            ArgumentCaptor.forClass(
                PushGoldenDatasetPort.ReviewOverlap.class
            );
        verify(port).reviewOverlap(command.capture());
        assertThat(command.getValue().goldenDatasetId()).isEqualTo(DATASET);
        assertThat(command.getValue().actorUserId()).isEqualTo(ACTOR);
        assertThat(command.getValue().reviewSnapshot().path(
            "evaluatorCode"
        ).asText()).isEqualTo("TOV_MESSAGE_SPECIFICITY");
        assertThat(command.getValue().reviewSnapshot().path(
            "requestFingerprint"
        ).asText()).isEqualTo(command.getValue().requestFingerprint());
        assertThat(command.getValue().reviewSnapshot().toString())
            .doesNotContain("Первый уникальный заголовок")
            .doesNotContain("Второе отдельное описание");
    }

    @Test
    void forwardsVendorNeutralExecutionForMachineOverlapReview() {
        UUID candidateId = UUID.fromString(
            "76950000-0000-4000-8000-000000000022"
        );
        UUID sourceId = UUID.fromString(
            "76950000-0000-4000-8000-000000000023"
        );
        PushGoldenAiExecution execution = new PushGoldenAiExecution(
            UUID.fromString("76950000-0000-4000-8000-000000000024"),
            UUID.fromString("76950000-0000-4000-8000-000000000025"),
            "golden-overlap-trace-22", "a".repeat(64),
            "RUNTIME_VERIFIED"
        );
        when(port.findOverlapCandidate(PROJECT, DATASET, candidateId))
            .thenReturn(Mono.just(
                new PushGoldenDatasetPort.DatasetOverlapCandidate(
                    candidateId, DATASET, PROJECT,
                    "TOV_MESSAGE_SPECIFICITY", sourceId, 2,
                    "specificity-ai-2", "NEAR", "OTHER_GOLDEN_DATASET",
                    "golden-dataset:other:source:ai-2", "b".repeat(64),
                    0.91, "PENDING", 1, NOW
                )
            ));
        when(port.reviewOverlap(any())).thenAnswer(call -> {
            PushGoldenDatasetPort.ReviewOverlap command = call.getArgument(0);
            return Mono.just(new PushGoldenDatasetPort
                .DatasetOverlapDecision(
                command.candidateId(), command.goldenDatasetId(),
                sourceId, "TOV_MESSAGE_SPECIFICITY",
                command.decision(), "ELIGIBLE", 0, 0, 2, 4,
                command.reviewedAt(), false
            ));
        });

        StepVerifier.create(service.reviewOverlap(
                PROJECT, DATASET, candidateId, 1,
                "ACCEPT_NOT_DUPLICATE",
                "Машинная проверка подтвердила независимость примера.",
                "golden-dataset-overlap-ai-key-0001", null, execution
            ))
            .expectNextCount(1)
            .verifyComplete();

        ArgumentCaptor<PushGoldenDatasetPort.ReviewOverlap> command =
            ArgumentCaptor.forClass(
                PushGoldenDatasetPort.ReviewOverlap.class
            );
        verify(port).reviewOverlap(command.capture());
        assertThat(command.getValue().aiExecution()).isEqualTo(execution);
        assertThat(command.getValue().actorUserId()).isEqualTo(ACTOR);
    }

    @Test
    void attestsAndFreezesOnlyOneCleanDatasetWithServerEvidence() {
        UUID attestationId = UUID.fromString(
            "76950000-0000-4000-8000-000000000030"
        );
        String sourceManifestHash = "d".repeat(64);
        var importState = new PushGoldenDatasetPort.ImportDataset(
            DATASET, PROJECT, "TOV_MESSAGE_SPECIFICITY",
            "CORPUS_IMPORTED", CUTOFF, sourceManifestHash,
            120, 120, 600, "PASS", 0, "UNKNOWN", null, 3
        );
        when(port.findImportDataset(PROJECT, DATASET))
            .thenReturn(Mono.just(importState));
        when(port.attestCorpus(any())).thenAnswer(call -> {
            PushGoldenDatasetPort.AttestCorpus command = call.getArgument(0);
            return Mono.just(new PushGoldenDatasetPort
                .DatasetCorpusAttestation(
                command.id(), DATASET, PROJECT,
                "TOV_MESSAGE_SPECIFICITY", 1,
                command.targetStatus(), command.reasonCode(),
                "e".repeat(64), 4, command.occurredAt(), false
            ));
        });

        StepVerifier.create(service.attestCorpus(
                PROJECT, DATASET, 3, "CLEAN", "NO_OVERLAP_DETECTED",
                "Все project-wide проверки пересечений завершены.",
                new ObjectMapper().createObjectNode()
                    .put("ticket", "QA-769"),
                "golden-dataset-attest-key-0001", null
            ))
            .assertNext(value -> {
                assertThat(value.goldenDatasetId()).isEqualTo(DATASET);
                assertThat(value.targetStatus()).isEqualTo("CLEAN");
                assertThat(value.aggregateRevision()).isEqualTo(4);
            })
            .verifyComplete();

        ArgumentCaptor<PushGoldenDatasetPort.AttestCorpus> attestation =
            ArgumentCaptor.forClass(PushGoldenDatasetPort.AttestCorpus.class);
        verify(port).attestCorpus(attestation.capture());
        assertThat(attestation.getValue().evidence().path(
            "sourceManifestHash"
        ).asText()).isEqualTo(sourceManifestHash);
        assertThat(attestation.getValue().evidence().path(
            "goldenDatasetId"
        ).asText()).isEqualTo(DATASET.toString());
        assertThat(attestation.getValue().evidence().toString())
            .doesNotContain("oracle");

        var cleanState = new PushGoldenDatasetPort.ImportDataset(
            DATASET, PROJECT, "TOV_MESSAGE_SPECIFICITY",
            "CORPUS_IMPORTED", CUTOFF, sourceManifestHash,
            120, 120, 600, "PASS", 0, "CLEAN", attestationId, 4
        );
        when(port.findImportDataset(PROJECT, DATASET))
            .thenReturn(Mono.just(cleanState));
        when(port.freezeCorpus(any())).thenAnswer(call -> {
            PushGoldenDatasetPort.FreezeCorpus command = call.getArgument(0);
            return Mono.just(new PushGoldenDatasetPort.FrozenCorpus(
                DATASET, PROJECT, "TOV_MESSAGE_SPECIFICITY",
                "CORPUS_FROZEN", sourceManifestHash, 120, "CLEAN",
                attestationId, 5, command.occurredAt(), false
            ));
        });

        StepVerifier.create(service.freezeCorpus(
                PROJECT, DATASET, 4,
                "golden-dataset-freeze-key-0001", null
            ))
            .assertNext(value -> {
                assertThat(value.goldenDatasetId()).isEqualTo(DATASET);
                assertThat(value.status()).isEqualTo("CORPUS_FROZEN");
                assertThat(value.aggregateRevision()).isEqualTo(5);
            })
            .verifyComplete();

        ArgumentCaptor<PushGoldenDatasetPort.FreezeCorpus> freeze =
            ArgumentCaptor.forClass(PushGoldenDatasetPort.FreezeCorpus.class);
        verify(port).freezeCorpus(freeze.capture());
        assertThat(freeze.getValue().goldenDatasetId()).isEqualTo(DATASET);
        assertThat(freeze.getValue().actorUserId()).isEqualTo(ACTOR);
    }

    private static PushGoldenDatasetPort.ImportDataset dataset(
        String status,
        int target
    ) {
        return new PushGoldenDatasetPort.ImportDataset(
            DATASET, PROJECT, "TOV_MESSAGE_SPECIFICITY", status, CUTOFF,
            status.equals("REGISTRY_FROZEN") ? null : "e".repeat(64),
            0, target, Math.max(10, target), "PENDING", 0, "UNKNOWN",
            null, 2
        );
    }

    private static PushGoldenDatasetCorpusService.ImportArtifact artifact(
        String csv
    ) {
        byte[] bytes = csv.getBytes(StandardCharsets.UTF_8);
        return new PushGoldenDatasetCorpusService.ImportArtifact(
            "specificity.csv", bytes
        );
    }

    private static String validCsv() {
        return canonicalHeader()
            + "row-a,,,Первый уникальный заголовок,"
            + "Первое самостоятельное описание\n"
            + "row-b,,,Совсем другой заголовок,"
            + "Второе отдельное описание\n";
    }

    private static String canonicalHeader() {
        return "id,insight_title,insight_description,push_title,push_text\n";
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
