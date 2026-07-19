package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.*;

/**
 * PostgreSQL-журнал строгих неизменяемых переходов J3.
 */
@Component
public final class PostgresDefectJourneyRepository implements DefectJourneyRepository {

    private final DatabaseClient databaseClient;
    private final DefectJourneyCodec codec;

    public PostgresDefectJourneyRepository(DatabaseClient databaseClient, ObjectMapper mapper) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.codec = new DefectJourneyCodec(mapper);
    }

    @Override
    public Mono<JourneySnapshot> append(JourneySnapshot snapshot) {
        JourneySnapshot value = Objects.requireNonNull(snapshot, "snapshot");
        try {
            DefectJourneyIntegrity.requireSnapshot(value);
        } catch (RuntimeException error) {
            return Mono.error(error);
        }
        DefectJourneyCodec.Encoded encoded = codec.encode(value);
        DatabaseClient.GenericExecuteSpec query = databaseClient.sql("""
                SELECT stored_hash, stored_sequence, created_new
                FROM append_workspace_defect_journey_state(
                    :journeyId, :sequence, :tenantId, :projectId, :workspaceId, :scopeHash,
                    :stage, :previousHash, :originalRunHash, :analysisHash,
                    :reproductionHash, :draftHash, :approvalHash, :defectHash, :retestHash,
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
            .bind("originalRunHash", value.originalRun().receiptHash())
            .bind("analysisHash", value.analysis().analysisHash())
            .bind("idempotencyKey", value.lastIdempotencyKey())
            .bind("commandHash", value.lastCommandHash())
            .bind("snapshotHash", value.snapshotHash())
            .bind("documentHash", encoded.hash())
            .bind("documentJson", encoded.json())
            .bind("createdAt", value.createdAt());
        query = bindOptional(query, "reproductionHash", value.reproduction()
            .map(ReproductionReceipt::receiptHash));
        query = bindOptional(query, "draftHash", value.defectDraft().map(DefectDraft::draftHash));
        query = bindOptional(query, "approvalHash", value.approval().map(DefectApproval::approvalHash));
        query = bindOptional(query, "defectHash", value.defectReceipt()
            .map(VerifiedDefectReceipt::receiptHash));
        query = bindOptional(query, "retestHash", value.retestReceipt().map(RetestReceipt::receiptHash));
        return query.map((row, metadata) -> new Stored(
                trim(row.get("stored_hash", String.class)),
                row.get("stored_sequence", Long.class)
            ))
            .one()
            .switchIfEmpty(Mono.error(new IllegalStateException("J3_SNAPSHOT_NOT_STORED")))
            .flatMap(stored -> value.snapshotHash().equals(stored.hash())
                && stored.sequence() != null && stored.sequence() == value.sequence()
                ? Mono.just(value)
                : Mono.error(new IllegalStateException("J3_SNAPSHOT_REPLAY_MISMATCH")));
    }

    private DatabaseClient.GenericExecuteSpec bindOptional(
        DatabaseClient.GenericExecuteSpec query,
        String name,
        java.util.Optional<String> value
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
