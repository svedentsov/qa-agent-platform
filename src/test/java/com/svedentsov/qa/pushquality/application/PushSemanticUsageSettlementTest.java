package com.svedentsov.qa.pushquality.application;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PushSemanticUsageSettlementTest {
    private final SemanticBudgetLedgerPort ledger=mock(SemanticBudgetLedgerPort.class);
    private final PushSemanticStageRuntimeCoordinator runtime=new PushSemanticStageRuntimeCoordinator(
        mock(PushSemanticStageAttemptPort.class),ledger,new PushSemanticRetryPolicy(),new PushSemanticCircuitBreaker(),PushQualityPortTestDoubles.metrics());
    private final PushSemanticStageAttempt attempt=mock(PushSemanticStageAttempt.class);
    private final UUID id=UUID.randomUUID();

    private void running() {
        when(attempt.attemptId()).thenReturn(id);
        when(attempt.status()).thenReturn(PushSemanticStageAttempt.AttemptStatus.RUNNING);
    }

    @ParameterizedTest @ValueSource(booleans={false,true})
    void acceptsExactlyMatchingNewOrReplayedTelemetry(boolean replay) {
        running();
        when(ledger.recordUsage(any())).thenReturn(Mono.just(new SemanticBudgetLedgerPort.UsageWriteResult(id,111,22,replay,Instant.now())));
        assertThat(runtime.recordConfirmedUsage(attempt,111,22).block()).isNull();
        verify(ledger).recordUsage(new SemanticBudgetLedgerPort.UsageTelemetry(id,111,22));
    }

    @ParameterizedTest @ValueSource(strings={"missing","wrong-id","wrong-tokens","unavailable"})
    void cannotCompleteWithMissingOrConflictingLedgerReceipt(String failure) {
        running();
        when(ledger.recordUsage(any())).thenReturn(switch(failure) {
            case "missing" -> Mono.empty();
            case "unavailable" -> Mono.error(new IllegalStateException("OFFLINE_LEDGER_UNAVAILABLE"));
            case "wrong-id" -> Mono.just(new SemanticBudgetLedgerPort.UsageWriteResult(UUID.randomUUID(),111,22,false,Instant.now()));
            default -> Mono.just(new SemanticBudgetLedgerPort.UsageWriteResult(id,112,22,false,Instant.now()));
        });
        assertThatThrownBy(()->runtime.recordConfirmedUsage(attempt,111,22).block()).isInstanceOf(IllegalStateException.class);
    }

    @Test void refusesTerminalAttemptAsNewSettlementAuthority() {
        when(attempt.status()).thenReturn(PushSemanticStageAttempt.AttemptStatus.COMPLETED);
        assertThatThrownBy(()->runtime.recordConfirmedUsage(attempt,111,22).block()).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(ledger);
    }
}
