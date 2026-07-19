package com.svedentsov.qa.orchestration.runtime.delegation;

import com.svedentsov.qa.orchestration.durability.QueueLease;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
class PostgresDurableDelegationStore implements DurableDelegationStore {

    private static final String LEASE_EXHAUSTED = "DELEGATION_LEASE_EXHAUSTED";
    private static final String REENTRY_LEASE_EXHAUSTED = "DELEGATION_REENTRY_LEASE_EXHAUSTED";

    private final DatabaseClient databaseClient;
    private final TransactionalOperator transactionalOperator;
    private final OrchestrationIdSource idSource;

    public PostgresDurableDelegationStore(DatabaseClient databaseClient) {
        this(databaseClient, (TransactionalOperator) null, new SystemOrchestrationIdSource());
    }

    public PostgresDurableDelegationStore(
            DatabaseClient databaseClient,
            ReactiveTransactionManager transactionManager
    ) {
        this(databaseClient, transactionManager, new SystemOrchestrationIdSource());
    }

    @Autowired
    public PostgresDurableDelegationStore(
            DatabaseClient databaseClient,
            ReactiveTransactionManager transactionManager,
            OrchestrationIdSource idSource
    ) {
        this(databaseClient, TransactionalOperator.create(
                Objects.requireNonNull(transactionManager, "transactionManager")), idSource);
    }

    PostgresDurableDelegationStore(
            DatabaseClient databaseClient,
            TransactionalOperator transactionalOperator
    ) {
        this(databaseClient, transactionalOperator, new SystemOrchestrationIdSource());
    }

    PostgresDurableDelegationStore(
            DatabaseClient databaseClient,
            TransactionalOperator transactionalOperator,
            OrchestrationIdSource idSource
    ) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.transactionalOperator = transactionalOperator;
        this.idSource = Objects.requireNonNull(idSource, "idSource");
    }

    @Override
    public Mono<DelegationHandle> enqueue(DelegationCommand command) {
        return enqueue(new DelegationAdmission(idSource.next("durable-delegation-handle"), command));
    }

    @Override
    public Mono<DelegationHandle> enqueue(DelegationAdmission admission) {
        DelegationAdmission requestedAdmission = Objects.requireNonNull(admission, "admission");
        return enqueueExact(requestedAdmission.requestedHandleId(), requestedAdmission.command());
    }

    private Mono<DelegationHandle> enqueueExact(UUID requestedHandleId, DelegationCommand command) {
        DelegationCommand request = Objects.requireNonNull(command, "command");
        UUID handleId = Objects.requireNonNull(requestedHandleId, "requestedHandleId");
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                INSERT INTO agent_async_delegations (
                    handle_id, delegation_key, request_fingerprint, delegation_kind,
                    parent_execution_id, child_execution_id, child_run_id,
                    session_id, branch_id, turn_id,
                    parent_message_id, parent_run_id, task_id,
                    parent_handle_id, group_handle_id, parallel_index, parallel_child_count,
                    target, subtask_preview, command_json, command_canonical_json,
                    command_schema_version, command_fingerprint,
                    context_packet_json, context_packet_canonical_json,
                    context_packet_digest, context_packet_key_id,
                    context_packet_expires_at, context_packet_schema_version,
                    status, available_at, max_attempts
                ) VALUES (
                    :handleId, :delegationKey, :requestFingerprint, :delegationKind,
                    :parentExecutionId, :childExecutionId,
                    CASE
                        WHEN :commandSchemaVersion >= 3
                         AND :delegationKind <> 'PARALLEL_GROUP'
                            THEN NULLIF(BTRIM(CAST(:commandJson AS jsonb) ->> 'childRunId'), '')::uuid
                        ELSE NULL
                    END,
                    :sessionId, :branchId, :turnId,
                    :parentMessageId, :parentRunId, :taskId,
                    :parentHandleId, :groupHandleId, :parallelIndex, :parallelChildCount,
                    :target, :subtaskPreview, CAST(:commandJson AS jsonb), :commandJson,
                    :commandSchemaVersion, :commandFingerprint,
                    CAST(:contextPacketJson AS jsonb), :contextPacketJson,
                    :contextPacketDigest, :contextPacketKeyId,
                    :contextPacketExpiresAt, :contextPacketSchemaVersion,
                    CASE WHEN :delegationKind = 'PARALLEL_GROUP' THEN 'WAITING_CHILDREN' ELSE 'READY' END,
                    :availableAt, :maxAttempts
                )
                ON CONFLICT (delegation_key) DO UPDATE
                SET delegation_key = agent_async_delegations.delegation_key
                WHERE agent_async_delegations.request_fingerprint = EXCLUDED.request_fingerprint
                  AND agent_async_delegations.delegation_kind = EXCLUDED.delegation_kind
                  AND agent_async_delegations.parent_execution_id = EXCLUDED.parent_execution_id
                  AND agent_async_delegations.child_execution_id IS NOT DISTINCT FROM EXCLUDED.child_execution_id
                  AND agent_async_delegations.child_run_id IS NOT DISTINCT FROM EXCLUDED.child_run_id
                  AND agent_async_delegations.session_id = EXCLUDED.session_id
                  AND agent_async_delegations.branch_id = EXCLUDED.branch_id
                  AND agent_async_delegations.turn_id = EXCLUDED.turn_id
                  AND agent_async_delegations.parent_message_id = EXCLUDED.parent_message_id
                  AND agent_async_delegations.parent_run_id = EXCLUDED.parent_run_id
                  AND agent_async_delegations.task_id = EXCLUDED.task_id
                  AND agent_async_delegations.parent_handle_id IS NOT DISTINCT FROM EXCLUDED.parent_handle_id
                  AND agent_async_delegations.group_handle_id IS NOT DISTINCT FROM EXCLUDED.group_handle_id
                  AND agent_async_delegations.parallel_index IS NOT DISTINCT FROM EXCLUDED.parallel_index
                  AND agent_async_delegations.parallel_child_count IS NOT DISTINCT FROM EXCLUDED.parallel_child_count
                  AND agent_async_delegations.target IS NOT DISTINCT FROM EXCLUDED.target
                  AND agent_async_delegations.command_json = EXCLUDED.command_json
                  AND agent_async_delegations.command_canonical_json =
                      EXCLUDED.command_canonical_json
                  AND agent_async_delegations.command_schema_version = EXCLUDED.command_schema_version
                  AND agent_async_delegations.command_fingerprint = EXCLUDED.command_fingerprint
                  AND agent_async_delegations.context_packet_json IS NOT DISTINCT FROM EXCLUDED.context_packet_json
                  AND agent_async_delegations.context_packet_canonical_json IS NOT DISTINCT FROM
                      EXCLUDED.context_packet_canonical_json
                  AND agent_async_delegations.context_packet_digest IS NOT DISTINCT FROM EXCLUDED.context_packet_digest
                  AND agent_async_delegations.context_packet_key_id IS NOT DISTINCT FROM EXCLUDED.context_packet_key_id
                  AND agent_async_delegations.context_packet_expires_at IS NOT DISTINCT FROM EXCLUDED.context_packet_expires_at
                  AND agent_async_delegations.context_packet_schema_version IS NOT DISTINCT FROM EXCLUDED.context_packet_schema_version
                RETURNING *
                """)
                .bind("handleId", handleId)
                .bind("delegationKey", request.delegationKey())
                .bind("requestFingerprint", request.requestFingerprint())
                .bind("delegationKind", request.kind().name())
                .bind("parentExecutionId", request.parent().parentExecutionId())
                .bind("sessionId", request.parent().sessionId())
                .bind("branchId", request.parent().branchId())
                .bind("turnId", request.parent().turnId())
                .bind("parentMessageId", request.parent().parentMessageId())
                .bind("parentRunId", request.parent().parentRunId())
                .bind("taskId", request.parent().taskId())
                .bind("commandJson", request.commandJson())
                .bind("commandSchemaVersion", request.commandSchemaVersion())
                .bind("commandFingerprint", request.commandFingerprint())
                .bind("availableAt", request.availableAt())
                .bind("maxAttempts", request.maxAttempts());
        spec = bindNullable(spec, "childExecutionId", request.topology().childExecutionId(), UUID.class);
        spec = bindNullable(spec, "parentHandleId", request.topology().parentHandleId(), UUID.class);
        spec = bindNullable(spec, "groupHandleId", request.topology().groupHandleId(), UUID.class);
        spec = bindNullable(spec, "parallelIndex", request.topology().parallelIndex(), Integer.class);
        spec = bindNullable(spec, "parallelChildCount", request.topology().expectedChildCount(), Integer.class);
        spec = bindNullable(spec, "target", request.target(), String.class);
        spec = bindNullable(spec, "subtaskPreview", request.target(), String.class);
        DelegationContextEnvelope context = request.context();
        spec = bindNullable(spec, "contextPacketJson", context == null ? null : context.packetJson(), String.class);
        spec = bindNullable(spec, "contextPacketDigest", context == null ? null : context.digest(), String.class);
        spec = bindNullable(spec, "contextPacketKeyId", context == null ? null : context.keyId(), String.class);
        spec = bindNullable(spec, "contextPacketExpiresAt", context == null ? null : context.expiresAt(), Instant.class);
        spec = bindNullable(
                spec,
                "contextPacketSchemaVersion",
                context == null ? null : context.schemaVersion(),
                String.class);
        return spec.map((row, metadata) -> mapHandle(row))
                .one()
                .switchIfEmpty(Mono.error(new DelegationIdempotencyConflictException(request.delegationKey())));
    }

    @Override
    public Mono<ParallelDelegationHandles> enqueueParallel(ParallelDelegationAdmission admission) {
        ParallelDelegationAdmission batch = Objects.requireNonNull(admission, "admission");
        if (transactionalOperator == null) {
            return Mono.error(new IllegalStateException(
                    "parallel admission requires a reactive transaction manager"));
        }
        Mono<ParallelDelegationHandles> operation = enqueue(batch.group())
                .flatMap(group -> inspectParallelChildren(group)
                        .flatMap(existingCount -> {
                            int expected = batch.children().size();
                            if (existingCount != 0 && existingCount != expected) {
                                return Mono.error(new DelegationIdempotencyConflictException(
                                        batch.group().command().delegationKey()));
                            }
                            return Flux.fromIterable(batch.children())
                                    .concatMap(child -> enqueue(normalizeParallelChild(child, group.handleId())))
                                    .collectList()
                                    .flatMap(children -> verifyExactParallelSet(group, children, expected)
                                            .thenReturn(new ParallelDelegationHandles(group, children)));
                        }));
        return operation.as(transactionalOperator::transactional);
    }

    private Mono<Long> inspectParallelChildren(DelegationHandle group) {
        return databaseClient.sql("""
                        WITH locked_children AS (
                            SELECT handle_id
                            FROM agent_async_delegations
                            WHERE group_handle_id = :groupHandleId
                              AND delegation_kind = 'PARALLEL_CHILD'
                            FOR SHARE
                        )
                        SELECT count(*) AS child_count
                        FROM locked_children
                        """)
                .bind("groupHandleId", group.handleId())
                .map((row, metadata) -> row.get("child_count", Long.class))
                .one();
    }

    private Mono<Void> verifyExactParallelSet(
            DelegationHandle group,
            List<DelegationHandle> children,
            int expected
    ) {
        return databaseClient.sql("""
                        SELECT count(*) AS child_count,
                               count(DISTINCT parallel_index) AS index_count,
                               min(parallel_index) AS min_index,
                               max(parallel_index) AS max_index
                        FROM agent_async_delegations
                        WHERE group_handle_id = :groupHandleId
                          AND delegation_kind = 'PARALLEL_CHILD'
                        """)
                .bind("groupHandleId", group.handleId())
                .map((row, metadata) -> {
                    long count = row.get("child_count", Long.class);
                    long indexes = row.get("index_count", Long.class);
                    Integer min = row.get("min_index", Integer.class);
                    Integer max = row.get("max_index", Integer.class);
                    boolean exact = count == expected
                            && indexes == expected
                            && min != null && min == 0
                            && max != null && max == expected - 1
                            && children.size() == expected;
                    if (!exact) {
                        throw new DelegationIdempotencyConflictException(group.delegationKey());
                    }
                    return Boolean.TRUE;
                })
                .one()
                .then();
    }

    private static DelegationAdmission normalizeParallelChild(
            DelegationAdmission child,
            UUID storedGroupHandleId
    ) {
        DelegationCommand original = child.command();
        DelegationTopology topology = original.topology();
        DelegationCommand normalized = new DelegationCommand(
                original.delegationKey(),
                original.requestFingerprint(),
                original.kind(),
                original.parent(),
                new DelegationTopology(
                        topology.childExecutionId(),
                        storedGroupHandleId,
                        storedGroupHandleId,
                        topology.parallelIndex(),
                        topology.expectedChildCount()),
                original.target(),
                original.commandJson(),
                original.commandSchemaVersion(),
                original.commandFingerprint(),
                original.context(),
                original.availableAt(),
                original.maxAttempts());
        return new DelegationAdmission(child.requestedHandleId(), normalized);
    }

    @Override
    public Mono<DelegationHandle> find(UUID handleId) {
        return databaseClient.sql("""
                        SELECT *
                        FROM agent_async_delegations
                        WHERE handle_id = :handleId
                          AND delegation_key IS NOT NULL
                        """)
                .bind("handleId", Objects.requireNonNull(handleId, "handleId"))
                .map((row, metadata) -> mapHandle(row))
                .one();
    }

    @Override
    public Mono<DelegationHandle> findByDelegationKey(String delegationKey) {
        return databaseClient.sql("""
                        SELECT *
                        FROM agent_async_delegations
                        WHERE delegation_key = :delegationKey
                        """)
                .bind("delegationKey", DelegationValidation.text(
                        delegationKey, "delegationKey", 240))
                .map((row, metadata) -> mapHandle(row))
                .one();
    }

    @Override
    public Mono<DelegationCommandSnapshot> findCommand(UUID handleId) {
        return databaseClient.sql("""
                        SELECT *
                        FROM agent_async_delegations
                        WHERE handle_id = :handleId
                          AND delegation_key IS NOT NULL
                          AND command_json IS NOT NULL
                        """)
                .bind("handleId", Objects.requireNonNull(handleId, "handleId"))
                .map((row, metadata) -> new DelegationCommandSnapshot(
                        mapHandle(row),
                        json(row, "command_json"),
                        row.get("command_schema_version", Integer.class),
                        context(row)))
                .one();
    }

    @Override
    public Flux<DelegationHandle> list(UUID parentExecutionId, UUID sessionId, int limit) {
        UUID scopedSessionId = Objects.requireNonNull(sessionId, "sessionId");
        if (limit < 1 || limit > 200) {
            throw new IllegalArgumentException("limit must be between 1 and 200");
        }
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        SELECT *
                        FROM agent_async_delegations
                        WHERE delegation_key IS NOT NULL
                          AND session_id = :sessionId
                          AND (:filterParent = FALSE OR parent_execution_id = :parentExecutionId)
                        ORDER BY created_at DESC, handle_id DESC
                        LIMIT :limit
                        """)
                .bind("sessionId", scopedSessionId)
                .bind("filterParent", parentExecutionId != null)
                .bind("limit", limit);
        spec = bindNullable(spec, "parentExecutionId", parentExecutionId, UUID.class);
        return spec.map((row, metadata) -> mapHandle(row)).all();
    }

    @Override
    public Flux<DelegationHandle> listParallelChildren(UUID groupHandleId) {
        return databaseClient.sql("""
                        SELECT *
                        FROM agent_async_delegations
                        WHERE delegation_key IS NOT NULL
                          AND delegation_kind = 'PARALLEL_CHILD'
                          AND group_handle_id = :groupHandleId
                        ORDER BY parallel_index
                        """)
                .bind("groupHandleId", Objects.requireNonNull(groupHandleId, "groupHandleId"))
                .map((row, metadata) -> mapHandle(row))
                .all();
    }

    @Override
    public Mono<DelegationClaim> claimNext(String workerId, Instant now, Duration leaseDuration) {
        String worker = DelegationValidation.text(workerId, "workerId", 160);
        Instant claimedAt = Objects.requireNonNull(now, "now");
        Instant expiresAt = claimedAt.plus(requirePositive(leaseDuration, "leaseDuration"));
        UUID claimToken = idSource.next("durable-delegation-claim");
        return databaseClient.sql("""
                WITH candidate AS (
                    SELECT handle_id
                    FROM agent_async_delegations
                    WHERE delegation_key IS NOT NULL
                      AND command_json IS NOT NULL
                      AND delegation_kind = 'BACKGROUND_CHILD'
                      AND cancel_requested_at IS NULL
                      AND attempt_count < max_attempts
                      AND status IN ('READY', 'RETRY_WAIT')
                      AND available_at <= :now
                    ORDER BY available_at, created_at, handle_id
                    FOR UPDATE SKIP LOCKED
                    LIMIT 1
                )
                UPDATE agent_async_delegations AS work
                SET status = 'RUNNING',
                    claimed_by = :workerId,
                    claim_token = :claimToken,
                    claim_generation = work.claim_generation + 1,
                    claimed_at = :now,
                    heartbeat_at = :now,
                    lease_expires_at = :leaseExpiresAt,
                    attempt_count = work.attempt_count + 1,
                    failure_code = NULL,
                    failure_reason = NULL,
                    completed_at = NULL,
                    updated_at = :now,
                    optimistic_version = work.optimistic_version + 1
                FROM candidate
                WHERE work.handle_id = candidate.handle_id
                RETURNING work.*
                """)
                .bind("now", claimedAt)
                .bind("workerId", worker)
                .bind("claimToken", claimToken)
                .bind("leaseExpiresAt", expiresAt)
                .map((row, metadata) -> mapClaim(row))
                .one();
    }

    @Override
    public Mono<DelegationClaim> claim(
            UUID handleId,
            String workerId,
            Instant now,
            Duration leaseDuration
    ) {
        UUID id = Objects.requireNonNull(handleId, "handleId");
        String worker = DelegationValidation.text(workerId, "workerId", 160);
        Instant claimedAt = Objects.requireNonNull(now, "now");
        Instant expiresAt = claimedAt.plus(requirePositive(leaseDuration, "leaseDuration"));
        UUID claimToken = idSource.next("durable-delegation-claim");
        return databaseClient.sql("""
                        UPDATE agent_async_delegations AS work
                        SET status = 'RUNNING',
                            claimed_by = :workerId,
                            claim_token = :claimToken,
                            claim_generation = work.claim_generation + 1,
                            claimed_at = :now,
                            heartbeat_at = :now,
                            lease_expires_at = :leaseExpiresAt,
                            attempt_count = work.attempt_count + 1,
                            failure_code = NULL,
                            failure_reason = NULL,
                            completed_at = NULL,
                            updated_at = :now,
                            optimistic_version = work.optimistic_version + 1
                        WHERE work.handle_id = :handleId
                          AND work.delegation_key IS NOT NULL
                          AND work.delegation_kind IN ('DIRECT_CHILD', 'PARALLEL_CHILD')
                          AND work.command_json IS NOT NULL
                          AND work.cancel_requested_at IS NULL
                          AND work.attempt_count < work.max_attempts
                          AND work.status IN ('READY', 'RETRY_WAIT')
                          AND work.available_at <= :now
                        RETURNING work.*
                        """)
                .bind("handleId", id)
                .bind("workerId", worker)
                .bind("claimToken", claimToken)
                .bind("now", claimedAt)
                .bind("leaseExpiresAt", expiresAt)
                .map((row, metadata) -> mapClaim(row))
                .one();
    }

    @Override
    public Mono<DelegationClaim> reclaimExpired(
            UUID handleId,
            long expectedGeneration,
            DelegationRecoveryProof proof,
            String workerId,
            Instant now,
            Duration leaseDuration
    ) {
        Objects.requireNonNull(handleId, "handleId");
        Objects.requireNonNull(proof, "proof");
        Objects.requireNonNull(now, "now");
        requirePositive(leaseDuration, "leaseDuration");
        DelegationValidation.text(workerId, "workerId", 160);
        if (expectedGeneration < 1) {
            throw new IllegalArgumentException("expectedGeneration must be positive");
        }
        return Mono.error(new UnsupportedOperationException(
                "expired delegation execution is ambiguous; external JSON is not a retry proof"));
    }

    @Override
    public Mono<DelegationReconciliationResult> reconcileExpired(Instant now, int limit) {
        Instant reconciledAt = Objects.requireNonNull(now, "now");
        if (limit < 1 || limit > 500) {
            throw new IllegalArgumentException("limit must be between 1 and 500");
        }
        return databaseClient.sql("""
                        WITH candidates AS (
                            SELECT handle_id
                            FROM agent_async_delegations
                            WHERE delegation_key IS NOT NULL
                              AND status = 'RUNNING'
                              AND lease_expires_at <= :now
                            ORDER BY lease_expires_at, handle_id
                            FOR UPDATE SKIP LOCKED
                            LIMIT :limit
                        ), reconciled AS (
                            UPDATE agent_async_delegations AS work
                            SET status = CASE
                                    WHEN work.cancel_requested_at IS NOT NULL THEN 'CANCELLED'
                                    ELSE 'OPERATOR_ACTION'
                                END,
                                claimed_by = NULL,
                                claim_token = NULL,
                                claimed_at = NULL,
                                heartbeat_at = NULL,
                                lease_expires_at = NULL,
                                failure_code = CASE
                                    WHEN work.cancel_requested_at IS NOT NULL THEN work.failure_code
                                    ELSE :leaseExhausted
                                END,
                                failure_reason = CASE
                                    WHEN work.cancel_requested_at IS NOT NULL THEN work.failure_reason
                                    ELSE 'Expired delegation lease has no durable proof that retry is safe.'
                                END,
                                completed_at = :now,
                                updated_at = :now,
                                optimistic_version = work.optimistic_version + 1
                            FROM candidates
                            WHERE work.handle_id = candidates.handle_id
                            RETURNING work.status
                        ), ambiguous_group_candidates AS (
                            SELECT group_work.handle_id
                            FROM agent_async_delegations group_work
                            WHERE group_work.delegation_key IS NOT NULL
                              AND group_work.delegation_kind = 'PARALLEL_GROUP'
                              AND group_work.status = 'WAITING_CHILDREN'
                              AND group_work.updated_at <= :now - INTERVAL '2 minutes'
                              AND (
                                  SELECT count(*)
                                  FROM agent_async_delegations child
                                  WHERE child.group_handle_id = group_work.handle_id
                                    AND child.delegation_kind = 'PARALLEL_CHILD'
                              ) = group_work.parallel_child_count
                              AND NOT EXISTS (
                                  SELECT 1
                                  FROM agent_async_delegations child
                                  WHERE child.group_handle_id = group_work.handle_id
                                    AND child.delegation_kind = 'PARALLEL_CHILD'
                                    AND child.status NOT IN (
                                        'SUCCEEDED', 'FAILED', 'CANCELLED',
                                        'REJECTED', 'OPERATOR_ACTION'
                                    )
                              )
                            ORDER BY group_work.updated_at, group_work.handle_id
                            FOR UPDATE SKIP LOCKED
                            LIMIT :limit
                        ), ambiguous_groups AS (
                            UPDATE agent_async_delegations group_work
                            SET status = 'OPERATOR_ACTION',
                                failure_code = 'PARALLEL_AGGREGATE_AMBIGUOUS',
                                failure_reason =
                                    'Parallel children are terminal but aggregate consumption was not durably proven.',
                                completed_at = :now,
                                updated_at = :now,
                                optimistic_version = group_work.optimistic_version + 1
                            FROM ambiguous_group_candidates candidate
                            WHERE group_work.handle_id = candidate.handle_id
                              AND group_work.status = 'WAITING_CHILDREN'
                            RETURNING group_work.handle_id
                        )
                        SELECT count(*) FILTER (WHERE status = 'CANCELLED') AS cancelled_count,
                               count(*) FILTER (WHERE status = 'OPERATOR_ACTION')
                                   + (SELECT count(*) FROM ambiguous_groups) AS operator_count
                        FROM reconciled
                        """)
                .bind("now", reconciledAt)
                .bind("limit", limit)
                .bind("leaseExhausted", LEASE_EXHAUSTED)
                .map((row, metadata) -> new DelegationReconciliationResult(
                        row.get("cancelled_count", Long.class),
                        row.get("operator_count", Long.class)))
                .one();
    }

    @Override
    public Mono<DelegationClaim> heartbeat(DelegationClaim claim, Instant now, Duration leaseDuration) {
        DelegationClaim current = Objects.requireNonNull(claim, "claim");
        Instant heartbeatAt = Objects.requireNonNull(now, "now");
        Instant expiresAt = heartbeatAt.plus(requirePositive(leaseDuration, "leaseDuration"));
        return databaseClient.sql("""
                        UPDATE agent_async_delegations
                        SET heartbeat_at = :now,
                            lease_expires_at = :leaseExpiresAt,
                            updated_at = :now,
                            optimistic_version = optimistic_version + 1
                        WHERE handle_id = :handleId
                          AND status = 'RUNNING'
                          AND claimed_by = :workerId
                          AND claim_token = :claimToken
                          AND claim_generation = :claimGeneration
                          AND lease_expires_at > :now
                          AND heartbeat_at <= :now
                        RETURNING *
                        """)
                .bind("now", heartbeatAt)
                .bind("leaseExpiresAt", expiresAt)
                .bind("handleId", current.handleId())
                .bind("workerId", current.lease().workerId())
                .bind("claimToken", current.lease().fence().claimToken())
                .bind("claimGeneration", current.lease().fence().generation())
                .map((row, metadata) -> mapClaim(row))
                .one();
    }

    @Override
    public Mono<Boolean> requestCancel(UUID handleId, String requestedBy, String reason, Instant now) {
        return requestCancellation(handleId, requestedBy, reason, now)
                .map(DelegationCancellationResult::requested);
    }

    @Override
    public Mono<DelegationCancellationResult> requestCancellation(
            UUID handleId,
            String requestedBy,
            String reason,
            Instant now
    ) {
        UUID id = Objects.requireNonNull(handleId, "handleId");
        String actor = DelegationValidation.text(requestedBy, "requestedBy", 160);
        String safeReason = DelegationValidation.text(reason, "reason", 1000);
        Instant requestedAt = Objects.requireNonNull(now, "now");
        return databaseClient.sql("""
                        WITH target AS (
                            SELECT handle_id, delegation_kind, status, cancel_requested_at
                            FROM agent_async_delegations
                            WHERE handle_id = :handleId
                              AND delegation_key IS NOT NULL
                            FOR UPDATE
                        ), eligible AS (
                            SELECT *
                            FROM target
                            WHERE status IN ('READY', 'WAITING_CHILDREN', 'RETRY_WAIT', 'RUNNING')
                              AND cancel_requested_at IS NULL
                        ), cancelled_children AS (
                            UPDATE agent_async_delegations AS child
                            SET status = CASE
                                    WHEN child.status IN ('READY', 'RETRY_WAIT') THEN 'CANCELLED'
                                    ELSE child.status
                                END,
                                cancel_requested_at = :now,
                                cancel_requested_by = :requestedBy,
                                cancel_reason = :reason,
                                completed_at = CASE
                                    WHEN child.status IN ('READY', 'RETRY_WAIT') THEN :now
                                    ELSE child.completed_at
                                END,
                                updated_at = :now,
                                optimistic_version = child.optimistic_version + 1
                            FROM eligible
                            WHERE eligible.delegation_kind = 'PARALLEL_GROUP'
                              AND child.group_handle_id = eligible.handle_id
                              AND child.status IN ('READY', 'RETRY_WAIT', 'RUNNING')
                              AND child.cancel_requested_at IS NULL
                            RETURNING child.handle_id
                        ), cancelled_target AS (
                            UPDATE agent_async_delegations AS work
                            SET status = CASE
                                    WHEN work.status IN ('READY', 'WAITING_CHILDREN', 'RETRY_WAIT') THEN 'CANCELLED'
                                    ELSE work.status
                                END,
                                cancel_requested_at = :now,
                                cancel_requested_by = :requestedBy,
                                cancel_reason = :reason,
                                completed_at = CASE
                                    WHEN work.status IN ('READY', 'WAITING_CHILDREN', 'RETRY_WAIT') THEN :now
                                    ELSE work.completed_at
                                END,
                                updated_at = :now,
                                optimistic_version = work.optimistic_version + 1
                            FROM eligible
                            WHERE work.handle_id = eligible.handle_id
                            RETURNING work.handle_id
                        )
                        SELECT CASE
                            WHEN EXISTS (SELECT 1 FROM cancelled_target) THEN 'REQUESTED'
                            WHEN NOT EXISTS (SELECT 1 FROM target) THEN 'NOT_FOUND'
                            WHEN EXISTS (
                                SELECT 1 FROM target WHERE cancel_requested_at IS NOT NULL
                            ) THEN 'ALREADY_REQUESTED'
                            ELSE 'NOT_CANCELLABLE'
                        END AS cancellation_outcome,
                        (SELECT count(*) FROM cancelled_children) AS affected_children
                        """)
                .bind("now", requestedAt)
                .bind("requestedBy", actor)
                .bind("reason", safeReason)
                .bind("handleId", id)
                .map((row, metadata) -> new DelegationCancellationResult(
                        id,
                        DelegationCancellationOutcome.valueOf(
                                row.get("cancellation_outcome", String.class))))
                .one();
    }

    @Override
    public Mono<Boolean> acknowledgeCancellation(DelegationClaim claim, Instant now) {
        DelegationClaim current = Objects.requireNonNull(claim, "claim");
        Instant cancelledAt = Objects.requireNonNull(now, "now");
        return databaseClient.sql("""
                        UPDATE agent_async_delegations
                        SET status = 'CANCELLED',
                            claimed_by = NULL,
                            claim_token = NULL,
                            claimed_at = NULL,
                            heartbeat_at = NULL,
                            lease_expires_at = NULL,
                            completed_at = :now,
                            updated_at = :now,
                            optimistic_version = optimistic_version + 1
                        WHERE handle_id = :handleId
                          AND status = 'RUNNING'
                          AND cancel_requested_at IS NOT NULL
                          AND claimed_by = :workerId
                          AND claim_token = :claimToken
                          AND claim_generation = :claimGeneration
                          AND lease_expires_at > :now
                        """)
                .bind("now", cancelledAt)
                .bind("handleId", current.handleId())
                .bind("workerId", current.lease().workerId())
                .bind("claimToken", current.lease().fence().claimToken())
                .bind("claimGeneration", current.lease().fence().generation())
                .fetch()
                .rowsUpdated()
                .map(rows -> rows == 1);
    }

    @Override
    public Mono<DelegationResultCommit> commitResult(
            DelegationClaim claim,
            DelegationResultDraft result,
            Instant now
    ) {
        DelegationClaim current = Objects.requireNonNull(claim, "claim");
        DelegationResultDraft completion = Objects.requireNonNull(result, "result");
        Instant committedAt = Objects.requireNonNull(now, "now");
        if (current.kind() == DelegationKind.DIRECT_CHILD
                || current.kind() == DelegationKind.PARALLEL_CHILD) {
            return commitInlineResult(current, completion, committedAt);
        }
        if (current.kind() != DelegationKind.BACKGROUND_CHILD) {
            return Mono.error(new IllegalArgumentException(
                    "commitResult supports executable child handles only"));
        }
        UUID resultId = idSource.next("durable-delegation-result");
        UUID outboxId = idSource.next("durable-delegation-result-outbox");
        String eventKey = "ASYNC_DELEGATION_RESULT_V1:" + current.handleId();
        return databaseClient.sql("""
                        WITH result_integrity AS MATERIALIZED (
                            SELECT CASE
                                WHEN encode(digest(:resultJson, 'sha256'), 'hex') = :resultFingerprint
                                    THEN TRUE
                                ELSE raise_agent_async_delegation_integrity_error(
                                    'delegation result fingerprint is invalid')
                            END AS exact
                        ), fenced AS (
                            UPDATE agent_async_delegations
                            SET status = 'REENTRY_PENDING',
                                child_run_id = :childRunId,
                                claimed_by = NULL,
                                claim_token = NULL,
                                claimed_at = NULL,
                                heartbeat_at = NULL,
                                lease_expires_at = NULL,
                                updated_at = :now,
                                optimistic_version = optimistic_version + 1
                            WHERE handle_id = :handleId
                              AND delegation_kind = 'BACKGROUND_CHILD'
                              AND status = 'RUNNING'
                              AND cancel_requested_at IS NULL
                              AND claimed_by = :workerId
                              AND claim_token = :claimToken
                              AND claim_generation = :claimGeneration
                              AND lease_expires_at > :now
                            RETURNING handle_id, claim_generation, session_id, branch_id, turn_id,
                                      parent_message_id, parent_run_id, task_id, max_attempts
                        ), stored_result AS (
                            INSERT INTO agent_async_delegation_results (
                                result_id, handle_id, claim_generation, outcome, child_run_id,
                                result_json, result_canonical_json,
                                result_schema_version, result_fingerprint, created_at
                            )
                            SELECT :resultId, fenced.handle_id, fenced.claim_generation, :outcome, :childRunId,
                                   CAST(:resultJson AS jsonb), :resultJson,
                                   :resultSchemaVersion, :resultFingerprint, :now
                            FROM fenced
                            JOIN result_integrity ON result_integrity.exact
                            RETURNING *
                        ), stored_outbox AS (
                            INSERT INTO agent_async_delegation_reentry_outbox (
                                outbox_id, handle_id, result_id, event_key,
                                session_id, branch_id, turn_id, parent_message_id, parent_run_id, task_id,
                                available_at, max_attempts, created_at, updated_at
                            )
                            SELECT :outboxId, fenced.handle_id, stored_result.result_id, :eventKey,
                                   fenced.session_id, fenced.branch_id, fenced.turn_id, fenced.parent_message_id,
                                   fenced.parent_run_id, fenced.task_id,
                                   :now, fenced.max_attempts, :now, :now
                            FROM fenced
                            JOIN stored_result ON stored_result.handle_id = fenced.handle_id
                            RETURNING outbox_id, event_key
                        )
                        SELECT stored_result.*, stored_outbox.outbox_id, stored_outbox.event_key
                        FROM stored_result
                        CROSS JOIN stored_outbox
                        """)
                .bind("childRunId", completion.childRunId())
                .bind("now", committedAt)
                .bind("handleId", current.handleId())
                .bind("workerId", current.lease().workerId())
                .bind("claimToken", current.lease().fence().claimToken())
                .bind("claimGeneration", current.lease().fence().generation())
                .bind("resultId", resultId)
                .bind("outcome", completion.outcome().name())
                .bind("resultJson", completion.resultJson())
                .bind("resultSchemaVersion", completion.resultSchemaVersion())
                .bind("resultFingerprint", completion.resultFingerprint())
                .bind("outboxId", outboxId)
                .bind("eventKey", eventKey)
                .map((row, metadata) -> mapResultCommit(row))
                .one();
    }

    @Override
    public Mono<DelegationResultCommit> commitParallelGroupResult(
            UUID groupHandleId,
            long expectedOptimisticVersion,
            DelegationResultDraft result,
            Instant now
    ) {
        UUID handleId = Objects.requireNonNull(groupHandleId, "groupHandleId");
        if (expectedOptimisticVersion < 0) {
            throw new IllegalArgumentException("expectedOptimisticVersion must not be negative");
        }
        DelegationResultDraft completion = Objects.requireNonNull(result, "result");
        Instant committedAt = Objects.requireNonNull(now, "now");
        UUID resultId = idSource.next("durable-delegation-parallel-result");
        return databaseClient.sql("""
                        WITH result_integrity AS MATERIALIZED (
                            SELECT CASE
                                WHEN encode(digest(:resultJson, 'sha256'), 'hex') = :resultFingerprint
                                    THEN TRUE
                                ELSE raise_agent_async_delegation_integrity_error(
                                    'parallel aggregate result fingerprint is invalid')
                            END AS exact
                        ), fenced AS (
                            UPDATE agent_async_delegations AS group_work
                            SET status = :terminalStatus,
                                child_run_id = :childRunId,
                                claim_generation = group_work.claim_generation + 1,
                                failure_code = CASE
                                    WHEN :terminalStatus = 'FAILED' THEN 'PARALLEL_AGGREGATE_FAILED'
                                    ELSE NULL
                                END,
                                completed_at = :now,
                                updated_at = :now,
                                optimistic_version = group_work.optimistic_version + 1
                            WHERE group_work.handle_id = :handleId
                              AND group_work.delegation_kind = 'PARALLEL_GROUP'
                              AND group_work.status = 'WAITING_CHILDREN'
                              AND group_work.optimistic_version = :expectedVersion
                              AND (
                                  SELECT count(*)
                                  FROM agent_async_delegations child
                                  WHERE child.group_handle_id = group_work.handle_id
                                    AND child.delegation_kind = 'PARALLEL_CHILD'
                              ) = group_work.parallel_child_count
                              AND NOT EXISTS (
                                  SELECT 1
                                  FROM agent_async_delegations child
                                  WHERE child.group_handle_id = group_work.handle_id
                                    AND child.delegation_kind = 'PARALLEL_CHILD'
                                    AND child.status NOT IN (
                                        'SUCCEEDED', 'FAILED', 'CANCELLED', 'REJECTED', 'OPERATOR_ACTION'
                                    )
                              )
                              AND (
                                  (:terminalStatus = 'SUCCEEDED' AND NOT EXISTS (
                                      SELECT 1
                                      FROM agent_async_delegations child
                                      WHERE child.group_handle_id = group_work.handle_id
                                        AND child.status <> 'SUCCEEDED'
                                  ))
                                  OR (:terminalStatus = 'FAILED' AND EXISTS (
                                      SELECT 1
                                      FROM agent_async_delegations child
                                      WHERE child.group_handle_id = group_work.handle_id
                                        AND child.status <> 'SUCCEEDED'
                                  ))
                              )
                            RETURNING group_work.handle_id, group_work.claim_generation,
                                      group_work.session_id
                        ), stored_result AS (
                            INSERT INTO agent_async_delegation_results (
                                result_id, handle_id, claim_generation, outcome, child_run_id,
                                result_json, result_canonical_json,
                                result_schema_version, result_fingerprint, created_at
                            )
                            SELECT :resultId, fenced.handle_id, fenced.claim_generation, :outcome, :childRunId,
                                   CAST(:resultJson AS jsonb), :resultJson,
                                   :resultSchemaVersion, :resultFingerprint, :now
                            FROM fenced
                            JOIN result_integrity ON result_integrity.exact
                            RETURNING *
                        )
                        SELECT stored_result.*, NULL::uuid AS outbox_id, NULL::varchar AS event_key
                        FROM stored_result
                        """)
                .bind("terminalStatus", completion.outcome().name())
                .bind("childRunId", completion.childRunId())
                .bind("now", committedAt)
                .bind("handleId", handleId)
                .bind("expectedVersion", expectedOptimisticVersion)
                .bind("resultId", resultId)
                .bind("outcome", completion.outcome().name())
                .bind("resultJson", completion.resultJson())
                .bind("resultSchemaVersion", completion.resultSchemaVersion())
                .bind("resultFingerprint", completion.resultFingerprint())
                .map((row, metadata) -> mapResultCommit(row))
                .one();
    }

    private Mono<DelegationResultCommit> commitInlineResult(
            DelegationClaim current,
            DelegationResultDraft completion,
            Instant committedAt
    ) {
        UUID resultId = idSource.next("durable-delegation-inline-result");
        return databaseClient.sql("""
                        WITH result_integrity AS MATERIALIZED (
                            SELECT CASE
                                WHEN encode(digest(:resultJson, 'sha256'), 'hex') = :resultFingerprint
                                    THEN TRUE
                                ELSE raise_agent_async_delegation_integrity_error(
                                    'inline delegation result fingerprint is invalid')
                            END AS exact
                        ), fenced AS (
                            UPDATE agent_async_delegations
                            SET status = :terminalStatus,
                                child_run_id = :childRunId,
                                claimed_by = NULL,
                                claim_token = NULL,
                                claimed_at = NULL,
                                heartbeat_at = NULL,
                                lease_expires_at = NULL,
                                failure_code = CASE
                                    WHEN :terminalStatus = 'FAILED' THEN 'CHILD_RESULT_FAILED'
                                    ELSE NULL
                                END,
                                completed_at = :now,
                                updated_at = :now,
                                optimistic_version = optimistic_version + 1
                            WHERE handle_id = :handleId
                              AND delegation_kind IN ('DIRECT_CHILD', 'PARALLEL_CHILD')
                              AND status = 'RUNNING'
                              AND cancel_requested_at IS NULL
                              AND claimed_by = :workerId
                              AND claim_token = :claimToken
                              AND claim_generation = :claimGeneration
                              AND lease_expires_at > :now
                            RETURNING handle_id, claim_generation, group_handle_id
                        ), stored_result AS (
                            INSERT INTO agent_async_delegation_results (
                                result_id, handle_id, claim_generation, outcome, child_run_id,
                                result_json, result_canonical_json,
                                result_schema_version, result_fingerprint, created_at
                            )
                            SELECT :resultId, fenced.handle_id, fenced.claim_generation, :outcome, :childRunId,
                                   CAST(:resultJson AS jsonb), :resultJson,
                                   :resultSchemaVersion, :resultFingerprint, :now
                            FROM fenced
                            JOIN result_integrity ON result_integrity.exact
                            RETURNING *
                        ), touched_group AS (
                            UPDATE agent_async_delegations group_work
                            SET updated_at = :now,
                                optimistic_version = group_work.optimistic_version + 1
                            FROM fenced
                            WHERE fenced.group_handle_id IS NOT NULL
                              AND group_work.handle_id = fenced.group_handle_id
                              AND group_work.delegation_kind = 'PARALLEL_GROUP'
                              AND group_work.status = 'WAITING_CHILDREN'
                            RETURNING group_work.handle_id
                        )
                        SELECT stored_result.*, NULL::uuid AS outbox_id, NULL::varchar AS event_key
                        FROM stored_result
                        """)
                .bind("terminalStatus", completion.outcome().name())
                .bind("childRunId", completion.childRunId())
                .bind("now", committedAt)
                .bind("handleId", current.handleId())
                .bind("workerId", current.lease().workerId())
                .bind("claimToken", current.lease().fence().claimToken())
                .bind("claimGeneration", current.lease().fence().generation())
                .bind("resultId", resultId)
                .bind("outcome", completion.outcome().name())
                .bind("resultJson", completion.resultJson())
                .bind("resultSchemaVersion", completion.resultSchemaVersion())
                .bind("resultFingerprint", completion.resultFingerprint())
                .map((row, metadata) -> mapResultCommit(row))
                .one();
    }

    @Override
    public Mono<Boolean> escalate(
            DelegationClaim claim,
            String failureCode,
            String failureReason,
            Instant now
    ) {
        DelegationClaim current = Objects.requireNonNull(claim, "claim");
        String code = DelegationValidation.text(failureCode, "failureCode", 80);
        String reason = DelegationValidation.text(failureReason, "failureReason", 1000);
        Instant escalatedAt = Objects.requireNonNull(now, "now");
        return databaseClient.sql("""
                        UPDATE agent_async_delegations
                        SET status = 'OPERATOR_ACTION',
                            claimed_by = NULL,
                            claim_token = NULL,
                            claimed_at = NULL,
                            heartbeat_at = NULL,
                            lease_expires_at = NULL,
                            failure_code = :failureCode,
                            failure_reason = :failureReason,
                            completed_at = :now,
                            updated_at = :now,
                            optimistic_version = optimistic_version + 1
                        WHERE handle_id = :handleId
                          AND status = 'RUNNING'
                          AND claimed_by = :workerId
                          AND claim_token = :claimToken
                          AND claim_generation = :claimGeneration
                          AND lease_expires_at > :now
                        """)
                .bind("failureCode", code)
                .bind("failureReason", reason)
                .bind("now", escalatedAt)
                .bind("handleId", current.handleId())
                .bind("workerId", current.lease().workerId())
                .bind("claimToken", current.lease().fence().claimToken())
                .bind("claimGeneration", current.lease().fence().generation())
                .fetch()
                .rowsUpdated()
                .map(rows -> rows == 1);
    }

    @Override
    public Mono<DelegationResult> findResult(UUID handleId) {
        return databaseClient.sql("""
                        SELECT *
                        FROM agent_async_delegation_results
                        WHERE handle_id = :handleId
                        """)
                .bind("handleId", Objects.requireNonNull(handleId, "handleId"))
                .map((row, metadata) -> mapResult(row))
                .one();
    }

    @Override
    public Mono<DelegationReentryClaim> claimReentry(String workerId, Instant now, Duration leaseDuration) {
        String worker = DelegationValidation.text(workerId, "workerId", 160);
        Instant claimedAt = Objects.requireNonNull(now, "now");
        Instant expiresAt = claimedAt.plus(requirePositive(leaseDuration, "leaseDuration"));
        UUID claimToken = idSource.next("durable-delegation-reentry-claim");
        return databaseClient.sql("""
                        WITH exhausted AS (
                            UPDATE agent_async_delegation_reentry_outbox
                            SET status = 'DEAD_LETTER',
                                claimed_by = NULL,
                                claim_token = NULL,
                                claimed_at = NULL,
                                heartbeat_at = NULL,
                                lease_expires_at = NULL,
                                last_error_code = :leaseExhausted,
                                last_error_message = 'Re-entry lease expired after maximum attempts.',
                                updated_at = :now
                            WHERE status = 'CLAIMED'
                              AND lease_expires_at <= :now
                              AND attempt_count >= max_attempts
                            RETURNING handle_id
                        ), escalated AS (
                            UPDATE agent_async_delegations AS delegation
                            SET status = 'OPERATOR_ACTION',
                                failure_code = :leaseExhausted,
                                failure_reason = 'Result re-entry exhausted all delivery attempts.',
                                completed_at = :now,
                                updated_at = :now,
                                optimistic_version = optimistic_version + 1
                            FROM exhausted
                            WHERE delegation.handle_id = exhausted.handle_id
                              AND delegation.status = 'REENTRY_PENDING'
                            RETURNING delegation.handle_id
                        ), candidate AS (
                            SELECT outbox_candidate.outbox_id
                            FROM agent_async_delegation_reentry_outbox outbox_candidate
                            WHERE outbox_candidate.attempt_count < outbox_candidate.max_attempts
                              AND EXISTS (
                                  SELECT 1
                                  FROM agent_async_delegations delegation
                                  WHERE delegation.handle_id = outbox_candidate.handle_id
                                    AND delegation.delegation_kind = 'BACKGROUND_CHILD'
                                    AND delegation.status = 'REENTRY_PENDING'
                              )
                              AND (
                                  (outbox_candidate.status = 'PENDING'
                                      AND outbox_candidate.available_at <= :now)
                                  OR (outbox_candidate.status = 'CLAIMED'
                                      AND outbox_candidate.lease_expires_at <= :now)
                              )
                            ORDER BY outbox_candidate.available_at,
                                     outbox_candidate.created_at,
                                     outbox_candidate.outbox_id
                            FOR UPDATE SKIP LOCKED
                            LIMIT 1
                        ), claimed AS (
                            UPDATE agent_async_delegation_reentry_outbox AS outbox
                            SET status = 'CLAIMED',
                                claimed_by = :workerId,
                                claim_token = :claimToken,
                                claim_generation = outbox.claim_generation + 1,
                                claimed_at = :now,
                                heartbeat_at = :now,
                                lease_expires_at = :leaseExpiresAt,
                                attempt_count = outbox.attempt_count + 1,
                                last_error_code = NULL,
                                last_error_message = NULL,
                                updated_at = :now
                            FROM candidate
                            WHERE outbox.outbox_id = candidate.outbox_id
                            RETURNING outbox.*
                        )
                        SELECT claimed.*,
                               result.outcome, result.child_run_id, result.result_json,
                               result.result_schema_version, result.result_fingerprint,
                               delegation.parent_execution_id
                        FROM claimed
                        JOIN agent_async_delegation_results result ON result.result_id = claimed.result_id
                        JOIN agent_async_delegations delegation ON delegation.handle_id = claimed.handle_id
                        """)
                .bind("leaseExhausted", REENTRY_LEASE_EXHAUSTED)
                .bind("now", claimedAt)
                .bind("workerId", worker)
                .bind("claimToken", claimToken)
                .bind("leaseExpiresAt", expiresAt)
                .map((row, metadata) -> mapReentryClaim(row))
                .one();
    }

    @Override
    public Mono<DelegationReentryClaim> heartbeatReentry(
            DelegationReentryClaim claim,
            Instant now,
            Duration leaseDuration
    ) {
        DelegationReentryClaim current = Objects.requireNonNull(claim, "claim");
        Instant heartbeatAt = Objects.requireNonNull(now, "now");
        Instant expiresAt = heartbeatAt.plus(requirePositive(leaseDuration, "leaseDuration"));
        return databaseClient.sql("""
                        WITH renewed AS (
                            UPDATE agent_async_delegation_reentry_outbox
                            SET heartbeat_at = :now,
                                lease_expires_at = :leaseExpiresAt,
                                updated_at = :now
                            WHERE outbox_id = :outboxId
                              AND status = 'CLAIMED'
                              AND claimed_by = :workerId
                              AND claim_token = :claimToken
                              AND claim_generation = :claimGeneration
                              AND lease_expires_at > :now
                              AND heartbeat_at <= :now
                            RETURNING *
                        )
                        SELECT renewed.*,
                               result.outcome, result.child_run_id, result.result_json,
                               result.result_schema_version, result.result_fingerprint,
                               delegation.parent_execution_id
                        FROM renewed
                        JOIN agent_async_delegation_results result ON result.result_id = renewed.result_id
                        JOIN agent_async_delegations delegation ON delegation.handle_id = renewed.handle_id
                        """)
                .bind("now", heartbeatAt)
                .bind("leaseExpiresAt", expiresAt)
                .bind("outboxId", current.outboxId())
                .bind("workerId", current.lease().workerId())
                .bind("claimToken", current.lease().fence().claimToken())
                .bind("claimGeneration", current.lease().fence().generation())
                .map((row, metadata) -> mapReentryClaim(row))
                .one();
    }

    @Override
    public Mono<Boolean> retryReentry(
            DelegationReentryClaim claim,
            Instant nextAvailableAt,
            String errorCode,
            String errorMessage,
            Instant now
    ) {
        DelegationReentryClaim current = Objects.requireNonNull(claim, "claim");
        Instant retryAt = Objects.requireNonNull(nextAvailableAt, "nextAvailableAt");
        Instant failedAt = Objects.requireNonNull(now, "now");
        if (retryAt.isBefore(failedAt)) {
            throw new IllegalArgumentException("nextAvailableAt must not be before now");
        }
        String code = DelegationValidation.text(errorCode, "errorCode", 80);
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        WITH released AS (
                            UPDATE agent_async_delegation_reentry_outbox
                            SET status = CASE
                                    WHEN attempt_count >= max_attempts THEN 'DEAD_LETTER'
                                    ELSE 'PENDING'
                                END,
                                available_at = CASE
                                    WHEN attempt_count >= max_attempts THEN available_at
                                    ELSE :nextAvailableAt
                                END,
                                claimed_by = NULL,
                                claim_token = NULL,
                                claimed_at = NULL,
                                heartbeat_at = NULL,
                                lease_expires_at = NULL,
                                last_error_code = :errorCode,
                                last_error_message = :errorMessage,
                                updated_at = :now
                            WHERE outbox_id = :outboxId
                              AND status = 'CLAIMED'
                              AND claimed_by = :workerId
                              AND claim_token = :claimToken
                              AND claim_generation = :claimGeneration
                              AND lease_expires_at > :now
                            RETURNING handle_id, status
                        ), escalated AS (
                            UPDATE agent_async_delegations AS delegation
                            SET status = 'OPERATOR_ACTION',
                                failure_code = :errorCode,
                                failure_reason = COALESCE(:errorMessage, 'Result re-entry exhausted all attempts.'),
                                completed_at = :now,
                                updated_at = :now,
                                optimistic_version = optimistic_version + 1
                            FROM released
                            WHERE delegation.handle_id = released.handle_id
                              AND released.status = 'DEAD_LETTER'
                              AND delegation.status = 'REENTRY_PENDING'
                            RETURNING delegation.handle_id
                        )
                        SELECT EXISTS (SELECT 1 FROM released) AS retried,
                               EXISTS (SELECT 1 FROM escalated) AS escalated
                        """)
                .bind("nextAvailableAt", retryAt)
                .bind("errorCode", code)
                .bind("now", failedAt)
                .bind("outboxId", current.outboxId())
                .bind("workerId", current.lease().workerId())
                .bind("claimToken", current.lease().fence().claimToken())
                .bind("claimGeneration", current.lease().fence().generation());
        spec = bindNullable(spec, "errorMessage", truncate(errorMessage, 1000), String.class);
        return spec.map((row, metadata) -> Boolean.TRUE.equals(row.get("retried", Boolean.class))).one();
    }

    @Override
    public Mono<Boolean> deliverReentryExactlyOnce(
            DelegationReentryClaim claim,
            DelegationLateResultDelivery delivery,
            Instant now
    ) {
        DelegationReentryClaim current = Objects.requireNonNull(claim, "claim");
        DelegationLateResultDelivery projection = Objects.requireNonNull(delivery, "delivery");
        Instant deliveredAt = Objects.requireNonNull(now, "now");
        String runtimeStatus = current.outcome() == DelegationOutcome.SUCCEEDED
                ? "COMPLETED"
                : "FAILED";
        return databaseClient.sql("""
                        WITH input_integrity AS MATERIALIZED (
                            SELECT CASE
                                WHEN encode(digest(:content, 'sha256'), 'hex') = :contentFingerprint
                                    THEN TRUE
                                ELSE raise_agent_async_delegation_integrity_error(
                                    'late-result content fingerprint is invalid')
                            END AS exact
                        ), fenced AS (
                            SELECT outbox.outbox_id, outbox.handle_id, outbox.result_id,
                                   outbox.event_key, outbox.session_id, outbox.branch_id,
                                   outbox.turn_id, outbox.parent_message_id,
                                   outbox.parent_run_id, outbox.task_id,
                                   delegation.parent_execution_id,
                                   result.outcome, result.child_run_id, result.result_json,
                                   result.result_schema_version, result.result_fingerprint
                            FROM agent_async_delegation_reentry_outbox outbox
                            JOIN agent_async_delegations delegation
                              ON delegation.handle_id = outbox.handle_id
                            JOIN agent_async_delegation_results result
                              ON result.result_id = outbox.result_id
                             AND result.handle_id = outbox.handle_id
                            JOIN input_integrity ON input_integrity.exact
                            WHERE outbox.outbox_id = :outboxId
                              AND outbox.handle_id = :handleId
                              AND outbox.result_id = :resultId
                              AND outbox.event_key = :eventKey
                              AND outbox.status = 'CLAIMED'
                              AND outbox.claimed_by = :workerId
                              AND outbox.claim_token = :claimToken
                              AND outbox.claim_generation = :claimGeneration
                              AND outbox.lease_expires_at > :now
                              AND delegation.delegation_kind = 'BACKGROUND_CHILD'
                              AND delegation.status = 'REENTRY_PENDING'
                              AND delegation.parent_execution_id = :parentExecutionId
                              AND outbox.session_id = :sessionId
                              AND outbox.branch_id = :branchId
                              AND outbox.turn_id = :turnId
                              AND outbox.parent_message_id = :parentMessageId
                              AND outbox.parent_run_id = :parentRunId
                              AND outbox.task_id = :taskId
                              AND result.outcome = :outcome
                              AND result.result_fingerprint = :resultFingerprint
                            FOR UPDATE OF outbox, delegation
                        ), delivery_identity AS (
                            SELECT fenced.*,
                                   turn_journal_deterministic_uuid(
                                       'async-delegation-message-v1', fenced.handle_id
                                   ) AS message_id,
                                   turn_journal_deterministic_uuid(
                                       'async-delegation-journal-v1', fenced.handle_id
                                   ) AS journal_event_id,
                                   jsonb_build_object(
                                           'schemaVersion', '1.0',
                                           'eventType', 'ASYNC_DELEGATION_LATE_RESULT',
                                           'handleId', fenced.handle_id,
                                           'resultId', fenced.result_id,
                                           'resultFingerprint', fenced.result_fingerprint,
                                           'outcome', fenced.outcome,
                                           'childRunId', fenced.child_run_id
                                       ) AS workflow_trace
                            FROM fenced
                        ), delivery_payload AS (
                            SELECT identity.*,
                                   jsonb_build_object(
                                       'schemaVersion', '1.0',
                                       'eventType', 'ASYNC_DELEGATION_LATE_RESULT',
                                       'journalEventId', identity.journal_event_id,
                                       'handleId', identity.handle_id,
                                       'resultId', identity.result_id,
                                       'messageId', identity.message_id,
                                       'sessionId', identity.session_id,
                                       'branchId', identity.branch_id,
                                       'turnId', identity.turn_id,
                                       'parentMessageId', identity.parent_message_id,
                                       'parentRunId', identity.parent_run_id,
                                       'taskId', identity.task_id,
                                       'parentExecutionId', identity.parent_execution_id,
                                       'outcome', identity.outcome,
                                       'resultFingerprint', identity.result_fingerprint,
                                       'occurredAt', CAST(:now AS timestamptz),
                                       'details', jsonb_build_object(
                                           'resultSchemaVersion', identity.result_schema_version,
                                           'result', identity.result_json
                                       )
                                   ) AS journal_payload
                            FROM delivery_identity identity
                        ), exact_projection AS (
                            SELECT payload.*,
                                   jsonb_build_object(
                                       'schemaVersion', '1.0',
                                       'eventType', 'ASYNC_DELEGATION_LATE_RESULT_DELIVERED',
                                       'outboxId', payload.outbox_id,
                                       'handleId', payload.handle_id,
                                       'resultId', payload.result_id,
                                       'eventKey', payload.event_key,
                                       'messageId', payload.message_id,
                                       'journalEventId', payload.journal_event_id,
                                       'resultFingerprint', payload.result_fingerprint,
                                       'deliveredAt', CAST(:now AS timestamptz)
                                   ) AS receipt_json
                            FROM delivery_payload payload
                        ), attempted_message AS (
                            INSERT INTO chat_messages (
                                id, session_id, parent_id, branch_id, turn_id, task_id,
                                role, content, workflow_trace, runtime_status,
                                interaction_mode, created_at, version
                            )
                            SELECT exact.message_id, exact.session_id, exact.parent_message_id,
                                   exact.branch_id, exact.turn_id, exact.task_id,
                                   'ASSISTANT', :content, exact.workflow_trace,
                                   :runtimeStatus, 'AGENT', :now, 0
                            FROM exact_projection exact
                            ON CONFLICT (id) DO NOTHING
                            RETURNING id
                        ), exact_message AS (
                            SELECT attempted_message.id
                            FROM attempted_message
                            UNION ALL
                            SELECT message.id
                            FROM exact_projection exact
                            JOIN chat_messages message ON message.id = exact.message_id
                            WHERE message.session_id = exact.session_id
                              AND message.parent_id = exact.parent_message_id
                              AND message.branch_id = exact.branch_id
                              AND message.turn_id = exact.turn_id
                              AND message.task_id = exact.task_id
                              AND message.role = 'ASSISTANT'
                              AND encode(digest(message.content, 'sha256'), 'hex') = :contentFingerprint
                              AND message.content = :content
                              AND message.workflow_trace = exact.workflow_trace
                              AND message.workflow_trace ->> 'resultFingerprint' = exact.result_fingerprint
                              AND message.runtime_status = :runtimeStatus
                              AND message.interaction_mode = 'AGENT'
                            LIMIT 1
                        ), message_integrity AS (
                            SELECT CASE
                                WHEN EXISTS (SELECT 1 FROM exact_message) THEN TRUE
                                ELSE raise_agent_async_delegation_integrity_error(
                                    'deterministic late-result chat message conflicts with immutable data')
                            END AS exact
                            FROM exact_projection
                        ), attempted_journal AS (
                            INSERT INTO agent_async_delegation_late_result_journal (
                                journal_event_id, handle_id, result_id, message_id,
                                session_id, branch_id, turn_id, parent_message_id,
                                parent_run_id, task_id, parent_execution_id,
                                outcome, content, result_fingerprint, payload_json,
                                occurred_at, created_at
                            )
                            SELECT exact.journal_event_id, exact.handle_id, exact.result_id,
                                   exact.message_id, exact.session_id, exact.branch_id, exact.turn_id,
                                   exact.parent_message_id, exact.parent_run_id, exact.task_id,
                                   exact.parent_execution_id, exact.outcome, :content,
                                   exact.result_fingerprint, exact.journal_payload,
                                   :now, :now
                            FROM exact_projection exact
                            JOIN message_integrity ON message_integrity.exact
                            JOIN exact_message ON TRUE
                            ON CONFLICT DO NOTHING
                            RETURNING journal_event_id
                        ), exact_journal AS (
                            SELECT attempted_journal.journal_event_id
                            FROM attempted_journal
                            UNION ALL
                            SELECT journal.journal_event_id
                            FROM exact_projection exact
                            JOIN agent_async_delegation_late_result_journal journal
                              ON journal.journal_event_id = exact.journal_event_id
                            WHERE journal.handle_id = exact.handle_id
                              AND journal.result_id = exact.result_id
                              AND journal.message_id = exact.message_id
                              AND journal.session_id = exact.session_id
                              AND journal.branch_id = exact.branch_id
                              AND journal.turn_id = exact.turn_id
                              AND journal.parent_message_id = exact.parent_message_id
                              AND journal.parent_run_id = exact.parent_run_id
                              AND journal.task_id = exact.task_id
                              AND journal.parent_execution_id = exact.parent_execution_id
                              AND journal.outcome = exact.outcome
                              AND journal.content = :content
                              AND journal.content_sha256 = :contentFingerprint
                              AND journal.result_fingerprint = exact.result_fingerprint
                              AND journal.payload_json = exact.journal_payload
                            LIMIT 1
                        ), journal_integrity AS (
                            SELECT CASE
                                WHEN EXISTS (SELECT 1 FROM exact_journal) THEN TRUE
                                ELSE raise_agent_async_delegation_integrity_error(
                                    'deterministic late-result journal event conflicts with immutable data')
                            END AS exact
                            FROM exact_projection
                        ), delivered AS (
                            UPDATE agent_async_delegation_reentry_outbox outbox
                            SET status = 'DELIVERED',
                                claimed_by = NULL,
                                claim_token = NULL,
                                claimed_at = NULL,
                                heartbeat_at = NULL,
                                lease_expires_at = NULL,
                                receipt_json = exact.receipt_json,
                                receipt_fingerprint = encode(
                                    digest(exact.receipt_json::text, 'sha256'), 'hex'
                                ),
                                delivered_message_id = exact.message_id,
                                delivered_journal_event_id = exact.journal_event_id,
                                delivered_at = :now,
                                updated_at = :now
                            FROM exact_projection exact
                            JOIN journal_integrity ON journal_integrity.exact
                            JOIN exact_journal ON TRUE
                            WHERE outbox.outbox_id = exact.outbox_id
                              AND outbox.status = 'CLAIMED'
                              AND outbox.claimed_by = :workerId
                              AND outbox.claim_token = :claimToken
                              AND outbox.claim_generation = :claimGeneration
                              AND outbox.lease_expires_at > :now
                            RETURNING outbox.handle_id
                        ), terminal AS (
                            UPDATE agent_async_delegations delegation
                            SET status = CASE
                                    WHEN result.outcome = 'SUCCEEDED' THEN 'SUCCEEDED'
                                    ELSE 'FAILED'
                                END,
                                failure_code = CASE
                                    WHEN result.outcome = 'FAILED' THEN 'CHILD_RESULT_FAILED'
                                    ELSE NULL
                                END,
                                completed_at = :now,
                                updated_at = :now,
                                optimistic_version = delegation.optimistic_version + 1
                            FROM delivered
                            JOIN agent_async_delegation_results result
                              ON result.handle_id = delivered.handle_id
                            WHERE delegation.handle_id = delivered.handle_id
                              AND delegation.delegation_kind = 'BACKGROUND_CHILD'
                              AND delegation.status = 'REENTRY_PENDING'
                            RETURNING delegation.handle_id
                        )
                        SELECT CASE
                            WHEN NOT EXISTS (SELECT 1 FROM fenced) THEN FALSE
                            WHEN EXISTS (SELECT 1 FROM terminal) THEN TRUE
                            ELSE raise_agent_async_delegation_integrity_error(
                                'fenced late-result delivery did not terminalize its durable handle')
                        END AS delivered
                        """)
                .bind("outboxId", current.outboxId())
                .bind("handleId", current.handleId())
                .bind("resultId", current.resultId())
                .bind("eventKey", current.eventKey())
                .bind("workerId", current.lease().workerId())
                .bind("claimToken", current.lease().fence().claimToken())
                .bind("claimGeneration", current.lease().fence().generation())
                .bind("now", deliveredAt)
                .bind("parentExecutionId", current.parent().parentExecutionId())
                .bind("sessionId", current.parent().sessionId())
                .bind("branchId", current.parent().branchId())
                .bind("turnId", current.parent().turnId())
                .bind("parentMessageId", current.parent().parentMessageId())
                .bind("parentRunId", current.parent().parentRunId())
                .bind("taskId", current.parent().taskId())
                .bind("outcome", current.outcome().name())
                .bind("resultFingerprint", current.resultFingerprint())
                .bind("content", projection.content())
                .bind("contentFingerprint", projection.contentFingerprint())
                .bind("runtimeStatus", runtimeStatus)
                .map((row, metadata) -> Boolean.TRUE.equals(row.get("delivered", Boolean.class)))
                .one();
    }

    private DelegationHandle mapHandle(Row row) {
        return new DelegationHandle(
                row.get("handle_id", UUID.class),
                row.get("delegation_key", String.class),
                row.get("request_fingerprint", String.class),
                DelegationKind.valueOf(row.get("delegation_kind", String.class)),
                parent(row),
                topology(row),
                row.get("target", String.class),
                row.get("command_fingerprint", String.class),
                DelegationStatus.valueOf(row.get("status", String.class)),
                instant(row, "available_at"),
                row.get("attempt_count", Integer.class),
                row.get("max_attempts", Integer.class),
                instant(row, "created_at"),
                instant(row, "updated_at"),
                instant(row, "completed_at"),
                row.get("optimistic_version", Long.class));
    }

    private DelegationClaim mapClaim(Row row) {
        UUID handleId = row.get("handle_id", UUID.class);
        QueueLease lease = new QueueLease(
                handleId,
                row.get("claimed_by", String.class),
                new QueueLease.Fence(
                        row.get("claim_token", UUID.class),
                        row.get("claim_generation", Long.class)),
                instant(row, "claimed_at"),
                instant(row, "heartbeat_at"),
                instant(row, "lease_expires_at"));
        return new DelegationClaim(
                handleId,
                row.get("delegation_key", String.class),
                DelegationKind.valueOf(row.get("delegation_kind", String.class)),
                parent(row),
                topology(row),
                row.get("target", String.class),
                json(row, "command_json"),
                row.get("command_schema_version", Integer.class),
                row.get("command_fingerprint", String.class),
                context(row),
                lease,
                cancellation(row),
                row.get("attempt_count", Integer.class),
                row.get("max_attempts", Integer.class));
    }

    private DelegationResultCommit mapResultCommit(Row row) {
        DelegationResult result = mapResult(row);
        return new DelegationResultCommit(
                result,
                row.get("outbox_id", UUID.class),
                row.get("event_key", String.class));
    }

    private DelegationResult mapResult(Row row) {
        return new DelegationResult(
                row.get("result_id", UUID.class),
                row.get("handle_id", UUID.class),
                row.get("claim_generation", Long.class),
                DelegationOutcome.valueOf(row.get("outcome", String.class)),
                row.get("child_run_id", UUID.class),
                json(row, "result_json"),
                row.get("result_schema_version", Integer.class),
                row.get("result_fingerprint", String.class),
                instant(row, "created_at"));
    }

    private DelegationReentryClaim mapReentryClaim(Row row) {
        UUID outboxId = row.get("outbox_id", UUID.class);
        QueueLease lease = new QueueLease(
                outboxId,
                row.get("claimed_by", String.class),
                new QueueLease.Fence(
                        row.get("claim_token", UUID.class),
                        row.get("claim_generation", Long.class)),
                instant(row, "claimed_at"),
                instant(row, "heartbeat_at"),
                instant(row, "lease_expires_at"));
        return new DelegationReentryClaim(
                outboxId,
                row.get("handle_id", UUID.class),
                row.get("result_id", UUID.class),
                row.get("event_key", String.class),
                new DelegationParentCoordinates(
                        row.get("parent_execution_id", UUID.class),
                        row.get("session_id", UUID.class),
                        row.get("branch_id", UUID.class),
                        row.get("turn_id", UUID.class),
                        row.get("parent_message_id", UUID.class),
                        row.get("parent_run_id", UUID.class),
                        row.get("task_id", UUID.class)),
                DelegationOutcome.valueOf(row.get("outcome", String.class)),
                row.get("child_run_id", UUID.class),
                json(row, "result_json"),
                row.get("result_schema_version", Integer.class),
                row.get("result_fingerprint", String.class),
                lease,
                row.get("attempt_count", Integer.class),
                row.get("max_attempts", Integer.class));
    }

    private static DelegationParentCoordinates parent(Row row) {
        return new DelegationParentCoordinates(
                row.get("parent_execution_id", UUID.class),
                row.get("session_id", UUID.class),
                row.get("branch_id", UUID.class),
                row.get("turn_id", UUID.class),
                row.get("parent_message_id", UUID.class),
                row.get("parent_run_id", UUID.class),
                row.get("task_id", UUID.class));
    }

    private static DelegationTopology topology(Row row) {
        return new DelegationTopology(
                row.get("child_execution_id", UUID.class),
                row.get("parent_handle_id", UUID.class),
                row.get("group_handle_id", UUID.class),
                row.get("parallel_index", Integer.class),
                row.get("parallel_child_count", Integer.class));
    }

    private static DelegationCancellation cancellation(Row row) {
        Instant requestedAt = instant(row, "cancel_requested_at");
        return requestedAt == null ? null : new DelegationCancellation(
                requestedAt,
                row.get("cancel_requested_by", String.class),
                row.get("cancel_reason", String.class));
    }

    private static DelegationContextEnvelope context(Row row) {
        if (row.get("context_packet_json", Json.class) == null) {
            return null;
        }
        return new DelegationContextEnvelope(
                json(row, "context_packet_json"),
                row.get("context_packet_digest", String.class),
                row.get("context_packet_key_id", String.class),
                instant(row, "context_packet_expires_at"),
                row.get("context_packet_schema_version", String.class));
    }

    private static String json(Row row, String column) {
        Json value = row.get(column, Json.class);
        return value == null ? null : value.asString();
    }

    private static Instant instant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static Duration requirePositive(Duration value, String name) {
        Duration duration = Objects.requireNonNull(value, name);
        if (duration.isZero() || duration.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return duration;
    }

    private static String truncate(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        return normalized.length() <= maxLength ? normalized : normalized.substring(0, maxLength);
    }

    private static <T> DatabaseClient.GenericExecuteSpec bindNullable(
            DatabaseClient.GenericExecuteSpec spec,
            String name,
            T value,
            Class<T> type
    ) {
        return value == null ? spec.bindNull(name, type) : spec.bind(name, value);
    }
}
