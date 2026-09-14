package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenDatasetPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenDatasetService;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetCorpusService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushGoldenDatasetControllerTest {

    private static final int TARGET_COUNT = 60;

    private static final UUID PROJECT = UUID.fromString(
        "76920000-0000-4000-8000-000000000001"
    );
    private static final UUID PROGRAM = UUID.fromString(
        "76920000-0000-4000-8000-000000000002"
    );
    private static final UUID DATASET = UUID.fromString(
        "76920000-0000-4000-8000-000000000003"
    );

    @Test
    void registryIsNoStoreAndExposesIndependentProgress() {
        var service = mock(PushGoldenDatasetService.class);
        var summary = summary(8);
        var progress = new PushGoldenDatasetPort.Progress(
            PROJECT, PROGRAM, 1, 2, 3, TARGET_COUNT - 6,
            TARGET_COUNT, false, "ANNOTATION", "RUNNING",
            498, 7_200, 36_000, 36_000, 7_200, 1_214, 498,
            0, 0, 0, 0, 0, "TOV_MESSAGE_SPECIFICITY",
            Instant.parse("2026-09-11T18:31:28Z"),
            Instant.parse("2026-09-11T19:10:56Z"), true, 900, null
        );
        when(service.registry(PROJECT, PROGRAM)).thenReturn(Mono.just(
            new PushGoldenDatasetService.Registry(progress, List.of(summary))
        ));
        var controller = new PushGoldenDatasetController(
            service, mock(PushGoldenDatasetCorpusService.class),
            mock(PushEvaluatorQualityCapabilitiesService.class)
        );

        var response = controller.registry(PROJECT, PROGRAM).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getHeaders().getETag()).contains(PROGRAM.toString());
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().progress().total())
            .isEqualTo(TARGET_COUNT);
        assertThat(response.getBody().progress()).satisfies(value -> {
            assertThat(value.stage()).isEqualTo("ANNOTATION");
            assertThat(value.runStatus()).isEqualTo("RUNNING");
            assertThat(value.stageCompleted()).isEqualTo(498);
            assertThat(value.stageRequired()).isEqualTo(7_200);
            assertThat(value.sourceItemCount()).isEqualTo(36_000);
            assertThat(value.reviewVoteCount()).isEqualTo(1_214);
            assertThat(value.oracleCount()).isEqualTo(498);
            assertThat(value.currentEvaluatorCode())
                .isEqualTo("TOV_MESSAGE_SPECIFICITY");
            assertThat(value.activityFresh()).isTrue();
            assertThat(value.staleAfterSeconds()).isEqualTo(900);
            assertThat(value.updatedAt())
                .isEqualTo(Instant.parse("2026-09-11T19:10:56Z"));
        });
        assertThat(response.getBody().datasets()).singleElement()
            .satisfies(value -> {
                assertThat(value.id()).isEqualTo(DATASET);
                assertThat(value.evaluatorCode())
                    .isEqualTo("TOV_MESSAGE_SPECIFICITY");
                assertThat(value.sourceCutoffAt())
                    .isEqualTo(summary.sourceCutoffAt());
                assertThat(value.publishedRevisionId())
                    .isEqualTo(summary.publishedRevisionId());
            });
        verify(service).registry(PROJECT, PROGRAM);
    }

    @Test
    void registryAllowsProjectCurrentProgramLookupWithoutQueryParameter() {
        var service = mock(PushGoldenDatasetService.class);
        var progress = new PushGoldenDatasetPort.Progress(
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
        );
        when(service.registry(PROJECT, null)).thenReturn(Mono.just(
            new PushGoldenDatasetService.Registry(progress, List.of(summary(3)))
        ));
        var controller = new PushGoldenDatasetController(
            service, mock(PushGoldenDatasetCorpusService.class),
            mock(PushEvaluatorQualityCapabilitiesService.class)
        );

        var response = controller.registry(PROJECT, null).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().progress().programId()).isEqualTo(PROGRAM);
        verify(service).registry(PROJECT, null);
    }

    @Test
    void detailUsesAggregateRevisionAsStrongNoStoreSnapshot() {
        var service = mock(PushGoldenDatasetService.class);
        var summary = summary(11);
        when(service.find(PROJECT, DATASET)).thenReturn(Mono.just(summary));
        var controller = new PushGoldenDatasetController(
            service, mock(PushGoldenDatasetCorpusService.class),
            mock(PushEvaluatorQualityCapabilitiesService.class)
        );

        var response = controller.find(PROJECT, DATASET).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getHeaders().getETag()).isEqualTo("\"11\"");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().oracleContractHash()).hasSize(64);
        assertThat(response.getBody().status()).isEqualTo("PUBLISHED");
        assertThat(response.getBody().sourceCutoffAt())
            .isEqualTo(summary.sourceCutoffAt());
        verify(service).find(PROJECT, DATASET);
    }

    @Test
    void freezesSelectedDatasetOnlyBehindCommandGate() {
        var service = mock(PushGoldenDatasetService.class);
        var capabilities = mock(PushEvaluatorQualityCapabilitiesService.class);
        when(capabilities.requireCommandsEnabled(PROJECT)).thenReturn(Mono.empty());
        var request = new PushGoldenDatasetController
            .GoldenDatasetFreezeRegistryRequestV1(List.of(
                assignment(11, "REVIEWER_A"),
                assignment(12, "REVIEWER_B"),
                assignment(13, "ADJUDICATOR"),
                assignment(14, "QA_LEAD")
            ));
        when(service.freezeRegistry(
            PROJECT, DATASET, 1,
            request.participants().stream().map(value ->
                new PushGoldenDatasetService.ParticipantAssignment(
                    value.membershipId(), value.userId(), value.role(),
                    value.assignmentReason()
                )).toList(),
            "golden-dataset-registry-key-0001", null
        )).thenReturn(Mono.just(new PushGoldenDatasetPort.FrozenRegistry(
            DATASET,
            PROJECT,
            "TOV_MESSAGE_SPECIFICITY",
            "REGISTRY_FROZEN",
            5,
            "e".repeat(64),
            "HUMAN_INDEPENDENT",
            null,
            Instant.parse("2026-09-06T00:00:00Z"),
            2,
            Instant.parse("2026-09-06T00:00:00Z"),
            false
        )));
        var controller = new PushGoldenDatasetController(
            service, mock(PushGoldenDatasetCorpusService.class), capabilities
        );

        var response = controller.freezeRegistry(
            PROJECT, DATASET, "\"1\"",
            "golden-dataset-registry-key-0001", null, request
        ).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getETag()).isEqualTo("\"2\"");
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().participantCount()).isEqualTo(5);
        assertThat(response.getBody().status()).isEqualTo("REGISTRY_FROZEN");
        verify(capabilities).requireCommandsEnabled(PROJECT);
    }

    @Test
    void importsCorpusIntoSelectedDatasetWithIndependentLocation() {
        var service = mock(PushGoldenDatasetService.class);
        var corpus = mock(PushGoldenDatasetCorpusService.class);
        var capabilities = mock(PushEvaluatorQualityCapabilitiesService.class);
        when(capabilities.requireCommandsEnabled(PROJECT)).thenReturn(Mono.empty());
        when(corpus.importCorpus(
            org.mockito.ArgumentMatchers.eq(PROJECT),
            org.mockito.ArgumentMatchers.eq(DATASET),
            org.mockito.ArgumentMatchers.eq(2L),
            org.mockito.ArgumentMatchers.eq(
                Instant.parse("2026-09-06T01:00:00Z")
            ),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.eq(
                "golden-dataset-import-key-0001"
            ),
            org.mockito.ArgumentMatchers.eq(null)
        )).thenReturn(Mono.just(new PushGoldenDatasetPort.CorpusImportReceipt(
            UUID.fromString("76920000-0000-4000-8000-000000000004"),
            DATASET, PROJECT, "TOV_MESSAGE_SPECIFICITY",
            "CORPUS_IMPORTED", "a".repeat(64), 120, 120, 0, 0,
            "b".repeat(64), 3,
            Instant.parse("2026-09-06T02:00:00Z"), false
        )));
        var controller = new PushGoldenDatasetController(
            service, corpus, capabilities
        );

        var response = controller.importCorpus(
            PROJECT, DATASET, "\"2\"",
            "golden-dataset-import-key-0001",
            "2026-09-06T01:00:00Z", null,
            new PushGoldenDatasetController.CorpusImportRequestV1(
                "specificity.csv",
                "id,insight_title,insight_description,push_title,push_text\n"
                    .getBytes(StandardCharsets.UTF_8),
                null
            )
        ).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getHeaders().getETag()).isEqualTo("\"3\"");
        assertThat(response.getHeaders().getLocation().toString())
            .contains("/golden-datasets/" + DATASET + "/corpus-imports/");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().goldenDatasetId()).isEqualTo(DATASET);
        assertThat(response.getBody().evaluatorCode())
            .isEqualTo("TOV_MESSAGE_SPECIFICITY");
        verify(capabilities).requireCommandsEnabled(PROJECT);
    }

    @Test
    void readsOracleFreeOverlapQueueFromSelectedDatasetOnly() {
        var service = mock(PushGoldenDatasetService.class);
        var corpus = mock(PushGoldenDatasetCorpusService.class);
        var capabilities = mock(PushEvaluatorQualityCapabilitiesService.class);
        UUID candidateId = UUID.fromString(
            "76920000-0000-4000-8000-000000000020"
        );
        UUID sourceId = UUID.fromString(
            "76920000-0000-4000-8000-000000000021"
        );
        when(corpus.overlapCandidates(PROJECT, DATASET, true))
            .thenReturn(Flux.just(
                new PushGoldenDatasetPort.DatasetOverlapCandidate(
                    candidateId, DATASET, PROJECT,
                    "TOV_MESSAGE_SPECIFICITY", sourceId, 3,
                    "specificity-3", "NEAR", "OTHER_GOLDEN_DATASET",
                    "golden-dataset:other:source:3", "c".repeat(64),
                    0.94, "PENDING", 1,
                    Instant.parse("2026-09-06T02:00:00Z")
                )
            ));
        var controller = new PushGoldenDatasetController(
            service, corpus, capabilities
        );

        var response = controller.overlapCandidates(
            PROJECT, DATASET, true
        ).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getBody()).singleElement().satisfies(value -> {
            assertThat(value.goldenDatasetId()).isEqualTo(DATASET);
            assertThat(value.evaluatorCode())
                .isEqualTo("TOV_MESSAGE_SPECIFICITY");
            assertThat(value.candidateHash()).hasSize(64);
            assertThat(value.toString()).doesNotContain("pushText");
        });
        verify(corpus).overlapCandidates(PROJECT, DATASET, true);
    }

    @Test
    void reviewsOverlapCandidateInsideSelectedDatasetOnly() {
        var service = mock(PushGoldenDatasetService.class);
        var corpus = mock(PushGoldenDatasetCorpusService.class);
        var capabilities = mock(PushEvaluatorQualityCapabilitiesService.class);
        UUID candidateId = UUID.fromString(
            "76920000-0000-4000-8000-000000000030"
        );
        UUID sourceId = UUID.fromString(
            "76920000-0000-4000-8000-000000000031"
        );
        when(capabilities.requireCommandsEnabled(PROJECT))
            .thenReturn(Mono.empty());
        when(corpus.reviewOverlap(
            PROJECT, DATASET, candidateId, 1,
            "ACCEPT_NOT_DUPLICATE",
            "Это самостоятельный пример после ручной проверки.",
            "golden-dataset-overlap-key-0001", null
        )).thenReturn(Mono.just(
            new PushGoldenDatasetPort.DatasetOverlapDecision(
                candidateId, DATASET, sourceId,
                "TOV_MESSAGE_SPECIFICITY", "ACCEPT_NOT_DUPLICATE",
                "ELIGIBLE", 0, 0, 2, 4,
                Instant.parse("2026-09-06T03:00:00Z"), false
            )
        ));
        var controller = new PushGoldenDatasetController(
            service, corpus, capabilities
        );
        var request = new PushGoldenDatasetController
            .GoldenDatasetOverlapDecisionRequestV1(
                "ACCEPT_NOT_DUPLICATE",
                "Это самостоятельный пример после ручной проверки."
            );

        var response = controller.reviewOverlap(
            PROJECT, DATASET, candidateId, "\"1\"",
            "golden-dataset-overlap-key-0001", null, request
        ).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getETag()).isEqualTo("\"2\"");
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().goldenDatasetId()).isEqualTo(DATASET);
        assertThat(response.getBody().datasetRevision()).isEqualTo(4);
        verify(capabilities).requireCommandsEnabled(PROJECT);
    }

    @Test
    void mapsMachineExecutionForSelectedDatasetsOverlapReview() {
        var datasets = mock(PushGoldenDatasetService.class);
        var corpus = mock(PushGoldenDatasetCorpusService.class);
        var capabilities = mock(PushEvaluatorQualityCapabilitiesService.class);
        UUID candidateId = UUID.fromString(
            "76920000-0000-4000-8000-000000000032"
        );
        UUID sourceId = UUID.fromString(
            "76920000-0000-4000-8000-000000000033"
        );
        var execution = new PushGoldenAiExecutionV1(
            UUID.fromString("76920000-0000-4000-8000-000000000034"),
            UUID.fromString("76920000-0000-4000-8000-000000000035"),
            "overlap-trace-32", "a".repeat(64), "RUNTIME_VERIFIED"
        );
        when(capabilities.requireCommandsEnabled(PROJECT))
            .thenReturn(Mono.empty());
        when(corpus.reviewOverlap(
            PROJECT, DATASET, candidateId, 1,
            "ACCEPT_NOT_DUPLICATE",
            "Машинная проверка подтвердила независимость примера.",
            "golden-dataset-overlap-ai-key-0001", null,
            execution.toCommand()
        )).thenReturn(Mono.just(
            new PushGoldenDatasetPort.DatasetOverlapDecision(
                candidateId, DATASET, sourceId,
                "TOV_MESSAGE_SPECIFICITY", "ACCEPT_NOT_DUPLICATE",
                "ELIGIBLE", 0, 0, 2, 4,
                Instant.parse("2026-09-06T03:00:00Z"), false
            )
        ));
        var controller = new PushGoldenDatasetController(
            datasets, corpus, capabilities
        );

        var response = controller.reviewOverlap(
            PROJECT, DATASET, candidateId, "1",
            "golden-dataset-overlap-ai-key-0001", null,
            new PushGoldenDatasetController
                .GoldenDatasetOverlapDecisionRequestV1(
                    "ACCEPT_NOT_DUPLICATE",
                    "Машинная проверка подтвердила независимость примера.",
                    execution
                )
        ).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(corpus).reviewOverlap(
            PROJECT, DATASET, candidateId, 1,
            "ACCEPT_NOT_DUPLICATE",
            "Машинная проверка подтвердила независимость примера.",
            "golden-dataset-overlap-ai-key-0001", null,
            execution.toCommand()
        );
    }

    @Test
    void rejectsIncompleteMachineExecutionBeforeCallingCorpusService() {
        var datasets = mock(PushGoldenDatasetService.class);
        var corpus = mock(PushGoldenDatasetCorpusService.class);
        var capabilities = mock(PushEvaluatorQualityCapabilitiesService.class);
        when(capabilities.requireCommandsEnabled(PROJECT))
            .thenReturn(Mono.empty());
        var controller = new PushGoldenDatasetController(
            datasets, corpus, capabilities
        );
        var malformed = new PushGoldenAiExecutionV1(
            null,
            UUID.fromString("76920000-0000-4000-8000-000000000035"),
            "overlap-trace-invalid", "a".repeat(64), "DECLARED"
        );
        var request = new PushGoldenDatasetController
            .GoldenDatasetOverlapDecisionRequestV1(
                "ACCEPT_NOT_DUPLICATE",
                "Машинная проверка подтвердила независимость примера.",
                malformed
            );

        assertThatThrownBy(() -> controller.reviewOverlap(
                PROJECT, DATASET,
                UUID.fromString("76920000-0000-4000-8000-000000000032"),
                "1", "golden-dataset-overlap-ai-key-invalid", null,
                request
            ).block())
            .isInstanceOfSatisfying(PushQualityFailure.class, failure -> {
                assertThat(failure.kind()).isEqualTo(
                    PushQualityFailure.FailureKind.BAD_REQUEST
                );
                assertThat(failure.code()).isEqualTo(
                    "GOLDEN_DATASET_AI_EXECUTION_EVIDENCE_INVALID"
                );
            });
        verifyNoInteractions(corpus);
    }

    @Test
    void attestsAndFreezesTheSelectedDatasetBehindCommandGate() {
        var service = mock(PushGoldenDatasetService.class);
        var corpus = mock(PushGoldenDatasetCorpusService.class);
        var capabilities = mock(PushEvaluatorQualityCapabilitiesService.class);
        UUID attestationId = UUID.fromString(
            "76920000-0000-4000-8000-000000000040"
        );
        when(capabilities.requireCommandsEnabled(PROJECT))
            .thenReturn(Mono.empty());
        var evidence = com.fasterxml.jackson.databind.node.JsonNodeFactory
            .instance.objectNode().put("ticket", "QA-769");
        when(corpus.attestCorpus(
            PROJECT, DATASET, 3, "CLEAN", "NO_OVERLAP_DETECTED",
            "Все проверки пересечений завершены независимо.", evidence,
            "golden-dataset-attest-key-0001", null
        )).thenReturn(Mono.just(
            new PushGoldenDatasetPort.DatasetCorpusAttestation(
                attestationId, DATASET, PROJECT,
                "TOV_MESSAGE_SPECIFICITY", 1, "CLEAN",
                "NO_OVERLAP_DETECTED", "d".repeat(64), 4,
                Instant.parse("2026-09-06T03:00:00Z"), false
            )
        ));
        when(corpus.freezeCorpus(
            PROJECT, DATASET, 4,
            "golden-dataset-freeze-key-0001", null
        )).thenReturn(Mono.just(new PushGoldenDatasetPort.FrozenCorpus(
            DATASET, PROJECT, "TOV_MESSAGE_SPECIFICITY",
            "CORPUS_FROZEN", "e".repeat(64), 120, "CLEAN",
            attestationId, 5, Instant.parse("2026-09-06T03:01:00Z"), false
        )));
        var controller = new PushGoldenDatasetController(
            service, corpus, capabilities
        );
        var request = new PushGoldenDatasetController
            .GoldenDatasetCorpusAttestationRequestV1(
                "CLEAN", "NO_OVERLAP_DETECTED",
                "Все проверки пересечений завершены независимо.", evidence
            );

        var attested = controller.attestCorpus(
            PROJECT, DATASET, "\"3\"",
            "golden-dataset-attest-key-0001", null, request
        ).block();
        var frozen = controller.freezeCorpus(
            PROJECT, DATASET, "\"4\"",
            "golden-dataset-freeze-key-0001", null
        ).block();

        assertThat(attested).isNotNull();
        assertThat(attested.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(attested.getHeaders().getETag()).isEqualTo("\"4\"");
        assertThat(attested.getBody()).isNotNull();
        assertThat(attested.getBody().goldenDatasetId()).isEqualTo(DATASET);
        assertThat(attested.getBody().targetStatus()).isEqualTo("CLEAN");
        assertThat(frozen).isNotNull();
        assertThat(frozen.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(frozen.getHeaders().getETag()).isEqualTo("\"5\"");
        assertThat(frozen.getBody()).isNotNull();
        assertThat(frozen.getBody().status()).isEqualTo("CORPUS_FROZEN");
        assertThat(frozen.getBody().contaminationAttestationId())
            .isEqualTo(attestationId);
        verify(capabilities, org.mockito.Mockito.times(2))
            .requireCommandsEnabled(PROJECT);
    }

    private static PushGoldenDatasetController
        .GoldenDatasetParticipantAssignmentV1 assignment(
            int suffix,
            String role
        ) {
        return new PushGoldenDatasetController
            .GoldenDatasetParticipantAssignmentV1(
                UUID.fromString("76920000-0000-4000-8000-0000000001"
                    + String.format("%02d", suffix)),
                UUID.fromString("76920000-0000-4000-8000-0000000002"
                    + String.format("%02d", suffix)),
                role, "Независимая роль для Golden-набора."
            );
    }

    private static PushGoldenDatasetPort.DatasetSummary summary(long revision) {
        return new PushGoldenDatasetPort.DatasetSummary(
            DATASET,
            PROGRAM,
            UUID.randomUUID(),
            PROJECT,
            "TOV_MESSAGE_SPECIFICITY",
            UUID.randomUUID(),
            3,
            "a".repeat(64),
            "b".repeat(64),
            "HUMAN_INDEPENDENT",
            null,
            "PUBLISHED",
            Instant.parse("2026-09-05T23:00:00Z"),
            5,
            120,
            1,
            120,
            600,
            120,
            "PASS",
            0,
            "c".repeat(64),
            "CLEAN",
            null,
            null,
            UUID.randomUUID(),
            UUID.randomUUID(),
            "d".repeat(64),
            revision,
            Instant.parse("2026-09-06T00:00:00Z")
        );
    }
}
