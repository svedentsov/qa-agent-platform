package com.svedentsov.qa.shared.task;

import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.orchestration.journal.TurnJournalIdentity;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/** Finds exact open journal/stream pairs belonging to terminalized orphan tasks. */
@Repository
class OrphanedTurnRecoveryRepository {

    private static final String SELECT_CANDIDATES = """
            SELECT task.id AS task_id,
                   task.session_id,
                   task.actor_user_id,
                   head.journal_id,
                   head.branch_id,
                   head.turn_id,
                   head.runtime_run_id,
                   accepted.id AS user_message_id,
                   accepted.content AS user_content,
                   accepted.interaction_mode,
                   session.user_name AS owner_username,
                   stream.command_id AS client_turn_id,
                   stream.owner_user_id AS stream_owner_user_id,
                   ABS(EXTRACT(EPOCH FROM (stream.created_at - task.created_at))) AS stream_distance
              FROM async_tasks task
              JOIN turn_journal_heads head
                ON head.session_id = task.session_id
               AND head.status = 'OPEN'
               AND head.assistant_message_id IS NULL
               AND (head.task_id IS NULL OR head.task_id = task.id)
              JOIN chat_messages accepted
                ON accepted.session_id = head.session_id
               AND accepted.id = head.turn_id
               AND accepted.role = 'USER'
              JOIN chat_sessions session
                ON session.session_id = task.session_id
              JOIN assistant_event_streams stream
                ON stream.session_id = task.session_id
               AND stream.created_at >= task.created_at - INTERVAL '30 seconds'
               AND stream.created_at <= task.created_at + INTERVAL '10 minutes'
              JOIN assistant_turn_event_journal stream_started
                ON stream_started.stream_id = stream.stream_id
               AND stream_started.sequence = 0
               AND stream_started.event_type = 'run_started'
               AND stream_started.envelope_json #>> '{payload,runId}' = task.id::TEXT
             WHERE task.status IN ('FAILED', 'CANCELLED', 'TIMEOUT', 'CONTROLLED_STOP')
               AND head.created_at >= task.created_at - INTERVAL '30 seconds'
               AND head.created_at <= task.created_at + INTERVAL '10 minutes'
               AND NOT EXISTS (
                   SELECT 1
                     FROM chat_messages assistant
                    WHERE assistant.session_id = head.session_id
                      AND assistant.branch_id = head.branch_id
                      AND assistant.turn_id = head.turn_id
                      AND assistant.role = 'ASSISTANT'
               )
            """;

    private final DatabaseClient databaseClient;

    OrphanedTurnRecoveryRepository(DatabaseClient databaseClient) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
    }

    Mono<OrphanedTurnRecoveryCandidate> findForTask(UUID taskId) {
        return candidates(SELECT_CANDIDATES + " AND task.id = :taskId ORDER BY stream_distance LIMIT 100", taskId)
                .filter(this::matchesCanonicalJournal)
                .next();
    }

    Flux<OrphanedTurnRecoveryCandidate> findOutstanding(int limit) {
        int bounded = Math.min(Math.max(1, limit), 500);
        return candidates(
                SELECT_CANDIDATES + " ORDER BY task.created_at, stream_distance LIMIT " + bounded,
                null
        )
                .filter(this::matchesCanonicalJournal)
                .distinct(OrphanedTurnRecoveryCandidate::taskId);
    }

    private Flux<OrphanedTurnRecoveryCandidate> candidates(String sql, UUID taskId) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql);
        if (taskId != null) {
            spec = spec.bind("taskId", taskId);
        }
        return spec.map((row, metadata) -> new OrphanedTurnRecoveryCandidate(
                        row.get("task_id", UUID.class),
                        row.get("session_id", UUID.class),
                        row.get("branch_id", UUID.class),
                        row.get("turn_id", UUID.class),
                        row.get("user_message_id", UUID.class),
                        row.get("client_turn_id", UUID.class),
                        row.get("journal_id", UUID.class),
                        row.get("runtime_run_id", UUID.class),
                        row.get("user_content", String.class),
                        interactionMode(row.get("interaction_mode", String.class)),
                        row.get("owner_username", String.class),
                        actorId(
                                row.get("actor_user_id", UUID.class),
                                row.get("stream_owner_user_id", String.class),
                                row.get("owner_username", String.class)
                        )
                ))
                .all();
    }

    private boolean matchesCanonicalJournal(OrphanedTurnRecoveryCandidate candidate) {
        return TurnJournalIdentity.canonicalIdForClientTurn(candidate.clientTurnId())
                .equals(candidate.journalId());
    }

    private AssistantInteractionMode interactionMode(String value) {
        if (value == null || value.isBlank()) {
            return AssistantInteractionMode.AGENT;
        }
        try {
            return AssistantInteractionMode.valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return AssistantInteractionMode.AGENT;
        }
    }

    private String actorId(UUID actorUserId, String streamOwnerUserId, String ownerUsername) {
        if (actorUserId != null) {
            return actorUserId.toString();
        }
        if (streamOwnerUserId != null && !streamOwnerUserId.isBlank()) {
            return streamOwnerUserId.trim();
        }
        return ownerUsername;
    }
}
