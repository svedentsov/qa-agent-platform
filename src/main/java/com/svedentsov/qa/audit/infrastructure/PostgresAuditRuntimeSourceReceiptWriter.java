package com.svedentsov.qa.audit.infrastructure;

import com.svedentsov.qa.audit.application.AuditRuntimeSourceReceiptOwnershipValidator;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceipt;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceiptWriter;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.time.ZoneOffset;

@Repository
public class PostgresAuditRuntimeSourceReceiptWriter
        implements AuditRuntimeSourceReceiptWriter {

    private final DatabaseClient databaseClient;
    private final AuditRuntimeSourceReceiptOwnershipValidator ownershipValidator;

    public PostgresAuditRuntimeSourceReceiptWriter(
            DatabaseClient databaseClient,
            AuditRuntimeSourceReceiptOwnershipValidator ownershipValidator
    ) {
        this.databaseClient = databaseClient;
        this.ownershipValidator = ownershipValidator;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Mono<Void> register(AuditRuntimeSourceReceipt receipt) {
        return Mono.defer(() -> insert(ownershipValidator.validate(receipt)));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Mono<Void> registerInCurrentTransaction(
            AuditRuntimeSourceReceipt receipt
    ) {
        return Mono.defer(() -> insert(ownershipValidator.validate(receipt)));
    }

    private Mono<Void> insert(AuditRuntimeSourceReceipt receipt) {
        return databaseClient.sql("""
                        INSERT INTO audit_runtime_source_receipts (
                            producer_id, expected_event_type, occurred_at,
                            source_system, source_record_type, source_record_id, source_sequence
                        ) VALUES (
                            :producerId, :expectedEventType, :occurredAt,
                            :sourceSystem, :sourceRecordType, :sourceRecordId, :sourceSequence
                        )
                        ON CONFLICT (
                            source_system, source_record_type,
                            source_record_id, source_sequence
                        ) DO NOTHING
                        """)
                .bind("producerId", receipt.producerId())
                .bind("expectedEventType", receipt.expectedEventType())
                .bind("occurredAt", receipt.occurredAt().atOffset(ZoneOffset.UTC))
                .bind("sourceSystem", receipt.sourceSystem())
                .bind("sourceRecordType", receipt.sourceRecordType())
                .bind("sourceRecordId", receipt.sourceRecordId())
                .bind("sourceSequence", receipt.sourceSequence())
                .fetch()
                .rowsUpdated()
                .flatMap(rows -> rows == 1
                        ? Mono.empty()
                        : verifyIdempotentReplay(receipt));
    }

    private Mono<Void> verifyIdempotentReplay(
            AuditRuntimeSourceReceipt receipt
    ) {
        return databaseClient.sql("""
                        SELECT EXISTS (
                            SELECT 1
                              FROM audit_runtime_source_receipts
                             WHERE source_system = :sourceSystem
                               AND source_record_type = :sourceRecordType
                               AND source_record_id = :sourceRecordId
                               AND source_sequence = :sourceSequence
                               AND producer_id = :producerId
                               AND expected_event_type = :expectedEventType
                               AND occurred_at = :occurredAt
                        ) AS identical
                        """)
                .bind("sourceSystem", receipt.sourceSystem())
                .bind("sourceRecordType", receipt.sourceRecordType())
                .bind("sourceRecordId", receipt.sourceRecordId())
                .bind("sourceSequence", receipt.sourceSequence())
                .bind("producerId", receipt.producerId())
                .bind("expectedEventType", receipt.expectedEventType())
                .bind(
                        "occurredAt",
                        receipt.occurredAt().atOffset(ZoneOffset.UTC)
                )
                .map((row, metadata) -> Boolean.TRUE.equals(
                        row.get("identical", Boolean.class)
                ))
                .one()
                .flatMap(identical -> identical
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "Runtime source receipt identity was reused "
                                        + "with different content"
                        )));
    }
}
