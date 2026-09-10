package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetMutationPort;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;

@Repository
public class PostgresPushDatasetMutationRepository implements PushDatasetMutationPort {
    private final DatabaseClient database;
    private final ObjectMapper mapper;
    private final TransactionalOperator transactions;

    public PostgresPushDatasetMutationRepository(
        DatabaseClient database, ObjectMapper mapper, ReactiveTransactionManager transactionManager
    ) {
        this.database = database;
        this.mapper = mapper.copy();
        this.transactions = TransactionalOperator.create(transactionManager);
    }

    @Override
    public <T> Mono<T> execute(Identity identity, Class<T> responseType, Supplier<Mono<T>> mutation) {
        Mono<T> work = database.sql("SELECT pg_advisory_xact_lock(hashtextextended(:keyHash, 806))")
            .bind("keyHash", identity.keyHash()).fetch().rowsUpdated()
            .then(database.sql("""
                SELECT operation, project_id, dataset_id, actor_id, request_hash, response_json::text AS response
                FROM push_quality_dataset_mutation_receipts WHERE idempotency_key_hash = :keyHash
                """).bind("keyHash", identity.keyHash())
                .map((row, metadata) -> new Stored(
                    row.get("operation", String.class), row.get("project_id", UUID.class),
                    row.get("dataset_id", UUID.class), row.get("actor_id", String.class),
                    row.get("request_hash", String.class), row.get("response", String.class)
                )).one().map(Optional::of).defaultIfEmpty(Optional.empty()))
            .flatMap(stored -> {
                if (stored.isPresent()) {
                    Stored receipt = stored.get();
                    if (!receipt.operation().equals(identity.operation())
                        || !receipt.projectId().equals(identity.projectId())
                        || !Objects.equals(receipt.datasetId(), identity.datasetId())
                        || !receipt.actor().equals(identity.actor())
                        || !receipt.requestHash().equals(identity.requestHash())) {
                        return Mono.error(new PushQualityFailure(CONFLICT,
                            "PUSH_DATASET_MUTATION_IDEMPOTENCY_CONFLICT"));
                    }
                    return Mono.fromCallable(() -> mapper.readValue(receipt.response(), responseType));
                }
                return Mono.defer(mutation)
                    .switchIfEmpty(Mono.error(new IllegalStateException("PUSH_DATASET_MUTATION_RESULT_MISSING")))
                    .flatMap(result -> insertReceipt(identity, result).thenReturn(result));
            });
        // Collect after transaction completion: no caller receives success before commit.
        return transactions.execute(ignored -> work).single();
    }

    private Mono<Void> insertReceipt(Identity identity, Object response) {
        return Mono.fromCallable(() -> mapper.writeValueAsString(response)).flatMap(json -> {
            DatabaseClient.GenericExecuteSpec insert = database.sql("""
                INSERT INTO push_quality_dataset_mutation_receipts (
                    idempotency_key_hash, operation, project_id, dataset_id,
                    actor_id, request_hash, response_json
                ) VALUES (:keyHash, :operation, :projectId, :datasetId, :actor, :requestHash, :response)
                """)
                .bind("keyHash", identity.keyHash()).bind("operation", identity.operation())
                .bind("projectId", identity.projectId()).bind("actor", identity.actor())
                .bind("requestHash", identity.requestHash()).bind("response", Json.of(json));
            insert = identity.datasetId() == null ? insert.bindNull("datasetId", UUID.class)
                : insert.bind("datasetId", identity.datasetId());
            return insert.fetch().rowsUpdated().then();
        });
    }

    private record Stored(
        String operation, UUID projectId, UUID datasetId, String actor, String requestHash, String response
    ) { }
}
