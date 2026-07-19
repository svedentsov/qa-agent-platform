package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.spi.R2dbcException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyCommandReservationPort.*;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.*;

/** PostgreSQL-хранилище атомарных броней и завершённых повторов J3. */
@Component
public final class PostgresDefectJourneyCommandStore
    implements DefectJourneyCommandReservationPort, DefectJourneyReplayReadPort {

    private final DatabaseClient databaseClient;
    private final DefectJourneyCodec codec;

    public PostgresDefectJourneyCommandStore(DatabaseClient databaseClient, ObjectMapper mapper) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.codec = new DefectJourneyCodec(mapper);
    }

    @Override
    public Mono<ReservationDecision> reserve(ReservationRequest request) {
        ReservationRequest value = Objects.requireNonNull(request, "request");
        return databaseClient.sql("""
                SELECT reservation_status, stored_reservation_id, stored_snapshot_hash
                FROM reserve_workspace_defect_journey_command(
                    :reservationId, :ownerToken, :journeyId, :tenantId, :projectId,
                    :workspaceId, :scopeHash, :expectedSequence, :previousHash,
                    :idempotencyKey, :commandHash, :requestedAt
                )
                """)
            .bind("reservationId", value.reservationId())
            .bind("ownerToken", value.ownerToken())
            .bind("journeyId", value.journeyId())
            .bind("tenantId", value.scope().tenantId())
            .bind("projectId", value.scope().projectId())
            .bind("workspaceId", value.scope().workspaceId())
            .bind("scopeHash", value.scope().scopeHash())
            .bind("expectedSequence", value.expectedSequence())
            .bind("previousHash", value.expectedPreviousSnapshotHash())
            .bind("idempotencyKey", value.idempotencyKey())
            .bind("commandHash", value.commandHash())
            .bind("requestedAt", value.requestedAt())
            .map((row, metadata) -> new ReservationDecision(
                ReservationStatus.valueOf(required(row.get("reservation_status", String.class))),
                Objects.requireNonNull(row.get("stored_reservation_id", UUID.class)),
                Optional.ofNullable(trim(row.get("stored_snapshot_hash", String.class)))
                    .filter(item -> !item.isBlank())
            ))
            .one()
            .switchIfEmpty(Mono.error(new IllegalStateException("J3_COMMAND_RESERVATION_MISSING")))
            .onErrorMap(this::mapStoreError);
    }

    @Override
    public Mono<Void> complete(ReservationRequest request, JourneySnapshot snapshot) {
        ReservationRequest value = Objects.requireNonNull(request, "request");
        JourneySnapshot result = Objects.requireNonNull(snapshot, "snapshot");
        DefectJourneyIntegrity.requireSnapshot(result);
        return databaseClient.sql("""
                SELECT completed_new, stored_snapshot_hash
                FROM complete_workspace_defect_journey_command(
                    :reservationId, :ownerToken, :snapshotHash
                )
                """)
            .bind("reservationId", value.reservationId())
            .bind("ownerToken", value.ownerToken())
            .bind("snapshotHash", result.snapshotHash())
            .map((row, metadata) -> trim(row.get("stored_snapshot_hash", String.class)))
            .one()
            .switchIfEmpty(Mono.error(new IllegalStateException("J3_COMMAND_COMPLETION_MISSING")))
            .flatMap(stored -> result.snapshotHash().equals(stored)
                ? Mono.<Void>empty()
                : Mono.error(new IllegalStateException("J3_COMMAND_COMPLETION_HASH_MISMATCH")))
            .onErrorMap(this::mapStoreError);
    }

    @Override
    public Mono<JourneySnapshot> findByIdempotencyKey(UUID journeyId, String idempotencyKey) {
        UUID expectedJourney = Objects.requireNonNull(journeyId, "journeyId");
        String expectedKey = Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        return databaseClient.sql("""
                SELECT completion.snapshot_hash, state.snapshot_json,
                       command.scope_hash, command.expected_sequence,
                       command.expected_previous_snapshot_hash, command.command_hash
                FROM agent_workspace_defect_journey_commands command
                JOIN agent_workspace_defect_journey_command_completions completion
                  ON completion.reservation_id = command.reservation_id
                JOIN agent_workspace_defect_journey_states state
                  ON state.snapshot_hash = completion.snapshot_hash
                WHERE command.journey_id = :journeyId
                  AND command.idempotency_key = :idempotencyKey
                """)
            .bind("journeyId", expectedJourney)
            .bind("idempotencyKey", expectedKey)
            .map((row, metadata) -> new StoredSnapshot(
                trim(row.get("snapshot_hash", String.class)),
                required(row.get("snapshot_json", String.class)),
                trim(row.get("scope_hash", String.class)),
                Objects.requireNonNull(row.get("expected_sequence", Long.class)),
                trim(row.get("expected_previous_snapshot_hash", String.class)),
                trim(row.get("command_hash", String.class))
            ))
            .one()
            .map(stored -> requireStoredBinding(
                expectedJourney, expectedKey, stored, codec.decodeSnapshot(stored.json())
            ))
            .onErrorMap(this::mapStoreError);
    }

    private JourneySnapshot requireStoredBinding(
        UUID journeyId,
        String idempotencyKey,
        StoredSnapshot stored,
        JourneySnapshot snapshot
    ) {
        if (!snapshot.journeyId().equals(journeyId)
            || !snapshot.scope().scopeHash().equals(stored.scopeHash())
            || snapshot.sequence() != stored.sequence()
            || !snapshot.previousSnapshotHash().equals(stored.previousHash())
            || !snapshot.lastIdempotencyKey().equals(idempotencyKey)
            || !snapshot.lastCommandHash().equals(stored.commandHash())
            || !snapshot.snapshotHash().equals(stored.snapshotHash())) {
            throw new IllegalStateException("J3_COMPLETED_REPLAY_BINDING_MISMATCH");
        }
        DefectJourneyIntegrity.requireSnapshot(snapshot);
        return snapshot;
    }

    private Throwable mapStoreError(Throwable error) {
        if (error instanceof IllegalStateException) {
            return error;
        }
        R2dbcException databaseError = findDatabaseError(error);
        if (databaseError == null) {
            return error;
        }
        return switch (String.valueOf(databaseError.getSqlState())) {
            case "23505" -> new IllegalStateException("J3_IDEMPOTENCY_KEY_CONFLICT", error);
            case "42501" -> new IllegalStateException("J3_COMMAND_RESERVATION_OWNER_MISMATCH", error);
            case "23503", "23514", "22023" ->
                new IllegalStateException("J3_COMMAND_RESERVATION_INTEGRITY_ERROR", error);
            default -> error;
        };
    }

    private R2dbcException findDatabaseError(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof R2dbcException databaseError) {
                return databaseError;
            }
            current = current.getCause();
        }
        return null;
    }

    private static String required(String value) {
        String result = trim(value);
        if (result.isBlank()) {
            throw new IllegalStateException("J3_COMMAND_STORE_VALUE_MISSING");
        }
        return result;
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private record StoredSnapshot(
        String snapshotHash,
        String json,
        String scopeHash,
        long sequence,
        String previousHash,
        String commandHash
    ) {
    }
}
