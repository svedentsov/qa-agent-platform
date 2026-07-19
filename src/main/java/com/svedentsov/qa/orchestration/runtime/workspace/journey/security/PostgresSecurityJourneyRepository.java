package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.Optional;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;

/** Append-only PostgreSQL-журнал J5 с проверкой перехода и повторяемости. */
@Component
public final class PostgresSecurityJourneyRepository implements SecurityJourneyRepository {

    private final DatabaseClient databaseClient;
    private final SecurityJourneyCodec codec;

    public PostgresSecurityJourneyRepository(DatabaseClient databaseClient, ObjectMapper mapper) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.codec = new SecurityJourneyCodec(mapper);
    }

    @Override
    public Mono<SecurityJourneySnapshot> append(SecurityJourneySnapshot snapshot) {
        SecurityJourneySnapshot value = Objects.requireNonNull(snapshot, "snapshot");
        try {
            SecurityJourneyIntegrity.requireSnapshot(value);
        } catch (RuntimeException error) {
            return Mono.error(error);
        }
        SecurityJourneyCodec.Encoded encoded = codec.encode(value);
        DatabaseClient.GenericExecuteSpec query = databaseClient.sql("""
            SELECT stored_hash, stored_sequence, created_new
            FROM append_workspace_security_journey_state(
                :journeyId, :sequence, :tenantId, :projectId, :workspaceId, :scopeHash,
                :stage, :previousHash, :sourceHash, :modelHash, :planStatus, :planHash,
                :generatedHash, :environmentClass, :environmentHash, :dangerousCount,
                :approvalHash, :executionHash, :assessmentHash, :assessmentStatus,
                :idempotencyKey, :commandHash, :snapshotHash,
                :documentHash, :documentJson, :createdAt
            )
            """)
            .bind("journeyId", value.journeyId())
            .bind("sequence", value.sequence())
            .bind("tenantId", value.scope().tenantId())
            .bind("projectId", value.scope().projectId())
            .bind("workspaceId", value.scope().workspaceId())
            .bind("scopeHash", value.scope().scopeHash())
            .bind("stage", value.stage().name())
            .bind("previousHash", value.previousSnapshotHash())
            .bind("sourceHash", value.sources().bundleHash())
            .bind("modelHash", value.ruleModel().modelHash())
            .bind("planStatus", value.plan().status().name())
            .bind("planHash", value.plan().planHash())
            .bind("environmentClass", value.environment().environmentClass().name())
            .bind("environmentHash", value.environment().environmentHash())
            .bind("dangerousCount", value.plan().dangerousScenarioIds().size())
            .bind("idempotencyKey", value.lastIdempotencyKey())
            .bind("commandHash", value.lastCommandHash())
            .bind("snapshotHash", value.snapshotHash())
            .bind("documentHash", encoded.hash())
            .bind("documentJson", encoded.json())
            .bind("createdAt", value.createdAt());
        query = bindOptional(query, "generatedHash", value.generatedTests()
            .map(GeneratedTestBundle::bundleHash));
        query = bindOptional(query, "approvalHash", value.approval()
            .map(DangerousActionApproval::approvalHash));
        query = bindOptional(query, "executionHash", value.executionReceipt()
            .map(VerifiedSecurityExecutionReceipt::receiptHash));
        query = bindOptional(query, "assessmentHash", value.assessment()
            .map(SecurityAssessment::assessmentHash));
        query = bindOptional(query, "assessmentStatus", value.assessment()
            .map(assessment -> assessment.status().name()));
        return query.map((row, metadata) -> new Stored(
                trim(row.get("stored_hash", String.class)),
                row.get("stored_sequence", Long.class)
            ))
            .one()
            .switchIfEmpty(Mono.error(new IllegalStateException("J5_SNAPSHOT_NOT_STORED")))
            .flatMap(stored -> value.snapshotHash().equals(stored.hash())
                    && stored.sequence() != null && stored.sequence() == value.sequence()
                ? Mono.just(value)
                : Mono.error(new IllegalStateException("J5_SNAPSHOT_REPLAY_MISMATCH")));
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

    private String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private record Stored(String hash, Long sequence) {
    }
}
