package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

@Component
final class PostgresCanaryOperationalStore
        implements CanaryAuthorityReceiptStore, CanaryRouteOutcomeStore {

    private final DatabaseClient databaseClient;
    private final ObjectMapper mapper;
    private final CanaryHashing hashing;

    PostgresCanaryOperationalStore(
            DatabaseClient databaseClient,
            ObjectMapper mapper,
            CanaryHashing hashing
    ) {
        this.databaseClient = databaseClient;
        this.mapper = mapper;
        this.hashing = hashing;
    }

    @Override
    public Mono<CanaryOperationalRecords.AuthorityReceipt> append(
            CanaryOperationalRecords.AuthorityReceipt receipt
    ) {
        CanaryHashing.EncodedDocument document = hashing.encode(receipt);
        return databaseClient.sql("SELECT receipt_json FROM append_agent_improvement_canary_authority_receipt(:json, :hash)")
                .bind("json", document.json())
                .bind("hash", document.documentHash())
                .map((row, metadata) -> read(
                        row.get("receipt_json", String.class),
                        CanaryOperationalRecords.AuthorityReceipt.class))
                .one();
    }

    @Override
    public Mono<CanaryOperationalRecords.AuthorityReceipt> find(String receiptId) {
        return databaseClient.sql("""
                        SELECT receipt_json
                        FROM agent_improvement_canary_authority_receipts
                        WHERE receipt_id = :receiptId
                        """)
                .bind("receiptId", receiptId)
                .map((row, metadata) -> read(
                        row.get("receipt_json", String.class),
                        CanaryOperationalRecords.AuthorityReceipt.class))
                .one();
    }

    @Override
    public Mono<CanaryOperationalRecords.AuthorityReceipt> find(
            CanaryOperationalRecords.AuthorityReceiptKind kind,
            UUID operationId,
            String authorityRole,
            String subject
    ) {
        return databaseClient.sql("""
                        SELECT receipt_json
                        FROM agent_improvement_canary_authority_receipts
                        WHERE receipt_kind = :kind
                          AND operation_id = :operationId
                          AND authority_role = :authorityRole
                          AND subject_id = :subject
                        """)
                .bind("kind", kind.name())
                .bind("operationId", operationId)
                .bind("authorityRole", authorityRole)
                .bind("subject", subject)
                .map((row, metadata) -> read(
                        row.get("receipt_json", String.class),
                        CanaryOperationalRecords.AuthorityReceipt.class))
                .one();
    }

    @Override
    public Mono<CanaryOperationalRecords.RouteOutcome> append(
            CanaryOperationalRecords.RouteOutcome outcome
    ) {
        CanaryHashing.EncodedDocument document = hashing.encode(outcome);
        return databaseClient.sql("SELECT outcome_json FROM append_agent_improvement_canary_route_outcome(:json, :hash)")
                .bind("json", document.json())
                .bind("hash", document.documentHash())
                .map((row, metadata) -> read(
                        row.get("outcome_json", String.class),
                        CanaryOperationalRecords.RouteOutcome.class))
                .one();
    }

    @Override
    public Flux<CanaryOperationalRecords.RouteOutcome> findWindow(UUID planId, Instant recordedUntil) {
        return databaseClient.sql("""
                        SELECT outcome_json
                        FROM agent_improvement_canary_route_outcomes
                        WHERE plan_id = :planId
                          AND recorded_at <= :recordedUntil
                        ORDER BY recorded_at, outcome_id
                        """)
                .bind("planId", planId)
                .bind("recordedUntil", recordedUntil)
                .map((row, metadata) -> read(
                        row.get("outcome_json", String.class),
                        CanaryOperationalRecords.RouteOutcome.class))
                .all();
    }

    private <T> T read(String json, Class<T> type) {
        try {
            return mapper.readValue(json, type);
        } catch (JsonProcessingException error) {
            throw new CanaryException(
                    CanaryFailureCode.STORAGE_REJECTED,
                    "Хранилище вернуло повреждённую канареечную квитанцию",
                    error);
        }
    }
}
