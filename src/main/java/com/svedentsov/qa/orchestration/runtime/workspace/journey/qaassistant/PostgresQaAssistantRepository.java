package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;

@Component
public final class PostgresQaAssistantRepository implements QaAssistantRepository {

    private final DatabaseClient databaseClient;
    private final QaAssistantCodec codec;

    public PostgresQaAssistantRepository(DatabaseClient databaseClient, ObjectMapper mapper) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.codec = new QaAssistantCodec(mapper);
    }

    @Override
    public Mono<AssistantSessionSnapshot> append(AssistantSessionSnapshot snapshot) {
        AssistantSessionSnapshot value = Objects.requireNonNull(snapshot, "snapshot");
        try {
            QaAssistantIntegrity.requireSnapshot(value);
        } catch (RuntimeException error) {
            return Mono.error(error);
        }
        QaAssistantCodec.Encoded encoded = codec.encode(value);
        DatabaseClient.GenericExecuteSpec query = databaseClient.sql("""
                SELECT stored_hash, stored_sequence, created_new
                FROM append_agent_qa_assistant_journal(
                    :sessionId, :sequence, :tenantId, :projectId, :workspaceId,
                    :scopeHash, :intent, :state, :eventType, :previousHash,
                    :planHash, :planStatus, :risk,
                    :runId, :runStatus, :outcome, :runHash,
                    :idempotencyKey, :commandHash, :snapshotHash,
                    :documentHash, :documentJson, :createdAt
                )
                """)
            .bind("sessionId", value.scope().sessionId())
            .bind("sequence", value.sequence())
            .bind("tenantId", value.scope().tenantId())
            .bind("projectId", value.scope().projectId())
            .bind("workspaceId", value.scope().workspaceId())
            .bind("scopeHash", value.scope().scopeHash())
            .bind("intent", value.intent().name())
            .bind("state", value.state().name())
            .bind("eventType", value.eventType().name())
            .bind("previousHash", value.previousSnapshotHash())
            .bind("idempotencyKey", value.lastIdempotencyKey())
            .bind("commandHash", value.lastCommandHash())
            .bind("snapshotHash", value.snapshotHash())
            .bind("documentHash", encoded.hash())
            .bind("documentJson", encoded.json())
            .bind("createdAt", value.createdAt());
        query = bindOptional(query, "planHash", value.latestPlan().map(AssistantPlan::planHash));
        query = bindOptional(query, "planStatus", value.latestPlan()
            .map(plan -> plan.status().name()));
        query = bindOptional(query, "risk", value.latestPlan().map(plan -> plan.risk().name()));
        query = bindOptionalUuid(query, "runId", value.activeRun().map(AssistantRun::runId));
        query = bindOptional(query, "runStatus", value.activeRun()
            .map(run -> run.status().name()));
        query = bindOptional(query, "outcome", value.activeRun()
            .flatMap(AssistantRun::outcome).map(Enum::name));
        query = bindOptional(query, "runHash", value.activeRun().map(AssistantRun::runHash));
        return query.map((row, metadata) -> new Stored(
                trim(row.get("stored_hash", String.class)),
                row.get("stored_sequence", Long.class)
            ))
            .one()
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "QA_ASSISTANT_SNAPSHOT_NOT_STORED"
            )))
            .flatMap(stored -> value.snapshotHash().equals(stored.hash())
                    && stored.sequence() != null && stored.sequence() == value.sequence()
                ? Mono.just(value)
                : Mono.error(new IllegalStateException(
                    "QA_ASSISTANT_SNAPSHOT_REPLAY_MISMATCH"
                )));
    }

    @Override
    public Mono<AssistantSessionSnapshot> latest(UUID sessionId) {
        return databaseClient.sql("""
                SELECT snapshot_json
                FROM agent_qa_assistant_journal
                WHERE session_id = :sessionId
                ORDER BY sequence DESC
                LIMIT 1
                """)
            .bind("sessionId", sessionId)
            .map((row, metadata) -> row.get("snapshot_json", String.class))
            .one()
            .map(codec::decode)
            .doOnNext(QaAssistantIntegrity::requireSnapshot);
    }

    @Override
    public Mono<AssistantSessionSnapshot> findByIdempotencyKey(
        UUID sessionId,
        String idempotencyKey
    ) {
        return databaseClient.sql("""
                SELECT snapshot_json
                FROM agent_qa_assistant_journal
                WHERE session_id = :sessionId
                  AND idempotency_key = :idempotencyKey
                LIMIT 1
                """)
            .bind("sessionId", sessionId)
            .bind("idempotencyKey", idempotencyKey)
            .map((row, metadata) -> row.get("snapshot_json", String.class))
            .one()
            .map(codec::decode)
            .doOnNext(QaAssistantIntegrity::requireSnapshot);
    }

    private DatabaseClient.GenericExecuteSpec bindOptional(
        DatabaseClient.GenericExecuteSpec query,
        String name,
        Optional<String> value
    ) {
        return value.isPresent()
            ? query.bind(name, value.orElseThrow())
            : query.bindNull(name, String.class);
    }

    private DatabaseClient.GenericExecuteSpec bindOptionalUuid(
        DatabaseClient.GenericExecuteSpec query,
        String name,
        Optional<UUID> value
    ) {
        return value.isPresent()
            ? query.bind(name, value.orElseThrow())
            : query.bindNull(name, UUID.class);
    }

    private String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private record Stored(String hash, Long sequence) {
    }
}
