package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushGoldenSourceIntentFidelityServiceTest {
    private static final PushGoldenSourceIntentFidelity.Scope SCOPE =
        new PushGoldenSourceIntentFidelity.Scope(
            UUID.fromString("87000000-0000-4000-8000-000000000001"),
            UUID.fromString("87000000-0000-4000-8000-000000000002"),
            UUID.fromString("87000000-0000-4000-8000-000000000003"),
            "TOV_DISPUTED_WORD",
            UUID.fromString("87000000-0000-4000-8000-000000000004")
        );

    @Test
    void refusesWhenPostgresCannotProveTwoFinalIndependentMatches() {
        var port = mock(PushGoldenSourceIntentFidelityPort.class);
        when(port.check(SCOPE)).thenReturn(Mono.just(
            new PushGoldenSourceIntentFidelity.Assessment(false)
        ));

        StepVerifier.create(new PushGoldenSourceIntentFidelityService(port).require(SCOPE))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                var failure = (PushQualityFailure) error;
                assertThat(failure.code())
                    .isEqualTo(PushGoldenSourceIntentFidelity.FAILURE_CODE);
            })
            .verify();
    }

    @Test
    void allowsOnlyAnExplicitlyPassedPostgresAssessment() {
        var port = mock(PushGoldenSourceIntentFidelityPort.class);
        when(port.check(SCOPE)).thenReturn(Mono.just(
            new PushGoldenSourceIntentFidelity.Assessment(true)
        ));

        StepVerifier.create(new PushGoldenSourceIntentFidelityService(port).require(SCOPE))
            .verifyComplete();
    }

    @Test
    void keepsObservationRecordingOnTheDedicatedPort() {
        var port = mock(PushGoldenSourceIntentFidelityPort.class);
        var observation = new PushGoldenSourceIntentFidelity.Observation(
            UUID.fromString("87000000-0000-4000-8000-000000000005"),
            SCOPE,
            UUID.fromString("87000000-0000-4000-8000-000000000006"),
            UUID.fromString("87000000-0000-4000-8000-000000000007"),
            UUID.fromString("87000000-0000-4000-8000-000000000008"),
            PushGoldenSourceIntentFidelity.ReviewerRole.REVIEWER_A,
            PushGoldenSourceIntentFidelity.Verdict.MATCH,
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
            7,
            3,
            java.time.Instant.parse("2026-09-19T00:00:00Z")
        );
        when(port.record(observation)).thenReturn(Mono.empty());

        StepVerifier.create(new PushGoldenSourceIntentFidelityService(port).record(observation))
            .verifyComplete();

        verify(port).record(observation);
    }
}
