package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.port.artifact
    .PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
    .NormalizedContent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class PushGoldenDatasetAnnotationServiceTest {

    @Test
    void blindProjectionRejectsVotesEvenIfAnIntakeCallerPassesThem() {
        var votes = List.of(new PushGoldenDatasetAnnotationPort.PrimaryVote(
            "REVIEWER_A", "PASS", "PRIVATE_OTHER_VOTE", NOW));
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                new PushGoldenDatasetAnnotationService.BlindAssignment(
                    UUID.randomUUID(), UUID.randomUUID(), WAVE, DATASET, "TEST_RULE", "REVIEWER_B",
                    1, "lease", NOW, "input", "rubric", "ASSIGNED", votes, 0, 120, true))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Blind assignments cannot expose primary votes");
    }

    @Test
    void adjudicationProjectionStillAcceptsPrimaryVotes() {
        var votes = List.of(new PushGoldenDatasetAnnotationPort.PrimaryVote("REVIEWER_A", "PASS", "rationale", NOW));
        var projection = new PushGoldenDatasetAnnotationService.BlindAssignment(
            UUID.randomUUID(), UUID.randomUUID(), WAVE, DATASET, "TEST_RULE", "ADJUDICATOR",
            1, "lease", NOW, "input", "rubric", "DISAGREEMENT", votes, 0, 120, false);
        assertThat(projection.primaryVotes()).isEqualTo(votes);
    }

    private static final UUID PROJECT = UUID.fromString(
        "76960000-0000-4000-8000-000000000001"
    );
    private static final UUID DATASET = UUID.fromString(
        "76960000-0000-4000-8000-000000000002"
    );
    private static final UUID WAVE = UUID.fromString(
        "76960000-0000-4000-8000-000000000003"
    );
    private static final UUID ACTOR = UUID.fromString(
        "76960000-0000-4000-8000-000000000004"
    );
    private static final Instant NOW = Instant.parse(
        "2026-09-06T03:00:00Z"
    );

    private PushGoldenDatasetAnnotationPort port;
    private PushArtifactStorePort artifacts;
    private PushGoldenDatasetAnnotationService service;
    private ObjectMapper mapper;

    @BeforeEach
    void setUp() {
        PushProjectScopeAuthorizer projects = mock(
            PushProjectScopeAuthorizer.class
        );
        PermissionDecisionService permissions = mock(
            PermissionDecisionService.class
        );
        port = mock(PushGoldenDatasetAnnotationPort.class);
        artifacts = mock(PushArtifactStorePort.class);
        mapper = new ObjectMapper().findAndRegisterModules();
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(
            new PushActor(ACTOR.toString(), Optional.of("actor"), PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require(PUSH_QUALITY_GOLDEN_CURATE))
            .thenReturn(Mono.empty());
        when(permissions.require(PUSH_QUALITY_ANNOTATE))
            .thenReturn(Mono.empty());
        when(permissions.require(PUSH_QUALITY_ADJUDICATE))
            .thenReturn(Mono.empty());
        service = new PushGoldenDatasetAnnotationService(
            projects, permissions, port, artifacts, mapper,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void startsOneOracleFreeWaveFromOnlyTheSelectedDataset() {
        var context = context("CORPUS_FROZEN", 8);
        when(port.findContext(PROJECT, DATASET))
            .thenReturn(Mono.just(context));
        when(port.findWave(eq(PROJECT), eq(DATASET), any()))
            .thenReturn(Mono.empty());
        List<PushGoldenDatasetAnnotationPort.EligibleSource> source =
            new ArrayList<>();
        for (int ordinal = 1; ordinal <= 120; ordinal++) {
            UUID id = UUID.nameUUIDFromBytes(
                (DATASET + ":source:" + ordinal).getBytes()
            );
            source.add(new PushGoldenDatasetAnnotationPort.EligibleSource(
                id, ordinal, NOW.minusSeconds(3600), "a".repeat(64),
                mapper.valueToTree(List.of("BASE")),
                "pushquality://projects/" + PROJECT
                    + "/golden-datasets/" + DATASET + "/source/" + id
            ));
        }
        when(port.listEligibleSources(PROJECT, DATASET))
            .thenReturn(Flux.fromIterable(source));
        when(port.startWave(any())).thenAnswer(call -> {
            PushGoldenDatasetAnnotationPort.StartWave command =
                call.getArgument(0);
            return Mono.just(new PushGoldenDatasetAnnotationPort.Wave(
                command.id(), DATASET, PROJECT, context.evaluatorCode(),
                command.waveNumber(), "LABELING", command.targetSize(),
                command.targetSize(), 0, command.selectionHash(),
                command.requestFingerprint(), 2, 9, NOW, NOW, false
            ));
        });

        StepVerifier.create(service.startWave(
                PROJECT, DATASET, 8, 120,
                "golden-dataset-wave-key-0001", null
            ))
            .assertNext(wave -> {
                assertThat(wave.goldenDatasetId()).isEqualTo(DATASET);
                assertThat(wave.selectedSize()).isEqualTo(120);
                assertThat(wave.status()).isEqualTo("LABELING");
            })
            .verifyComplete();

        ArgumentCaptor<PushGoldenDatasetAnnotationPort.StartWave> command =
            ArgumentCaptor.forClass(
                PushGoldenDatasetAnnotationPort.StartWave.class
            );
        verify(port).startWave(command.capture());
        assertThat(command.getValue().goldenDatasetId()).isEqualTo(DATASET);
        assertThat(command.getValue().units()).hasSize(120)
            .extracting(PushGoldenDatasetAnnotationPort.WaveUnit::sourceItemId)
            .containsExactlyElementsOf(source.stream()
                .map(PushGoldenDatasetAnnotationPort.EligibleSource::id)
                .toList());
        assertThat(command.getValue().selectionManifest().toString())
            .contains("frozenInputHash")
            .doesNotContain("oracle")
            .doesNotContain("modelOutput");
    }

    @Test
    void requiresExactly60NewRowsForEveryExpansionWave() {
        var context = new PushGoldenDatasetAnnotationPort.DatasetContext(
            DATASET, PROJECT, "TOV_MESSAGE_SPECIFICITY",
            "CORPUS_FROZEN", 120, 600, 120, 1, 10
        );
        when(port.findContext(PROJECT, DATASET))
            .thenReturn(Mono.just(context));
        when(port.findWave(eq(PROJECT), eq(DATASET), any()))
            .thenReturn(Mono.empty());
        List<PushGoldenDatasetAnnotationPort.EligibleSource> source =
            new ArrayList<>();
        for (int ordinal = 1; ordinal <= 60; ordinal++) {
            UUID id = UUID.nameUUIDFromBytes(
                (DATASET + ":expansion:" + ordinal).getBytes()
            );
            source.add(new PushGoldenDatasetAnnotationPort.EligibleSource(
                id, 120 + ordinal, NOW.minusSeconds(1800), "d".repeat(64),
                mapper.valueToTree(List.of("BASE")),
                "pushquality://projects/" + PROJECT
                    + "/golden-datasets/" + DATASET + "/source/" + id
            ));
        }
        when(port.listEligibleSources(PROJECT, DATASET))
            .thenReturn(Flux.fromIterable(source));
        when(port.startWave(any())).thenAnswer(call -> {
            PushGoldenDatasetAnnotationPort.StartWave command =
                call.getArgument(0);
            return Mono.just(new PushGoldenDatasetAnnotationPort.Wave(
                command.id(), DATASET, PROJECT, context.evaluatorCode(),
                command.waveNumber(), "LABELING", command.targetSize(),
                command.targetSize(), 0, command.selectionHash(),
                command.requestFingerprint(), 2, 11, NOW, NOW, false
            ));
        });

        StepVerifier.create(service.startWave(
                PROJECT, DATASET, 10, 60,
                "golden-dataset-expansion-key-0001", null
            ))
            .assertNext(wave -> {
                assertThat(wave.waveNumber()).isEqualTo(2);
                assertThat(wave.targetSize()).isEqualTo(60);
                assertThat(wave.selectedSize()).isEqualTo(60);
            })
            .verifyComplete();

        StepVerifier.create(service.startWave(
                PROJECT, DATASET, 10, 120,
                "golden-dataset-expansion-key-0002", null
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(
                    com.svedentsov.qa.pushquality.application
                        .PushQualityFailure.class
                );
                assertThat(((com.svedentsov.qa.pushquality.application
                    .PushQualityFailure) error).code()).isEqualTo(
                    "GOLDEN_DATASET_WAVE_TARGET_OUT_OF_RANGE"
                );
            })
            .verify();

        ArgumentCaptor<PushGoldenDatasetAnnotationPort.StartWave> command =
            ArgumentCaptor.forClass(
                PushGoldenDatasetAnnotationPort.StartWave.class
            );
        verify(port).startWave(command.capture());
        assertThat(command.getValue().waveNumber()).isEqualTo(2);
        assertThat(command.getValue().targetSize()).isEqualTo(60);
        assertThat(command.getValue().units()).hasSize(60);
    }

    @Test
    void reviewerAssignmentNeverReceivesAnotherReviewersVote() {
        UUID unit = UUID.randomUUID();
        UUID assignment = UUID.randomUUID();
        UUID source = UUID.randomUUID();
        when(port.claim(any())).thenReturn(Mono.just(
            new PushGoldenDatasetAnnotationPort.Assignment(
                assignment, unit, WAVE, DATASET, PROJECT,
                "TOV_MESSAGE_SPECIFICITY", "REVIEWER_A", 2, ACTOR,
                source, 1,
                "pushquality://projects/" + PROJECT
                    + "/golden-datasets/" + DATASET + "/source/" + source,
                NOW.plusSeconds(1200), 0, 120
            )
        ));
        when(artifacts.readGoldenDatasetSource(
            PROJECT, DATASET, source, "pushquality://projects/" + PROJECT
                + "/golden-datasets/" + DATASET + "/source/" + source
        )).thenReturn(Mono.just(new NormalizedContent(
            "Заголовок", "Описание"
        )));

        StepVerifier.create(service.claim(PROJECT, DATASET, false))
            .assertNext(result -> {
                assertThat(result.blind()).isTrue();
                assertThat(result.primaryVotes()).isEmpty();
                assertThat(result.goldenDatasetId()).isEqualTo(DATASET);
                assertThat(result.inputPreview()).contains("Заголовок");
            })
            .verifyComplete();

        verify(port, never()).primaryVotesForAdjudication(
            any(), any(), any(), any(), any(), any()
        );
    }

    @Test
    void executionAssignmentUsesBlindEnvelopeAndRejectsExpiredSource() throws Exception {
        UUID candidate = UUID.randomUUID();
        String locator = "pushquality://projects/" + PROJECT + "/golden-datasets/" + DATASET + "/execution-candidates/" + candidate;
        byte[] bytes = """
            {"version":"golden-execution-candidate-v1","sourceClassification":"EXECUTION_DERIVED","controlEligible":false,
             "content":{"title":"Input title","body":"Input body","campaignContext":"Campaign input","insightTitle":null,"insightDescription":null},
             "authorOnly":{"rationale":"PRIVATE_AUTHOR_RATIONALE","proposedExpectedResult":"PRIVATE_ORACLE","sourceSelection":"PRIVATE_PROVENANCE"}}
            """.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String hash = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        java.util.function.Function<Instant, PushGoldenDatasetAnnotationPort.Assignment> assignment = expires ->
            new PushGoldenDatasetAnnotationPort.Assignment(UUID.randomUUID(), UUID.randomUUID(), WAVE, DATASET, PROJECT,
                "TOV_MESSAGE_SPECIFICITY", "REVIEWER_A", 2, ACTOR, null, 1, locator, NOW.plusSeconds(1200), 0, 1,
                new PushGoldenDatasetAnnotationPort.ExecutionSource(candidate, hash, expires));
        when(port.claim(any())).thenReturn(Mono.just(assignment.apply(NOW.plusSeconds(600))));
        when(artifacts.readGoldenExecutionCandidate(PROJECT, DATASET, candidate, locator)).thenReturn(Mono.just(bytes));
        StepVerifier.create(service.claim(PROJECT, DATASET, false)).assertNext(result -> {
            assertThat(result.blind()).isTrue();
            assertThat(result.primaryVotes()).isEmpty();
            assertThat(result.inputPreview()).contains("Input title", "Input body", "Campaign input")
                .doesNotContain("PRIVATE_AUTHOR_RATIONALE", "PRIVATE_ORACLE", "PRIVATE_PROVENANCE");
        }).verifyComplete();
        when(port.claim(any())).thenReturn(Mono.just(assignment.apply(NOW.minusSeconds(1))));
        StepVerifier.create(service.claim(PROJECT, DATASET, false))
            .expectErrorMatches(error -> error instanceof com.svedentsov.qa.pushquality.application.PushQualityFailure)
            .verify();
        verify(artifacts).readGoldenExecutionCandidate(PROJECT, DATASET, candidate, locator);
        verify(artifacts, never()).readGoldenDatasetSource(any(), any(), any(), any());
    }

    @Test
    void claimsForAnExplicitMachinePrincipalWithoutUsingHttpActorAsReviewer() {
        UUID grant = UUID.fromString(
            "76960000-0000-4000-8000-000000000011"
        );
        UUID principal = UUID.fromString(
            "76960000-0000-4000-8000-000000000012"
        );
        UUID unit = UUID.fromString(
            "76960000-0000-4000-8000-000000000013"
        );
        UUID assignmentId = UUID.fromString(
            "76960000-0000-4000-8000-000000000014"
        );
        UUID source = UUID.fromString(
            "76960000-0000-4000-8000-000000000015"
        );
        when(port.claim(any())).thenReturn(Mono.just(
            new PushGoldenDatasetAnnotationPort.Assignment(
                assignmentId, unit, WAVE, DATASET, PROJECT,
                "TOV_MESSAGE_SPECIFICITY", "REVIEWER_A", 2, principal,
                source, 1,
                "pushquality://projects/" + PROJECT
                    + "/golden-datasets/" + DATASET + "/source/" + source,
                NOW.plusSeconds(1200), 0, 120
            )
        ));
        when(artifacts.readGoldenDatasetSource(
            eq(PROJECT), eq(DATASET), eq(source), any()
        )).thenReturn(Mono.just(new NormalizedContent(
            "Независимый заголовок", "Независимое описание"
        )));

        StepVerifier.create(service.claim(PROJECT, DATASET, false, grant))
            .assertNext(result -> {
                assertThat(result.role()).isEqualTo("REVIEWER_A");
                assertThat(result.blind()).isTrue();
            })
            .verifyComplete();

        ArgumentCaptor<PushGoldenDatasetAnnotationPort.ClaimAssignment>
            command = ArgumentCaptor.forClass(
            PushGoldenDatasetAnnotationPort.ClaimAssignment.class
        );
        verify(port).claim(command.capture());
        assertThat(command.getValue().actorUserId()).isEqualTo(ACTOR);
        assertThat(command.getValue().aiPrincipalGrantId()).isEqualTo(grant);
        assertThat(principal).isNotEqualTo(ACTOR);
    }

    @Test
    void forwardsMachineVoteExecutionWithGrantBoundFingerprint() {
        UUID unit = UUID.fromString(
            "76960000-0000-4000-8000-000000000021"
        );
        PushGoldenAiExecution execution = new PushGoldenAiExecution(
            UUID.fromString("76960000-0000-4000-8000-000000000022"),
            UUID.fromString("76960000-0000-4000-8000-000000000023"),
            "golden-vote-trace-21", "c".repeat(64),
            "RUNTIME_VERIFIED"
        );
        when(port.submit(any())).thenAnswer(call -> {
            PushGoldenDatasetAnnotationPort.SubmitVote command =
                call.getArgument(0);
            return Mono.just(new PushGoldenDatasetAnnotationPort.VoteResult(
                command.voteId(), command.unitId(), WAVE, DATASET,
                "TOV_MESSAGE_SPECIFICITY", "REVIEWER_A", command.label(),
                "CLAIMED", "LABELING", 3, command.submittedAt(), false
            ));
        });

        StepVerifier.create(service.submit(
                PROJECT, DATASET, unit, false, 2,
                "lease-token-for-machine-reviewer", "PASS",
                "Критерий выбранной проверки выполнен полностью.",
                "golden-dataset-vote-ai-key-0001", null, execution
            ))
            .expectNextCount(1)
            .verifyComplete();

        ArgumentCaptor<PushGoldenDatasetAnnotationPort.SubmitVote> command =
            ArgumentCaptor.forClass(
                PushGoldenDatasetAnnotationPort.SubmitVote.class
            );
        verify(port).submit(command.capture());
        assertThat(command.getValue().aiExecution()).isEqualTo(execution);
        assertThat(command.getValue().actorUserId()).isEqualTo(ACTOR);
        assertThat(command.getValue().requestFingerprint())
            .matches("[0-9a-f]{64}");
    }

    @Test
    void computesReadyOnlyFromThisDatasetsClosedBalancedOracle() {
        var context = context("LABELING", 9);
        var wave = new PushGoldenDatasetAnnotationPort.Wave(
            WAVE, DATASET, PROJECT, context.evaluatorCode(), 1,
            "ADJUDICATING", 120, 120, 0, "a".repeat(64),
            "b".repeat(64), 3, 9, NOW, NOW, false
        );
        when(port.findContext(PROJECT, DATASET))
            .thenReturn(Mono.just(context));
        when(port.findWave(PROJECT, DATASET, WAVE))
            .thenReturn(Mono.just(wave));
        List<PushGoldenDatasetAnnotationPort.Observation> rows =
            new ArrayList<>();
        for (int ordinal = 1; ordinal <= 120; ordinal++) {
            String label = ordinal <= 60 ? "PASS" : "FAIL";
            rows.add(new PushGoldenDatasetAnnotationPort.Observation(
                UUID.randomUUID(), WAVE, ordinal,
                mapper.valueToTree(List.of("BASE")), "ADJUDICATED",
                label, label, label
            ));
        }
        when(port.listObservations(PROJECT, DATASET))
            .thenReturn(Flux.fromIterable(rows));
        when(port.assessReadiness(any())).thenAnswer(call -> {
            PushGoldenDatasetAnnotationPort.AssessReadiness command =
                call.getArgument(0);
            return Mono.just(new PushGoldenDatasetAnnotationPort
                .ReadinessResult(
                command.id(), DATASET, WAVE, context.evaluatorCode(),
                1, command.status(), command.labeledCount(),
                command.oraclePositiveCount(),
                command.oracleNegativeCount(),
                command.minimumSliceCount(), command.agreementAlpha(),
                command.agreementAlphaLower(),
                command.agreementCiHalfWidth(), List.of(),
                "c".repeat(64), "READY_TO_PUBLISH", 10, 4,
                command.assessedAt(), false
            ));
        });

        StepVerifier.create(service.assessReadiness(
                PROJECT, DATASET, WAVE, 9, 3,
                "golden-dataset-readiness-key-0001", null
            ))
            .assertNext(result -> {
                assertThat(result.status()).isEqualTo("READY");
                assertThat(result.oraclePositiveCount()).isEqualTo(60);
                assertThat(result.oracleNegativeCount()).isEqualTo(60);
                assertThat(result.minimumSliceCount()).isEqualTo(120);
                assertThat(result.agreementAlphaLower())
                    .isGreaterThanOrEqualTo(0.8);
                assertThat(result.agreementCiHalfWidth())
                    .isLessThanOrEqualTo(0.05);
            })
            .verifyComplete();

        ArgumentCaptor<PushGoldenDatasetAnnotationPort.AssessReadiness>
            command = ArgumentCaptor.forClass(
            PushGoldenDatasetAnnotationPort.AssessReadiness.class
        );
        verify(port).assessReadiness(command.capture());
        assertThat(command.getValue().goldenDatasetId()).isEqualTo(DATASET);
        assertThat(command.getValue().status()).isEqualTo("READY");
        assertThat(command.getValue().reasonCodes()).isEmpty();
    }

    private static PushGoldenDatasetAnnotationPort.DatasetContext context(
        String status,
        long revision
    ) {
        return new PushGoldenDatasetAnnotationPort.DatasetContext(
            DATASET, PROJECT, "TOV_MESSAGE_SPECIFICITY", status,
            120, 240, status.equals("CORPUS_FROZEN") ? 0 : 120,
            status.equals("CORPUS_FROZEN") ? 0 : 1, revision
        );
    }
}
