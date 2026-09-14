package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetAnnotationPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetAnnotationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushGoldenDatasetAnnotationControllerTest {

    private static final UUID PROJECT = UUID.fromString(
        "76970000-0000-4000-8000-000000000001"
    );
    private static final UUID DATASET = UUID.fromString(
        "76970000-0000-4000-8000-000000000002"
    );
    private static final UUID WAVE = UUID.fromString(
        "76970000-0000-4000-8000-000000000003"
    );
    private static final UUID UNIT = UUID.fromString(
        "76970000-0000-4000-8000-000000000004"
    );
    private static final Instant NOW = Instant.parse(
        "2026-09-06T04:00:00Z"
    );

    private PushGoldenDatasetAnnotationService service;
    private PushEvaluatorQualityCapabilitiesService capabilities;
    private PushGoldenDatasetAnnotationController controller;

    @BeforeEach
    void setUp() {
        service = mock(PushGoldenDatasetAnnotationService.class);
        capabilities = mock(PushEvaluatorQualityCapabilitiesService.class);
        when(capabilities.requireCommandsEnabled(PROJECT))
            .thenReturn(Mono.empty());
        controller = new PushGoldenDatasetAnnotationController(
            service, capabilities
        );
    }

    @Test
    void startsOnlySelectedDatasetsWaveBehindCommandGate() {
        when(service.startWave(
            PROJECT, DATASET, 8, 120,
            "golden-dataset-wave-key-0001", null
        )).thenReturn(Mono.just(new PushGoldenDatasetAnnotationPort.Wave(
            WAVE, DATASET, PROJECT, "TOV_MESSAGE_SPECIFICITY", 1,
            "LABELING", 120, 120, 0, "a".repeat(64),
            "b".repeat(64), 2, 9, NOW, NOW, false
        )));

        var response = controller.startWave(
            PROJECT, DATASET, "\"8\"",
            "golden-dataset-wave-key-0001", null,
            new PushGoldenDatasetAnnotationController
                .StartGoldenDatasetWaveRequestV1(120)
        ).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getHeaders().getCacheControl())
            .isEqualTo("no-store");
        assertThat(response.getHeaders().getETag()).isEqualTo("\"9\"");
        assertThat(response.getHeaders().getLocation().toString())
            .contains("/golden-datasets/" + DATASET)
            .endsWith("/labeling-waves/" + WAVE);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().selectedSize()).isEqualTo(120);
        verify(capabilities).requireCommandsEnabled(PROJECT);
    }

    @Test
    void mapsExplicitMachineExecutionWithoutChangingLegacyEndpoint() {
        var execution = new PushGoldenAiExecutionV1(
            UUID.fromString("76970000-0000-4000-8000-000000000011"),
            UUID.fromString("76970000-0000-4000-8000-000000000012"),
            "wave-trace-11", "d".repeat(64), "RUNTIME_VERIFIED"
        );
        when(service.startWave(
            PROJECT, DATASET, 8, 120,
            "golden-dataset-wave-ai-key-0001", null,
            execution.toCommand()
        )).thenReturn(Mono.just(new PushGoldenDatasetAnnotationPort.Wave(
            WAVE, DATASET, PROJECT, "TOV_MESSAGE_SPECIFICITY", 1,
            "LABELING", 120, 120, 0, "a".repeat(64),
            "b".repeat(64), 2, 9, NOW, NOW, false
        )));

        var response = controller.startWave(
            PROJECT, DATASET, "8", "golden-dataset-wave-ai-key-0001",
            null, new PushGoldenDatasetAnnotationController
                .StartGoldenDatasetWaveRequestV1(120, execution)
        ).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        verify(service).startWave(
            PROJECT, DATASET, 8, 120,
            "golden-dataset-wave-ai-key-0001", null,
            execution.toCommand()
        );
    }

    @Test
    void rejectsIncompleteMachineExecutionBeforeCallingAnnotationService() {
        var malformed = new PushGoldenAiExecutionV1(
            UUID.fromString("76970000-0000-4000-8000-000000000011"),
            null, "wave-trace-invalid", "d".repeat(64), "DECLARED"
        );

        assertThatThrownBy(() -> controller.startWave(
                PROJECT, DATASET, "8", "golden-dataset-wave-ai-key-invalid",
                null, new PushGoldenDatasetAnnotationController
                    .StartGoldenDatasetWaveRequestV1(120, malformed)
            ).block())
            .isInstanceOfSatisfying(PushQualityFailure.class, failure -> {
                assertThat(failure.kind()).isEqualTo(
                    PushQualityFailure.FailureKind.BAD_REQUEST
                );
                assertThat(failure.code()).isEqualTo(
                    "GOLDEN_DATASET_AI_EXECUTION_EVIDENCE_INVALID"
                );
            });
        verifyNoInteractions(service);
    }

    @Test
    void reviewerResponseIsNoStoreAndContainsNoOracleVotes() {
        when(service.claim(PROJECT, DATASET, false)).thenReturn(Mono.just(
            new PushGoldenDatasetAnnotationService.BlindAssignment(
                UUID.randomUUID(), UNIT, WAVE, DATASET,
                "TOV_MESSAGE_SPECIFICITY", "REVIEWER_A", 2,
                "secret-lease", NOW.plusSeconds(1200),
                "Только вход для проверки", "Оцените критерий", "ASSIGNED",
                List.of(), 0, 120, true
            )
        ));

        var response = controller.claim(
            PROJECT, DATASET,
            new PushGoldenDatasetAnnotationController
                .ClaimGoldenDatasetAssignmentRequestV1("REVIEW")
        ).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getCacheControl())
            .isEqualTo("no-store");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().blind()).isTrue();
        assertThat(response.getBody().primaryVotes()).isEmpty();
        assertThat(response.getBody().goldenDatasetId()).isEqualTo(DATASET);
    }

    @Test
    void recordsPerDatasetReadinessWithIndependentRevision() {
        when(service.assessReadiness(
            PROJECT, DATASET, WAVE, 9, 3,
            "golden-dataset-readiness-key-0001", null
        )).thenReturn(Mono.just(
            new PushGoldenDatasetAnnotationPort.ReadinessResult(
                UUID.randomUUID(), DATASET, WAVE,
                "TOV_MESSAGE_SPECIFICITY", 1, "READY", 120, 60, 60,
                120, 1.0, 1.0, 0.0, List.of(), "c".repeat(64),
                "READY_TO_PUBLISH", 10, 4, NOW, false
            )
        ));

        var response = controller.assessReadiness(
            PROJECT, DATASET, WAVE, "9",
            "golden-dataset-readiness-key-0001", null,
            new PushGoldenDatasetAnnotationController
                .AssessGoldenDatasetReadinessRequestV1(3)
        ).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getETag()).isEqualTo("\"10\"");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo("READY");
        assertThat(response.getBody().oraclePositiveCount()).isEqualTo(60);
        assertThat(response.getBody().oracleNegativeCount()).isEqualTo(60);
        assertThat(response.getBody().reasonCodes()).isEmpty();
    }
}
