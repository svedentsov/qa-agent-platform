package com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local;

import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** PostgreSQL-реализация неизменяемого источника квитанций локального браузера. */
public final class PostgresExploratoryBrowserReceiptLedger implements ExploratoryBrowserReceiptLedger {

    private final DatabaseClient database;

    public PostgresExploratoryBrowserReceiptLedger(DatabaseClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    @Override
    public Mono<StoredReceipt> append(AppendCommand command) {
        AppendCommand value = Objects.requireNonNull(command, "command");
        return database.sql("""
                SELECT stored_receipt_id
                FROM append_j4_local_browser_receipt(
                    :operation, :receiptId, :workspaceId, :journeyId, :runId, :sessionId,
                    :idempotencyKey, :requestHash, :requestJson, :claimHash, :claimJson,
                    :documentHash, :createdAt
                )
                """)
                .bind("operation", value.operation().name())
                .bind("receiptId", value.receiptId())
                .bind("workspaceId", value.workspaceId())
                .bind("journeyId", value.journeyId())
                .bind("runId", value.runId())
                .bind("sessionId", value.sessionId())
                .bind("idempotencyKey", value.idempotencyKey())
                .bind("requestHash", value.requestHash())
                .bind("requestJson", value.requestJson())
                .bind("claimHash", value.claimHash())
                .bind("claimJson", value.claimJson())
                .bind("documentHash", value.documentHash())
                .bind("createdAt", value.createdAt())
                .map((row, metadata) -> row.get("stored_receipt_id", UUID.class))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException("J4_LOCAL_RECEIPT_NOT_STORED")))
                .flatMap(id -> findById(value.operation(), id))
                .switchIfEmpty(Mono.error(new IllegalStateException("J4_LOCAL_RECEIPT_SOURCE_MISSING")))
                .flatMap(stored -> stored.matches(value)
                        ? Mono.just(stored)
                        : Mono.error(new IllegalStateException("J4_LOCAL_RECEIPT_IDEMPOTENCY_CONFLICT")));
    }

    @Override
    public Mono<StoredReceipt> findById(Operation operation, UUID receiptId) {
        if (operation == null || receiptId == null) return Mono.empty();
        return select("operation = :operation AND receipt_id = :receiptId")
                .bind("operation", operation.name())
                .bind("receiptId", receiptId)
                .map(this::map)
                .one();
    }

    @Override
    public Mono<StoredReceipt> findByKey(Operation operation, UUID workspaceId, String idempotencyKey) {
        if (operation == null || workspaceId == null || idempotencyKey == null || idempotencyKey.isBlank()) {
            return Mono.empty();
        }
        return select("operation = :operation AND workspace_id = :workspaceId AND idempotency_key = :key")
                .bind("operation", operation.name())
                .bind("workspaceId", workspaceId)
                .bind("key", idempotencyKey)
                .map(this::map)
                .one();
    }

    private DatabaseClient.GenericExecuteSpec select(String predicate) {
        return database.sql("""
                SELECT operation, receipt_id, workspace_id, journey_id, run_id, session_id,
                       idempotency_key, request_hash, request_json, claim_hash, claim_json,
                       document_hash, created_at
                FROM agent_j4_local_browser_receipts
                WHERE """ + predicate);
    }

    private StoredReceipt map(io.r2dbc.spi.Row row, io.r2dbc.spi.RowMetadata metadata) {
        return new StoredReceipt(
                Operation.valueOf(row.get("operation", String.class)),
                row.get("receipt_id", UUID.class),
                row.get("workspace_id", UUID.class),
                row.get("journey_id", UUID.class),
                row.get("run_id", UUID.class),
                row.get("session_id", UUID.class),
                row.get("idempotency_key", String.class),
                row.get("request_hash", String.class),
                row.get("request_json", String.class),
                row.get("claim_hash", String.class),
                row.get("claim_json", String.class),
                row.get("document_hash", String.class),
                row.get("created_at", Instant.class));
    }
}
