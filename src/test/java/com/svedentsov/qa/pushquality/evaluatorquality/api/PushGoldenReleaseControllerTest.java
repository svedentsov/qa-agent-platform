package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenReleasePort;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenReleaseService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushGoldenReleaseControllerTest {

    private static final UUID PROJECT = UUID.fromString(
        "76140000-0000-4000-8000-000000000001"
    );
    private static final UUID PROGRAM = UUID.fromString(
        "76140000-0000-4000-8000-000000000002"
    );
    private static final UUID CANDIDATE = UUID.fromString(
        "76140000-0000-4000-8000-000000000003"
    );
    private static final UUID DATASET = UUID.fromString(
        "76140000-0000-4000-8000-000000000004"
    );
    private static final UUID REVISION = UUID.fromString(
        "76140000-0000-4000-8000-000000000005"
    );
    private static final UUID DECISION = UUID.fromString(
        "76140000-0000-4000-8000-000000000006"
    );
    private static final UUID CORRELATION = UUID.fromString(
        "76140000-0000-4000-8000-000000000007"
    );
    private static final Instant NOW = Instant.parse(
        "2026-09-01T02:00:00Z"
    );

    @Test
    void exposesSystemRecommendationSeparatelyFromQaLeadVerdict() {
        PushGoldenReleaseService service = mock(
            PushGoldenReleaseService.class
        );
        PushEvaluatorQualityCapabilitiesService capabilities = mock(
            PushEvaluatorQualityCapabilitiesService.class
        );
        when(service.view(PROJECT, PROGRAM)).thenReturn(Mono.just(
            new PushGoldenReleasePort.ReleaseContext(
                PROGRAM, PROJECT, "READY_TO_PUBLISH", 12, 56,
                4, 56, 120, 0, "PASS", "CLEAN", UUID.randomUUID(),
                "CLEAN", 120,
                "registry-hash", "manifest-hash", UUID.randomUUID(),
                UUID.randomUUID(), 38, "plan-digest",
                "READY_TO_PUBLISH", CANDIDATE, DATASET, REVISION,
                "release-hash", null, null
            )
        ));
        PushGoldenReleaseController controller =
            new PushGoldenReleaseController(service, capabilities);

        var response = controller.status(PROJECT, PROGRAM).block();

        assertThat(response).isNotNull();
        assertThat(response.getHeaders().getETag()).isEqualTo("\"12\"");
        assertThat(response.getHeaders().getCacheControl()).isEqualTo(
            "no-store"
        );
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().systemRecommendation())
            .isEqualTo("READY_TO_PUBLISH");
        assertThat(response.getBody().qaLeadVerdict()).isNull();
        verify(service).view(PROJECT, PROGRAM);
    }

    @Test
    void materializesCandidateOnlyBehindCommandGate() {
        PushGoldenReleaseService service = mock(
            PushGoldenReleaseService.class
        );
        PushEvaluatorQualityCapabilitiesService capabilities = mock(
            PushEvaluatorQualityCapabilitiesService.class
        );
        when(capabilities.requireCommandsEnabled(PROJECT))
            .thenReturn(Mono.empty());
        when(service.materialize(
            PROJECT, PROGRAM, 12, "golden-release-materialize-0001",
            CORRELATION
        )).thenReturn(Mono.just(new PushGoldenReleasePort.ReleaseCandidate(
            CANDIDATE, PROGRAM, PROJECT, DATASET, REVISION,
            "PENDING_QA_DECISION", 120, 56, "revision-hash",
            "release-hash", 13, NOW, false
        )));
        PushGoldenReleaseController controller =
            new PushGoldenReleaseController(service, capabilities);

        var response = controller.materialize(
            PROJECT, PROGRAM, "\"12\"",
            "golden-release-materialize-0001", CORRELATION
        ).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getHeaders().getETag()).isEqualTo("\"13\"");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().itemCount()).isEqualTo(120);
        assertThat(response.getBody().evaluatorCount()).isEqualTo(56);
        verify(capabilities).requireCommandsEnabled(PROJECT);
    }

    @Test
    void recordsTheQaLeadVerdictAsASeparateCommand() {
        PushGoldenReleaseService service = mock(
            PushGoldenReleaseService.class
        );
        PushEvaluatorQualityCapabilitiesService capabilities = mock(
            PushEvaluatorQualityCapabilitiesService.class
        );
        when(capabilities.requireCommandsEnabled(PROJECT))
            .thenReturn(Mono.empty());
        when(service.decide(
            PROJECT, PROGRAM, CANDIDATE, 13, "APPROVED",
            "Golden-набор проверен QA-лидом",
            "golden-release-decision-0001", CORRELATION
        )).thenReturn(Mono.just(new PushGoldenReleasePort.ReleaseDecision(
            DECISION, CANDIDATE, PROGRAM, PROJECT, DATASET, REVISION,
            "APPROVED", "READY_TO_PUBLISH", "PUBLISHED",
            "release-hash", 14, NOW, false
        )));
        PushGoldenReleaseController controller =
            new PushGoldenReleaseController(service, capabilities);

        var response = controller.decide(
            PROJECT, PROGRAM, CANDIDATE, "13",
            "golden-release-decision-0001", CORRELATION,
            new PushGoldenReleaseController.GoldenReleaseDecisionCommandV1(
                "APPROVED", "Golden-набор проверен QA-лидом"
            )
        ).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getHeaders().getETag()).isEqualTo("\"14\"");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().verdict()).isEqualTo("APPROVED");
        assertThat(response.getBody().status()).isEqualTo("PUBLISHED");
        verify(capabilities).requireCommandsEnabled(PROJECT);
    }
}
