package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.StoredArtifact;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.infrastructure.ApacheCommonsPushCsvParser;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_GOLDEN_CURATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushGoldenCorpusServiceTest {

    private static final UUID PROJECT = UUID.fromString(
        "76000000-0000-4000-8000-000000000001"
    );
    private static final UUID PROGRAM = UUID.fromString(
        "76000000-0000-4000-8000-000000000002"
    );
    private static final Instant CUTOFF = Instant.parse(
        "2026-08-31T10:00:00Z"
    );
    private static final Instant SOURCE_CREATED = Instant.parse(
        "2026-08-31T11:00:00Z"
    );
    private static final Instant NOW = Instant.parse(
        "2026-08-31T12:00:00Z"
    );
    private static final String HASH = "a".repeat(64);
    private static final String KEY = "golden-import-key-0001";

    private PushProjectScopeAuthorizer projects;
    private PermissionDecisionService permissions;
    private PushGoldenCorpusPort corpus;
    private PushArtifactStorePort artifacts;
    private PushGoldenCorpusService service;

    @BeforeEach
    void setUp() {
        projects = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PermissionDecisionService.class);
        corpus = mock(PushGoldenCorpusPort.class);
        artifacts = mock(PushArtifactStorePort.class);
        RequestIdentity identity = RequestIdentity.authenticated(
            "curator", "curator-id", List.of("ROLE_QA_LEAD"), List.of(),
            List.of(PROJECT.toString()), List.of()
        );
        when(projects.requireProjectAccess(PROJECT))
            .thenReturn(Mono.just(identity));
        when(permissions.require(PUSH_QUALITY_GOLDEN_CURATE))
            .thenReturn(Mono.empty());
        service = new PushGoldenCorpusService(
            projects, permissions, corpus, artifacts,
            new ApacheCommonsPushCsvParser(), new ObjectMapper(),
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void importsOnlyHashesManifestAndEncryptedLocators() {
        when(corpus.findImportProgram(PROJECT, PROGRAM))
            .thenReturn(Mono.just(program()));
        when(corpus.listOverlapReferences(PROJECT, PROGRAM, CUTOFF))
            .thenReturn(Flux.empty());
        when(artifacts.storeGoldenSource(
            org.mockito.ArgumentMatchers.eq(PROJECT),
            org.mockito.ArgumentMatchers.eq(PROGRAM), any(), any()
        )).thenAnswer(call -> {
            UUID itemId = call.getArgument(2);
            return Mono.just(new StoredArtifact(
                "pushquality://projects/" + PROJECT + "/golden/" + PROGRAM
                    + "/source/" + itemId,
                "b".repeat(64), 128
            ));
        });
        when(corpus.importCorpus(any())).thenAnswer(call -> {
            PushGoldenCorpusPort.ImportCorpus command = call.getArgument(0);
            return Mono.just(new PushGoldenCorpusPort.CorpusImportReceipt(
                command.id(), PROGRAM, PROJECT, "IMPORTED",
                command.artifactSha256(), command.items().size(),
                command.items().size(), 0, command.nearMatches().size(),
                "c".repeat(64), command.expectedProgramRevision() + 1,
                command.importedAt(), false
            ));
        });

        StepVerifier.create(service.importCorpus(
                PROJECT, PROGRAM, 7, KEY, null, upload()
            ))
            .assertNext(receipt -> {
                assertThat(receipt.status()).isEqualTo("IMPORTED");
                assertThat(receipt.rowCount()).isEqualTo(2);
                assertThat(receipt.nearCandidateCount()).isZero();
            })
            .verifyComplete();

        ArgumentCaptor<PushGoldenCorpusPort.ImportCorpus> command =
            ArgumentCaptor.forClass(PushGoldenCorpusPort.ImportCorpus.class);
        verify(corpus).importCorpus(command.capture());
        assertThat(command.getValue().items()).hasSize(2).allSatisfy(item -> {
            assertThat(item.encryptedArtifactLocator())
                .startsWith("pushquality://projects/");
            assertThat(item.contentSha256()).matches("[0-9a-f]{64}");
            assertThat(item.normalizedSha256()).matches("[0-9a-f]{64}");
            assertThat(item.sliceCodes().toString()).contains("BASE");
        });
        String manifest = command.getValue().importManifest().toString();
        assertThat(manifest)
            .contains(PushGoldenCorpusService.IMPORT_MANIFEST_VERSION)
            .contains("contentSha256")
            .contains("normalizedSha256")
            .doesNotContain("Первый заголовок")
            .doesNotContain("Первое описание содержит достаточно слов")
            .doesNotContain("Второй заголовок")
            .doesNotContain("Второе описание");
    }

    @Test
    void rejectsExactHistoricalOverlapBeforeWritingArtifacts() {
        NormalizedContent duplicate = new NormalizedContent(
            "Первый заголовок",
            "Первое описание содержит достаточно слов для устойчивого "
                + "сравнения похожих текстов"
        );
        when(corpus.findImportProgram(PROJECT, PROGRAM))
            .thenReturn(Mono.just(program()));
        when(corpus.listOverlapReferences(PROJECT, PROGRAM, CUTOFF))
            .thenReturn(Flux.just(new PushGoldenCorpusPort.OverlapReference(
                "EXISTING_DATASET", "dataset:item", null, null,
                null, null, null, duplicate
            )));

        StepVerifier.create(service.importCorpus(
                PROJECT, PROGRAM, 7, KEY, null, upload()
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo("GOLDEN_IMPORT_EXACT_OVERLAP");
            })
            .verify();

        verify(artifacts, never()).storeGoldenSource(
            any(), any(), any(), any()
        );
        verify(corpus, never()).importCorpus(any());
    }

    @Test
    void queuesNearMatchesWithoutLeakingReferenceText() {
        NormalizedContent similar = new NormalizedContent(
            "Первый заголовок",
            "Первое описание содержит достаточно слов для устойчивого "
                + "сравнения похожих текстов сегодня"
        );
        when(corpus.findImportProgram(PROJECT, PROGRAM))
            .thenReturn(Mono.just(program()));
        when(corpus.listOverlapReferences(PROJECT, PROGRAM, CUTOFF))
            .thenReturn(Flux.just(new PushGoldenCorpusPort.OverlapReference(
                "WORK_SYSTEM", "run:row", null, null,
                null, null, null, similar
            )));
        when(artifacts.storeGoldenSource(
            org.mockito.ArgumentMatchers.eq(PROJECT),
            org.mockito.ArgumentMatchers.eq(PROGRAM), any(), any()
        )).thenAnswer(call -> Mono.just(new StoredArtifact(
            "pushquality://projects/" + PROJECT + "/golden/" + PROGRAM
                + "/source/" + call.getArgument(2),
            "b".repeat(64), 128
        )));
        when(corpus.importCorpus(any())).thenAnswer(call -> {
            PushGoldenCorpusPort.ImportCorpus command = call.getArgument(0);
            return Mono.just(new PushGoldenCorpusPort.CorpusImportReceipt(
                command.id(), PROGRAM, PROJECT, "NEAR_REVIEW_REQUIRED",
                HASH, 2, 1, 1, command.nearMatches().size(),
                "c".repeat(64), 8, NOW, false
            ));
        });

        StepVerifier.create(service.importCorpus(
                PROJECT, PROGRAM, 7, KEY, null, upload()
            ))
            .assertNext(receipt -> {
                assertThat(receipt.status())
                    .isEqualTo("NEAR_REVIEW_REQUIRED");
                assertThat(receipt.nearCandidateCount()).isPositive();
            })
            .verifyComplete();

        ArgumentCaptor<PushGoldenCorpusPort.ImportCorpus> command =
            ArgumentCaptor.forClass(PushGoldenCorpusPort.ImportCorpus.class);
        verify(corpus).importCorpus(command.capture());
        assertThat(command.getValue().nearMatches())
            .extracting(PushGoldenCorpusPort.NearMatchCandidate::candidateKey)
            .contains("run:row");
        assertThat(command.getValue().importManifest().toString())
            .doesNotContain("сравнения похожих текстов сегодня");
    }

    @Test
    void rejectsOracleOrAnyExtraCsvColumnBeforeDatabaseAndArtifactWrites() {
        String csv = "id,insight_title,insight_description,push_title,"
            + "push_text,oracle_label\n"
            + "golden-1,,,Заголовок,Описание,PASS\n";
        var buffer = DefaultDataBufferFactory.sharedInstance.wrap(
            csv.getBytes(StandardCharsets.UTF_8)
        );

        StepVerifier.create(service.importCorpus(
                PROJECT, PROGRAM, 7, SOURCE_CREATED,
                new PushGoldenCorpusService.ImportArtifact(
                    "golden.csv", Flux.just(buffer)
                ), KEY, null
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo("GOLDEN_CORPUS_CANONICAL_COLUMNS_REQUIRED");
            })
            .verify();

        verify(corpus, never()).findImportProgram(any(), any());
        verify(artifacts, never()).storeGoldenSource(
            any(), any(), any(), any()
        );
    }

    @Test
    void replaysExactImportAfterProgramRevisionAdvanced() {
        when(corpus.findImportProgram(PROJECT, PROGRAM))
            .thenReturn(Mono.just(program(8)));
        when(corpus.listOverlapReferences(PROJECT, PROGRAM, CUTOFF))
            .thenReturn(Flux.empty());
        when(artifacts.storeGoldenSource(
            org.mockito.ArgumentMatchers.eq(PROJECT),
            org.mockito.ArgumentMatchers.eq(PROGRAM), any(), any()
        )).thenAnswer(call -> Mono.just(new StoredArtifact(
            "pushquality://projects/" + PROJECT + "/golden/" + PROGRAM
                + "/source/" + call.getArgument(2),
            "b".repeat(64), 128
        )));
        when(corpus.importCorpus(any())).thenAnswer(call -> {
            PushGoldenCorpusPort.ImportCorpus command = call.getArgument(0);
            assertThat(command.expectedProgramRevision()).isEqualTo(7);
            return Mono.just(new PushGoldenCorpusPort.CorpusImportReceipt(
                command.id(), PROGRAM, PROJECT, "IMPORTED",
                command.artifactSha256(), command.items().size(),
                command.items().size(), 0, 0, "c".repeat(64), 8,
                command.importedAt(), true
            ));
        });

        StepVerifier.create(service.importCorpus(
                PROJECT, PROGRAM, 7, KEY, null, upload()
            ))
            .assertNext(receipt -> {
                assertThat(receipt.idempotentReplay()).isTrue();
                assertThat(receipt.programRevision()).isEqualTo(8);
            })
            .verifyComplete();
    }

    private static PushGoldenCorpusPort.ImportProgram program() {
        return program(7);
    }

    private static PushGoldenCorpusPort.ImportProgram program(long revision) {
        return new PushGoldenCorpusPort.ImportProgram(
            PROGRAM, PROJECT, "REGISTRY_FROZEN", CUTOFF, 2, 10, revision
        );
    }

    private static PushGoldenCorpusService.CorpusUpload upload() {
        return new PushGoldenCorpusService.CorpusUpload(
            "golden.csv", HASH, 1024, SOURCE_CREATED,
            List.of(
                new PushGoldenCorpusService.CorpusRow(
                    1, "golden-1", new NormalizedContent(
                        "Первый заголовок",
                        "Первое описание содержит достаточно слов для "
                            + "устойчивого сравнения похожих текстов"
                    ), List.of("BASE")
                ),
                new PushGoldenCorpusService.CorpusRow(
                    2, "golden-2", new NormalizedContent(
                        "Второй заголовок", "Второе описание"
                    ), List.of("BASE", "NO_INSIGHT")
                )
            )
        );
    }
}
