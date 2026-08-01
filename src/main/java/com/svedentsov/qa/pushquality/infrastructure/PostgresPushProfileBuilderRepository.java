package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushProfileBuilderPort;
import com.svedentsov.qa.pushquality.application.PushProfilePageWindow;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.AbandonDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.CreateDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.DraftStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.FamilyStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfileFamilySummary;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.PublishedProfileBase;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.UpdateDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ValidateDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ValidationIssue;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ValidationState;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.FORM_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.PROFILE_SCHEMA_VERSION;

/** PostgreSQL adapter for the typed profile builder draft lifecycle. */
@Repository
public class PostgresPushProfileBuilderRepository
        implements PushProfileBuilderPort {

    private static final TypeReference<List<ValidationIssue>> ISSUE_LIST =
            new TypeReference<>() {
            };

    private static final String DRAFT_COLUMNS = """
            draft.id,
            draft.project_id,
            draft.profile_family_id,
            draft.base_profile_id,
            draft.status,
            draft.revision,
            draft.form_json,
            draft.validation_state,
            draft.validation_issues_json,
            draft.config_fingerprint,
            draft.created_by,
            draft.created_at,
            draft.updated_by,
            draft.updated_at
            """;

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;
    private final TransactionalOperator transactions;

    public PostgresPushProfileBuilderRepository(
            DatabaseClient database,
            ObjectMapper objectMapper,
            ReactiveTransactionManager transactionManager
    ) {
        this.database = database;
        this.objectMapper = objectMapper;
        this.transactions = TransactionalOperator.create(transactionManager);
    }

    @Override
    public Flux<ProfileFamilySummary> listFamilies(
            UUID projectId,
            PushProfilePageWindow page
    ) {
        return database.sql("""
                        SELECT family.id AS family_id,
                               family.display_name AS family_name,
                               family.description AS family_description,
                               CASE
                                   WHEN latest_draft.id IS NOT NULL THEN 'DRAFT'
                                   WHEN published.profile_id IS NOT NULL THEN 'PUBLISHED'
                                   ELSE 'ATTENTION'
                               END AS family_status,
                               published.version AS published_version,
                               published.profile_id AS published_profile_id,
                               latest_draft.id AS draft_id,
                               latest_draft.revision AS draft_revision,
                               defaults.profile_id IS NOT NULL AS is_default,
                               CASE
                                   WHEN latest_draft.validation_state = 'INVALID'
                                       THEN 'В черновике есть ошибки'
                                   WHEN latest_draft.validation_state = 'VALID'
                                       THEN 'Черновик прошёл проверку'
                                   WHEN latest_draft.id IS NOT NULL
                                       THEN 'Черновик нужно проверить'
                                   WHEN published.profile_id IS NOT NULL
                                       THEN 'Опубликованная версия доступна'
                                   ELSE 'Нет активной версии'
                               END AS calibration_label,
                               COALESCE(
                                   latest_draft.updated_at,
                                   family.updated_at
                               ) AS effective_updated_at,
                               COALESCE(
                                   latest_draft.updated_by,
                                   family.updated_by
                               ) AS effective_updated_by,
                               COALESCE(usage.audit_count, 0) AS audit_count
                          FROM push_evaluation_profile_families family
                          LEFT JOIN LATERAL (
                              SELECT candidate.id,
                                     candidate.revision,
                                     candidate.validation_state,
                                     candidate.updated_at,
                                     candidate.updated_by
                                FROM push_evaluation_profile_drafts candidate
                               WHERE candidate.project_id = family.project_id
                                 AND candidate.profile_family_id = family.id
                                 AND candidate.status = 'DRAFT'
                               ORDER BY candidate.updated_at DESC, candidate.id
                               LIMIT 1
                          ) latest_draft ON TRUE
                          LEFT JOIN LATERAL (
                              SELECT binding.profile_id,
                                     profile.version
                                FROM push_evaluation_profile_version_bindings binding
                                JOIN push_evaluation_profiles profile
                                  ON profile.id = binding.profile_id
                                 AND profile.project_id = binding.project_id
                               WHERE binding.project_id = family.project_id
                                 AND binding.profile_family_id = family.id
                                 AND binding.availability_status = 'PUBLISHED'
                               ORDER BY profile.version DESC, binding.published_at DESC
                               LIMIT 1
                          ) published ON TRUE
                          LEFT JOIN push_evaluation_profile_defaults defaults
                            ON defaults.project_id = family.project_id
                           AND defaults.profile_family_id = family.id
                           AND defaults.profile_id = published.profile_id
                          LEFT JOIN LATERAL (
                              SELECT count(*)::BIGINT AS audit_count
                                FROM push_evaluation_runs run
                                JOIN push_evaluation_profile_version_bindings binding
                                  ON binding.profile_id = run.profile_id
                                 AND binding.project_id = run.project_id
                               WHERE run.project_id = family.project_id
                                 AND binding.profile_family_id = family.id
                          ) usage ON TRUE
                         WHERE family.project_id = :projectId
                         ORDER BY defaults.profile_id IS NOT NULL DESC,
                                  effective_updated_at DESC,
                                  family.id
                         LIMIT :limit
                        OFFSET :offset
                        """)
                .bind("projectId", projectId)
                .bind("limit", page.limit())
                .bind("offset", page.offset())
                .map((row, metadata) -> family(row))
                .all();
    }

    @Override
    public Mono<Boolean> familyExists(UUID projectId, UUID profileFamilyId) {
        return database.sql("""
                        SELECT EXISTS (
                            SELECT 1
                              FROM push_evaluation_profile_families family
                             WHERE family.project_id = :projectId
                               AND family.id = :profileFamilyId
                        ) AS family_exists
                        """)
                .bind("projectId", projectId)
                .bind("profileFamilyId", profileFamilyId)
                .map((row, metadata) -> Boolean.TRUE.equals(
                        row.get("family_exists", Boolean.class)
                ))
                .one()
                .defaultIfEmpty(false);
    }

    @Override
    public Mono<ProfileDraft> createDraft(CreateDraftCommand command) {
        Mono<ProfileDraft> write = insertFamily(command)
                .then(insertDraft(command))
                .flatMap(draft -> insertEvent(
                        draft,
                        "DRAFT_CREATED",
                        "CREATED_FROM_PRESET",
                        null,
                        null,
                        command.idempotencyKeyHash(),
                        command.actorId(),
                        command.occurredAt()
                ).thenReturn(draft));
        return transactions.transactional(write)
                .onErrorResume(
                        DuplicateKeyException.class,
                        error -> findByIdempotency(
                                command.projectId(),
                                command.idempotencyKeyHash()
                        ).switchIfEmpty(Mono.error(error))
                );
    }

    @Override
    public Mono<PublishedProfileBase> findPublishedBase(
            UUID projectId,
            UUID profileId
    ) {
        return database.sql("""
                        SELECT binding.profile_family_id,
                               profile.id AS profile_id,
                               jsonb_build_object(
                                   'schemaVersion', :formSchemaVersion,
                                   'name', profile.name,
                                   'description', COALESCE((
                                       SELECT published_draft.form_json
                                                  ->> 'description'
                                         FROM push_evaluation_profile_events
                                                  publish_event
                                         JOIN push_evaluation_profile_drafts
                                                  published_draft
                                           ON published_draft.project_id =
                                                  publish_event.project_id
                                          AND published_draft.id =
                                                  publish_event.draft_id
                                        WHERE publish_event.project_id =
                                                  binding.project_id
                                          AND publish_event.profile_family_id =
                                                  family.id
                                          AND publish_event.profile_id =
                                                  profile.id
                                          AND publish_event.event_type =
                                                  'PROFILE_PUBLISHED'
                                        ORDER BY publish_event.occurred_at DESC,
                                                 publish_event.id
                                        LIMIT 1
                                   ), ''),
                                   'presetCode',
                                       profile.platform_profile ->> 'presetCode',
                                   'scope',
                                       profile.platform_profile -> 'scope',
                                   'allowances',
                                       profile.brand_policy -> 'allowances',
                                   'checkStrictness',
                                       profile.rules_json -> 'checkStrictness',
                                   'decision', profile.thresholds_json
                               ) AS form_json
                          FROM push_evaluation_profile_version_bindings binding
                          JOIN push_evaluation_profiles profile
                            ON profile.project_id = binding.project_id
                           AND profile.id = binding.profile_id
                          JOIN push_evaluation_profile_families family
                            ON family.project_id = binding.project_id
                           AND family.id = binding.profile_family_id
                         WHERE binding.project_id = :projectId
                           AND binding.profile_id = :profileId
                           AND binding.profile_schema_version = :schemaVersion
                           AND profile.profile_schema_version = :schemaVersion
                        """)
                .bind("formSchemaVersion", FORM_SCHEMA_VERSION)
                .bind("schemaVersion", PROFILE_SCHEMA_VERSION)
                .bind("projectId", projectId)
                .bind("profileId", profileId)
                .map((row, metadata) -> new PublishedProfileBase(
                        requiredUuid(row, "profile_family_id"),
                        requiredUuid(row, "profile_id"),
                        readJson(row.get("form_json"), ProfileForm.class)
                ))
                .one();
    }

    @Override
    public Mono<ProfileDraft> cloneDraft(CreateDraftCommand command) {
        Mono<ProfileDraft> write = insertDraft(command)
                .flatMap(draft -> copyPublishedPromptBindings(command)
                        .then(updateFamily(draft))
                        .then(insertCloneEvent(draft, command))
                        .thenReturn(draft));
        return transactions.transactional(write)
                .onErrorResume(
                        DuplicateKeyException.class,
                        error -> findByIdempotency(
                                command.projectId(),
                                command.idempotencyKeyHash()
                        ).switchIfEmpty(Mono.error(new PushQualityFailure(
                                FailureKind.CONFLICT,
                                "PROFILE_DRAFT_ALREADY_EXISTS"
                        )))
                );
    }

    @Override
    public Mono<ProfileDraft> findDraft(UUID projectId, UUID draftId) {
        return database.sql("""
                        SELECT %s
                          FROM push_evaluation_profile_drafts draft
                         WHERE draft.project_id = :projectId
                           AND draft.id = :draftId
                        """.formatted(DRAFT_COLUMNS))
                .bind("projectId", projectId)
                .bind("draftId", draftId)
                .map((row, metadata) -> draft(row))
                .one();
    }

    @Override
    public Mono<ProfileDraft> updateDraft(UpdateDraftCommand command) {
        Mono<ProfileDraft> write = findDraft(
                command.projectId(),
                command.draftId()
        )
                .filter(before -> before.status() == DraftStatus.DRAFT)
                .filter(before -> before.revision()
                        == command.expectedRevision())
                .flatMap(before -> executeDraftUpdate(command)
                        .flatMap(after -> updateFamily(after)
                                .then(insertEvent(
                                        after,
                                        "DRAFT_UPDATED",
                                        "FORM_UPDATED",
                                        before.configFingerprint(),
                                        null,
                                        null,
                                        command.actorId(),
                                        command.occurredAt()
                                ))
                                .thenReturn(after)));
        return transactions.transactional(write);
    }

    @Override
    public Mono<ProfileDraft> validateDraft(ValidateDraftCommand command) {
        Mono<ProfileDraft> write = findDraft(
                command.projectId(),
                command.draftId()
        )
                .filter(before -> before.status() == DraftStatus.DRAFT)
                .filter(before -> before.revision()
                        == command.expectedRevision())
                .flatMap(before -> executeValidation(command)
                        .flatMap(after -> insertEvent(
                                after,
                                "DRAFT_VALIDATED",
                                command.validationState()
                                        == ValidationState.VALID
                                        ? "VALIDATION_PASSED"
                                        : "VALIDATION_FAILED",
                                before.configFingerprint(),
                                after.configFingerprint(),
                                command.requestFingerprint(),
                                command.actorId(),
                                command.occurredAt()
                        ).thenReturn(after)));
        return transactions.transactional(write);
    }

    @Override
    public Mono<ProfileDraft> abandonDraft(AbandonDraftCommand command) {
        Mono<ProfileDraft> operation = findAbandonReplay(command)
                .switchIfEmpty(Mono.defer(() -> executeAbandon(command)));
        return transactions.transactional(operation)
                .onErrorResume(
                        DuplicateKeyException.class,
                        error -> findAbandonReplay(command)
                                .switchIfEmpty(Mono.error(error))
                );
    }

    private Mono<Void> copyPublishedPromptBindings(
            CreateDraftCommand command
    ) {
        return database.sql("""
                        INSERT INTO push_evaluation_profile_draft_task_bindings (
                            project_id, draft_id, task_type,
                            task_profile_version_id, binding_revision,
                            updated_by, updated_at
                        )
                        SELECT published.project_id,
                               :draftId,
                               published.task_type,
                               published.task_profile_version_id,
                               1,
                               :actorId,
                               :occurredAt
                          FROM push_evaluation_profile_version_task_bindings
                               published
                         WHERE published.project_id = :projectId
                           AND published.profile_id = :baseProfileId
                           AND published.source_type = 'DRAFT_VERSION'
                        """)
                .bind("draftId", command.draftId())
                .bind("actorId", command.actorId())
                .bind("occurredAt", timestamp(command.occurredAt()))
                .bind("projectId", command.projectId())
                .bind("baseProfileId", command.baseProfileId())
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Void> insertCloneEvent(
            ProfileDraft draft,
            CreateDraftCommand command
    ) {
        return database.sql("""
                        INSERT INTO push_evaluation_profile_events (
                            id, project_id, profile_family_id, draft_id,
                            profile_id, event_type, reason_code, actor_id,
                            old_config_fingerprint, new_config_fingerprint,
                            old_prompt_digest, new_prompt_digest,
                            request_fingerprint, metadata_json, occurred_at
                        ) VALUES (
                            :id, :projectId, :familyId, :draftId,
                            :baseProfileId, 'DRAFT_CREATED',
                            'CLONED_FROM_PROFILE', :actorId,
                            NULL, NULL, NULL, NULL,
                            :requestFingerprint, :metadataJson, :occurredAt
                        )
                        """)
                .bind("id", UUID.randomUUID())
                .bind("projectId", draft.projectId())
                .bind("familyId", draft.profileFamilyId())
                .bind("draftId", draft.id())
                .bind("baseProfileId", command.baseProfileId())
                .bind("actorId", command.actorId())
                .bind("requestFingerprint", command.idempotencyKeyHash())
                .bind("metadataJson", json(Map.of(
                        "sourceProfileId",
                        command.baseProfileId().toString()
                )))
                .bind("occurredAt", timestamp(command.occurredAt()))
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<ProfileDraft> findAbandonReplay(
            AbandonDraftCommand command
    ) {
        return database.sql("""
                        SELECT request_fingerprint, draft_id
                          FROM push_evaluation_profile_commands
                         WHERE project_id = :projectId
                           AND operation = 'ABANDON_DRAFT'
                           AND idempotency_key_hash = :idempotencyKeyHash
                        """)
                .bind("projectId", command.projectId())
                .bind("idempotencyKeyHash", command.idempotencyKeyHash())
                .map((row, metadata) -> new AbandonReplay(
                        requiredText(row, "request_fingerprint"),
                        requiredUuid(row, "draft_id")
                ))
                .one()
                .flatMap(replay -> {
                    if (!replay.requestFingerprint().equals(
                            command.requestFingerprint()
                    ) || !replay.draftId().equals(command.draftId())) {
                        return Mono.error(new PushQualityFailure(
                                FailureKind.CONFLICT,
                                "IDEMPOTENCY_KEY_REUSED"
                        ));
                    }
                    return findDraft(command.projectId(), replay.draftId());
                });
    }

    private Mono<ProfileDraft> executeAbandon(
            AbandonDraftCommand command
    ) {
        return findDraft(command.projectId(), command.draftId())
                .filter(before -> before.status() == DraftStatus.DRAFT)
                .filter(before -> before.revision()
                        == command.expectedRevision())
                .flatMap(before -> updateAbandonedDraft(command)
                        .flatMap(after -> updateFamily(after)
                                .then(insertEvent(
                                        after,
                                        "DRAFT_ABANDONED",
                                        "USER_ABANDONED",
                                        before.configFingerprint(),
                                        before.configFingerprint(),
                                        command.requestFingerprint(),
                                        command.actorId(),
                                        command.occurredAt()
                                ))
                                .then(insertAbandonCommand(after, command))
                                .thenReturn(after)));
    }

    private Mono<ProfileDraft> updateAbandonedDraft(
            AbandonDraftCommand command
    ) {
        return database.sql("""
                        UPDATE push_evaluation_profile_drafts draft
                           SET status = 'ABANDONED',
                               revision = revision + 1,
                               updated_by = :actorId,
                               updated_at = :occurredAt
                         WHERE draft.project_id = :projectId
                           AND draft.id = :draftId
                           AND draft.status = 'DRAFT'
                           AND draft.revision = :expectedRevision
                        RETURNING %s
                        """.formatted(DRAFT_COLUMNS.replace("draft.", "")))
                .bind("actorId", command.actorId())
                .bind("occurredAt", timestamp(command.occurredAt()))
                .bind("projectId", command.projectId())
                .bind("draftId", command.draftId())
                .bind("expectedRevision", command.expectedRevision())
                .map((row, metadata) -> draft(row))
                .one();
    }

    private Mono<Void> insertAbandonCommand(
            ProfileDraft draft,
            AbandonDraftCommand command
    ) {
        return database.sql("""
                        INSERT INTO push_evaluation_profile_commands (
                            id, project_id, operation,
                            idempotency_key_hash, request_fingerprint,
                            profile_family_id, draft_id,
                            profile_id, profile_version,
                            actor_id, completed_at
                        ) VALUES (
                            :id, :projectId, 'ABANDON_DRAFT',
                            :idempotencyKeyHash, :requestFingerprint,
                            :familyId, :draftId,
                            NULL, NULL, :actorId, :completedAt
                        )
                        """)
                .bind("id", UUID.randomUUID())
                .bind("projectId", command.projectId())
                .bind("idempotencyKeyHash", command.idempotencyKeyHash())
                .bind("requestFingerprint", command.requestFingerprint())
                .bind("familyId", draft.profileFamilyId())
                .bind("draftId", draft.id())
                .bind("actorId", command.actorId())
                .bind("completedAt", timestamp(command.occurredAt()))
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Void> insertFamily(CreateDraftCommand command) {
        return database.sql("""
                        INSERT INTO push_evaluation_profile_families (
                            id, project_id, stable_key, display_name,
                            description, created_by, created_at,
                            updated_by, updated_at
                        ) VALUES (
                            :id, :projectId, :stableKey, :displayName,
                            :description, :actorId, :occurredAt,
                            :actorId, :occurredAt
                        )
                        """)
                .bind("id", command.profileFamilyId())
                .bind("projectId", command.projectId())
                .bind("stableKey", command.familyStableKey())
                .bind("displayName", command.form().name())
                .bind("description", command.form().description())
                .bind("actorId", command.actorId())
                .bind("occurredAt", timestamp(command.occurredAt()))
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<ProfileDraft> insertDraft(CreateDraftCommand command) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                        INSERT INTO push_evaluation_profile_drafts (
                            id, project_id, profile_family_id, base_profile_id,
                            status, preset_code, form_schema_version, form_json,
                            revision, validation_state, validation_issues_json,
                            config_fingerprint, idempotency_key_hash,
                            created_by, created_at, updated_by, updated_at
                        ) VALUES (
                            :id, :projectId, :familyId, :baseProfileId,
                            'DRAFT', :presetCode, :formSchemaVersion, :formJson,
                            1, 'DIRTY', '[]'::jsonb,
                            NULL, :idempotencyKeyHash,
                            :actorId, :occurredAt, :actorId, :occurredAt
                        )
                        RETURNING %s
                        """.formatted(DRAFT_COLUMNS.replace("draft.", "")))
                .bind("id", command.draftId())
                .bind("projectId", command.projectId())
                .bind("familyId", command.profileFamilyId())
                .bind("presetCode", command.form().presetCode().name())
                .bind("formSchemaVersion", command.form().schemaVersion())
                .bind("formJson", json(command.form()))
                .bind("idempotencyKeyHash", command.idempotencyKeyHash())
                .bind("actorId", command.actorId())
                .bind("occurredAt", timestamp(command.occurredAt()));
        statement = bindNullable(
                statement,
                "baseProfileId",
                command.baseProfileId(),
                UUID.class
        );
        return statement.map((row, metadata) -> draft(row)).one();
    }

    private Mono<ProfileDraft> executeDraftUpdate(
            UpdateDraftCommand command
    ) {
        return database.sql("""
                        UPDATE push_evaluation_profile_drafts draft
                           SET preset_code = :presetCode,
                               form_json = :formJson,
                               revision = revision + 1,
                               validation_state = 'DIRTY',
                               validation_issues_json = '[]'::jsonb,
                               config_fingerprint = NULL,
                               updated_by = :actorId,
                               updated_at = :occurredAt
                         WHERE draft.project_id = :projectId
                           AND draft.id = :draftId
                           AND draft.status = 'DRAFT'
                           AND draft.revision = :expectedRevision
                        RETURNING %s
                        """.formatted(DRAFT_COLUMNS.replace("draft.", "")))
                .bind("presetCode", command.form().presetCode().name())
                .bind("formJson", json(command.form()))
                .bind("actorId", command.actorId())
                .bind("occurredAt", timestamp(command.occurredAt()))
                .bind("projectId", command.projectId())
                .bind("draftId", command.draftId())
                .bind("expectedRevision", command.expectedRevision())
                .map((row, metadata) -> draft(row))
                .one();
    }

    private Mono<ProfileDraft> executeValidation(
            ValidateDraftCommand command
    ) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                        UPDATE push_evaluation_profile_drafts draft
                           SET revision = revision + 1,
                               validation_state = :validationState,
                               validation_issues_json = :issuesJson,
                               config_fingerprint = :configFingerprint,
                               updated_by = :actorId,
                               updated_at = :occurredAt
                         WHERE draft.project_id = :projectId
                           AND draft.id = :draftId
                           AND draft.status = 'DRAFT'
                           AND draft.revision = :expectedRevision
                        RETURNING %s
                        """.formatted(DRAFT_COLUMNS.replace("draft.", "")))
                .bind("validationState", command.validationState().name())
                .bind("issuesJson", json(command.issues()))
                .bind("actorId", command.actorId())
                .bind("occurredAt", timestamp(command.occurredAt()))
                .bind("projectId", command.projectId())
                .bind("draftId", command.draftId())
                .bind("expectedRevision", command.expectedRevision());
        statement = bindNullable(
                statement,
                "configFingerprint",
                command.configFingerprint(),
                String.class
        );
        return statement.map((row, metadata) -> draft(row)).one();
    }

    private Mono<Void> updateFamily(ProfileDraft draft) {
        return database.sql("""
                        UPDATE push_evaluation_profile_families
                           SET display_name = :displayName,
                               description = :description,
                               updated_by = :updatedBy,
                               updated_at = :updatedAt
                         WHERE project_id = :projectId
                           AND id = :familyId
                        """)
                .bind("displayName", draft.form().name())
                .bind("description", draft.form().description())
                .bind("updatedBy", draft.updatedBy())
                .bind("updatedAt", timestamp(draft.updatedAt()))
                .bind("projectId", draft.projectId())
                .bind("familyId", draft.profileFamilyId())
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Void> insertEvent(
            ProfileDraft draft,
            String eventType,
            String reasonCode,
            String oldFingerprint,
            String newFingerprint,
            String requestFingerprint,
            String actorId,
            Instant occurredAt
    ) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                        INSERT INTO push_evaluation_profile_events (
                            id, project_id, profile_family_id, draft_id,
                            profile_id, event_type, reason_code, actor_id,
                            old_config_fingerprint, new_config_fingerprint,
                            old_prompt_digest, new_prompt_digest,
                            request_fingerprint, metadata_json, occurred_at
                        ) VALUES (
                            :id, :projectId, :familyId, :draftId,
                            NULL, :eventType, :reasonCode, :actorId,
                            :oldFingerprint, :newFingerprint,
                            NULL, NULL, :requestFingerprint,
                            '{}'::jsonb, :occurredAt
                        )
                        """)
                .bind("id", UUID.randomUUID())
                .bind("projectId", draft.projectId())
                .bind("familyId", draft.profileFamilyId())
                .bind("draftId", draft.id())
                .bind("eventType", eventType)
                .bind("reasonCode", reasonCode)
                .bind("actorId", actorId)
                .bind("occurredAt", timestamp(occurredAt));
        statement = bindNullable(
                statement,
                "oldFingerprint",
                oldFingerprint,
                String.class
        );
        statement = bindNullable(
                statement,
                "newFingerprint",
                newFingerprint,
                String.class
        );
        statement = bindNullable(
                statement,
                "requestFingerprint",
                requestFingerprint,
                String.class
        );
        return statement.fetch().rowsUpdated().then();
    }

    private Mono<ProfileDraft> findByIdempotency(
            UUID projectId,
            String idempotencyKeyHash
    ) {
        return database.sql("""
                        SELECT %s
                          FROM push_evaluation_profile_drafts draft
                         WHERE draft.project_id = :projectId
                           AND draft.idempotency_key_hash = :keyHash
                        """.formatted(DRAFT_COLUMNS))
                .bind("projectId", projectId)
                .bind("keyHash", idempotencyKeyHash)
                .map((row, metadata) -> draft(row))
                .one();
    }

    private ProfileDraft draft(Row row) {
        return new ProfileDraft(
                requiredUuid(row, "id"),
                requiredUuid(row, "project_id"),
                requiredUuid(row, "profile_family_id"),
                row.get("base_profile_id", UUID.class),
                requiredEnum(row, "status", DraftStatus.class),
                requiredLong(row, "revision"),
                readJson(row.get("form_json"), ProfileForm.class),
                requiredEnum(
                        row,
                        "validation_state",
                        ValidationState.class
                ),
                readIssues(row.get("validation_issues_json")),
                row.get("config_fingerprint", String.class),
                requiredText(row, "created_by"),
                requiredInstant(row, "created_at"),
                requiredText(row, "updated_by"),
                requiredInstant(row, "updated_at")
        );
    }

    private static ProfileFamilySummary family(Row row) {
        return new ProfileFamilySummary(
                requiredUuid(row, "family_id"),
                requiredText(row, "family_name"),
                nullableText(row, "family_description"),
                requiredEnum(row, "family_status", FamilyStatus.class),
                nullableInt(row.get("published_version")),
                row.get("published_profile_id", UUID.class),
                row.get("draft_id", UUID.class),
                nullableLong(row.get("draft_revision")),
                requiredBoolean(row, "is_default"),
                requiredText(row, "calibration_label"),
                requiredInstant(row, "effective_updated_at"),
                requiredText(row, "effective_updated_by"),
                requiredLong(row, "audit_count")
        );
    }

    private Json json(Object value) {
        try {
            return Json.of(objectMapper.writeValueAsString(value));
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not serialize Push profile builder value",
                    error
            );
        }
    }

    private <T> T readJson(Object value, Class<T> type) {
        try {
            return objectMapper.readValue(jsonText(value), type);
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Stored Push profile builder form is invalid",
                    error
            );
        }
    }

    private List<ValidationIssue> readIssues(Object value) {
        try {
            return objectMapper.readValue(jsonText(value), ISSUE_LIST);
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Stored Push profile validation issues are invalid",
                    error
            );
        }
    }

    private static String jsonText(Object value) {
        return value instanceof Json postgres
                ? postgres.asString()
                : String.valueOf(value);
    }

    private static DatabaseClient.GenericExecuteSpec bindNullable(
            DatabaseClient.GenericExecuteSpec statement,
            String name,
            Object value,
            Class<?> type
    ) {
        return value == null
                ? statement.bindNull(name, type)
                : statement.bind(name, value);
    }

    private static UUID requiredUuid(Row row, String column) {
        UUID value = row.get(column, UUID.class);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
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
        return value == null ? null : value;
    }

    private static long requiredLong(Row row, String column) {
        Long value = nullableLong(row.get(column));
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }

    private static Long nullableLong(Object value) {
        return value instanceof Number number
                ? number.longValue()
                : null;
    }

    private static Integer nullableInt(Object value) {
        return value instanceof Number number
                ? number.intValue()
                : null;
    }

    private static boolean requiredBoolean(Row row, String column) {
        Boolean value = row.get(column, Boolean.class);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }

    private static Instant requiredInstant(Row row, String column) {
        Object value = row.get(column);
        if (value instanceof OffsetDateTime offset) {
            return offset.toInstant();
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        throw new IllegalStateException(column + " is required");
    }

    private static <T extends Enum<T>> T requiredEnum(
            Row row,
            String column,
            Class<T> type
    ) {
        String value = requiredText(row, column);
        return Enum.valueOf(type, value.toUpperCase(Locale.ROOT));
    }

    private static OffsetDateTime timestamp(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    private record AbandonReplay(
            String requestFingerprint,
            UUID draftId
    ) {
    }
}
