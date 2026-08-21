package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenProgramPort;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.infrastructure.r2dbc.PushR2dbcJsonCodec;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;

@Repository
public class PostgresPushGoldenProgramRepository
    implements PushGoldenProgramPort {

    private final DatabaseClient database;
    private final PushR2dbcJsonCodec json;
    private final TransactionalOperator transactions;

    public PostgresPushGoldenProgramRepository(
        DatabaseClient database,
        ObjectMapper mapper,
        ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.json = new PushR2dbcJsonCodec(mapper);
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(transactionManager, "transactionManager")
        );
    }

    @Override
    public Mono<ProfilePublication> findPublication(
        UUID projectId,
        UUID profilePublicationId
    ) {
        return database.sql("""
                SELECT publication.id, publication.project_id,
                       publication.profile_id, publication.profile_version,
                       publication.execution_plan_digest,
                       publication.evaluator_bindings_json,
                       jsonb_array_length(
                           publication.evaluator_bindings_json
                       ) AS binding_count,
                       publication.published_at
                  FROM push_evaluator_profile_publications publication
                 WHERE publication.project_id = :projectId
                   AND publication.id = :publicationId
                """)
            .bind("projectId", projectId)
            .bind("publicationId", profilePublicationId)
            .map((row, ignored) -> new ProfilePublication(
                required(row, "id", UUID.class),
                required(row, "project_id", UUID.class),
                required(row, "profile_id", UUID.class),
                required(row, "profile_version", Long.class),
                required(row, "execution_plan_digest", String.class),
                number(row, "binding_count"),
                json.read(row.get("evaluator_bindings_json"),
                    "evaluator_bindings_json"),
                instant(row, "published_at")
            )).one();
    }

    @Override
    public Flux<EvaluatorCandidate> listActiveLlmEvaluators(
        UUID projectId,
        UUID profilePublicationId
    ) {
        return database.sql("""
                WITH selected_publication AS MATERIALIZED (
                    SELECT evaluator_bindings_json
                      FROM push_evaluator_profile_publications
                     WHERE id = :publicationId
                       AND project_id = :projectId
                )
                SELECT definition.evaluator_code, definition.label,
                       definition.family_code,
                       current_version.id AS current_version_id,
                       current_version.version_number AS current_version_number,
                       production.id AS production_version_id,
                       production.version_number AS production_version_number,
                       production.content_digest,
                       production.prompt_digest,
                       production.content_json ->> 'missingContextOutcome'
                           AS missing_context_outcome,
                       binding.value AS profile_binding,
                       policy.id AS published_policy_version_id,
                       COALESCE(oracle.item_count, 0)::INTEGER
                           AS existing_adjudicated_items
                  FROM push_evaluator_template_definitions definition
                  JOIN push_evaluator_template_versions current_version
                    ON current_version.id = definition.current_version_id
                   AND current_version.evaluator_code = definition.evaluator_code
             LEFT JOIN push_evaluator_template_versions production
                    ON production.id = definition.production_version_id
                   AND production.evaluator_code = definition.evaluator_code
             CROSS JOIN selected_publication publication
             LEFT JOIN LATERAL (
                       SELECT value
                         FROM jsonb_array_elements(
                             publication.evaluator_bindings_json
                         ) value
                        WHERE value ->> 'evaluatorCode'
                            = definition.evaluator_code
                        LIMIT 1
                  ) binding ON TRUE
             LEFT JOIN push_evaluator_quality_policy_versions policy
                    ON policy.project_id = :projectId
                   AND policy.evaluator_code = definition.evaluator_code
                   AND policy.status = 'PUBLISHED'
             LEFT JOIN LATERAL (
                       SELECT count(*) AS item_count
                         FROM push_quality_dataset_revision_items item
                         JOIN push_quality_dataset_revisions revision
                           ON revision.id = item.revision_id
                          AND revision.project_id = item.project_id
                          AND revision.dataset_id = item.dataset_id
                        WHERE revision.project_id = :projectId
                          AND item.label_status = 'ADJUDICATED'
                          AND item.oracle_snapshot
                              -> 'evaluatorExpectations'
                              ? definition.evaluator_code
                  ) oracle ON TRUE
                 WHERE definition.lifecycle_state = 'ACTIVE'
                   AND current_version.runtime_configuration_json
                       ->> 'mechanism' = 'LLM'
                 ORDER BY definition.evaluator_code
                """)
            .bind("projectId", projectId)
            .bind("publicationId", profilePublicationId)
            .map((row, ignored) -> new EvaluatorCandidate(
                required(row, "evaluator_code", String.class),
                required(row, "label", String.class),
                required(row, "family_code", String.class),
                required(row, "current_version_id", UUID.class),
                number(row, "current_version_number"),
                row.get("production_version_id", UUID.class),
                nullableNumber(row, "production_version_number"),
                row.get("content_digest", String.class),
                row.get("prompt_digest", String.class),
                row.get("missing_context_outcome", String.class),
                nullableJson(row.get("profile_binding"), "profile_binding"),
                row.get("published_policy_version_id", UUID.class),
                number(row, "existing_adjudicated_items")
            )).all();
    }

    @Override
    public Mono<ParticipantReadiness> participantReadiness(UUID projectId) {
        return database.sql("""
                WITH humans AS MATERIALIZED (
                    SELECT membership.user_id
                      FROM project_memberships membership
                      JOIN iam_users actor ON actor.id = membership.user_id
                     WHERE membership.project_id = :projectId
                       AND membership.revoked_at IS NULL
                       AND actor.account_type = 'HUMAN'
                       AND actor.identity_source = 'LOCAL'
                       AND actor.status = 'ACTIVE'
                       AND actor.interactive_login_allowed
               ), grants AS MATERIALIZED (
                    SELECT human.user_id, permission.code
                      FROM humans human
                      JOIN iam_user_permissions user_permission
                        ON user_permission.user_id = human.user_id
                      JOIN iam_permissions permission
                        ON permission.id = user_permission.permission_id
                       AND permission.enabled
                     UNION
                    SELECT human.user_id, permission.code
                      FROM humans human
                      JOIN iam_user_roles user_role
                        ON user_role.user_id = human.user_id
                      JOIN iam_roles role
                        ON role.id = user_role.role_id
                       AND NOT role.is_archived
                      JOIN iam_role_permissions role_permission
                        ON role_permission.role_id = role.id
                      JOIN iam_permissions permission
                        ON permission.id = role_permission.permission_id
                       AND permission.enabled
                     UNION
                    SELECT human.user_id, permission.code
                      FROM humans human
                      JOIN iam_user_roles user_role
                        ON user_role.user_id = human.user_id
                      JOIN iam_roles role
                        ON role.id = user_role.role_id
                       AND role.code = 'ADMIN'
                       AND NOT role.is_archived
                     CROSS JOIN iam_permissions permission
                     WHERE permission.enabled AND permission.audience = 'HUMAN'
                )
                SELECT (SELECT count(*) FROM humans)::INTEGER
                           AS active_human_members,
                       count(DISTINCT user_id) FILTER (
                           WHERE code = 'PUSH_QUALITY_ANNOTATE'
                       )::INTEGER AS annotators,
                       count(DISTINCT user_id) FILTER (
                           WHERE code = 'PUSH_QUALITY_ADJUDICATE'
                       )::INTEGER AS adjudicators,
                       count(DISTINCT user_id) FILTER (
                           WHERE code = 'PUSH_QUALITY_EVALUATOR_APPROVE'
                       )::INTEGER AS qa_leads,
                       count(DISTINCT user_id) FILTER (
                           WHERE code = 'PUSH_QUALITY_GOLDEN_CURATE'
                       )::INTEGER AS golden_curators,
                       EXISTS (
                           SELECT 1
                             FROM grants reviewer_a
                             JOIN grants reviewer_b
                               ON reviewer_b.code = 'PUSH_QUALITY_ANNOTATE'
                              AND reviewer_b.user_id <> reviewer_a.user_id
                             JOIN grants adjudicator
                               ON adjudicator.code = 'PUSH_QUALITY_ADJUDICATE'
                              AND adjudicator.user_id NOT IN (
                                  reviewer_a.user_id, reviewer_b.user_id
                              )
                             JOIN grants qa_lead
                               ON qa_lead.code = 'PUSH_QUALITY_EVALUATOR_APPROVE'
                              AND qa_lead.user_id NOT IN (
                                  reviewer_a.user_id, reviewer_b.user_id,
                                  adjudicator.user_id
                              )
                            WHERE reviewer_a.code = 'PUSH_QUALITY_ANNOTATE'
                       ) AS distinct_workflow_team_available,
                       EXISTS (
                           SELECT 1
                             FROM grants reviewer_a
                             JOIN grants reviewer_b
                               ON reviewer_b.code = 'PUSH_QUALITY_ANNOTATE'
                              AND reviewer_b.user_id <> reviewer_a.user_id
                             JOIN grants adjudicator
                               ON adjudicator.code = 'PUSH_QUALITY_ADJUDICATE'
                              AND adjudicator.user_id NOT IN (
                                  reviewer_a.user_id, reviewer_b.user_id
                              )
                             JOIN grants qa_lead
                               ON qa_lead.code = 'PUSH_QUALITY_EVALUATOR_APPROVE'
                              AND qa_lead.user_id NOT IN (
                                  reviewer_a.user_id, reviewer_b.user_id,
                                  adjudicator.user_id
                              )
                             JOIN grants curator
                               ON curator.code = 'PUSH_QUALITY_GOLDEN_CURATE'
                              AND curator.user_id NOT IN (
                                  reviewer_a.user_id, reviewer_b.user_id,
                                  adjudicator.user_id, qa_lead.user_id
                              )
                            WHERE reviewer_a.code = 'PUSH_QUALITY_ANNOTATE'
                       ) AS independent_curator_available
                  FROM grants
                """)
            .bind("projectId", projectId)
            .map((row, ignored) -> new ParticipantReadiness(
                number(row, "active_human_members"),
                number(row, "annotators"),
                number(row, "adjudicators"),
                number(row, "qa_leads"),
                number(row, "golden_curators"),
                Boolean.TRUE.equals(row.get(
                    "distinct_workflow_team_available", Boolean.class
                )),
                Boolean.TRUE.equals(row.get(
                    "independent_curator_available", Boolean.class
                ))
            )).one();
    }

    @Override
    public Flux<EligibleParticipant> listEligibleParticipants(
        UUID projectId,
        UUID excludedUserId
    ) {
        return database.sql("""
                WITH humans AS MATERIALIZED (
                    SELECT membership.id AS membership_id,
                           membership.user_id,
                           actor.username,
                           actor.display_name
                      FROM project_memberships membership
                      JOIN iam_users actor ON actor.id = membership.user_id
                     WHERE membership.project_id = :projectId
                       AND membership.revoked_at IS NULL
                       AND actor.id <> :excludedUserId
                       AND actor.account_type = 'HUMAN'
                       AND actor.identity_source = 'LOCAL'
                       AND actor.status = 'ACTIVE'
                       AND actor.interactive_login_allowed
                ), permission_grants AS MATERIALIZED (
                    SELECT human.user_id, permission.code
                      FROM humans human
                      JOIN iam_user_permissions user_permission
                        ON user_permission.user_id = human.user_id
                      JOIN iam_permissions permission
                        ON permission.id = user_permission.permission_id
                       AND permission.enabled
                     UNION
                    SELECT human.user_id, permission.code
                      FROM humans human
                      JOIN iam_user_roles user_role
                        ON user_role.user_id = human.user_id
                      JOIN iam_roles role
                        ON role.id = user_role.role_id
                       AND NOT role.is_archived
                      JOIN iam_role_permissions role_permission
                        ON role_permission.role_id = role.id
                      JOIN iam_permissions permission
                        ON permission.id = role_permission.permission_id
                       AND permission.enabled
                     UNION
                    SELECT human.user_id, permission.code
                      FROM humans human
                      JOIN iam_user_roles user_role
                        ON user_role.user_id = human.user_id
                      JOIN iam_roles role
                        ON role.id = user_role.role_id
                       AND role.code = 'ADMIN'
                       AND NOT role.is_archived
                     CROSS JOIN iam_permissions permission
                     WHERE permission.enabled
                       AND permission.audience = 'HUMAN'
                )
                SELECT human.membership_id, human.user_id,
                       human.username, human.display_name,
                      COALESCE(bool_or(permission_grant.code =
                          'PUSH_QUALITY_ANNOTATE'), FALSE) AS can_annotate,
                      COALESCE(bool_or(permission_grant.code =
                          'PUSH_QUALITY_ADJUDICATE'), FALSE)
                          AS can_adjudicate,
                      COALESCE(bool_or(permission_grant.code =
                          'PUSH_QUALITY_EVALUATOR_APPROVE'), FALSE)
                          AS can_approve
                 FROM humans human
            LEFT JOIN permission_grants permission_grant
                   ON permission_grant.user_id = human.user_id
             GROUP BY human.membership_id, human.user_id,
                      human.username, human.display_name
               HAVING COALESCE(bool_or(permission_grant.code IN (
                           'PUSH_QUALITY_ANNOTATE',
                           'PUSH_QUALITY_ADJUDICATE',
                           'PUSH_QUALITY_EVALUATOR_APPROVE'
                       )), FALSE)
              ORDER BY lower(human.display_name), lower(human.username),
                       human.user_id
                """)
            .bind("projectId", projectId)
            .bind("excludedUserId", excludedUserId)
            .map((row, ignored) -> new EligibleParticipant(
                required(row, "membership_id", UUID.class),
                required(row, "user_id", UUID.class),
                required(row, "username", String.class),
                required(row, "display_name", String.class),
                Boolean.TRUE.equals(row.get("can_annotate", Boolean.class)),
                Boolean.TRUE.equals(row.get(
                    "can_adjudicate", Boolean.class
                )),
                Boolean.TRUE.equals(row.get("can_approve", Boolean.class))
            )).all();
    }

    @Override
    public Mono<ExistingEvidence> existingEvidence(
        UUID projectId,
        UUID profilePublicationId
    ) {
        return database.sql("""
                SELECT (
                           SELECT count(*)
                             FROM push_quality_dataset_revisions revision
                            WHERE revision.project_id = :projectId
                              AND revision.purpose = 'HELD_OUT'
                       )::INTEGER AS held_out_revisions,
                       (
                           SELECT count(*)
                             FROM push_quality_dataset_revisions revision
                            WHERE revision.project_id = :projectId
                              AND revision.purpose = 'HELD_OUT'
                              AND revision.contamination_status = 'CLEAN'
                       )::INTEGER AS clean_held_out_revisions,
                       (
                           SELECT count(DISTINCT expectation.code)
                             FROM push_quality_dataset_revision_items item
                             JOIN push_quality_dataset_revisions revision
                               ON revision.id = item.revision_id
                              AND revision.project_id = item.project_id
                              AND revision.dataset_id = item.dataset_id
                       CROSS JOIN LATERAL jsonb_object_keys(COALESCE(
                               item.oracle_snapshot -> 'evaluatorExpectations',
                               '{}'::JSONB
                           )) expectation(code)
                            WHERE revision.project_id = :projectId
                              AND revision.purpose = 'HELD_OUT'
                              AND item.label_status = 'ADJUDICATED'
                       )::INTEGER AS evaluator_codes_with_held_out_oracle,
                       program.id AS latest_program_id,
                       program.status AS latest_program_status,
                       program.source_item_count AS latest_program_source_items,
                       program.updated_at AS latest_program_updated_at
                  FROM (SELECT 1) singleton
             LEFT JOIN LATERAL (
                       SELECT value.id, value.status, value.source_item_count,
                              value.updated_at
                         FROM push_quality_golden_programs value
                        WHERE value.project_id = :projectId
                          AND value.profile_publication_id = :publicationId
                        ORDER BY value.updated_at DESC, value.id DESC
                        LIMIT 1
                  ) program ON TRUE
                """)
            .bind("projectId", projectId)
            .bind("publicationId", profilePublicationId)
            .map((row, ignored) -> new ExistingEvidence(
                number(row, "held_out_revisions"),
                number(row, "clean_held_out_revisions"),
                number(row, "evaluator_codes_with_held_out_oracle"),
                row.get("latest_program_id", UUID.class),
                row.get("latest_program_status", String.class),
                nullableNumber(row, "latest_program_source_items"),
                instantNullable(row, "latest_program_updated_at")
            )).one();
    }

    @Override
    public Mono<DraftProgram> createDraft(CreateDraft command) {
        Objects.requireNonNull(command, "command");
        return transactions.transactional(Mono.defer(() ->
            lockCommand(command)
                .then(findDraft(command))
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .flatMap(existing -> {
                    if (existing.isPresent()) {
                        DraftProgram value = existing.get();
                        if (!value.requestFingerprint().equals(
                            command.requestFingerprint()
                        )) {
                            return Mono.error(new PushQualityFailure(
                                CONFLICT,
                                "GOLDEN_DRAFT_IDEMPOTENCY_KEY_REUSED"
                            ));
                        }
                        return Mono.just(value.replayed());
                    }
                    return validateDraftSnapshot(command)
                        .then(insertDraft(command));
                })
        ));
    }

    @Override
    public Mono<ParticipantConfiguration> assignParticipants(
        AssignParticipants command
    ) {
        Objects.requireNonNull(command, "command");
        return transactions.transactional(Mono.defer(() ->
            lockRegistryCommand(
                "participants", command.projectId(), command.actorId(),
                command.idempotencyKeyHash()
            ).then(findRegistryReceipt(
                command.projectId(), command.actorId(),
                "GOLDEN_PARTICIPANTS_ASSIGN",
                command.idempotencyKeyHash()
            )).map(Optional::of).defaultIfEmpty(Optional.empty())
                .flatMap(receipt -> receipt.isPresent()
                    ? replayParticipants(command, receipt.get())
                    : assignParticipantsOnce(command))
        ));
    }

    @Override
    public Mono<RiskConfiguration> approveRiskDecisions(
        ApproveRiskDecisions command
    ) {
        Objects.requireNonNull(command, "command");
        return transactions.transactional(Mono.defer(() ->
            lockRegistryCommand(
                "risk", command.projectId(), command.actorId(),
                command.idempotencyKeyHash()
            ).then(findRegistryReceipt(
                command.projectId(), command.actorId(),
                "GOLDEN_RISK_DECISIONS_APPROVE",
                command.idempotencyKeyHash()
            )).map(Optional::of).defaultIfEmpty(Optional.empty())
                .flatMap(receipt -> receipt.isPresent()
                    ? replayRiskDecisions(command, receipt.get())
                    : approveRiskDecisionsOnce(command))
        ));
    }

    @Override
    public Mono<RegistryProgram> freezeRegistry(FreezeRegistry command) {
        Objects.requireNonNull(command, "command");
        return transactions.transactional(Mono.defer(() ->
            lockRegistryCommand(
                "freeze", command.projectId(), command.actorId(),
                command.idempotencyKeyHash()
            ).then(findRegistryReceipt(
                command.projectId(), command.actorId(),
                "GOLDEN_REGISTRY_FREEZE", command.idempotencyKeyHash()
            )).map(Optional::of).defaultIfEmpty(Optional.empty())
                .flatMap(receipt -> receipt.isPresent()
                    ? replayRegistryFreeze(command, receipt.get())
                    : freezeRegistryOnce(command))
        ));
    }

    @Override
    public Mono<LabelingProgram> startLabeling(StartLabeling command) {
        Objects.requireNonNull(command, "command");
        return transactions.transactional(Mono.defer(() ->
            lockLabelingCommand(command)
                .then(findLabelingReceipt(command))
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .flatMap(receipt -> receipt.isPresent()
                    ? replayLabeling(command, receipt.get())
                    : startLabelingOnce(command))
        ));
    }

    private record LabelingReceipt(
        UUID resourceId,
        String requestHash,
        JsonNode response
    ) {
    }

    private record RegistryReceipt(
        UUID resourceId,
        String requestHash,
        JsonNode response
    ) {
    }

    private record LockedRegistrySnapshot(
        String status,
        long aggregateRevision,
        int expectedEvaluatorCount,
        int participantCount,
        int participantRoleCount,
        int invalidParticipantCount,
        int riskDecisionCount,
        int qaLeadActorCount,
        int actorParticipantCount
    ) {
    }

    private record RegistryEvidence(
        String hash,
        JsonNode snapshot
    ) {
    }

    private Mono<Void> lockRegistryCommand(
        String operation,
        UUID projectId,
        String actorId,
        String idempotencyKeyHash
    ) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(hashtextextended(
                    'push-quality-golden-registry:' || :operation || ':'
                    || :projectId::TEXT || ':' || :actorId || ':'
                    || :idempotencyKeyHash,
                    761
                ))
                """)
            .bind("operation", operation)
            .bind("projectId", projectId)
            .bind("actorId", actorId)
            .bind("idempotencyKeyHash", idempotencyKeyHash)
            .fetch().rowsUpdated().then();
    }

    private Mono<RegistryReceipt> findRegistryReceipt(
        UUID projectId,
        String actorId,
        String commandType,
        String idempotencyKeyHash
    ) {
        return database.sql("""
                SELECT resource_id, request_hash, response_json
                  FROM push_evaluator_quality_command_receipts
                 WHERE project_id = :projectId
                   AND actor_id = :actorId
                   AND command_type = :commandType
                   AND idempotency_key_hash = :idempotencyKeyHash
                """)
            .bind("projectId", projectId)
            .bind("actorId", actorId)
            .bind("commandType", commandType)
            .bind("idempotencyKeyHash", idempotencyKeyHash)
            .map((row, ignored) -> new RegistryReceipt(
                required(row, "resource_id", UUID.class),
                required(row, "request_hash", String.class),
                json.read(row.get("response_json"), "response_json")
            )).one();
    }

    private Mono<ParticipantConfiguration> replayParticipants(
        AssignParticipants command,
        RegistryReceipt receipt
    ) {
        validateRegistryReplay(
            command.programId(), command.requestFingerprint(), receipt,
            "GOLDEN_PARTICIPANTS_ASSIGN_IDEMPOTENCY_KEY_REUSED"
        );
        JsonNode value = receipt.response();
        return Mono.just(new ParticipantConfiguration(
            UUID.fromString(value.path("id").asText()),
            UUID.fromString(value.path("projectId").asText()),
            value.path("status").asText(),
            value.path("participantCount").asInt(),
            value.path("aggregateRevision").asLong(),
            Instant.parse(value.path("updatedAt").asText()), true
        ));
    }

    private Mono<RiskConfiguration> replayRiskDecisions(
        ApproveRiskDecisions command,
        RegistryReceipt receipt
    ) {
        validateRegistryReplay(
            command.programId(), command.requestFingerprint(), receipt,
            "GOLDEN_RISK_DECISIONS_APPROVE_IDEMPOTENCY_KEY_REUSED"
        );
        JsonNode value = receipt.response();
        return Mono.just(new RiskConfiguration(
            UUID.fromString(value.path("id").asText()),
            UUID.fromString(value.path("projectId").asText()),
            value.path("status").asText(),
            value.path("riskDecisionCount").asInt(),
            value.path("aggregateRevision").asLong(),
            Instant.parse(value.path("updatedAt").asText()), true
        ));
    }

    private Mono<RegistryProgram> replayRegistryFreeze(
        FreezeRegistry command,
        RegistryReceipt receipt
    ) {
        validateRegistryReplay(
            command.programId(), command.requestFingerprint(), receipt,
            "GOLDEN_REGISTRY_FREEZE_IDEMPOTENCY_KEY_REUSED"
        );
        JsonNode value = receipt.response();
        return Mono.just(new RegistryProgram(
            UUID.fromString(value.path("id").asText()),
            UUID.fromString(value.path("projectId").asText()),
            value.path("status").asText(),
            value.path("registryHash").asText(),
            value.path("evaluatorPlanCount").asInt(),
            value.path("participantCount").asInt(),
            value.path("riskDecisionCount").asInt(),
            Instant.parse(value.path("sourceCutoffAt").asText()),
            value.path("aggregateRevision").asLong(),
            Instant.parse(value.path("updatedAt").asText()), true
        ));
    }

    private static void validateRegistryReplay(
        UUID programId,
        String requestFingerprint,
        RegistryReceipt receipt,
        String failureCode
    ) {
        if (!receipt.resourceId().equals(programId)
            || !receipt.requestHash().equals(requestFingerprint)) {
            throw new PushQualityFailure(CONFLICT, failureCode);
        }
    }

    private Mono<ParticipantConfiguration> assignParticipantsOnce(
        AssignParticipants command
    ) {
        return lockRegistrySnapshot(
            command.projectId(), command.programId(), command.actorUserId()
        ).filter(snapshot -> "DRAFT".equals(snapshot.status())
            && snapshot.aggregateRevision() == command.expectedProgramRevision()
            && snapshot.participantCount() == 0)
            .flatMap(snapshot -> Flux.fromIterable(command.participants())
                .concatMap(participant -> insertRegistryParticipant(
                    command, participant
                ))
                .reduce(0L, Long::sum)
                .flatMap(inserted -> exactCount(
                    inserted, 4,
                    "Golden participant assignment must contain four roles"
                ))
                .then(loadParticipantEventSnapshot(command))
                .flatMap(eventSnapshot -> insertRegistryEvent(
                    command.eventId(), command.projectId(),
                    command.programId(), snapshot.aggregateRevision() + 1,
                    "PARTICIPANTS_ASSIGNED", "DRAFT", "DRAFT",
                    command.actorId(), command.correlationId(),
                    command.occurredAt(), eventSnapshot
                ))
                .flatMap(inserted -> exactCount(
                    inserted, 1,
                    "Golden participant assignment event was not recorded"
                ))
                .then(advanceDraftRevision(
                    command.projectId(), command.programId(),
                    command.expectedProgramRevision(), command.actorId(),
                    command.occurredAt()
                ))
                .flatMap(updated -> exactCount(
                    updated, 1,
                    "Golden participant assignment revision conflicted"
                ))
                .then(findParticipantConfiguration(
                    command.projectId(), command.programId()
                ))
                .flatMap(result -> insertRegistryReceipt(
                    command.projectId(), command.actorId(),
                    "GOLDEN_PARTICIPANTS_ASSIGN",
                    command.idempotencyKeyHash(),
                    command.requestFingerprint(), result.id(),
                    command.correlationId(), command.occurredAt(),
                    participantResponse(result)
                ).thenReturn(result))
            );
    }

    private Mono<RiskConfiguration> approveRiskDecisionsOnce(
        ApproveRiskDecisions command
    ) {
        return lockRegistrySnapshot(
            command.projectId(), command.programId(), command.actorUserId()
        ).filter(snapshot -> "DRAFT".equals(snapshot.status())
            && snapshot.aggregateRevision() == command.expectedProgramRevision()
            && snapshot.participantCount() == 4
            && snapshot.participantRoleCount() == 4
            && snapshot.invalidParticipantCount() == 0
            && snapshot.qaLeadActorCount() == 1
            && snapshot.riskDecisionCount() == 0
            && snapshot.expectedEvaluatorCount()
                == command.riskDecisions().size())
            .flatMap(snapshot -> Flux.fromIterable(command.riskDecisions())
                .concatMap(decision -> updateRiskDecision(command, decision))
                .reduce(0L, Long::sum)
                .flatMap(updated -> exactCount(
                    updated, snapshot.expectedEvaluatorCount(),
                    "Golden QA risk decisions are incomplete"
                ))
                .then(loadRiskEventSnapshot(command))
                .flatMap(eventSnapshot -> insertRegistryEvent(
                    command.eventId(), command.projectId(),
                    command.programId(), snapshot.aggregateRevision() + 1,
                    "RISK_DECISIONS_APPROVED", "DRAFT", "DRAFT",
                    command.actorId(), command.correlationId(),
                    command.occurredAt(), eventSnapshot
                ))
                .flatMap(inserted -> exactCount(
                    inserted, 1,
                    "Golden risk approval event was not recorded"
                ))
                .then(advanceDraftRevision(
                    command.projectId(), command.programId(),
                    command.expectedProgramRevision(), command.actorId(),
                    command.occurredAt()
                ))
                .flatMap(updated -> exactCount(
                    updated, 1, "Golden risk approval revision conflicted"
                ))
                .then(findRiskConfiguration(
                    command.projectId(), command.programId()
                ))
                .flatMap(result -> insertRegistryReceipt(
                    command.projectId(), command.actorId(),
                    "GOLDEN_RISK_DECISIONS_APPROVE",
                    command.idempotencyKeyHash(),
                    command.requestFingerprint(), result.id(),
                    command.correlationId(), command.occurredAt(),
                    riskResponse(result)
                ).thenReturn(result))
            );
    }

    private Mono<RegistryProgram> freezeRegistryOnce(
        FreezeRegistry command
    ) {
        return lockRegistrySnapshot(
            command.projectId(), command.programId(), command.actorUserId()
        ).filter(snapshot -> "DRAFT".equals(snapshot.status())
            && snapshot.aggregateRevision() == command.expectedProgramRevision()
            && snapshot.expectedEvaluatorCount() > 0
            && snapshot.participantCount() == 4
            && snapshot.participantRoleCount() == 4
            && snapshot.invalidParticipantCount() == 0
            && snapshot.actorParticipantCount() == 0
            && snapshot.riskDecisionCount()
                == snapshot.expectedEvaluatorCount())
            .flatMap(snapshot -> computeRegistryEvidence(command)
                .flatMap(evidence -> insertRegistryEvent(
                    command.eventId(), command.projectId(),
                    command.programId(), snapshot.aggregateRevision() + 1,
                    "REGISTRY_FROZEN", "DRAFT", "REGISTRY_FROZEN",
                    command.actorId(), command.correlationId(),
                    command.occurredAt(),
                    freezeSnapshot(command, snapshot, evidence)
                ).flatMap(inserted -> exactCount(
                    inserted, 1,
                    "Golden registry freeze event was not recorded"
                )).then(updateRegistryProgram(command, evidence.hash()))
                    .flatMap(updated -> exactCount(
                        updated, 1,
                        "Golden registry freeze revision conflicted"
                    ))
                    .then(findRegistryProgram(
                        command.projectId(), command.programId()
                    ))
                    .flatMap(result -> insertRegistryReceipt(
                        command.projectId(), command.actorId(),
                        "GOLDEN_REGISTRY_FREEZE",
                        command.idempotencyKeyHash(),
                        command.requestFingerprint(), result.id(),
                        command.correlationId(), command.occurredAt(),
                        registryResponse(result)
                    ).thenReturn(result))
                )
            );
    }

    private Mono<LockedRegistrySnapshot> lockRegistrySnapshot(
        UUID projectId,
        UUID programId,
        UUID actorUserId
    ) {
        return database.sql("""
                SELECT program.status, program.aggregate_revision,
                       program.expected_evaluator_count,
                       (SELECT count(*)::INTEGER
                          FROM push_quality_golden_program_participants participant
                          JOIN project_memberships membership
                            ON membership.id = participant.membership_id
                           AND membership.project_id = participant.project_id
                           AND membership.user_id = participant.participant_user_id
                           AND membership.revoked_at IS NULL
                         WHERE participant.program_id = program.id
                           AND participant.project_id = program.project_id
                           AND participant.revoked_at IS NULL
                       ) AS participant_count,
                       (SELECT count(DISTINCT participant.participant_role)::INTEGER
                          FROM push_quality_golden_program_participants participant
                         WHERE participant.program_id = program.id
                           AND participant.project_id = program.project_id
                           AND participant.revoked_at IS NULL
                       ) AS participant_role_count,
                       (SELECT count(*)::INTEGER
                          FROM push_quality_golden_program_participants participant
                     LEFT JOIN project_memberships membership
                            ON membership.id = participant.membership_id
                           AND membership.project_id = participant.project_id
                           AND membership.user_id = participant.participant_user_id
                           AND membership.revoked_at IS NULL
                         WHERE participant.program_id = program.id
                           AND participant.project_id = program.project_id
                           AND participant.revoked_at IS NULL
                           AND (
                               membership.id IS NULL
                               OR NOT push_quality_golden_role_allowed_v758(
                                   participant.participant_user_id,
                                   participant.participant_role
                               )
                           )
                       ) AS invalid_participant_count,
                       (SELECT count(*)::INTEGER
                          FROM push_quality_golden_evaluator_plans plan
                         WHERE plan.program_id = program.id
                           AND plan.project_id = program.project_id
                           AND plan.qa_risk_mode IS NOT NULL
                           AND plan.risk_decision_rationale IS NOT NULL
                       ) AS risk_decision_count,
                       (SELECT count(*)::INTEGER
                          FROM push_quality_golden_program_participants participant
                          JOIN project_memberships membership
                            ON membership.id = participant.membership_id
                           AND membership.project_id = participant.project_id
                           AND membership.user_id = participant.participant_user_id
                           AND membership.revoked_at IS NULL
                         WHERE participant.program_id = program.id
                           AND participant.project_id = program.project_id
                           AND participant.revoked_at IS NULL
                           AND participant.participant_role = 'QA_LEAD'
                           AND participant.participant_user_id = :actorUserId
                           AND push_quality_golden_role_allowed_v758(
                               participant.participant_user_id,
                               participant.participant_role
                           )
                       ) AS qa_lead_actor_count,
                       (SELECT count(*)::INTEGER
                          FROM push_quality_golden_program_participants participant
                         WHERE participant.program_id = program.id
                           AND participant.project_id = program.project_id
                           AND participant.revoked_at IS NULL
                           AND participant.participant_user_id = :actorUserId
                       ) AS actor_participant_count
                  FROM push_quality_golden_programs program
                 WHERE program.id = :programId
                   AND program.project_id = :projectId
                   FOR UPDATE OF program
                """)
            .bind("programId", programId)
            .bind("projectId", projectId)
            .bind("actorUserId", actorUserId)
            .map((row, ignored) -> new LockedRegistrySnapshot(
                required(row, "status", String.class),
                required(row, "aggregate_revision", Long.class),
                number(row, "expected_evaluator_count"),
                number(row, "participant_count"),
                number(row, "participant_role_count"),
                number(row, "invalid_participant_count"),
                number(row, "risk_decision_count"),
                number(row, "qa_lead_actor_count"),
                number(row, "actor_participant_count")
            )).one();
    }

    private Mono<RegistryEvidence> computeRegistryEvidence(
        FreezeRegistry command
    ) {
        return database.sql("""
                SELECT push_quality_golden_registry_hash_v761(
                    :programId, :projectId, :sourceCutoffAt
                ) AS registry_hash,
                push_quality_golden_registry_snapshot_v761(
                    :programId, :projectId, :sourceCutoffAt
                ) AS registry_snapshot
                """)
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("sourceCutoffAt", at(command.sourceCutoffAt()))
            .map((row, ignored) -> new RegistryEvidence(
                required(row, "registry_hash", String.class),
                json.read(row.get("registry_snapshot"), "registry_snapshot")
            )).one();
    }

    private Mono<Long> insertRegistryParticipant(
        AssignParticipants command,
        RegistryParticipant participant
    ) {
        return database.sql("""
                INSERT INTO push_quality_golden_program_participants (
                    id, program_id, project_id, membership_id,
                    participant_user_id, participant_role, assigned_by,
                    assignment_reason, assigned_at
                )
                SELECT :id, program.id, program.project_id, membership.id,
                       membership.user_id, :participantRole, :assignedBy,
                       :assignmentReason, :assignedAt
                  FROM push_quality_golden_programs program
                  JOIN project_memberships membership
                    ON membership.id = :membershipId
                   AND membership.project_id = program.project_id
                   AND membership.user_id = :participantUserId
                   AND membership.revoked_at IS NULL
                 WHERE program.id = :programId
                   AND program.project_id = :projectId
                   AND program.status = 'DRAFT'
                   AND program.aggregate_revision = :expectedRevision
                   AND membership.user_id <> :assignedBy
                   AND push_quality_golden_role_allowed_v758(
                       membership.user_id, :participantRole
                   )
                """)
            .bind("id", participant.id())
            .bind("membershipId", participant.membershipId())
            .bind("participantUserId", participant.userId())
            .bind("participantRole", participant.role())
            .bind("assignedBy", command.actorUserId())
            .bind("assignmentReason", participant.assignmentReason())
            .bind("assignedAt", at(command.occurredAt()))
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("expectedRevision", command.expectedProgramRevision())
            .fetch().rowsUpdated();
    }

    private Mono<Long> updateRiskDecision(
        ApproveRiskDecisions command,
        RegistryRiskDecision decision
    ) {
        return database.sql("""
                UPDATE push_quality_golden_evaluator_plans plan
                   SET qa_risk_mode = :qaRiskMode,
                       risk_decision_rationale = :rationale,
                       aggregate_revision = plan.aggregate_revision + 1,
                       updated_by = :actorId, updated_at = :occurredAt
                 WHERE plan.program_id = :programId
                   AND plan.project_id = :projectId
                   AND plan.evaluator_code = :evaluatorCode
                   AND plan.status = 'PLANNED'
                   AND plan.qa_risk_mode IS NULL
                   AND plan.risk_decision_rationale IS NULL
                   AND EXISTS (
                       SELECT 1
                         FROM push_quality_golden_program_participants participant
                         JOIN project_memberships membership
                           ON membership.id = participant.membership_id
                          AND membership.project_id = participant.project_id
                          AND membership.user_id = participant.participant_user_id
                          AND membership.revoked_at IS NULL
                        WHERE participant.program_id = plan.program_id
                          AND participant.project_id = plan.project_id
                          AND participant.participant_user_id = :actorUserId
                          AND participant.participant_role = 'QA_LEAD'
                          AND participant.revoked_at IS NULL
                          AND push_quality_golden_role_allowed_v758(
                              participant.participant_user_id,
                              participant.participant_role
                          )
                   )
                """)
            .bind("qaRiskMode", decision.qaRiskMode())
            .bind("rationale", decision.rationale())
            .bind("actorId", command.actorId())
            .bind("actorUserId", command.actorUserId())
            .bind("occurredAt", at(command.occurredAt()))
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", decision.evaluatorCode())
            .fetch().rowsUpdated();
    }

    private Mono<JsonNode> loadParticipantEventSnapshot(
        AssignParticipants command
    ) {
        return database.sql("""
                SELECT jsonb_build_object(
                           'schemaVersion',
                               'push-quality-golden-program-event-v1',
                           'eventType', 'PARTICIPANTS_ASSIGNED',
                           'programId', :programId::TEXT,
                           'projectId', :projectId::TEXT,
                           'assignedByUserId', :actorUserId::TEXT,
                           'participantCount', count(*),
                           'participants', jsonb_agg(jsonb_build_object(
                               'id', participant.id,
                               'membershipId', participant.membership_id,
                               'participantUserId',
                                   participant.participant_user_id,
                               'participantRole',
                                   participant.participant_role,
                               'assignmentReason',
                                   participant.assignment_reason,
                               'assignedBy', participant.assigned_by,
                               'assignedAt', to_char(
                                   participant.assigned_at
                                       AT TIME ZONE 'UTC',
                                   'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'
                               )
                           ) ORDER BY participant.participant_role),
                           'requestFingerprint', :requestFingerprint
                       ) AS event_snapshot
                  FROM push_quality_golden_program_participants participant
                 WHERE participant.program_id = :programId
                   AND participant.project_id = :projectId
                   AND participant.revoked_at IS NULL
                HAVING count(*) = 4
                """)
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("actorUserId", command.actorUserId())
            .bind("requestFingerprint", command.requestFingerprint())
            .map((row, ignored) -> json.read(
                row.get("event_snapshot"), "event_snapshot"
            )).one();
    }

    private Mono<JsonNode> loadRiskEventSnapshot(
        ApproveRiskDecisions command
    ) {
        return database.sql("""
                SELECT jsonb_build_object(
                           'schemaVersion',
                               'push-quality-golden-program-event-v1',
                           'eventType', 'RISK_DECISIONS_APPROVED',
                           'programId', :programId::TEXT,
                           'projectId', :projectId::TEXT,
                           'qaLeadUserId', :actorUserId::TEXT,
                           'riskDecisionCount', count(*),
                           'riskDecisions', jsonb_agg(jsonb_build_object(
                               'evaluatorCode', plan.evaluator_code,
                               'evaluatorVersionId',
                                   plan.evaluator_version_id,
                               'evaluatorVersionNumber',
                                   plan.evaluator_version_number,
                               'contentDigest', plan.content_digest,
                               'promptDigest', plan.prompt_digest,
                               'profileBindingSnapshot',
                                   plan.profile_binding_snapshot,
                               'profileBindingHash',
                                   plan.profile_binding_hash,
                               'policyVersionId', plan.policy_version_id,
                               'systemRiskMode', plan.system_risk_mode,
                               'qaRiskMode', plan.qa_risk_mode,
                               'rationale', plan.risk_decision_rationale,
                               'initialTarget', plan.initial_target,
                               'requiredTarget', plan.required_target,
                               'maximumTarget', plan.maximum_target
                           ) ORDER BY plan.evaluator_code),
                           'requestFingerprint', :requestFingerprint
                       ) AS event_snapshot
                  FROM push_quality_golden_evaluator_plans plan
                 WHERE plan.program_id = :programId
                   AND plan.project_id = :projectId
                   AND plan.policy_version_id IS NOT NULL
                   AND plan.qa_risk_mode IS NOT NULL
                   AND plan.risk_decision_rationale IS NOT NULL
                HAVING count(*) = :expectedCount
                """)
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("actorUserId", command.actorUserId())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("expectedCount", command.riskDecisions().size())
            .map((row, ignored) -> json.read(
                row.get("event_snapshot"), "event_snapshot"
            )).one();
    }

    private Mono<Long> insertRegistryEvent(
        UUID eventId,
        UUID projectId,
        UUID programId,
        long aggregateRevision,
        String eventType,
        String fromStatus,
        String toStatus,
        String actorId,
        UUID correlationId,
        Instant occurredAt,
        Object snapshot
    ) {
        return database.sql("""
                WITH event_snapshot(value) AS (
                    SELECT CAST(:eventSnapshot AS JSONB)
                )
                INSERT INTO push_quality_golden_program_events (
                    id, program_id, project_id, aggregate_revision,
                    event_type, from_status, to_status,
                    event_snapshot, event_hash, actor_id,
                    correlation_id, occurred_at
                )
                SELECT :eventId, :programId, :projectId,
                       :aggregateRevision, :eventType, :fromStatus,
                       :toStatus, event_snapshot.value,
                       encode(digest(convert_to(
                           event_snapshot.value::TEXT, 'UTF8'
                       ), 'sha256'), 'hex'),
                       :actorId, :correlationId, :occurredAt
                  FROM event_snapshot
                """)
            .bind("eventSnapshot", json.write(snapshot, "eventSnapshot"))
            .bind("eventId", eventId)
            .bind("programId", programId)
            .bind("projectId", projectId)
            .bind("aggregateRevision", aggregateRevision)
            .bind("eventType", eventType)
            .bind("fromStatus", fromStatus)
            .bind("toStatus", toStatus)
            .bind("actorId", actorId)
            .bind("correlationId", correlationId)
            .bind("occurredAt", at(occurredAt))
            .fetch().rowsUpdated();
    }

    private Mono<Long> advanceDraftRevision(
        UUID projectId,
        UUID programId,
        long expectedRevision,
        String actorId,
        Instant occurredAt
    ) {
        return database.sql("""
                UPDATE push_quality_golden_programs
                   SET aggregate_revision = aggregate_revision + 1,
                       updated_by = :actorId, updated_at = :occurredAt
                 WHERE id = :programId
                   AND project_id = :projectId
                   AND status = 'DRAFT'
                   AND aggregate_revision = :expectedRevision
                """)
            .bind("actorId", actorId)
            .bind("occurredAt", at(occurredAt))
            .bind("programId", programId)
            .bind("projectId", projectId)
            .bind("expectedRevision", expectedRevision)
            .fetch().rowsUpdated();
    }

    private Mono<Long> updateRegistryProgram(
        FreezeRegistry command,
        String registryHash
    ) {
        return database.sql("""
                UPDATE push_quality_golden_programs
                   SET status = 'REGISTRY_FROZEN',
                       registry_hash = :registryHash,
                       source_cutoff_at = :sourceCutoffAt,
                       aggregate_revision = aggregate_revision + 1,
                       updated_by = :actorId, updated_at = :occurredAt
                 WHERE id = :programId
                   AND project_id = :projectId
                   AND status = 'DRAFT'
                   AND aggregate_revision = :expectedRevision
                """)
            .bind("registryHash", registryHash)
            .bind("sourceCutoffAt", at(command.sourceCutoffAt()))
            .bind("actorId", command.actorId())
            .bind("occurredAt", at(command.occurredAt()))
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("expectedRevision", command.expectedProgramRevision())
            .fetch().rowsUpdated();
    }

    private Mono<ParticipantConfiguration> findParticipantConfiguration(
        UUID projectId,
        UUID programId
    ) {
        return database.sql("""
                SELECT program.id, program.project_id, program.status,
                       program.aggregate_revision, program.updated_at,
                       (SELECT count(*)::INTEGER
                          FROM push_quality_golden_program_participants participant
                         WHERE participant.program_id = program.id
                           AND participant.project_id = program.project_id
                           AND participant.revoked_at IS NULL
                       ) AS participant_count
                  FROM push_quality_golden_programs program
                 WHERE program.id = :programId
                   AND program.project_id = :projectId
                """)
            .bind("programId", programId)
            .bind("projectId", projectId)
            .map((row, ignored) -> new ParticipantConfiguration(
                required(row, "id", UUID.class),
                required(row, "project_id", UUID.class),
                required(row, "status", String.class),
                number(row, "participant_count"),
                required(row, "aggregate_revision", Long.class),
                instant(row, "updated_at"), false
            )).one();
    }

    private Mono<RiskConfiguration> findRiskConfiguration(
        UUID projectId,
        UUID programId
    ) {
        return database.sql("""
                SELECT program.id, program.project_id, program.status,
                       program.aggregate_revision, program.updated_at,
                       (SELECT count(*)::INTEGER
                          FROM push_quality_golden_evaluator_plans plan
                         WHERE plan.program_id = program.id
                           AND plan.project_id = program.project_id
                           AND plan.qa_risk_mode IS NOT NULL
                           AND plan.risk_decision_rationale IS NOT NULL
                       ) AS risk_decision_count
                  FROM push_quality_golden_programs program
                 WHERE program.id = :programId
                   AND program.project_id = :projectId
                """)
            .bind("programId", programId)
            .bind("projectId", projectId)
            .map((row, ignored) -> new RiskConfiguration(
                required(row, "id", UUID.class),
                required(row, "project_id", UUID.class),
                required(row, "status", String.class),
                number(row, "risk_decision_count"),
                required(row, "aggregate_revision", Long.class),
                instant(row, "updated_at"), false
            )).one();
    }

    private Mono<RegistryProgram> findRegistryProgram(
        UUID projectId,
        UUID programId
    ) {
        return database.sql("""
                SELECT program.id, program.project_id, program.status,
                       program.registry_hash, program.source_cutoff_at,
                       program.expected_evaluator_count,
                       program.aggregate_revision, program.updated_at,
                       (SELECT count(*)::INTEGER
                          FROM push_quality_golden_program_participants participant
                         WHERE participant.program_id = program.id
                           AND participant.project_id = program.project_id
                           AND participant.revoked_at IS NULL
                       ) AS participant_count,
                       (SELECT count(*)::INTEGER
                          FROM push_quality_golden_evaluator_plans plan
                         WHERE plan.program_id = program.id
                           AND plan.project_id = program.project_id
                           AND plan.qa_risk_mode IS NOT NULL
                           AND plan.risk_decision_rationale IS NOT NULL
                       ) AS risk_decision_count
                  FROM push_quality_golden_programs program
                 WHERE program.id = :programId
                   AND program.project_id = :projectId
                """)
            .bind("programId", programId)
            .bind("projectId", projectId)
            .map((row, ignored) -> new RegistryProgram(
                required(row, "id", UUID.class),
                required(row, "project_id", UUID.class),
                required(row, "status", String.class),
                required(row, "registry_hash", String.class),
                number(row, "expected_evaluator_count"),
                number(row, "participant_count"),
                number(row, "risk_decision_count"),
                instant(row, "source_cutoff_at"),
                required(row, "aggregate_revision", Long.class),
                instant(row, "updated_at"), false
            )).one();
    }

    private Mono<Void> insertRegistryReceipt(
        UUID projectId,
        String actorId,
        String commandType,
        String idempotencyKeyHash,
        String requestHash,
        UUID resourceId,
        UUID correlationId,
        Instant createdAt,
        Map<String, Object> response
    ) {
        return database.sql("""
                INSERT INTO push_evaluator_quality_command_receipts (
                    id, project_id, actor_id, command_type,
                    idempotency_key_hash, request_hash, resource_id,
                    response_json, correlation_id, created_at
                ) VALUES (
                    :id, :projectId, :actorId, :commandType,
                    :idempotencyKeyHash, :requestHash, :resourceId,
                    CAST(:responseJson AS JSONB), :correlationId, :createdAt
                )
                """)
            .bind("id", UUID.randomUUID())
            .bind("projectId", projectId)
            .bind("actorId", actorId)
            .bind("commandType", commandType)
            .bind("idempotencyKeyHash", idempotencyKeyHash)
            .bind("requestHash", requestHash)
            .bind("resourceId", resourceId)
            .bind("responseJson", json.write(response, "registryReceipt"))
            .bind("correlationId", correlationId)
            .bind("createdAt", at(createdAt))
            .fetch().rowsUpdated().then();
    }

    private static Map<String, Object> freezeSnapshot(
        FreezeRegistry command,
        LockedRegistrySnapshot snapshot,
        RegistryEvidence evidence
    ) {
        Map<String, Object> value = new java.util.LinkedHashMap<>();
        value.put("schemaVersion", "push-quality-golden-program-event-v1");
        value.put("eventType", "REGISTRY_FROZEN");
        value.put("programId", command.programId());
        value.put("projectId", command.projectId());
        value.put("curatorUserId", command.actorUserId());
        value.put("registryHash", evidence.hash());
        value.put("registrySnapshot", evidence.snapshot());
        value.put("evaluatorPlanCount", snapshot.expectedEvaluatorCount());
        value.put("participantCount", snapshot.participantCount());
        value.put("riskDecisionCount", snapshot.riskDecisionCount());
        value.put("sourceCutoffAt", command.sourceCutoffAt().toString());
        value.put("requestFingerprint", command.requestFingerprint());
        return Map.copyOf(value);
    }

    private static Map<String, Object> participantResponse(
        ParticipantConfiguration result
    ) {
        return Map.of(
            "id", result.id(), "projectId", result.projectId(),
            "status", result.status(),
            "participantCount", result.participantCount(),
            "aggregateRevision", result.aggregateRevision(),
            "updatedAt", result.updatedAt().toString(),
            "idempotentReplay", false
        );
    }

    private static Map<String, Object> riskResponse(
        RiskConfiguration result
    ) {
        return Map.of(
            "id", result.id(), "projectId", result.projectId(),
            "status", result.status(),
            "riskDecisionCount", result.riskDecisionCount(),
            "aggregateRevision", result.aggregateRevision(),
            "updatedAt", result.updatedAt().toString(),
            "idempotentReplay", false
        );
    }

    private static Map<String, Object> registryResponse(
        RegistryProgram result
    ) {
        Map<String, Object> response = new java.util.LinkedHashMap<>();
        response.put("id", result.id());
        response.put("projectId", result.projectId());
        response.put("status", result.status());
        response.put("registryHash", result.registryHash());
        response.put("evaluatorPlanCount", result.evaluatorPlanCount());
        response.put("participantCount", result.participantCount());
        response.put("riskDecisionCount", result.riskDecisionCount());
        response.put("sourceCutoffAt", result.sourceCutoffAt().toString());
        response.put("aggregateRevision", result.aggregateRevision());
        response.put("updatedAt", result.updatedAt().toString());
        response.put("idempotentReplay", false);
        return Map.copyOf(response);
    }

    private record LockedLabelingSnapshot(
        String status,
        long aggregateRevision,
        int expectedEvaluatorCount,
        int sourceItemCount,
        int initialTarget,
        int minimumRequiredTarget,
        int maximumRequiredTarget,
        boolean sourceManifestAvailable,
        boolean sourceManifestHashAvailable,
        String overlapStatus,
        int exactOverlapCount,
        int normalizedOverlapCount,
        int pendingNearDuplicateCount,
        String contaminationStatus,
        boolean contaminationEvidenceAvailable,
        int planCount,
        int plannedUnboundPlanCount,
        int existingBatchCount,
        int eligibleSourceCount,
        int pendingSourceCount,
        int pendingOverlapCandidateCount,
        int activeParticipantCount,
        int activeParticipantRoleCount,
        int invalidParticipantCount,
        int curatorParticipantCount,
        int curatorEvaluatorAuthorCount
    ) {
    }

    private Mono<LabelingProgram> startLabelingOnce(StartLabeling command) {
        return lockLabelingSnapshot(command)
            .filter(snapshot -> validLabelingSnapshot(command, snapshot))
            .flatMap(snapshot -> insertGoldenBatches(command)
                .flatMap(inserted -> exactCount(
                    inserted, snapshot.expectedEvaluatorCount(),
                    "Golden annotation batch snapshot is incomplete"
                ))
                .then(insertGoldenUnits(command))
                .flatMap(inserted -> exactCount(
                    inserted,
                    (long) snapshot.expectedEvaluatorCount()
                        * snapshot.initialTarget(),
                    "Golden annotation unit snapshot is incomplete"
                ))
                .then(updateGoldenPlans(command))
                .flatMap(updated -> exactCount(
                    updated, snapshot.expectedEvaluatorCount(),
                    "Golden evaluator plan binding is incomplete"
                ))
                .then(insertLabelingEvent(command, snapshot))
                .flatMap(inserted -> exactCount(
                    inserted, 1, "Golden labeling event was not recorded"
                ))
                .then(updateGoldenProgram(command))
                .flatMap(updated -> exactCount(
                    updated, 1, "Golden program labeling transition conflicted"
                ))
                .then(findLabelingProgram(
                    command.projectId(), command.programId()
                ))
                .flatMap(result -> insertLabelingReceipt(command, result)
                    .thenReturn(result))
            );
    }

    private Mono<LabelingProgram> replayLabeling(
        StartLabeling command,
        LabelingReceipt receipt
    ) {
        if (!receipt.resourceId().equals(command.programId())
            || !receipt.requestHash().equals(command.requestFingerprint())) {
            return Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_LABELING_START_IDEMPOTENCY_KEY_REUSED"
            ));
        }
        JsonNode value = receipt.response();
        return Mono.just(new LabelingProgram(
            UUID.fromString(value.path("id").asText()),
            UUID.fromString(value.path("projectId").asText()),
            value.path("status").asText(),
            value.path("evaluatorPlanCount").asInt(),
            value.path("annotationBatchCount").asInt(),
            value.path("sourceItemCount").asInt(),
            value.path("annotationUnitCount").asInt(),
            value.path("aggregateRevision").asLong(),
            Instant.parse(value.path("updatedAt").asText()),
            true
        ));
    }

    private Mono<Void> lockLabelingCommand(StartLabeling command) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(hashtextextended(
                    'push-quality-golden-labeling:' || :projectId::TEXT || ':'
                    || :actorId || ':' || :idempotencyKeyHash,
                    761
                ))
                """)
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .fetch().rowsUpdated().then();
    }

    private Mono<LabelingReceipt> findLabelingReceipt(
        StartLabeling command
    ) {
        return database.sql("""
                SELECT resource_id, request_hash, response_json
                  FROM push_evaluator_quality_command_receipts
                 WHERE project_id = :projectId
                   AND actor_id = :actorId
                   AND command_type = 'GOLDEN_LABELING_START'
                   AND idempotency_key_hash = :idempotencyKeyHash
                """)
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .map((row, ignored) -> new LabelingReceipt(
                required(row, "resource_id", UUID.class),
                required(row, "request_hash", String.class),
                json.read(row.get("response_json"), "response_json")
            )).one();
    }

    private Mono<LockedLabelingSnapshot> lockLabelingSnapshot(
        StartLabeling command
    ) {
        return database.sql("""
                SELECT program.status, program.aggregate_revision,
                       program.expected_evaluator_count,
                       COALESCE(program.source_item_count, 0)
                           AS source_item_count,
                       program.initial_target_per_evaluator,
                       (SELECT min(plan.required_target)::INTEGER
                          FROM push_quality_golden_evaluator_plans plan
                         WHERE plan.program_id = program.id
                           AND plan.project_id = program.project_id
                       ) AS minimum_required_target,
                       (SELECT max(plan.required_target)::INTEGER
                          FROM push_quality_golden_evaluator_plans plan
                         WHERE plan.program_id = program.id
                           AND plan.project_id = program.project_id
                       ) AS maximum_required_target,
                       program.source_manifest IS NOT NULL
                           AS source_manifest_available,
                       program.source_manifest_hash IS NOT NULL
                           AS source_manifest_hash_available,
                       program.overlap_status, program.exact_overlap_count,
                       program.normalized_overlap_count,
                       program.pending_near_duplicate_count,
                       program.contamination_status,
                       program.contamination_evidence IS NOT NULL
                           AS contamination_evidence_available,
                       (SELECT count(*)::INTEGER
                          FROM push_quality_golden_evaluator_plans plan
                         WHERE plan.program_id = program.id
                           AND plan.project_id = program.project_id
                       ) AS plan_count,
                       (SELECT count(*)::INTEGER
                          FROM push_quality_golden_evaluator_plans plan
                         WHERE plan.program_id = program.id
                           AND plan.project_id = program.project_id
                           AND plan.status = 'PLANNED'
                           AND plan.annotation_batch_id IS NULL
                           AND plan.policy_version_id IS NOT NULL
                       ) AS planned_unbound_plan_count,
                       (SELECT count(*)::INTEGER
                          FROM push_quality_annotation_batches batch
                         WHERE batch.golden_program_id = program.id
                           AND batch.project_id = program.project_id
                       ) AS existing_batch_count,
                       (SELECT count(*)::INTEGER
                          FROM push_quality_golden_source_items source
                         WHERE source.program_id = program.id
                           AND source.project_id = program.project_id
                           AND source.eligibility_status = 'ELIGIBLE'
                       ) AS eligible_source_count,
                       (SELECT count(*)::INTEGER
                          FROM push_quality_golden_source_items source
                         WHERE source.program_id = program.id
                           AND source.project_id = program.project_id
                           AND source.eligibility_status IN (
                               'PENDING', 'NEAR_REVIEW'
                           )
                       ) AS pending_source_count,
                       (SELECT count(*)::INTEGER
                          FROM push_quality_golden_overlap_candidates candidate
                         WHERE candidate.program_id = program.id
                           AND candidate.project_id = program.project_id
                           AND candidate.status = 'PENDING'
                           AND candidate.decision IS NULL
                       ) AS pending_overlap_candidate_count,
                       (SELECT count(*)::INTEGER
                          FROM push_quality_golden_program_participants participant
                          JOIN project_memberships membership
                            ON membership.id = participant.membership_id
                           AND membership.project_id = participant.project_id
                           AND membership.user_id = participant.participant_user_id
                           AND membership.revoked_at IS NULL
                         WHERE participant.program_id = program.id
                           AND participant.project_id = program.project_id
                           AND participant.revoked_at IS NULL
                       ) AS active_participant_count,
                       (SELECT count(DISTINCT participant.participant_role)::INTEGER
                          FROM push_quality_golden_program_participants participant
                          JOIN project_memberships membership
                            ON membership.id = participant.membership_id
                           AND membership.project_id = participant.project_id
                           AND membership.user_id = participant.participant_user_id
                           AND membership.revoked_at IS NULL
                         WHERE participant.program_id = program.id
                           AND participant.project_id = program.project_id
                           AND participant.revoked_at IS NULL
                       ) AS active_participant_role_count,
                       (SELECT count(*)::INTEGER
                          FROM push_quality_golden_program_participants participant
                     LEFT JOIN project_memberships membership
                            ON membership.id = participant.membership_id
                           AND membership.project_id = participant.project_id
                           AND membership.user_id = participant.participant_user_id
                           AND membership.revoked_at IS NULL
                         WHERE participant.program_id = program.id
                           AND participant.project_id = program.project_id
                           AND participant.revoked_at IS NULL
                           AND (
                               membership.id IS NULL
                               OR NOT push_quality_golden_role_allowed_v758(
                                   participant.participant_user_id,
                                   participant.participant_role
                               )
                           )
                       ) AS invalid_participant_count
                       ,(SELECT count(*)::INTEGER
                          FROM push_quality_golden_program_participants participant
                         WHERE participant.program_id = program.id
                           AND participant.project_id = program.project_id
                           AND participant.revoked_at IS NULL
                           AND participant.participant_user_id = :actorUserId
                       ) AS curator_participant_count
                       ,(SELECT count(*)::INTEGER
                          FROM push_quality_golden_evaluator_plans plan
                          JOIN push_evaluator_template_versions version
                            ON version.id = plan.evaluator_version_id
                           AND version.evaluator_code = plan.evaluator_code
                          JOIN iam_users curator
                            ON curator.id = :actorUserId
                         WHERE plan.program_id = program.id
                           AND plan.project_id = program.project_id
                           AND version.created_by IN (
                               curator.id::TEXT, curator.username
                           )
                       ) AS curator_evaluator_author_count
                  FROM push_quality_golden_programs program
                 WHERE program.id = :programId
                   AND program.project_id = :projectId
                   FOR UPDATE OF program
                """)
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("actorUserId", command.actorUserId())
            .map((row, ignored) -> new LockedLabelingSnapshot(
                required(row, "status", String.class),
                required(row, "aggregate_revision", Long.class),
                number(row, "expected_evaluator_count"),
                number(row, "source_item_count"),
                number(row, "initial_target_per_evaluator"),
                number(row, "minimum_required_target"),
                number(row, "maximum_required_target"),
                Boolean.TRUE.equals(row.get(
                    "source_manifest_available", Boolean.class
                )),
                Boolean.TRUE.equals(row.get(
                    "source_manifest_hash_available", Boolean.class
                )),
                required(row, "overlap_status", String.class),
                number(row, "exact_overlap_count"),
                number(row, "normalized_overlap_count"),
                number(row, "pending_near_duplicate_count"),
                required(row, "contamination_status", String.class),
                Boolean.TRUE.equals(row.get(
                    "contamination_evidence_available", Boolean.class
                )),
                number(row, "plan_count"),
                number(row, "planned_unbound_plan_count"),
                number(row, "existing_batch_count"),
                number(row, "eligible_source_count"),
                number(row, "pending_source_count"),
                number(row, "pending_overlap_candidate_count"),
                number(row, "active_participant_count"),
                number(row, "active_participant_role_count"),
                number(row, "invalid_participant_count"),
                number(row, "curator_participant_count"),
                number(row, "curator_evaluator_author_count")
            )).one();
    }

    private static boolean validLabelingSnapshot(
        StartLabeling command,
        LockedLabelingSnapshot snapshot
    ) {
        return "CORPUS_FROZEN".equals(snapshot.status())
            && snapshot.aggregateRevision() == command.expectedProgramRevision()
            && snapshot.expectedEvaluatorCount() > 0
            && snapshot.sourceItemCount() >= snapshot.initialTarget()
            && snapshot.minimumRequiredTarget() == snapshot.initialTarget()
            && snapshot.maximumRequiredTarget() == snapshot.initialTarget()
            && snapshot.sourceManifestAvailable()
            && snapshot.sourceManifestHashAvailable()
            && "PASS".equals(snapshot.overlapStatus())
            && snapshot.exactOverlapCount() == 0
            && snapshot.normalizedOverlapCount() == 0
            && snapshot.pendingNearDuplicateCount() == 0
            && "CLEAN".equals(snapshot.contaminationStatus())
            && snapshot.contaminationEvidenceAvailable()
            && snapshot.planCount() == snapshot.expectedEvaluatorCount()
            && snapshot.plannedUnboundPlanCount()
                == snapshot.expectedEvaluatorCount()
            && snapshot.existingBatchCount() == 0
            && snapshot.eligibleSourceCount() == snapshot.sourceItemCount()
            && snapshot.pendingSourceCount() == 0
            && snapshot.pendingOverlapCandidateCount() == 0
            && snapshot.activeParticipantCount() == 4
            && snapshot.activeParticipantRoleCount() == 4
            && snapshot.invalidParticipantCount() == 0
            && snapshot.curatorParticipantCount() == 0
            && snapshot.curatorEvaluatorAuthorCount() == 0;
    }

    private Mono<Long> insertGoldenBatches(StartLabeling command) {
        return database.sql("""
                INSERT INTO push_quality_annotation_batches (
                    id, project_id, evaluator_code, policy_version_id,
                    source_type, status, sampling_frame_snapshot,
                    sampling_frame_hash, selected_sample_manifest,
                    selected_sample_hash, sampling_design_digest,
                    sampling_seed, target_size, selected_size,
                    adjudicated_size, remaining_labels,
                    retention_policy_version, raw_content_retention_until,
                    retention_hold_active, aggregate_revision,
                    created_by, created_at, updated_at,
                    golden_program_id, golden_evaluator_plan_id
                )
                SELECT md5('push-quality-golden-labeling-batch-v1:'
                           || plan.id::TEXT)::UUID,
                       plan.project_id, plan.evaluator_code,
                       plan.policy_version_id, 'GOLDEN_HELD_OUT', 'LABELING',
                       program.source_manifest, program.source_manifest_hash,
                       push_quality_golden_sample_snapshot_v761(
                           program.id, program.project_id,
                           plan.required_target
                       ),
                       push_quality_golden_sample_hash_v761(
                           program.id, program.project_id,
                           plan.required_target
                       ),
                       push_quality_golden_sampling_design_hash_v761(
                           program.id, program.project_id, plan.id,
                           plan.required_target
                       ),
                       NULL, plan.required_target,
                       plan.required_target, 0,
                       plan.required_target,
                       'push-quality-golden-held-out-retention-v1',
                       NULL, TRUE, 1, :actorId, :occurredAt, :occurredAt,
                       program.id, plan.id
                  FROM push_quality_golden_programs program
                  JOIN push_quality_golden_evaluator_plans plan
                    ON plan.program_id = program.id
                   AND plan.project_id = program.project_id
                 WHERE program.id = :programId
                   AND program.project_id = :projectId
                   AND program.status = 'CORPUS_FROZEN'
                   AND plan.status = 'PLANNED'
                   AND plan.annotation_batch_id IS NULL
                """)
            .bind("actorId", command.actorId())
            .bind("occurredAt", at(command.occurredAt()))
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .fetch().rowsUpdated();
    }

    private Mono<Long> insertGoldenUnits(StartLabeling command) {
        return database.sql("""
                WITH ranked_source AS MATERIALIZED (
                    SELECT source.*,
                           row_number() OVER (
                               ORDER BY source.ordinal, source.id
                           ) AS wave_ordinal
                      FROM push_quality_golden_source_items source
                     WHERE source.program_id = :programId
                       AND source.project_id = :projectId
                       AND source.eligibility_status = 'ELIGIBLE'
                )
                INSERT INTO push_quality_annotation_units (
                    id, batch_id, project_id, evaluator_code,
                    golden_program_id, golden_source_item_id,
                    ordinal, frozen_input_hash, stratum,
                    inclusion_probability, sampling_unit_id, cluster_id,
                    sampling_stage, assignment_state, created_at
                )
                SELECT md5('push-quality-golden-labeling-unit-v1:'
                           || plan.id::TEXT || ':' || source.id::TEXT)::UUID,
                       md5('push-quality-golden-labeling-batch-v1:'
                           || plan.id::TEXT)::UUID,
                       plan.project_id, plan.evaluator_code,
                       plan.program_id, source.id, source.ordinal,
                       source.content_sha256, source.slice_codes ->> 0,
                       1.0, source.id::TEXT, source.id::TEXT,
                       1, 'AVAILABLE', :occurredAt
                  FROM push_quality_golden_evaluator_plans plan
                  JOIN ranked_source source
                    ON source.program_id = plan.program_id
                   AND source.project_id = plan.project_id
                   AND source.wave_ordinal <= plan.required_target
                 WHERE plan.program_id = :programId
                   AND plan.project_id = :projectId
                   AND plan.status = 'PLANNED'
                """)
            .bind("occurredAt", at(command.occurredAt()))
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .fetch().rowsUpdated();
    }

    private Mono<Long> updateGoldenPlans(StartLabeling command) {
        return database.sql("""
                UPDATE push_quality_golden_evaluator_plans plan
                   SET status = 'LABELING',
                       annotation_batch_id = md5(
                           'push-quality-golden-labeling-batch-v1:'
                           || plan.id::TEXT
                       )::UUID,
                       aggregate_revision = plan.aggregate_revision + 1,
                       updated_by = :actorId, updated_at = :occurredAt
                 WHERE plan.program_id = :programId
                   AND plan.project_id = :projectId
                   AND plan.status = 'PLANNED'
                   AND plan.annotation_batch_id IS NULL
                """)
            .bind("actorId", command.actorId())
            .bind("occurredAt", at(command.occurredAt()))
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .fetch().rowsUpdated();
    }

    private Mono<Long> insertLabelingEvent(
        StartLabeling command,
        LockedLabelingSnapshot snapshot
    ) {
        return database.sql("""
                WITH event_snapshot(value) AS (
                    SELECT jsonb_build_object(
                        'schemaVersion',
                            'push-quality-golden-program-event-v1',
                        'eventType', 'PROGRAM_LABELING_STARTED',
                        'programId', :programId::TEXT,
                        'projectId', :projectId::TEXT,
                        'evaluatorPlanCount', :evaluatorPlanCount,
                        'sourceItemCount', :sourceItemCount,
                        'selectedWaveSize', :selectedWaveSize,
                        'annotationUnitCount',
                            :evaluatorPlanCount * :selectedWaveSize,
                        'requestFingerprint', :requestFingerprint
                        ,'curatorUserId', :actorUserId::TEXT
                    )
                )
                INSERT INTO push_quality_golden_program_events (
                    id, program_id, project_id, aggregate_revision,
                    event_type, from_status, to_status,
                    event_snapshot, event_hash, actor_id,
                    correlation_id, occurred_at
                )
                SELECT :eventId, :programId, :projectId,
                       :nextRevision, 'PROGRAM_LABELING_STARTED',
                       'CORPUS_FROZEN', 'LABELING', event_snapshot.value,
                       encode(digest(convert_to(
                           event_snapshot.value::TEXT, 'UTF8'
                       ), 'sha256'), 'hex'),
                       :actorId, :correlationId, :occurredAt
                  FROM event_snapshot
                """)
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("evaluatorPlanCount", snapshot.expectedEvaluatorCount())
            .bind("sourceItemCount", snapshot.sourceItemCount())
            .bind("selectedWaveSize", snapshot.initialTarget())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("actorUserId", command.actorUserId())
            .bind("eventId", command.eventId())
            .bind("nextRevision", snapshot.aggregateRevision() + 1)
            .bind("actorId", command.actorId())
            .bind("correlationId", command.correlationId())
            .bind("occurredAt", at(command.occurredAt()))
            .fetch().rowsUpdated();
    }

    private Mono<Long> updateGoldenProgram(StartLabeling command) {
        return database.sql("""
                UPDATE push_quality_golden_programs
                   SET status = 'LABELING',
                       aggregate_revision = aggregate_revision + 1,
                       updated_by = :actorId, updated_at = :occurredAt
                 WHERE id = :programId
                   AND project_id = :projectId
                   AND status = 'CORPUS_FROZEN'
                   AND aggregate_revision = :expectedRevision
                """)
            .bind("actorId", command.actorId())
            .bind("occurredAt", at(command.occurredAt()))
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("expectedRevision", command.expectedProgramRevision())
            .fetch().rowsUpdated();
    }

    private Mono<LabelingProgram> findLabelingProgram(
        UUID projectId,
        UUID programId
    ) {
        return database.sql("""
                SELECT program.id, program.project_id, program.status,
                       program.expected_evaluator_count,
                       program.source_item_count,
                       program.aggregate_revision, program.updated_at,
                       (SELECT count(*)::INTEGER
                          FROM push_quality_annotation_batches batch
                         WHERE batch.golden_program_id = program.id
                           AND batch.project_id = program.project_id
                       ) AS annotation_batch_count,
                       (SELECT count(*)::INTEGER
                          FROM push_quality_annotation_units unit
                          JOIN push_quality_annotation_batches batch
                            ON batch.id = unit.batch_id
                           AND batch.project_id = unit.project_id
                           AND batch.evaluator_code = unit.evaluator_code
                         WHERE batch.golden_program_id = program.id
                           AND batch.project_id = program.project_id
                       ) AS annotation_unit_count
                  FROM push_quality_golden_programs program
                 WHERE program.id = :programId
                   AND program.project_id = :projectId
                """)
            .bind("programId", programId)
            .bind("projectId", projectId)
            .map((row, ignored) -> new LabelingProgram(
                required(row, "id", UUID.class),
                required(row, "project_id", UUID.class),
                required(row, "status", String.class),
                number(row, "expected_evaluator_count"),
                number(row, "annotation_batch_count"),
                number(row, "source_item_count"),
                number(row, "annotation_unit_count"),
                required(row, "aggregate_revision", Long.class),
                instant(row, "updated_at"), false
            )).one();
    }

    private Mono<Void> insertLabelingReceipt(
        StartLabeling command,
        LabelingProgram result
    ) {
        Map<String, Object> response = Map.of(
            "id", result.id(),
            "projectId", result.projectId(),
            "status", result.status(),
            "evaluatorPlanCount", result.evaluatorPlanCount(),
            "annotationBatchCount", result.annotationBatchCount(),
            "sourceItemCount", result.sourceItemCount(),
            "annotationUnitCount", result.annotationUnitCount(),
            "aggregateRevision", result.aggregateRevision(),
            "updatedAt", result.updatedAt().toString(),
            "idempotentReplay", false
        );
        return database.sql("""
                INSERT INTO push_evaluator_quality_command_receipts (
                    id, project_id, actor_id, command_type,
                    idempotency_key_hash, request_hash, resource_id,
                    response_json, correlation_id, created_at
                ) VALUES (
                    :id, :projectId, :actorId,
                    'GOLDEN_LABELING_START', :idempotencyKeyHash,
                    :requestHash, :resourceId, CAST(:responseJson AS JSONB),
                    :correlationId, :createdAt
                )
                """)
            .bind("id", UUID.randomUUID())
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("requestHash", command.requestFingerprint())
            .bind("resourceId", result.id())
            .bind("responseJson", json.write(response, "labelingReceipt"))
            .bind("correlationId", command.correlationId())
            .bind("createdAt", at(command.occurredAt()))
            .fetch().rowsUpdated().then();
    }

    private static Mono<Long> exactCount(
        long actual,
        long expected,
        String message
    ) {
        return actual == expected ? Mono.just(actual)
            : Mono.error(new IllegalStateException(message));
    }

    private record LockedCandidate(
        String evaluatorCode,
        UUID evaluatorVersionId,
        int evaluatorVersionNumber,
        String contentDigest,
        String promptDigest,
        UUID policyVersionId
    ) {
    }

    private Mono<Void> validateDraftSnapshot(CreateDraft command) {
        Mono<List<LockedCandidate>> catalog = database.sql("""
                SELECT definition.evaluator_code,
                       production.id AS evaluator_version_id,
                       production.version_number AS evaluator_version_number,
                       production.content_digest, production.prompt_digest,
                       policy.id AS policy_version_id
                  FROM push_evaluator_template_definitions definition
                  JOIN push_evaluator_template_versions current_version
                    ON current_version.id = definition.current_version_id
                   AND current_version.evaluator_code = definition.evaluator_code
                  JOIN push_evaluator_template_versions production
                    ON production.id = definition.production_version_id
                   AND production.evaluator_code = definition.evaluator_code
                  JOIN push_evaluator_quality_policy_versions policy
                    ON policy.project_id = :projectId
                   AND policy.evaluator_code = definition.evaluator_code
                   AND policy.status = 'PUBLISHED'
                 WHERE definition.lifecycle_state = 'ACTIVE'
                   AND current_version.runtime_configuration_json
                       ->> 'mechanism' = 'LLM'
                 ORDER BY definition.evaluator_code
                   FOR KEY SHARE OF definition, current_version,
                       production, policy
                """)
            .bind("projectId", command.projectId())
            .map((row, ignored) -> new LockedCandidate(
                required(row, "evaluator_code", String.class),
                required(row, "evaluator_version_id", UUID.class),
                number(row, "evaluator_version_number"),
                required(row, "content_digest", String.class),
                required(row, "prompt_digest", String.class),
                required(row, "policy_version_id", UUID.class)
            )).all().collectList();
        return Mono.zip(catalog, participantReadiness(command.projectId()))
            .flatMap(parts -> snapshotMatches(command, parts.getT1())
                && participantPrerequisitesMatch(parts.getT2())
                ? Mono.empty()
                : Mono.error(new PushQualityFailure(
                    CONFLICT, "GOLDEN_DRAFT_SNAPSHOT_DRIFT"
                )));
    }

    private static boolean snapshotMatches(
        CreateDraft command,
        List<LockedCandidate> candidates
    ) {
        List<DraftEvaluatorPlan> plans = command.evaluatorPlans().stream()
            .sorted(Comparator.comparing(DraftEvaluatorPlan::evaluatorCode))
            .toList();
        if (candidates.size() != plans.size()) {
            return false;
        }
        for (int index = 0; index < candidates.size(); index++) {
            LockedCandidate candidate = candidates.get(index);
            DraftEvaluatorPlan plan = plans.get(index);
            if (!candidate.evaluatorCode().equals(plan.evaluatorCode())
                || !candidate.evaluatorVersionId().equals(
                    plan.evaluatorVersionId()
                )
                || candidate.evaluatorVersionNumber()
                    != plan.evaluatorVersionNumber()
                || !candidate.contentDigest().equals(plan.contentDigest())
                || !candidate.promptDigest().equals(plan.promptDigest())
                || !candidate.policyVersionId().equals(
                    plan.policyVersionId()
                )) {
                return false;
            }
        }
        return true;
    }

    private static boolean participantPrerequisitesMatch(
        ParticipantReadiness value
    ) {
        return value.activeHumanMembers() >= 5
            && value.annotators() >= 2
            && value.adjudicators() >= 1
            && value.qaLeads() >= 1
            && value.goldenCurators() >= 1
            && value.distinctWorkflowTeamAvailable()
            && value.independentCuratorAvailable();
    }

    private Mono<Void> lockCommand(CreateDraft command) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(hashtextextended(
                    'push-quality-golden-draft:' || :projectId::TEXT || ':'
                    || :actorId || ':' || :idempotencyKeyHash,
                    758
                ))
                """)
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .fetch().rowsUpdated().then();
    }

    private Mono<DraftProgram> findDraft(CreateDraft command) {
        return database.sql("""
                SELECT program.id, program.project_id,
                       program.profile_publication_id, program.status,
                       count(plan.id)::INTEGER AS evaluator_plan_count,
                       program.active_catalog_digest,
                       program.execution_plan_digest,
                       program.request_fingerprint,
                       program.aggregate_revision, program.created_at
                  FROM push_quality_golden_programs program
             LEFT JOIN push_quality_golden_evaluator_plans plan
                    ON plan.program_id = program.id
                   AND plan.project_id = program.project_id
                 WHERE program.project_id = :projectId
                   AND program.created_by = :actorId
                   AND program.idempotency_key_hash = :idempotencyKeyHash
              GROUP BY program.id
                """)
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .map((row, ignored) -> new DraftProgram(
                required(row, "id", UUID.class),
                required(row, "project_id", UUID.class),
                required(row, "profile_publication_id", UUID.class),
                required(row, "status", String.class),
                number(row, "evaluator_plan_count"),
                required(row, "active_catalog_digest", String.class),
                required(row, "execution_plan_digest", String.class),
                required(row, "request_fingerprint", String.class),
                required(row, "aggregate_revision", Long.class),
                instant(row, "created_at"), false
            )).one();
    }

    private Mono<DraftProgram> insertDraft(CreateDraft command) {
        return insertProgram(command)
            .flatMap(inserted -> inserted == 1L ? Mono.empty()
                : Mono.error(new PushQualityFailure(
                    CONFLICT, "GOLDEN_DRAFT_INSERT_CONFLICT"
                )))
            .thenMany(Flux.fromIterable(command.evaluatorPlans())
                .concatMap(plan -> insertPlan(command, plan)))
            .reduce(0L, Long::sum)
            .flatMap(inserted -> inserted == command.evaluatorPlans().size()
                ? insertEvent(command)
                : Mono.error(new IllegalStateException(
                    "Golden DRAFT evaluator plan snapshot is incomplete"
                )))
            .then(findDraft(command));
    }

    private Mono<Long> insertProgram(CreateDraft command) {
        DraftEvaluatorPlan first = command.evaluatorPlans().getFirst();
        ProfilePublication profile = command.profile();
        return database.sql("""
                INSERT INTO push_quality_golden_programs (
                    id, project_id, profile_publication_id, profile_id,
                    profile_version, execution_plan_digest,
                    active_catalog_digest, expected_evaluator_count, status,
                    initial_target_per_evaluator, target_increment,
                    maximum_target_per_evaluator, minimum_oracle_positive,
                    minimum_oracle_negative, minimum_slice_size,
                    minimum_agreement_alpha,
                    maximum_agreement_ci_half_width,
                    idempotency_key_hash, request_fingerprint,
                    aggregate_revision, created_by, created_at,
                    updated_by, updated_at
                ) VALUES (
                    :id, :projectId, :publicationId, :profileId,
                    :profileVersion, :executionPlanDigest,
                    :activeCatalogDigest, :expectedEvaluatorCount, 'DRAFT',
                    :initialTarget, :targetIncrement, :maximumTarget,
                    :minimumOraclePositive, :minimumOracleNegative,
                    :minimumSliceSize, :minimumAgreementAlpha,
                    :maximumAgreementCiHalfWidth,
                    :idempotencyKeyHash, :requestFingerprint,
                    1, :actorId, :occurredAt, :actorId, :occurredAt
                )
                """)
            .bind("id", command.id())
            .bind("projectId", command.projectId())
            .bind("publicationId", profile.id())
            .bind("profileId", profile.profileId())
            .bind("profileVersion", profile.profileVersion())
            .bind("executionPlanDigest", profile.executionPlanDigest())
            .bind("activeCatalogDigest", command.activeCatalogDigest())
            .bind("expectedEvaluatorCount", command.evaluatorPlans().size())
            .bind("initialTarget", first.initialTarget())
            .bind("targetIncrement", command.targetIncrement())
            .bind("maximumTarget", first.maximumTarget())
            .bind("minimumOraclePositive", command.minimumOraclePositive())
            .bind("minimumOracleNegative", command.minimumOracleNegative())
            .bind("minimumSliceSize", command.minimumSliceSize())
            .bind("minimumAgreementAlpha",
                BigDecimal.valueOf(command.minimumAgreementAlpha()))
            .bind("maximumAgreementCiHalfWidth",
                BigDecimal.valueOf(command.maximumAgreementCiHalfWidth()))
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("actorId", command.actorId())
            .bind("occurredAt", at(command.occurredAt()))
            .fetch().rowsUpdated();
    }

    private Mono<Long> insertPlan(
        CreateDraft command,
        DraftEvaluatorPlan plan
    ) {
        return database.sql("""
                WITH binding(value) AS (
                    SELECT CAST(:profileBinding AS JSONB)
                )
                INSERT INTO push_quality_golden_evaluator_plans (
                    id, program_id, project_id, evaluator_code,
                    evaluator_version_id, evaluator_version_number,
                    content_digest, prompt_digest, profile_binding_snapshot,
                    profile_binding_hash, system_risk_mode, policy_version_id,
                    status, initial_target, required_target, maximum_target,
                    aggregate_revision, created_by, created_at,
                    updated_by, updated_at
                )
                SELECT :id, :programId, :projectId, :evaluatorCode,
                       :evaluatorVersionId, :evaluatorVersionNumber,
                       :contentDigest, :promptDigest, binding.value,
                       encode(digest(convert_to(
                           binding.value::TEXT, 'UTF8'
                       ), 'sha256'), 'hex'),
                       :systemRiskMode, :policyVersionId, 'PLANNED',
                       :initialTarget, :requiredTarget, :maximumTarget,
                       1, :actorId, :occurredAt, :actorId, :occurredAt
                  FROM binding
                """)
            .bind("profileBinding", json.write(
                plan.profileBindingSnapshot(), "profileBindingSnapshot"
            ))
            .bind("id", plan.id())
            .bind("programId", command.id())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", plan.evaluatorCode())
            .bind("evaluatorVersionId", plan.evaluatorVersionId())
            .bind("evaluatorVersionNumber", plan.evaluatorVersionNumber())
            .bind("contentDigest", plan.contentDigest())
            .bind("promptDigest", plan.promptDigest())
            .bind("systemRiskMode", plan.systemRiskMode())
            .bind("policyVersionId", plan.policyVersionId())
            .bind("initialTarget", plan.initialTarget())
            .bind("requiredTarget", plan.requiredTarget())
            .bind("maximumTarget", plan.maximumTarget())
            .bind("actorId", command.actorId())
            .bind("occurredAt", at(command.occurredAt()))
            .fetch().rowsUpdated();
    }

    private Mono<Long> insertEvent(CreateDraft command) {
        return database.sql("""
                WITH snapshot(value) AS (
                    SELECT jsonb_build_object(
                        'schemaVersion',
                            'push-quality-golden-program-event-v1',
                        'eventType', 'PROGRAM_DRAFT_CREATED',
                        'programId', :programId::TEXT,
                        'projectId', :projectId::TEXT,
                        'profilePublicationId', :publicationId::TEXT,
                        'profileVersion', :profileVersion,
                        'executionPlanDigest', :executionPlanDigest,
                        'activeCatalogDigest', :activeCatalogDigest,
                        'evaluatorPlanCount', :evaluatorPlanCount,
                        'requestFingerprint', :requestFingerprint
                    )
                )
                INSERT INTO push_quality_golden_program_events (
                    id, program_id, project_id, aggregate_revision,
                    event_type, from_status, to_status,
                    event_snapshot, event_hash, actor_id,
                    correlation_id, occurred_at
                )
                SELECT :eventId, :programId, :projectId, 1,
                       'PROGRAM_DRAFT_CREATED', NULL, 'DRAFT',
                       snapshot.value,
                       encode(digest(convert_to(
                           snapshot.value::TEXT, 'UTF8'
                       ), 'sha256'), 'hex'),
                       :actorId, :correlationId, :occurredAt
                  FROM snapshot
                """)
            .bind("eventId", command.eventId())
            .bind("programId", command.id())
            .bind("projectId", command.projectId())
            .bind("publicationId", command.profile().id())
            .bind("profileVersion", command.profile().profileVersion())
            .bind("executionPlanDigest",
                command.profile().executionPlanDigest())
            .bind("activeCatalogDigest", command.activeCatalogDigest())
            .bind("evaluatorPlanCount", command.evaluatorPlans().size())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("actorId", command.actorId())
            .bind("correlationId", command.correlationId())
            .bind("occurredAt", at(command.occurredAt()))
            .fetch().rowsUpdated();
    }

    private static OffsetDateTime at(Instant value) {
        return OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private JsonNode nullableJson(Object value, String field) {
        return value == null ? null : json.read(value, field);
    }

    private static int number(Row row, String column) {
        Number value = row.get(column, Number.class);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value.intValue();
    }

    private static Integer nullableNumber(Row row, String column) {
        Number value = row.get(column, Number.class);
        return value == null ? null : value.intValue();
    }

    private static Instant instant(Row row, String column) {
        Instant value = instantNullable(row, column);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }

    private static Instant instantNullable(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        T value = row.get(column, type);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }
}
