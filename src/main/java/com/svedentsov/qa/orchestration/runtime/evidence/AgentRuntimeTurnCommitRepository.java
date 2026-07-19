package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
public class AgentRuntimeTurnCommitRepository {
    private final DatabaseClient databaseClient;
    private final OrchestrationIdSource idSource;

    public AgentRuntimeTurnCommitRepository(
            DatabaseClient databaseClient,
            OrchestrationIdSource idSource
    ) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
    }

    public Mono<AgentRuntimeTurnCommit> commit(
            ChatMessage assistant,
            AgentRuntimeCorrelationIds correlation,
            List<UUID> evidenceIds
    ) {
        AgentRuntimeStatus runtimeStatus = assistant.getRuntimeStatus() == null
                ? null
                : AgentRuntimeStatus.valueOf(assistant.getRuntimeStatus().name());
        TurnOutcome outcome = TurnOutcome.fromRuntimeStatus(runtimeStatus);
        String manifestHash = manifestHash(evidenceIds);
        UUID eventId = idSource.next("agent-turn-commit-outbox");
        return databaseClient.sql("""
                WITH prior_commit AS MATERIALIZED (
                    SELECT session_id, branch_id, turn_id, task_id,
                           assistant_message_id, outcome, evidence_manifest_hash
                      FROM agent_turn_commits
                     WHERE branch_id = :branchId
                       AND turn_id = :turnId
                     FOR UPDATE
                ), prior_outbox AS MATERIALIZED (
                    SELECT outbox.event_type, outbox.payload_json
                      FROM agent_turn_commit_outbox outbox
                      JOIN prior_commit committed USING (branch_id, turn_id)
                     FOR UPDATE OF outbox
                ), eligible AS MATERIALIZED (
                    SELECT 'INSERT'::varchar AS mode
                     WHERE NOT EXISTS (SELECT 1 FROM prior_commit)
                    UNION ALL
                    SELECT CASE
                               WHEN committed.assistant_message_id = :assistantId
                                AND committed.outcome = :outcome
                                AND committed.evidence_manifest_hash = :manifestHash
                               THEN 'EXACT'
                               ELSE 'TRANSITION'
                           END AS mode
                      FROM prior_commit committed
                      JOIN prior_outbox outbox ON TRUE
                     WHERE committed.session_id = :sessionId
                       AND committed.task_id = :taskId
                       AND outbox.event_type = 'AGENT_TURN_COMMITTED'
                       AND outbox.payload_json = jsonb_build_object(
                           'branchId', committed.branch_id,
                           'turnId', committed.turn_id,
                           'assistantMessageId', committed.assistant_message_id,
                           'outcome', committed.outcome,
                           'evidenceManifestHash', committed.evidence_manifest_hash)
                       AND (
                           (
                               committed.assistant_message_id = :assistantId
                               AND committed.outcome = :outcome
                               AND committed.evidence_manifest_hash = :manifestHash
                           )
                           OR (
                               committed.outcome = 'PENDING_APPROVAL'
                               AND :terminal
                               AND committed.evidence_manifest_hash = :manifestHash
                           )
                       )
                ), committed AS (
                    INSERT INTO agent_turn_commits (
                        turn_id, session_id, branch_id, task_id, assistant_message_id, outcome, evidence_manifest_hash
                    )
                    SELECT :turnId, :sessionId, :branchId, :taskId, :assistantId, :outcome, :manifestHash
                      FROM eligible
                     WHERE mode <> 'EXACT'
                    ON CONFLICT (branch_id, turn_id) DO UPDATE SET
                        assistant_message_id = EXCLUDED.assistant_message_id,
                        outcome = EXCLUDED.outcome,
                        evidence_manifest_hash = EXCLUDED.evidence_manifest_hash,
                        committed_at = now()
                    WHERE (SELECT mode FROM eligible) = 'TRANSITION'
                      AND agent_turn_commits.session_id = EXCLUDED.session_id
                      AND agent_turn_commits.task_id = EXCLUDED.task_id
                      AND agent_turn_commits.outcome = 'PENDING_APPROVAL'
                      AND :terminal
                      AND agent_turn_commits.evidence_manifest_hash = EXCLUDED.evidence_manifest_hash
                    RETURNING session_id, branch_id, turn_id, task_id,
                              assistant_message_id, outcome, evidence_manifest_hash
                ), verified AS (
                    SELECT * FROM committed
                     WHERE session_id = :sessionId
                       AND task_id = :taskId
                       AND assistant_message_id = :assistantId
                       AND outcome = :outcome
                       AND evidence_manifest_hash = :manifestHash
                    UNION ALL
                    SELECT committed.session_id, committed.branch_id, committed.turn_id, committed.task_id,
                           committed.assistant_message_id, committed.outcome, committed.evidence_manifest_hash
                      FROM prior_commit committed
                      JOIN eligible ON eligible.mode = 'EXACT'
                ), enqueued AS (
                    INSERT INTO agent_turn_commit_outbox (event_id, branch_id, turn_id, event_type, payload_json)
                    SELECT :eventId, branch_id, turn_id, 'AGENT_TURN_COMMITTED', jsonb_build_object(
                        'branchId', branch_id, 'turnId', turn_id, 'assistantMessageId', assistant_message_id,
                        'outcome', outcome, 'evidenceManifestHash', evidence_manifest_hash)
                      FROM verified
                      JOIN eligible ON eligible.mode <> 'EXACT'
                    ON CONFLICT (branch_id, turn_id) DO UPDATE SET
                        event_id = EXCLUDED.event_id,
                        event_type = EXCLUDED.event_type,
                        payload_json = EXCLUDED.payload_json,
                        status = 'PENDING',
                        created_at = now(),
                        published_at = NULL
                    WHERE (SELECT mode FROM eligible) = 'TRANSITION'
                    RETURNING branch_id, turn_id
                )
                SELECT verified.branch_id, verified.turn_id, assistant_message_id, outcome, evidence_manifest_hash
                  FROM verified
                  JOIN eligible ON TRUE
                 WHERE eligible.mode = 'EXACT'
                    OR EXISTS (
                        SELECT 1
                          FROM enqueued
                         WHERE enqueued.branch_id = verified.branch_id
                           AND enqueued.turn_id = verified.turn_id
                    )
                """)
                .bind("turnId", correlation.turnId())
                .bind("sessionId", correlation.sessionId())
                .bind("branchId", correlation.branchId())
                .bind("taskId", correlation.taskId())
                .bind("assistantId", assistant.getId())
                .bind("outcome", outcome.name())
                .bind("manifestHash", manifestHash)
                .bind("eventId", eventId)
                .bind("terminal", outcome.terminal())
                .map((row, metadata) -> new AgentRuntimeTurnCommit(
                        row.get("branch_id", UUID.class),
                        row.get("turn_id", UUID.class),
                        row.get("assistant_message_id", UUID.class),
                        TurnOutcome.valueOf(row.get("outcome", String.class)),
                        row.get("evidence_manifest_hash", String.class)))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Turn commit conflicts with an already committed outcome")));
    }

    static String manifestHash(List<UUID> evidenceIds) {
        String payload = (evidenceIds == null ? List.<UUID>of() : evidenceIds).stream()
                .map(UUID::toString).reduce((left, right) -> left + "\n" + right).orElse("");
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }
}
