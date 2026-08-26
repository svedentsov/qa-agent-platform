package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceipt;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceiptWriter;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushQualityAuditReceiptBoundaryTest {

    private static final Instant OCCURRED_AT =
            Instant.parse("2026-07-28T09:00:00Z");

    @Test
    void allLifecycleFactsUseExactPrivacyMinimalSourceCoordinates() {
        UUID runId = UUID.randomUUID();
        UUID correctedRunId = UUID.randomUUID();
        UUID exportId = UUID.randomUUID();
        UUID commandId = UUID.randomUUID();
        UUID retryCommandId = UUID.randomUUID();
        UUID cancelCommandId = UUID.randomUUID();
        UUID completedAttemptId = UUID.randomUUID();
        UUID failedAttemptId = UUID.randomUUID();

        assertThat(List.of(
                PushQualityAuditReceiptBoundary.receipt(
                        PushQualityAuditReceiptBoundary.Event.UPLOAD_COMPLETED,
                        runId,
                        OCCURRED_AT
                ),
                PushQualityAuditReceiptBoundary.receipt(
                        PushQualityAuditReceiptBoundary.Event
                                .PREFLIGHT_COMPLETED,
                        runId,
                        OCCURRED_AT
                ),
                PushQualityAuditReceiptBoundary.receipt(
                        PushQualityAuditReceiptBoundary.Event.PREFLIGHT_FAILED,
                        runId,
                        OCCURRED_AT
                ),
                PushQualityAuditReceiptBoundary.receipt(
                        PushQualityAuditReceiptBoundary.Event
                                .EVALUATION_STARTED,
                        runId,
                        OCCURRED_AT
                ),
                PushQualityAuditReceiptBoundary.receipt(
                        PushQualityAuditReceiptBoundary.Event
                                .CORRECTED_RUN_ADMITTED,
                        correctedRunId,
                        OCCURRED_AT
                ),
                PushQualityAuditReceiptBoundary.receipt(
                        PushQualityAuditReceiptBoundary.Event
                                .ROW_EVALUATION_STARTED,
                        commandId,
                        OCCURRED_AT
                ),
                PushQualityAuditReceiptBoundary.receipt(
                        PushQualityAuditReceiptBoundary.Event
                                .ROW_EVALUATION_RETRY_REQUESTED,
                        retryCommandId,
                        OCCURRED_AT
                ),
                PushQualityAuditReceiptBoundary.receipt(
                        PushQualityAuditReceiptBoundary.Event
                                .ROW_EVALUATION_CANCELLED,
                        cancelCommandId,
                        OCCURRED_AT
                ),
                PushQualityAuditReceiptBoundary.receipt(
                        PushQualityAuditReceiptBoundary.Event
                                .ROW_EVALUATION_COMPLETED,
                        completedAttemptId,
                        OCCURRED_AT
                ),
                PushQualityAuditReceiptBoundary.receipt(
                        PushQualityAuditReceiptBoundary.Event
                                .ROW_EVALUATION_FAILED,
                        failedAttemptId,
                        OCCURRED_AT
                ),
                PushQualityAuditReceiptBoundary.receipt(
                        PushQualityAuditReceiptBoundary.Event.EXPORT_REQUESTED,
                        exportId,
                        OCCURRED_AT
                ),
                PushQualityAuditReceiptBoundary.receipt(
                        PushQualityAuditReceiptBoundary.Event.EXPORT_COMPLETED,
                        exportId,
                        OCCURRED_AT
                )
        )).containsExactly(
                receipt(
                        "pushquality.upload.completed",
                        "push_evaluation_lifecycle_event",
                        runId + ":UPLOAD_COMPLETED"
                ),
                receipt(
                        "pushquality.preflight.completed",
                        "push_evaluation_lifecycle_event",
                        runId + ":PREFLIGHT_COMPLETED"
                ),
                receipt(
                        "pushquality.preflight.failed",
                        "push_evaluation_lifecycle_event",
                        runId + ":PREFLIGHT_FAILED"
                ),
                receipt(
                        "pushquality.evaluation.started",
                        "push_evaluation_lifecycle_event",
                        runId + ":EVALUATION_STARTED"
                ),
                receipt(
                        "pushquality.corrected_run.admitted",
                        "push_corrected_run_input",
                        correctedRunId + ":CORRECTED_RUN_ADMITTED"
                ),
                receipt(
                        "pushquality.row_evaluation.started",
                        "push_row_evaluation_command",
                        commandId + ":ROW_EVALUATION_STARTED"
                ),
                receipt(
                        "pushquality.row_evaluation.retry_requested",
                        "push_row_evaluation_command",
                        retryCommandId
                                + ":ROW_EVALUATION_RETRY_REQUESTED"
                ),
                receipt(
                        "pushquality.row_evaluation.cancelled",
                        "push_row_evaluation_command",
                        cancelCommandId + ":ROW_EVALUATION_CANCELLED"
                ),
                receipt(
                        "pushquality.row_evaluation.completed",
                        "push_row_evaluation_attempt",
                        completedAttemptId
                                + ":ROW_EVALUATION_COMPLETED"
                ),
                receipt(
                        "pushquality.row_evaluation.failed",
                        "push_row_evaluation_attempt",
                        failedAttemptId + ":ROW_EVALUATION_FAILED"
                ),
                receipt(
                        "pushquality.export.requested",
                        "push_export_lifecycle_event",
                        exportId + ":EXPORT_REQUESTED"
                ),
                receipt(
                        "pushquality.export.completed",
                        "push_export_lifecycle_event",
                        exportId + ":EXPORT_COMPLETED"
                )
        );
    }

    @Test
    void canonicalNoopStillRegistersReceiptAtIndependentBoundary() {
        AuditRuntimeSourceReceiptWriter writer =
                mock(AuditRuntimeSourceReceiptWriter.class);
        TransactionalOperator transactions =
                mock(TransactionalOperator.class);
        when(writer.registerInCurrentTransaction(any()))
                .thenReturn(Mono.empty());
        when(transactions.transactional(any(Mono.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        PushQualityAuditReceiptBoundary boundary =
                new PushQualityAuditReceiptBoundary(writer, transactions);
        UUID runId = UUID.randomUUID();

        StepVerifier.create(boundary.transactional(
                        PushQualityAuditReceiptBoundary.Event.PREFLIGHT_FAILED,
                        runId,
                        OCCURRED_AT,
                        Mono.empty()
                ))
                .verifyComplete();

        ArgumentCaptor<AuditRuntimeSourceReceipt> receipt =
                ArgumentCaptor.forClass(AuditRuntimeSourceReceipt.class);
        verify(writer, times(1))
                .registerInCurrentTransaction(receipt.capture());
        assertThat(receipt.getValue()).isEqualTo(receipt(
                "pushquality.preflight.failed",
                "push_evaluation_lifecycle_event",
                runId + ":PREFLIGHT_FAILED"
        ));
    }

    private AuditRuntimeSourceReceipt receipt(
            String eventType,
            String recordType,
            String recordId
    ) {
        return new AuditRuntimeSourceReceipt(
                PushQualityAuditReceiptBoundary.PRODUCER_ID,
                eventType,
                OCCURRED_AT,
                PushQualityAuditReceiptBoundary.SOURCE_SYSTEM,
                recordType,
                recordId,
                PushQualityAuditReceiptBoundary.SOURCE_SEQUENCE
        );
    }
}
