package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.audit.PushAuditReceipt;
import com.svedentsov.qa.pushquality.application.port.audit.PushAuditReceiptPort;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Registers Push Quality runtime-completeness facts at the domain boundary,
 * independently from the canonical Audit producer.
 *
 * <p>Database repositories call {@link #registerInCurrentTransaction(Event,
 * UUID, Instant)} after their durable mutation. Application boundaries without
 * an existing database transaction use {@link #transactional(Event, UUID,
 * Instant, Mono)} so the receipt and canonical outbox write still fail or
 * commit together.</p>
 */
@Component
public final class PushQualityAuditReceiptBoundary {

    public static final String PRODUCER_ID = "pushquality-boundary";
    public static final String SOURCE_SYSTEM = "pushquality";
    public static final long SOURCE_SEQUENCE = 0L;

    private final PushAuditReceiptPort receipts;
    private final TransactionalOperator transactions;

    @Autowired
    public PushQualityAuditReceiptBoundary(
        PushAuditReceiptPort receipts,
        ReactiveTransactionManager transactionManager
    ) {
        this(
            receipts,
            TransactionalOperator.create(transactionManager)
        );
    }

    PushQualityAuditReceiptBoundary(
        PushAuditReceiptPort receipts,
        TransactionalOperator transactions
    ) {
        this.receipts = Objects.requireNonNull(receipts, "receipts");
        this.transactions = Objects.requireNonNull(
            transactions,
            "transactions"
        );
    }

    public Mono<Void> registerInCurrentTransaction(
        Event event,
        UUID sourceId,
        Instant occurredAt
    ) {
        return receipts.registerInCurrentTransaction(
            receipt(event, sourceId, occurredAt)
        );
    }

    public <T> Mono<T> transactional(
        Event event,
        UUID sourceId,
        Instant occurredAt,
        Mono<T> canonicalProjection
    ) {
        Objects.requireNonNull(
            canonicalProjection,
            "canonicalProjection"
        );
        return transactions.transactional(
            registerInCurrentTransaction(event, sourceId, occurredAt)
                .then(canonicalProjection)
        );
    }

    public static PushAuditReceipt receipt(
        Event event,
        UUID sourceId,
        Instant occurredAt
    ) {
        Event requiredEvent = Objects.requireNonNull(event, "event");
        UUID requiredSourceId = Objects.requireNonNull(sourceId, "sourceId");
        return new PushAuditReceipt(
            PRODUCER_ID,
            requiredEvent.eventType,
            Objects.requireNonNull(occurredAt, "occurredAt"),
            SOURCE_SYSTEM,
            requiredEvent.recordType,
            requiredSourceId + ":" + requiredEvent.sourceLabel,
            SOURCE_SEQUENCE
        );
    }

    public enum Event {
        UPLOAD_COMPLETED(
            "pushquality.upload.completed",
            "push_evaluation_lifecycle_event"
        ),
        PREFLIGHT_COMPLETED(
            "pushquality.preflight.completed",
            "push_evaluation_lifecycle_event"
        ),
        PREFLIGHT_FAILED(
            "pushquality.preflight.failed",
            "push_evaluation_lifecycle_event"
        ),
        EVALUATION_STARTED(
            "pushquality.evaluation.started",
            "push_evaluation_lifecycle_event"
        ),
        CORRECTED_RUN_ADMITTED(
            "pushquality.corrected_run.admitted",
            "push_corrected_run_input"
        ),
        ROW_EVALUATION_STARTED(
            "pushquality.row_evaluation.started",
            "push_row_evaluation_command"
        ),
        ROW_EVALUATION_RETRY_REQUESTED(
            "pushquality.row_evaluation.retry_requested",
            "push_row_evaluation_command"
        ),
        ROW_EVALUATION_CANCELLED(
            "pushquality.row_evaluation.cancelled",
            "push_row_evaluation_command"
        ),
        ROW_EVALUATION_COMPLETED(
            "pushquality.row_evaluation.completed",
            "push_row_evaluation_attempt"
        ),
        ROW_EVALUATION_FAILED(
            "pushquality.row_evaluation.failed",
            "push_row_evaluation_attempt"
        ),
        EXPORT_REQUESTED(
            "pushquality.export.requested",
            "push_export_lifecycle_event"
        ),
        EXPORT_COMPLETED(
            "pushquality.export.completed",
            "push_export_lifecycle_event"
        ),
        DATASET_CREATED(
            "pushquality.dataset.created",
            "push_dataset_mutation"
        ),
        DATASET_UPDATED(
            "pushquality.dataset.updated",
            "push_dataset_mutation"
        ),
        DATASET_ARCHIVED(
            "pushquality.dataset.archived",
            "push_dataset_mutation"
        ),
        DATASET_RESTORED(
            "pushquality.dataset.restored",
            "push_dataset_mutation"
        ),
        DATASET_DELETED(
            "pushquality.dataset.deleted",
            "push_dataset_mutation"
        ),
        DATASET_ITEM_CREATED(
            "pushquality.dataset.item.created",
            "push_dataset_mutation"
        ),
        DATASET_ITEM_UPDATED(
            "pushquality.dataset.item.updated",
            "push_dataset_mutation"
        ),
        DATASET_ITEM_ARCHIVED(
            "pushquality.dataset.item.archived",
            "push_dataset_mutation"
        ),
        DATASET_ITEM_RESTORED(
            "pushquality.dataset.item.restored",
            "push_dataset_mutation"
        ),
        DATASET_ITEM_DELETED(
            "pushquality.dataset.item.deleted",
            "push_dataset_mutation"
        ),
        DATASET_ITEM_LABELED(
            "pushquality.dataset.item.labeled",
            "push_dataset_mutation"
        ),
        DATASET_ITEM_REVIEWED(
            "pushquality.dataset.item.reviewed",
            "push_dataset_mutation"
        ),
        DATASET_ITEM_ADJUDICATED(
            "pushquality.dataset.item.adjudicated",
            "push_dataset_mutation"
        ),
        DATASET_READY_PUBLISHED(
            "pushquality.dataset.ready.published",
            "push_dataset_manifest"
        ),
        DATASET_REVISION_CREATED(
            "pushquality.dataset.revision.created",
            "push_dataset_revision"
        );

        private final String eventType;
        private final String recordType;
        private final String sourceLabel;

        Event(String eventType, String recordType) {
            this.eventType = eventType;
            this.recordType = recordType;
            this.sourceLabel = name();
        }
    }
}
