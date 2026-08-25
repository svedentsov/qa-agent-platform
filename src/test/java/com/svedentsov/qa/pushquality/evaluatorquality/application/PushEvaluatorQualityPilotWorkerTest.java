package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunService;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPilotPort.PilotSlot;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ComparisonSide;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.EvaluatorVersionRef;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.RunSlotStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluatorQualityPilotWorkerTest {

    private static final Instant NOW = Instant.parse("2026-08-30T10:00:00Z");
    private PushEvaluatorQualityPilotPort pilots;
    private PushDatasetTestRunService runs;
    private PushEvaluatorQualityPilotWorker worker;

    @BeforeEach
    void setUp() {
        pilots = mock(PushEvaluatorQualityPilotPort.class);
        runs = mock(PushDatasetTestRunService.class);
        when(pilots.refreshNextActiveSlot(NOW)).thenReturn(Mono.empty());
        when(pilots.findNextAggregating()).thenReturn(Mono.empty());
        worker = new PushEvaluatorQualityPilotWorker(
            pilots, mock(PushEvaluatorQualityPilotService.class), runs,
            Clock.fixed(NOW, ZoneOffset.UTC), "pilot-worker-test"
        );
    }

    @Test
    void rejectsClaimWhoseDurableLaunchKeyHashDoesNotMatch() {
        PilotSlot claimed = slot("b".repeat(64));
        when(pilots.claimNextReserved(
            "pilot-worker-test", NOW, Duration.ofMinutes(5)
        )).thenReturn(Mono.just(claimed));
        when(pilots.failLaunch(
            claimed.id(), claimed.fencingToken(), "pilot-worker-test",
            "PILOT_SLOT_IDEMPOTENCY_HASH_MISMATCH", NOW
        )).thenReturn(Mono.just(claimed));

        StepVerifier.create(worker.performOne())
            .expectNext(true)
            .verifyComplete();

        verify(runs, never()).launchExactSingleEvaluatorForQualityWorker(
            any(), any(), anyString(), any()
        );
        verify(pilots).failLaunch(
            claimed.id(), claimed.fencingToken(), "pilot-worker-test",
            "PILOT_SLOT_IDEMPOTENCY_HASH_MISMATCH", NOW
        );
    }

    @Test
    void noAvailableActionCompletesWithoutMutation() {
        when(pilots.claimNextReserved(
            "pilot-worker-test", NOW, Duration.ofMinutes(5)
        )).thenReturn(Mono.empty());

        StepVerifier.create(worker.performOne())
            .expectNext(false)
            .verifyComplete();
        assertThat(PushEvaluatorQualityPilotWorker.launchKey(uuid(1)))
            .isEqualTo("push-evaluator-quality-pilot-slot-launch-v1:" + uuid(1));
    }

    private static PilotSlot slot(String idempotencyHash) {
        UUID slotId = uuid(1);
        return new PilotSlot(
            slotId, uuid(2), uuid(3), "TOV_TITLE_LENGTH",
            ComparisonSide.CANDIDATE, uuid(4), uuid(5), uuid(6),
            new EvaluatorVersionRef(uuid(7), 2, "a".repeat(64), "author"),
            "c".repeat(64), idempotencyHash, RunSlotStatus.RESERVED,
            null, null, "pilot-worker-test", NOW.plusSeconds(300),
            1, 2, 1, null
        );
    }

    private static UUID uuid(int suffix) {
        return UUID.fromString(
            "75220000-0000-0000-0000-" + String.format("%012d", suffix)
        );
    }
}
