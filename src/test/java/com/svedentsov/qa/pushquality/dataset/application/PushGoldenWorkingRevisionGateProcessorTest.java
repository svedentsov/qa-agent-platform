package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.dataset.domain.PushGoldenWorkingRevisionGate.State;
import com.svedentsov.qa.pushquality.dataset.domain.PushGoldenWorkingRevisionGate.Summary;
import com.svedentsov.qa.pushquality.dataset.domain.PushGoldenWorkingRevisionGate.View;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PushGoldenWorkingRevisionGateProcessorTest {
    private static final Instant NOW = Instant.parse("2026-09-14T05:10:00Z");
    private final ObjectMapper mapper = new ObjectMapper();
    private final PushGoldenWorkingRevisionGatePort gates = mock(
        PushGoldenWorkingRevisionGatePort.class
    );
    private final PushGoldenWorkingRevisionGateProcessor processor =
        new PushGoldenWorkingRevisionGateProcessor(
            gates, Clock.fixed(NOW, ZoneOffset.UTC), "worker-a"
        );

    @Test
    void recordsReadinessPassOnlyAfterExactCompleteEvidence() throws Exception {
        var claimed = claimed("COMPLETED", null, 600, 600, 600, 600, 600,
            600, 600, 0, 600, 600);
        when(gates.discoverMissing()).thenReturn(Mono.just(1L));
        when(gates.claimNext(eq("worker-a"), any())).thenReturn(Mono.just(claimed));
        when(gates.finish(eq(claimed), eq("worker-a"), eq(true), isNull(),
            any(), eq(NOW))).thenReturn(Mono.just(terminal(claimed.gate(), true, null)));

        StepVerifier.create(processor.processNext()).expectNext(true).verifyComplete();

        ArgumentCaptor<Summary> summary = ArgumentCaptor.forClass(Summary.class);
        verify(gates).finish(eq(claimed), eq("worker-a"), eq(true), isNull(),
            summary.capture(), eq(NOW));
        assertThat(summary.getValue()).isEqualTo(
            new Summary(600, 600, 600, 600, 600, 600, 600)
        );
    }

    @Test
    void failsClosedWhenRequiredTargetIsNotReached() throws Exception {
        var claimed = claimed("COMPLETED", null, 600, 120, 120, 120, 120,
            120, 120, 0, 120, 120);
        when(gates.discoverMissing()).thenReturn(Mono.just(1L));
        when(gates.claimNext(anyString(), any())).thenReturn(Mono.just(claimed));
        when(gates.finish(eq(claimed), anyString(), eq(false),
            eq("GOLDEN_WORKING_REQUIRED_TARGET_NOT_REACHED"), any(), eq(NOW)))
            .thenReturn(Mono.just(terminal(
                claimed.gate(), false,
                "GOLDEN_WORKING_REQUIRED_TARGET_NOT_REACHED"
            )));

        StepVerifier.create(processor.processNext()).expectNext(true).verifyComplete();

        verify(gates).finish(eq(claimed), eq("worker-a"), eq(false),
            eq("GOLDEN_WORKING_REQUIRED_TARGET_NOT_REACHED"), any(), eq(NOW));
    }

    @Test
    void preservesSafeTerminalRunFailureInsteadOfReclassifyingIt() throws Exception {
        var claimed = claimed("FAILED", "PUSH_PROVIDER_TIMEOUT", 600, 600,
            600, 600, 600, 0, 600, 4, 0, 0);
        when(gates.discoverMissing()).thenReturn(Mono.just(0L));
        when(gates.claimNext(anyString(), any())).thenReturn(Mono.just(claimed));
        when(gates.finish(eq(claimed), anyString(), eq(false),
            eq("PUSH_PROVIDER_TIMEOUT"), any(), eq(NOW)))
            .thenReturn(Mono.just(terminal(
                claimed.gate(), false, "PUSH_PROVIDER_TIMEOUT"
            )));

        StepVerifier.create(processor.processNext()).expectNext(true).verifyComplete();

        verify(gates).finish(eq(claimed), eq("worker-a"), eq(false),
            eq("PUSH_PROVIDER_TIMEOUT"), any(), eq(NOW));
    }

    @Test
    void remainsIdleWhenNoTerminalGateCanBeClaimed() {
        when(gates.discoverMissing()).thenReturn(Mono.just(0L));
        when(gates.claimNext(anyString(), any())).thenReturn(Mono.empty());

        StepVerifier.create(processor.processNext()).expectNext(false).verifyComplete();

        verify(gates, never()).finish(any(), anyString(), anyBoolean(),
            any(), any(), any());
    }

    private PushGoldenWorkingRevisionGatePort.Claimed claimed(
        String status,
        String failure,
        int required,
        int immutable,
        int labeled,
        int exactOracle,
        int distinct,
        int runItems,
        int completed,
        int failed,
        int evaluated,
        int matches
    ) throws Exception {
        View gate = view(State.EVALUATING, null, null);
        return new PushGoldenWorkingRevisionGatePort.Claimed(
            gate, 3, status, failure, runItems, completed, failed,
            mapper.readTree("""
                {"evaluators":{"TOV_LETTER_YO":{
                  "evaluated":%d,"exactDecisionMatches":%d,
                  "exactDecisionAccuracy":%s
                }}}
                """.formatted(evaluated, matches,
                    evaluated > 0 && evaluated == matches ? "1.0" : "0.0")),
            required, 7, immutable, labeled, exactOracle, distinct
        );
    }

    private static View terminal(View source, boolean passed, String failure) {
        return view(
            passed ? State.READINESS_PASSED : State.READINESS_FAILED,
            failure, new Summary(600, 600, 600, 600, 600, 600, 600)
        );
    }

    private static View view(State state, String failure, Summary summary) {
        return new View(
            UUID.fromString("10000000-0000-0000-0000-000000000001"),
            UUID.fromString("10000000-0000-0000-0000-000000000002"),
            UUID.fromString("10000000-0000-0000-0000-000000000003"),
            UUID.fromString("10000000-0000-0000-0000-000000000004"),
            UUID.fromString("10000000-0000-0000-0000-000000000005"),
            7, "a".repeat(64), "TOV_LETTER_YO",
            UUID.fromString("10000000-0000-0000-0000-000000000006"),
            UUID.fromString("10000000-0000-0000-0000-000000000007"),
            UUID.fromString("10000000-0000-0000-0000-000000000008"),
            state, failure, summary, state == State.EVALUATING ? 2 : 3,
            NOW.minusSeconds(60), NOW,
            state == State.EVALUATING ? null : NOW,
            null
        );
    }
}
