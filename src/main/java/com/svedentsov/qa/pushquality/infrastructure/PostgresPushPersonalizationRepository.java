package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushPersonalizationPort;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ActionMetadata;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ArmOutcomeAggregate;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .BanditPolicy;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .BanditPolicyPayload;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .BanditReadinessFacts;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .DecisionAction;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .Experiment;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ExperimentPayload;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ExperimentSummary;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OutcomeEvent;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OutcomeSample;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OutcomeType;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PersonalizationAction;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PersonalizationActionSummary;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PersonalizationDecision;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PolicyKind;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PublishBanditPolicyCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PublishExperimentCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PublishUserContextCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .RecordOutcomeCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .RecordSendEventCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .RegisterActionCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .RelevanceObservation;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .SendEvent;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .SendEventType;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ShuffleDiagnostic;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .UserContextPayload;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .UserContextSnapshot;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .UserContextSummary;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushOperationContracts.framedFingerprint;

import static com.svedentsov.qa.pushquality.domain
        .PushPersonalizationContracts.DECISION_VERSION;

/**
 * PostgreSQL implementation of the append-only personalization evidence model.
 */
@Repository
public class PostgresPushPersonalizationRepository
        implements PushPersonalizationPort {

    private static final TypeReference<List<DecisionAction>> DECISION_ACTIONS =
            new TypeReference<>() {
            };
    private static final Retry UNIQUE_CONFLICT_RETRY = Retry.backoff(
                    32,
                    Duration.ofMillis(2)
            )
            .maxBackoff(Duration.ofMillis(50))
            .filter(DuplicateKeyException.class::isInstance)
            .onRetryExhaustedThrow(
                    (spec, signal) -> signal.failure()
            );

    private static final String CONTEXT_COLUMNS = """
            context.id,
            context.project_id,
            context.version,
            context.subject_key_hash,
            context.payload_json,
            context.payload_hash,
            context.created_by,
            context.created_at,
            context.expires_at
            """;

    private static final String ACTION_COLUMNS = """
            action.id,
            action.project_id,
            action.version,
            action.action_ref,
            action.row_evaluation_id,
            action.content_hash,
            action.metadata_json,
            action.metadata_hash,
            action.created_by,
            action.created_at
            """;

    private static final String EXPERIMENT_COLUMNS = """
            experiment.id,
            experiment.project_id,
            experiment.version,
            experiment.payload_json,
            experiment.payload_hash,
            experiment.created_by,
            experiment.created_at
            """;

    private static final String DECISION_COLUMNS = """
            decision.id,
            decision.project_id,
            decision.context_snapshot_id,
            decision.experiment_id,
            decision.selected_action_id,
            decision.selected_action_ref,
            decision.selected_arm_code,
            decision.no_send,
            decision.selection_propensity,
            decision.policy_kind,
            decision.policy_version,
            decision.actions_json,
            decision.shuffle_diagnostic_json,
            decision.idempotency_key_hash,
            decision.decided_at
            """;

    private static final String BANDIT_COLUMNS = """
            policy.id,
            policy.project_id,
            policy.experiment_id,
            policy.version,
            policy.payload_json,
            policy.payload_hash,
            policy.created_by,
            policy.created_at
            """;

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;

    public PostgresPushPersonalizationRepository(
            DatabaseClient database,
            ObjectMapper objectMapper
    ) {
        this.database = database;
        this.objectMapper = objectMapper;
    }

    @Override
    public Mono<UserContextSnapshot> publishContext(
            PublishUserContextCommand command
    ) {
        return database.sql("""
                        WITH subject_lock AS MATERIALIZED (
                            SELECT pg_advisory_xact_lock(
                                hashtextextended(
                                    CAST(:projectId AS text)
                                        || ':' || :subjectKeyHash,
                                    49501
                                )
                            )
                        ),
                        existing AS MATERIALIZED (
                            SELECT stored.*
                              FROM push_user_context_snapshots stored
                             CROSS JOIN subject_lock
                             WHERE stored.project_id = :projectId
                               AND stored.subject_key_hash = :subjectKeyHash
                               AND stored.payload_hash = :payloadHash
                               AND stored.expires_at = :expiresAt
                        ),
                        next_version AS MATERIALIZED (
                            SELECT COALESCE(max(stored.version), 0) + 1
                                       AS version
                              FROM push_user_context_snapshots stored
                             CROSS JOIN subject_lock
                             WHERE stored.project_id = :projectId
                               AND stored.subject_key_hash = :subjectKeyHash
                        ),
                        inserted AS (
                            INSERT INTO push_user_context_snapshots (
                                id,
                                project_id,
                                subject_key_hash,
                                version,
                                schema_version,
                                payload_json,
                                payload_hash,
                                created_by,
                                created_at,
                                expires_at
                            )
                            SELECT :id,
                                   :projectId,
                                   :subjectKeyHash,
                                   next_version.version,
                                   :schemaVersion,
                                   :payloadJson,
                                   :payloadHash,
                                   :createdBy,
                                   :createdAt,
                                   :expiresAt
                              FROM next_version
                             WHERE NOT EXISTS (SELECT 1 FROM existing)
                            RETURNING *
                        )
                        SELECT *
                          FROM inserted
                        UNION ALL
                        SELECT *
                          FROM existing
                         WHERE NOT EXISTS (SELECT 1 FROM inserted)
                        LIMIT 1
                        """)
                .bind("id", command.contextId())
                .bind("projectId", command.projectId())
                .bind("subjectKeyHash", command.subjectKeyHash())
                .bind(
                        "schemaVersion",
                        command.payload().schemaVersion()
                )
                .bind("payloadJson", json(command.payload()))
                .bind("payloadHash", command.payloadHash())
                .bind("createdBy", command.createdBy())
                .bind("createdAt", timestamp(command.createdAt()))
                .bind("expiresAt", timestamp(command.expiresAt()))
                .map((row, metadata) -> context(row))
                .one()
                .retryWhen(UNIQUE_CONFLICT_RETRY);
    }

    @Override
    public Mono<UserContextSnapshot> findContext(
            UUID projectId,
            UUID contextId
    ) {
        return database.sql("""
                        SELECT %s
                          FROM push_user_context_snapshots context
                         WHERE context.project_id = :projectId
                           AND context.id = :contextId
                        """.formatted(CONTEXT_COLUMNS))
                .bind("projectId", projectId)
                .bind("contextId", contextId)
                .map((row, metadata) -> context(row))
                .one();
    }

    @Override
    public Flux<UserContextSummary> listContexts(
            UUID projectId,
            int limit
    ) {
        return database.sql("""
                        SELECT context.id,
                               context.version,
                               context.subject_key_hash,
                               context.payload_hash,
                               CAST(
                                   context.payload_json
                                       ->> 'marketingSuppressed'
                                   AS boolean
                               ) AS marketing_suppressed,
                               context.created_at,
                               context.expires_at
                          FROM push_user_context_snapshots context
                         WHERE context.project_id = :projectId
                         ORDER BY context.created_at DESC, context.id DESC
                         LIMIT :limit
                        """)
                .bind("projectId", projectId)
                .bind("limit", limit)
                .map((row, metadata) -> new UserContextSummary(
                        requiredUuid(row, "id"),
                        requiredInt(row, "version"),
                        requiredText(row, "subject_key_hash"),
                        requiredText(row, "payload_hash"),
                        Boolean.TRUE.equals(row.get(
                                "marketing_suppressed",
                                Boolean.class
                        )),
                        requiredInstant(row, "created_at"),
                        requiredInstant(row, "expires_at")
                ))
                .all();
    }

    @Override
    public Mono<PersonalizationAction> registerAction(
            RegisterActionCommand command
    ) {
        return database.sql("""
                        WITH action_lock AS MATERIALIZED (
                            SELECT pg_advisory_xact_lock(
                                hashtextextended(
                                    CAST(:projectId AS text)
                                        || ':' || :actionRef,
                                    49502
                                )
                            )
                        ),
                        source AS MATERIALIZED (
                            SELECT evaluation.id AS row_evaluation_id,
                                   revision.content_hash
                              FROM push_row_evaluations evaluation
                              JOIN push_content_revisions revision
                                ON revision.project_id =
                                   evaluation.project_id
                               AND revision.id =
                                   evaluation.content_revision_id
                             CROSS JOIN action_lock
                             WHERE evaluation.project_id = :projectId
                               AND evaluation.id = :rowEvaluationId
                               AND evaluation.status = 'COMPLETED'
                               AND evaluation.system_verdict = 'PASS'
                               AND revision.content_visibility = 'AVAILABLE'
                        ),
                        existing AS MATERIALIZED (
                            SELECT stored.*
                              FROM push_personalization_actions stored
                             WHERE stored.project_id = :projectId
                               AND stored.action_ref = :actionRef
                               AND stored.row_evaluation_id =
                                   :rowEvaluationId
                               AND stored.metadata_hash = :metadataHash
                        ),
                        next_version AS MATERIALIZED (
                            SELECT COALESCE(max(stored.version), 0) + 1
                                       AS version
                              FROM push_personalization_actions stored
                             WHERE stored.project_id = :projectId
                               AND stored.action_ref = :actionRef
                        ),
                        inserted AS (
                            INSERT INTO push_personalization_actions (
                                id,
                                project_id,
                                action_ref,
                                version,
                                row_evaluation_id,
                                content_hash,
                                schema_version,
                                metadata_json,
                                metadata_hash,
                                created_by,
                                created_at
                            )
                            SELECT :id,
                                   :projectId,
                                   :actionRef,
                                   next_version.version,
                                   source.row_evaluation_id,
                                   source.content_hash,
                                   :schemaVersion,
                                   :metadataJson,
                                   :metadataHash,
                                   :createdBy,
                                   :createdAt
                              FROM source
                             CROSS JOIN next_version
                             WHERE NOT EXISTS (SELECT 1 FROM existing)
                            RETURNING *
                        )
                        SELECT *
                          FROM inserted
                        UNION ALL
                        SELECT *
                          FROM existing
                         WHERE NOT EXISTS (SELECT 1 FROM inserted)
                        LIMIT 1
                        """)
                .bind("id", command.actionId())
                .bind("projectId", command.projectId())
                .bind("actionRef", command.actionRef())
                .bind("rowEvaluationId", command.rowEvaluationId())
                .bind(
                        "schemaVersion",
                        command.metadata().schemaVersion()
                )
                .bind("metadataJson", json(command.metadata()))
                .bind("metadataHash", command.metadataHash())
                .bind("createdBy", command.createdBy())
                .bind("createdAt", timestamp(command.createdAt()))
                .map((row, metadata) -> action(row))
                .one()
                .retryWhen(UNIQUE_CONFLICT_RETRY);
    }

    @Override
    public Mono<PersonalizationAction> findAction(
            UUID projectId,
            UUID actionId
    ) {
        return database.sql("""
                        SELECT %s
                          FROM push_personalization_actions action
                         WHERE action.project_id = :projectId
                           AND action.id = :actionId
                        """.formatted(ACTION_COLUMNS))
                .bind("projectId", projectId)
                .bind("actionId", actionId)
                .map((row, metadata) -> action(row))
                .one();
    }

    @Override
    public Mono<Map<UUID, PersonalizationAction>> findActions(
            UUID projectId,
            Collection<UUID> actionIds
    ) {
        List<UUID> ids = List.copyOf(actionIds);
        if (ids.isEmpty()) {
            return Mono.just(Map.of());
        }
        return database.sql("""
                        SELECT %s
                          FROM push_personalization_actions action
                          JOIN push_row_evaluations evaluation
                            ON evaluation.project_id = action.project_id
                           AND evaluation.id = action.row_evaluation_id
                          JOIN push_content_revisions revision
                            ON revision.project_id = action.project_id
                           AND revision.id =
                               evaluation.content_revision_id
                         WHERE action.project_id = :projectId
                           AND action.id = ANY(:actionIds)
                           AND evaluation.status = 'COMPLETED'
                           AND evaluation.system_verdict = 'PASS'
                           AND revision.content_visibility = 'AVAILABLE'
                        """.formatted(ACTION_COLUMNS))
                .bind("projectId", projectId)
                .bind("actionIds", ids.toArray(UUID[]::new))
                .map((row, metadata) -> action(row))
                .all()
                .collectMap(
                        PersonalizationAction::id,
                        value -> value,
                        LinkedHashMap::new
                )
                .map(Map::copyOf);
    }

    @Override
    public Flux<PersonalizationActionSummary> listActions(
            UUID projectId,
            int limit
    ) {
        return database.sql("""
                        SELECT action.id,
                               action.version,
                               action.action_ref,
                               action.row_evaluation_id,
                               action.content_hash,
                               action.metadata_hash,
                               action.created_at
                          FROM push_personalization_actions action
                         WHERE action.project_id = :projectId
                         ORDER BY action.created_at DESC, action.id DESC
                         LIMIT :limit
                        """)
                .bind("projectId", projectId)
                .bind("limit", limit)
                .map((row, metadata) ->
                        new PersonalizationActionSummary(
                                requiredUuid(row, "id"),
                                requiredInt(row, "version"),
                                requiredText(row, "action_ref"),
                                requiredUuid(
                                        row,
                                        "row_evaluation_id"
                                ),
                                requiredText(row, "content_hash"),
                                requiredText(row, "metadata_hash"),
                                requiredInstant(row, "created_at")
                        ))
                .all();
    }

    @Override
    public Mono<Experiment> publishExperiment(
            PublishExperimentCommand command
    ) {
        Json payload = json(command.payload());
        Json arms = json(command.payload().arms());
        return database.sql("""
                        WITH experiment_lock AS MATERIALIZED (
                            SELECT pg_advisory_xact_lock(
                                hashtextextended(
                                    CAST(:projectId AS text)
                                        || ':' || :experimentCode,
                                    49503
                                )
                            )
                        ),
                        existing AS MATERIALIZED (
                            SELECT stored.*
                              FROM push_personalization_experiments stored
                             CROSS JOIN experiment_lock
                             WHERE stored.project_id = :projectId
                               AND stored.experiment_code =
                                   :experimentCode
                               AND stored.payload_hash = :payloadHash
                        ),
                        next_version AS MATERIALIZED (
                            SELECT COALESCE(max(stored.version), 0) + 1
                                       AS version
                              FROM push_personalization_experiments stored
                             CROSS JOIN experiment_lock
                             WHERE stored.project_id = :projectId
                               AND stored.experiment_code =
                                   :experimentCode
                        ),
                        inserted AS (
                            INSERT INTO push_personalization_experiments (
                                id,
                                project_id,
                                experiment_code,
                                version,
                                name,
                                schema_version,
                                primary_outcome,
                                starts_at,
                                ends_at,
                                payload_json,
                                payload_hash,
                                created_by,
                                created_at
                            )
                            SELECT :id,
                                   :projectId,
                                   :experimentCode,
                                   next_version.version,
                                   :name,
                                   :schemaVersion,
                                   :primaryOutcome,
                                   :startsAt,
                                   :endsAt,
                                   :payloadJson,
                                   :payloadHash,
                                   :createdBy,
                                   :createdAt
                              FROM next_version
                             WHERE NOT EXISTS (SELECT 1 FROM existing)
                            RETURNING *
                        ),
                        inserted_arms AS (
                            INSERT INTO
                                push_personalization_experiment_arms (
                                    experiment_id,
                                    project_id,
                                    arm_code,
                                    action_id,
                                    no_send,
                                    allocation_basis_points
                                )
                            SELECT inserted.id,
                                   inserted.project_id,
                                   arm ->> 'armCode',
                                   NULLIF(
                                       arm ->> 'actionId',
                                       ''
                                   )::uuid,
                                   (arm ->> 'noSend')::boolean,
                                   (
                                       arm
                                           ->> 'allocationBasisPoints'
                                   )::integer
                              FROM inserted
                             CROSS JOIN jsonb_array_elements(
                                 CAST(:armsJson AS jsonb)
                             ) arm
                            RETURNING experiment_id
                        ),
                        insertion_fence AS MATERIALIZED (
                            SELECT count(*) AS inserted_arm_count
                              FROM inserted_arms
                        )
                        SELECT candidate.*
                          FROM (
                              SELECT * FROM inserted
                              UNION ALL
                              SELECT * FROM existing
                               WHERE NOT EXISTS (
                                   SELECT 1 FROM inserted
                               )
                          ) candidate
                         CROSS JOIN insertion_fence
                         LIMIT 1
                        """)
                .bind("id", command.experimentId())
                .bind("projectId", command.projectId())
                .bind(
                        "experimentCode",
                        command.payload().experimentCode()
                )
                .bind("name", command.payload().name())
                .bind(
                        "schemaVersion",
                        command.payload().schemaVersion()
                )
                .bind(
                        "primaryOutcome",
                        command.payload().primaryOutcome().name()
                )
                .bind(
                        "startsAt",
                        timestamp(command.payload().startsAt())
                )
                .bind(
                        "endsAt",
                        timestamp(command.payload().endsAt())
                )
                .bind("payloadJson", payload)
                .bind("armsJson", arms)
                .bind("payloadHash", command.payloadHash())
                .bind("createdBy", command.createdBy())
                .bind("createdAt", timestamp(command.createdAt()))
                .map((row, metadata) -> experiment(row))
                .one()
                .retryWhen(UNIQUE_CONFLICT_RETRY);
    }

    @Override
    public Mono<Experiment> findExperiment(
            UUID projectId,
            UUID experimentId
    ) {
        return database.sql("""
                        SELECT %s
                          FROM push_personalization_experiments experiment
                         WHERE experiment.project_id = :projectId
                           AND experiment.id = :experimentId
                        """.formatted(EXPERIMENT_COLUMNS))
                .bind("projectId", projectId)
                .bind("experimentId", experimentId)
                .map((row, metadata) -> experiment(row))
                .one();
    }

    @Override
    public Flux<ExperimentSummary> listExperiments(
            UUID projectId,
            int limit
    ) {
        return database.sql("""
                        SELECT experiment.id,
                               experiment.version,
                               experiment.experiment_code,
                               experiment.name,
                               experiment.primary_outcome,
                               experiment.starts_at,
                               experiment.ends_at,
                               experiment.payload_hash,
                               experiment.created_at
                          FROM push_personalization_experiments experiment
                         WHERE experiment.project_id = :projectId
                         ORDER BY experiment.created_at DESC,
                                  experiment.id DESC
                         LIMIT :limit
                        """)
                .bind("projectId", projectId)
                .bind("limit", limit)
                .map((row, metadata) -> new ExperimentSummary(
                        requiredUuid(row, "id"),
                        requiredInt(row, "version"),
                        requiredText(row, "experiment_code"),
                        requiredText(row, "name"),
                        OutcomeType.valueOf(requiredText(
                                row,
                                "primary_outcome"
                        )),
                        requiredInstant(row, "starts_at"),
                        requiredInstant(row, "ends_at"),
                        requiredText(row, "payload_hash"),
                        requiredInstant(row, "created_at")
                ))
                .all();
    }

    @Override
    public Mono<PersonalizationDecision> saveDecision(
            PersonalizationDecision decision
    ) {
        return saveDecision(
                decision,
                0L,
                framedFingerprint(
                        "push-personalization-decision-v1",
                        decision.projectId().toString(),
                        decision.contextSnapshotId().toString(),
                        decision.experimentId().toString()
                )
        );
    }

    @Override
    public Mono<PersonalizationDecision> saveDecision(
            PersonalizationDecision decision,
            long operationGeneration,
            String requestFingerprint
    ) {
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                        WITH existing AS MATERIALIZED (
                            SELECT stored.*
                              FROM push_personalization_decisions stored
                             WHERE stored.project_id = :projectId
                               AND stored.idempotency_key_hash =
                                   :idempotencyKeyHash
                        ),
                        inserted AS (
                            INSERT INTO push_personalization_decisions (
                                id,
                                project_id,
                                context_snapshot_id,
                                experiment_id,
                                selected_action_id,
                                selected_action_ref,
                                selected_arm_code,
                                no_send,
                                selection_propensity,
                                policy_kind,
                                policy_version,
                                decision_version,
                                actions_json,
                                 shuffle_diagnostic_json,
                                 idempotency_key_hash,
                                 operation_generation,
                                 request_fingerprint,
                                 decided_at
                            )
                            SELECT :id,
                                   :projectId,
                                   :contextSnapshotId,
                                   :experimentId,
                                   :selectedActionId,
                                   :selectedActionRef,
                                   :selectedArmCode,
                                   :noSend,
                                   :selectionPropensity,
                                   :policyKind,
                                   :policyVersion,
                                   :decisionVersion,
                                   :actionsJson,
                                    :shuffleJson,
                                    :idempotencyKeyHash,
                                    :operationGeneration,
                                    :requestFingerprint,
                                    :decidedAt
                             WHERE NOT EXISTS (SELECT 1 FROM existing)
                            RETURNING *
                        ),
                        inserted_actions AS (
                            INSERT INTO
                                push_personalization_decision_actions (
                                    decision_id,
                                    project_id,
                                    arm_code,
                                    action_id,
                                    action_ref,
                                    no_send,
                                    eligible,
                                    relevance_score,
                                    relevance_json,
                                    selection_propensity
                                )
                            SELECT inserted.id,
                                   inserted.project_id,
                                   item ->> 'armCode',
                                   NULLIF(
                                       item ->> 'actionId',
                                       ''
                                   )::uuid,
                                   item ->> 'actionRef',
                                   (item ->> 'noSend')::boolean,
                                   (item ->> 'eligible')::boolean,
                                   (
                                       item -> 'relevance' ->> 'score'
                                   )::integer,
                                   item -> 'relevance',
                                   (
                                       item
                                           ->> 'selectionPropensity'
                                   )::numeric
                              FROM inserted
                             CROSS JOIN jsonb_array_elements(
                                 CAST(:actionsJson AS jsonb)
                             ) item
                            RETURNING decision_id
                        ),
                        insertion_fence AS MATERIALIZED (
                            SELECT count(*) AS inserted_action_count
                              FROM inserted_actions
                        )
                        SELECT candidate.*
                          FROM (
                              SELECT * FROM inserted
                              UNION ALL
                              SELECT * FROM existing
                               WHERE NOT EXISTS (
                                   SELECT 1 FROM inserted
                               )
                          ) candidate
                         CROSS JOIN insertion_fence
                         LIMIT 1
                        """)
                .bind("id", decision.id())
                .bind("projectId", decision.projectId())
                .bind(
                        "contextSnapshotId",
                        decision.contextSnapshotId()
                )
                .bind("experimentId", decision.experimentId())
                .bind("selectedActionRef", decision.selectedActionRef())
                .bind("selectedArmCode", decision.selectedArmCode())
                .bind("noSend", decision.noSend())
                .bind(
                        "selectionPropensity",
                        decision.selectionPropensity()
                )
                .bind("policyKind", decision.policyKind().name())
                .bind("policyVersion", decision.policyVersion())
                .bind("decisionVersion", DECISION_VERSION)
                .bind("actionsJson", json(decision.actions()))
                .bind(
                        "shuffleJson",
                        json(decision.shuffleDiagnostic())
                )
                 .bind(
                         "idempotencyKeyHash",
                         decision.idempotencyKeyHash()
                 )
                 .bind("operationGeneration", operationGeneration)
                 .bind("requestFingerprint", requestFingerprint)
                 .bind("decidedAt", timestamp(decision.decidedAt()));
        spec = bindNullable(
                spec,
                "selectedActionId",
                decision.selectedActionId(),
                UUID.class
        );
        return spec.map((row, metadata) -> decision(row))
                .one()
                .retryWhen(UNIQUE_CONFLICT_RETRY);
    }

    @Override
    public Mono<PersonalizationDecision> findDecision(
            UUID projectId,
            UUID decisionId
    ) {
        return database.sql("""
                        SELECT %s
                          FROM push_personalization_decisions decision
                         WHERE decision.project_id = :projectId
                           AND decision.id = :decisionId
                        """.formatted(DECISION_COLUMNS))
                .bind("projectId", projectId)
                .bind("decisionId", decisionId)
                .map((row, metadata) -> decision(row))
                .one();
    }

    @Override
    public Mono<SendEvent> recordSendEvent(
            RecordSendEventCommand command
    ) {
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                        WITH existing AS MATERIALIZED (
                            SELECT stored.*
                              FROM push_personalization_send_events stored
                             WHERE stored.project_id = :projectId
                               AND stored.idempotency_key_hash =
                                   :idempotencyKeyHash
                        ),
                        inserted AS (
                            INSERT INTO push_personalization_send_events (
                                id,
                                project_id,
                                decision_id,
                                event_type,
                                provider_reference_hash,
                                idempotency_key_hash,
                                operation_generation,
                                request_fingerprint,
                                occurred_at,
                                recorded_at
                            )
                            SELECT :id,
                                   decision.project_id,
                                   decision.id,
                                   :eventType,
                                   :providerReferenceHash,
                                   :idempotencyKeyHash,
                                   :operationGeneration,
                                   :requestFingerprint,
                                   :occurredAt,
                                   :recordedAt
                              FROM push_personalization_decisions decision
                             WHERE decision.project_id = :projectId
                               AND decision.id = :decisionId
                               AND NOT decision.no_send
                               AND :occurredAt >= decision.decided_at
                               AND NOT EXISTS (
                                   SELECT 1 FROM existing
                               )
                            RETURNING *
                        )
                        SELECT *
                          FROM inserted
                        UNION ALL
                        SELECT *
                          FROM existing
                         WHERE NOT EXISTS (SELECT 1 FROM inserted)
                        LIMIT 1
                        """)
                .bind("id", command.eventId())
                .bind("projectId", command.projectId())
                .bind("decisionId", command.decisionId())
                .bind("eventType", command.eventType().name())
                 .bind(
                         "idempotencyKeyHash",
                         command.idempotencyKeyHash()
                 )
                 .bind(
                         "operationGeneration",
                         command.operationGeneration()
                 )
                 .bind(
                         "requestFingerprint",
                         command.requestFingerprint()
                 )
                .bind("occurredAt", timestamp(command.occurredAt()))
                .bind("recordedAt", timestamp(command.recordedAt()));
        spec = bindNullable(
                spec,
                "providerReferenceHash",
                command.providerReferenceHash(),
                String.class
        );
        return spec.map((row, metadata) -> sendEvent(row))
                .one()
                .retryWhen(UNIQUE_CONFLICT_RETRY);
    }

    @Override
    public Mono<OutcomeEvent> recordOutcome(
            RecordOutcomeCommand command
    ) {
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                        WITH existing AS MATERIALIZED (
                            SELECT stored.*
                              FROM push_personalization_outcomes stored
                             WHERE stored.project_id = :projectId
                               AND stored.idempotency_key_hash =
                                   :idempotencyKeyHash
                        ),
                        inserted AS (
                            INSERT INTO push_personalization_outcomes (
                                id,
                                project_id,
                                decision_id,
                                send_event_id,
                                outcome_type,
                                outcome_value,
                                idempotency_key_hash,
                                operation_generation,
                                request_fingerprint,
                                occurred_at,
                                recorded_at
                            )
                            SELECT :id,
                                   decision.project_id,
                                   decision.id,
                                   :sendEventId,
                                   :outcomeType,
                                   :outcomeValue,
                                   :idempotencyKeyHash,
                                   :operationGeneration,
                                   :requestFingerprint,
                                   :occurredAt,
                                   :recordedAt
                              FROM push_personalization_decisions decision
                             WHERE decision.project_id = :projectId
                               AND decision.id = :decisionId
                               AND :occurredAt >= decision.decided_at
                               AND (
                                   (
                                       decision.no_send
                                       AND :sendEventId IS NULL
                                   )
                                   OR (
                                       NOT decision.no_send
                                       AND :sendEventId IS NOT NULL
                                       AND EXISTS (
                                           SELECT 1
                                             FROM
                                               push_personalization_send_events
                                                   send
                                            WHERE send.project_id =
                                                  decision.project_id
                                              AND send.decision_id =
                                                  decision.id
                                              AND send.id = :sendEventId
                                       )
                                   )
                               )
                               AND NOT EXISTS (
                                   SELECT 1 FROM existing
                               )
                            RETURNING *
                        )
                        SELECT *
                          FROM inserted
                        UNION ALL
                        SELECT *
                          FROM existing
                         WHERE NOT EXISTS (SELECT 1 FROM inserted)
                        LIMIT 1
                        """)
                .bind("id", command.outcomeId())
                .bind("projectId", command.projectId())
                .bind("decisionId", command.decisionId())
                .bind("outcomeType", command.outcomeType().name())
                .bind("outcomeValue", command.value())
                 .bind(
                         "idempotencyKeyHash",
                         command.idempotencyKeyHash()
                 )
                 .bind(
                         "operationGeneration",
                         command.operationGeneration()
                 )
                 .bind(
                         "requestFingerprint",
                         command.requestFingerprint()
                 )
                .bind("occurredAt", timestamp(command.occurredAt()))
                .bind("recordedAt", timestamp(command.recordedAt()));
        spec = bindNullable(
                spec,
                "sendEventId",
                command.sendEventId(),
                UUID.class
        );
        return spec.map((row, metadata) -> outcome(row))
                .one()
                .retryWhen(UNIQUE_CONFLICT_RETRY);
    }

    @Override
    public Flux<ArmOutcomeAggregate> aggregateOutcomes(
            UUID projectId,
            UUID experimentId,
            OutcomeType outcomeType,
            Instant decidedBefore
    ) {
        return database.sql("""
                        WITH mature AS MATERIALIZED (
                            SELECT decision.id,
                                   decision.selected_arm_code,
                                   decision.selected_action_ref,
                                   decision.no_send
                              FROM push_personalization_decisions decision
                             WHERE decision.project_id = :projectId
                               AND decision.experiment_id = :experimentId
                               AND decision.policy_kind =
                                   'RANDOMIZED_EXPERIMENT'
                               AND decision.decided_at < :decidedBefore
                        ),
                        rewards AS MATERIALIZED (
                            SELECT mature.id,
                                   count(outcome.id) > 0
                                       AS has_observation,
                                   CASE
                                       WHEN :outcomeType = 'REVENUE'
                                       THEN sum(outcome.outcome_value)
                                       ELSE max(outcome.outcome_value)
                                   END AS reward
                              FROM mature
                              LEFT JOIN push_personalization_outcomes outcome
                                ON outcome.project_id = :projectId
                               AND outcome.decision_id = mature.id
                               AND outcome.outcome_type = :outcomeType
                             GROUP BY mature.id
                        )
                        SELECT arm.arm_code,
                               COALESCE(
                                   action.action_ref,
                                   'NO_SEND'
                               ) AS action_ref,
                               arm.no_send,
                               count(mature.id) AS assigned_count,
                               count(mature.id) FILTER (
                                   WHERE rewards.has_observation
                               ) AS observed_count,
                               CAST(
                                   COALESCE(sum(rewards.reward), 0)
                                   AS NUMERIC(28, 12)
                               ) AS outcome_sum,
                               CAST(
                                   COALESCE(
                                       sum(
                                           rewards.reward
                                               * rewards.reward
                                       ),
                                       0
                                   )
                                   AS NUMERIC(28, 12)
                               ) AS outcome_square_sum
                          FROM push_personalization_experiment_arms arm
                          LEFT JOIN push_personalization_actions action
                            ON action.project_id = arm.project_id
                           AND action.id = arm.action_id
                          LEFT JOIN mature
                            ON mature.selected_arm_code = arm.arm_code
                          LEFT JOIN rewards
                            ON rewards.id = mature.id
                         WHERE arm.project_id = :projectId
                           AND arm.experiment_id = :experimentId
                         GROUP BY arm.arm_code,
                                  action.action_ref,
                                  arm.no_send
                         ORDER BY arm.arm_code
                        """)
                .bind("projectId", projectId)
                .bind("experimentId", experimentId)
                .bind("outcomeType", outcomeType.name())
                .bind("decidedBefore", timestamp(decidedBefore))
                .map((row, metadata) -> new ArmOutcomeAggregate(
                        requiredText(row, "arm_code"),
                        requiredText(row, "action_ref"),
                        requiredBoolean(row, "no_send"),
                        requiredLong(row, "assigned_count"),
                        requiredLong(row, "observed_count"),
                        requiredDecimal(row, "outcome_sum"),
                        requiredDecimal(row, "outcome_square_sum")
                ))
                .all();
    }

    @Override
    public Flux<OutcomeSample> outcomeSamples(
            UUID projectId,
            UUID experimentId,
            OutcomeType outcomeType,
            Instant decidedBefore,
            int limit
    ) {
        return database.sql("""
                        SELECT decision.selected_arm_code,
                               decision.selected_action_ref,
                               decision.no_send,
                               decision.selection_propensity,
                               CASE
                                   WHEN count(outcome.id) = 0
                                   THEN NULL
                                   WHEN :outcomeType = 'REVENUE'
                                   THEN sum(outcome.outcome_value)
                                   ELSE max(outcome.outcome_value)
                               END AS outcome_value
                          FROM push_personalization_decisions decision
                          LEFT JOIN push_personalization_outcomes outcome
                            ON outcome.project_id = decision.project_id
                           AND outcome.decision_id = decision.id
                           AND outcome.outcome_type = :outcomeType
                         WHERE decision.project_id = :projectId
                           AND decision.experiment_id = :experimentId
                           AND decision.policy_kind =
                               'RANDOMIZED_EXPERIMENT'
                           AND decision.decided_at < :decidedBefore
                         GROUP BY decision.id
                         ORDER BY decision.decided_at DESC, decision.id DESC
                         LIMIT :limit
                        """)
                .bind("projectId", projectId)
                .bind("experimentId", experimentId)
                .bind("outcomeType", outcomeType.name())
                .bind("decidedBefore", timestamp(decidedBefore))
                .bind("limit", limit)
                .map((row, metadata) -> new OutcomeSample(
                        requiredText(row, "selected_arm_code"),
                        requiredText(row, "selected_action_ref"),
                        requiredBoolean(row, "no_send"),
                        requiredDecimal(row, "selection_propensity"),
                        nullableDecimal(row, "outcome_value")
                ))
                .all();
    }

    @Override
    public Flux<RelevanceObservation> relevanceObservations(
            UUID projectId,
            UUID experimentId,
            int limit
    ) {
        return database.sql("""
                        SELECT context.payload_json AS context_json,
                               action.metadata_json AS action_json
                          FROM push_personalization_decisions decision
                          JOIN push_user_context_snapshots context
                            ON context.project_id = decision.project_id
                           AND context.id = decision.context_snapshot_id
                          JOIN push_personalization_actions action
                            ON action.project_id = decision.project_id
                           AND action.id = decision.selected_action_id
                         WHERE decision.project_id = :projectId
                           AND decision.experiment_id = :experimentId
                           AND NOT decision.no_send
                         ORDER BY decision.decided_at DESC, decision.id DESC
                         LIMIT :limit
                        """)
                .bind("projectId", projectId)
                .bind("experimentId", experimentId)
                .bind("limit", limit)
                .map((row, metadata) -> new RelevanceObservation(
                        readJson(
                                row.get("context_json"),
                                UserContextPayload.class
                        ),
                        readJson(
                                row.get("action_json"),
                                ActionMetadata.class
                        ),
                        true
                ))
                .all();
    }

    @Override
    public Mono<BanditReadinessFacts> banditReadinessFacts(
            UUID projectId,
            UUID experimentId,
            OutcomeType outcomeType,
            Instant decidedBefore
    ) {
        return database.sql("""
                        WITH mature AS MATERIALIZED (
                            SELECT decision.*
                              FROM push_personalization_decisions decision
                             WHERE decision.project_id = :projectId
                               AND decision.experiment_id = :experimentId
                               AND decision.policy_kind =
                                   'RANDOMIZED_EXPERIMENT'
                               AND decision.decided_at < :decidedBefore
                        ),
                        action_counts AS (
                            SELECT selected_arm_code,
                                   count(*) AS decision_count
                              FROM mature
                             GROUP BY selected_arm_code
                        ),
                        expected_arms AS (
                            SELECT arm.arm_code,
                                   COALESCE(
                                       action_counts.decision_count,
                                       0
                                   ) AS decision_count
                              FROM push_personalization_experiment_arms arm
                              LEFT JOIN action_counts
                                ON action_counts.selected_arm_code =
                                   arm.arm_code
                             WHERE arm.project_id = :projectId
                               AND arm.experiment_id = :experimentId
                        )
                        SELECT count(mature.id) AS decision_count,
                               COALESCE(
                                   (
                                       SELECT min(decision_count)
                                         FROM expected_arms
                                   ),
                                   0
                               ) AS minimum_action_decision_count,
                               count(DISTINCT outcome.decision_id)
                                   AS outcome_count,
                               COALESCE(
                                   min(mature.selection_propensity),
                                   0
                               ) AS minimum_logged_propensity,
                               COALESCE(
                                   sum(
                                       LEAST(
                                           20,
                                           1 / mature.selection_propensity
                                       )
                                   ),
                                   0
                               ) AS importance_weight_sum,
                               COALESCE(
                                   sum(
                                       power(
                                           LEAST(
                                               20,
                                               1 /
                                               mature.selection_propensity
                                           ),
                                           2
                                       )
                                   ),
                                   0
                               ) AS importance_weight_square_sum,
                               EXISTS (
                                   SELECT 1
                                     FROM
                                       push_personalization_bandit_policies
                                           policy
                                    WHERE policy.project_id = :projectId
                                      AND policy.experiment_id =
                                          :experimentId
                               ) AS active_policy
                          FROM mature
                          LEFT JOIN push_personalization_outcomes outcome
                            ON outcome.project_id = mature.project_id
                           AND outcome.decision_id = mature.id
                           AND outcome.outcome_type = :outcomeType
                        """)
                .bind("projectId", projectId)
                .bind("experimentId", experimentId)
                .bind("outcomeType", outcomeType.name())
                .bind("decidedBefore", timestamp(decidedBefore))
                .map((row, metadata) -> new BanditReadinessFacts(
                        requiredLong(row, "decision_count"),
                        requiredLong(
                                row,
                                "minimum_action_decision_count"
                        ),
                        requiredLong(row, "outcome_count"),
                        requiredDecimal(
                                row,
                                "minimum_logged_propensity"
                        ),
                        requiredDecimal(
                                row,
                                "importance_weight_sum"
                        ),
                        requiredDecimal(
                                row,
                                "importance_weight_square_sum"
                        ),
                        requiredBoolean(row, "active_policy")
                ))
                .one();
    }

    @Override
    public Mono<BanditPolicy> publishBanditPolicy(
            PublishBanditPolicyCommand command
    ) {
        return database.sql("""
                        WITH policy_lock AS MATERIALIZED (
                            SELECT pg_advisory_xact_lock(
                                hashtextextended(
                                    CAST(:projectId AS text)
                                        || ':' || CAST(
                                            :experimentId AS text
                                        ),
                                    49504
                                )
                            )
                        ),
                        existing AS MATERIALIZED (
                            SELECT stored.*
                              FROM
                                push_personalization_bandit_policies stored
                             CROSS JOIN policy_lock
                             WHERE stored.project_id = :projectId
                               AND stored.experiment_id = :experimentId
                               AND stored.payload_hash = :payloadHash
                        ),
                        next_version AS MATERIALIZED (
                            SELECT COALESCE(max(stored.version), 0) + 1
                                       AS version
                              FROM
                                push_personalization_bandit_policies stored
                             CROSS JOIN policy_lock
                             WHERE stored.project_id = :projectId
                               AND stored.experiment_id = :experimentId
                        ),
                        inserted AS (
                            INSERT INTO
                                push_personalization_bandit_policies (
                                    id,
                                    project_id,
                                    experiment_id,
                                    version,
                                    schema_version,
                                    policy_version,
                                    payload_json,
                                    payload_hash,
                                    created_by,
                                    created_at
                                )
                            SELECT :id,
                                   :projectId,
                                   :experimentId,
                                   next_version.version,
                                   :schemaVersion,
                                   :policyVersion,
                                   :payloadJson,
                                   :payloadHash,
                                   :createdBy,
                                   :createdAt
                              FROM next_version
                              JOIN push_personalization_experiments experiment
                                ON experiment.project_id = :projectId
                               AND experiment.id = :experimentId
                             WHERE NOT EXISTS (SELECT 1 FROM existing)
                            RETURNING *
                        )
                        SELECT *
                          FROM inserted
                        UNION ALL
                        SELECT *
                          FROM existing
                         WHERE NOT EXISTS (SELECT 1 FROM inserted)
                        LIMIT 1
                        """)
                .bind("id", command.policyId())
                .bind("projectId", command.projectId())
                .bind("experimentId", command.experimentId())
                .bind(
                        "schemaVersion",
                        command.payload().schemaVersion()
                )
                .bind(
                        "policyVersion",
                        command.payload().policyVersion()
                )
                .bind("payloadJson", json(command.payload()))
                .bind("payloadHash", command.payloadHash())
                .bind("createdBy", command.createdBy())
                .bind("createdAt", timestamp(command.createdAt()))
                .map((row, metadata) -> banditPolicy(row))
                .one()
                .retryWhen(UNIQUE_CONFLICT_RETRY);
    }

    @Override
    public Mono<BanditPolicy> findActiveBanditPolicy(
            UUID projectId,
            UUID experimentId
    ) {
        return database.sql("""
                        SELECT %s
                          FROM
                            push_personalization_bandit_policies policy
                         WHERE policy.project_id = :projectId
                           AND policy.experiment_id = :experimentId
                         ORDER BY policy.version DESC
                         LIMIT 1
                        """.formatted(BANDIT_COLUMNS))
                .bind("projectId", projectId)
                .bind("experimentId", experimentId)
                .map((row, metadata) -> banditPolicy(row))
                .one();
    }

    private UserContextSnapshot context(Row row) {
        return new UserContextSnapshot(
                requiredUuid(row, "id"),
                requiredUuid(row, "project_id"),
                requiredInt(row, "version"),
                requiredText(row, "subject_key_hash"),
                readJson(row.get("payload_json"), UserContextPayload.class),
                requiredText(row, "payload_hash"),
                requiredText(row, "created_by"),
                requiredInstant(row, "created_at"),
                requiredInstant(row, "expires_at")
        );
    }

    private PersonalizationAction action(Row row) {
        return new PersonalizationAction(
                requiredUuid(row, "id"),
                requiredUuid(row, "project_id"),
                requiredInt(row, "version"),
                requiredText(row, "action_ref"),
                requiredUuid(row, "row_evaluation_id"),
                requiredText(row, "content_hash"),
                readJson(row.get("metadata_json"), ActionMetadata.class),
                requiredText(row, "metadata_hash"),
                requiredText(row, "created_by"),
                requiredInstant(row, "created_at")
        );
    }

    private Experiment experiment(Row row) {
        return new Experiment(
                requiredUuid(row, "id"),
                requiredUuid(row, "project_id"),
                requiredInt(row, "version"),
                readJson(row.get("payload_json"), ExperimentPayload.class),
                requiredText(row, "payload_hash"),
                requiredText(row, "created_by"),
                requiredInstant(row, "created_at")
        );
    }

    private PersonalizationDecision decision(Row row) {
        return new PersonalizationDecision(
                requiredUuid(row, "id"),
                requiredUuid(row, "project_id"),
                requiredUuid(row, "context_snapshot_id"),
                requiredUuid(row, "experiment_id"),
                nullableUuid(row, "selected_action_id"),
                requiredText(row, "selected_action_ref"),
                requiredText(row, "selected_arm_code"),
                requiredBoolean(row, "no_send"),
                requiredDecimal(row, "selection_propensity"),
                PolicyKind.valueOf(requiredText(row, "policy_kind")),
                requiredText(row, "policy_version"),
                readJson(row.get("actions_json"), DECISION_ACTIONS),
                readJson(
                        row.get("shuffle_diagnostic_json"),
                        ShuffleDiagnostic.class
                ),
                requiredText(row, "idempotency_key_hash"),
                requiredInstant(row, "decided_at")
        );
    }

    private SendEvent sendEvent(Row row) {
        return new SendEvent(
                requiredUuid(row, "id"),
                requiredUuid(row, "project_id"),
                requiredUuid(row, "decision_id"),
                SendEventType.valueOf(requiredText(row, "event_type")),
                nullableText(row, "provider_reference_hash"),
                requiredInstant(row, "occurred_at"),
                requiredInstant(row, "recorded_at")
        );
    }

    private OutcomeEvent outcome(Row row) {
        return new OutcomeEvent(
                requiredUuid(row, "id"),
                requiredUuid(row, "project_id"),
                requiredUuid(row, "decision_id"),
                nullableUuid(row, "send_event_id"),
                OutcomeType.valueOf(requiredText(row, "outcome_type")),
                requiredDecimal(row, "outcome_value"),
                requiredInstant(row, "occurred_at"),
                requiredInstant(row, "recorded_at")
        );
    }

    private BanditPolicy banditPolicy(Row row) {
        return new BanditPolicy(
                requiredUuid(row, "id"),
                requiredUuid(row, "project_id"),
                requiredUuid(row, "experiment_id"),
                requiredInt(row, "version"),
                readJson(
                        row.get("payload_json"),
                        BanditPolicyPayload.class
                ),
                requiredText(row, "payload_hash"),
                requiredText(row, "created_by"),
                requiredInstant(row, "created_at")
        );
    }

    private Json json(Object value) {
        try {
            return Json.of(objectMapper.writeValueAsString(value));
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not serialize Push personalization value",
                    error
            );
        }
    }

    private <T> T readJson(Object value, Class<T> type) {
        try {
            return objectMapper.readValue(jsonText(value), type);
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Stored Push personalization value is invalid",
                    error
            );
        }
    }

    private <T> T readJson(
            Object value,
            TypeReference<T> type
    ) {
        try {
            return objectMapper.readValue(jsonText(value), type);
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Stored Push personalization value is invalid",
                    error
            );
        }
    }

    private static String jsonText(Object value) {
        if (value instanceof Json postgres) {
            return postgres.asString();
        }
        return String.valueOf(value);
    }

    private static DatabaseClient.GenericExecuteSpec bindNullable(
            DatabaseClient.GenericExecuteSpec spec,
            String name,
            Object value,
            Class<?> type
    ) {
        return value == null
                ? spec.bindNull(name, type)
                : spec.bind(name, value);
    }

    private static UUID requiredUuid(Row row, String column) {
        UUID value = nullableUuid(row, column);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }

    private static UUID nullableUuid(Row row, String column) {
        return row.get(column, UUID.class);
    }

    private static String requiredText(Row row, String column) {
        String value = nullableText(row, column);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }

    private static String nullableText(Row row, String column) {
        String value = row.get(column, String.class);
        return value == null || value.isBlank() ? null : value;
    }

    private static int requiredInt(Row row, String column) {
        Object value = row.get(column);
        if (value instanceof Number number) {
            return number.intValue();
        }
        throw new IllegalStateException(column + " is required");
    }

    private static long requiredLong(Row row, String column) {
        Object value = row.get(column);
        if (value instanceof Number number) {
            return number.longValue();
        }
        throw new IllegalStateException(column + " is required");
    }

    private static BigDecimal requiredDecimal(Row row, String column) {
        BigDecimal value = nullableDecimal(row, column);
        if (value != null) {
            return value;
        }
        throw new IllegalStateException(column + " is required");
    }

    private static BigDecimal nullableDecimal(Row row, String column) {
        BigDecimal value = row.get(column, BigDecimal.class);
        if (value != null) {
            return value;
        }
        Object raw = row.get(column);
        if (raw instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        return null;
    }

    private static boolean requiredBoolean(Row row, String column) {
        Boolean value = row.get(column, Boolean.class);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }

    private static Instant requiredInstant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        if (value != null) {
            return value.toInstant();
        }
        Instant instant = row.get(column, Instant.class);
        if (instant != null) {
            return instant;
        }
        throw new IllegalStateException(column + " is required");
    }

    private static OffsetDateTime timestamp(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }
}
