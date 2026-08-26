package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenReadinessPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenReadinessService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushGoldenReadinessControllerTest {

    @Test
    void assessesClosedWaveOnlyBehindCommandGate() {
        UUID projectId = UUID.fromString(
            "76120000-0000-4000-8000-000000000001"
        );
        UUID programId = UUID.fromString(
            "76120000-0000-4000-8000-000000000002"
        );
        UUID correlationId = UUID.fromString(
            "76120000-0000-4000-8000-000000000003"
        );
        Instant now = Instant.parse("2026-09-01T01:30:00Z");
        PushGoldenReadinessService service =
            mock(PushGoldenReadinessService.class);
        PushEvaluatorQualityCapabilitiesService capabilities =
            mock(PushEvaluatorQualityCapabilitiesService.class);
        when(capabilities.requireCommandsEnabled(projectId))
            .thenReturn(Mono.empty());
        when(service.assess(
            projectId, programId, 7, "golden-readiness-key-0001",
            correlationId
        )).thenReturn(Mono.just(new PushGoldenReadinessPort.AssessmentResult(
            programId, projectId, "LABELING", 56, 0, 56,
            120, 180, "EXPAND_BY_60", 8, now, false
        )));
        PushGoldenReadinessController controller =
            new PushGoldenReadinessController(service, capabilities);

        var response = controller.assess(
            projectId, programId, "\"7\"",
            "golden-readiness-key-0001", correlationId
        ).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getHeaders().getETag()).isEqualTo("\"8\"");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().evaluatorCount()).isEqualTo(56);
        assertThat(response.getBody().recommendation()).isEqualTo("EXPAND_BY_60");
        assertThat(response.getBody().nextTarget()).isEqualTo(180);
        verify(capabilities).requireCommandsEnabled(projectId);
        verify(service).assess(
            projectId, programId, 7, "golden-readiness-key-0001",
            correlationId
        );
    }

    @Test
    void expandsEveryEvaluatorQueueAsASeparateCommand() {
        UUID projectId = UUID.fromString(
            "76130000-0000-4000-8000-000000000001"
        );
        UUID programId = UUID.fromString(
            "76130000-0000-4000-8000-000000000002"
        );
        Instant now = Instant.parse("2026-09-01T01:31:00Z");
        PushGoldenReadinessService service =
            mock(PushGoldenReadinessService.class);
        PushEvaluatorQualityCapabilitiesService capabilities =
            mock(PushEvaluatorQualityCapabilitiesService.class);
        when(capabilities.requireCommandsEnabled(projectId))
            .thenReturn(Mono.empty());
        when(service.expand(
            projectId, programId, 8, "golden-expansion-key-0001", null
        )).thenReturn(Mono.just(new PushGoldenReadinessPort.ExpansionResult(
            programId, projectId, "LABELING", 56,
            120, 180, 3_360, 9, now, false
        )));
        PushGoldenReadinessController controller =
            new PushGoldenReadinessController(service, capabilities);

        var response = controller.expand(
            projectId, programId, "8", "golden-expansion-key-0001", null
        ).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getHeaders().getETag()).isEqualTo("\"9\"");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().previousTarget()).isEqualTo(120);
        assertThat(response.getBody().expandedTarget()).isEqualTo(180);
        assertThat(response.getBody().addedUnits()).isEqualTo(3_360);
        verify(capabilities).requireCommandsEnabled(projectId);
        verify(service).expand(
            projectId, programId, 8, "golden-expansion-key-0001", null
        );
    }

    @Test
    void disabledCommandGateNeverCallsReadinessService() {
        UUID projectId = UUID.randomUUID();
        PushGoldenReadinessService service =
            mock(PushGoldenReadinessService.class);
        PushEvaluatorQualityCapabilitiesService capabilities =
            mock(PushEvaluatorQualityCapabilitiesService.class);
        when(capabilities.requireCommandsEnabled(projectId))
            .thenReturn(Mono.error(new IllegalStateException("disabled")));
        PushGoldenReadinessController controller =
            new PushGoldenReadinessController(service, capabilities);

        StepVerifier.create(controller.assess(
            projectId, UUID.randomUUID(), "1",
            "golden-readiness-key-0002", null
        )).expectErrorMessage("disabled").verify();

        verifyNoInteractions(service);
    }
}
