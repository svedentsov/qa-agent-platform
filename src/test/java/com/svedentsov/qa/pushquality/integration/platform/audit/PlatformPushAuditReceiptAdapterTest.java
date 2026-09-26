package com.svedentsov.qa.pushquality.integration.platform.audit;

import com.svedentsov.qa.pushquality.application.port.audit.PushAuditReceipt;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceipt;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceiptWriter;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PlatformPushAuditReceiptAdapterTest {

    @Test
    void mapsOwnedReceiptIntoTheHostCurrentTransactionOperation() {
        AuditRuntimeSourceReceiptWriter writer =
            mock(AuditRuntimeSourceReceiptWriter.class);
        when(writer.registerInCurrentTransaction(any())).thenReturn(Mono.empty());
        PlatformPushAuditReceiptAdapter adapter =
            new PlatformPushAuditReceiptAdapter(writer);
        PushAuditReceipt receipt = new PushAuditReceipt(
            "pushquality-boundary",
            "pushquality.evaluation.started",
            Instant.parse("2026-09-24T12:00:00Z"),
            "pushquality",
            "push_evaluation_lifecycle_event",
            "run-1:EVALUATION_STARTED",
            0L
        );

        StepVerifier.create(adapter.registerInCurrentTransaction(receipt))
            .verifyComplete();

        ArgumentCaptor<AuditRuntimeSourceReceipt> mapped =
            ArgumentCaptor.forClass(AuditRuntimeSourceReceipt.class);
        verify(writer).registerInCurrentTransaction(mapped.capture());
        verify(writer, never()).register(any());
        assertThat(mapped.getValue()).isEqualTo(new AuditRuntimeSourceReceipt(
            receipt.producerId(),
            receipt.expectedEventType(),
            receipt.occurredAt(),
            receipt.sourceSystem(),
            receipt.sourceRecordType(),
            receipt.sourceRecordId(),
            receipt.sourceSequence()
        ));
    }
}
