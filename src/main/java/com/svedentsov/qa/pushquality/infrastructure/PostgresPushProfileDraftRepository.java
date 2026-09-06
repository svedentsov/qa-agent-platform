package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushProfileDraftPort;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.*;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.FORM_SCHEMA_VERSION;

/**
 * PostgreSQL adapter for the configurable profile draft schema.
 */
@Repository
public class PostgresPushProfileDraftRepository
    implements PushProfileDraftPort {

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
    private static final String DRAFT_READ_COLUMNS = DRAFT_COLUMNS + """
        , base_profile.version AS base_profile_version
        """;
    private static final String DRAFT_READ_FROM = """
        FROM push_evaluation_profile_drafts draft
        JOIN push_evaluation_profile_families family
          ON family.project_id = draft.project_id
         AND family.id = draft.profile_family_id
        LEFT JOIN push_evaluation_profile_version_bindings base_binding
          ON base_binding.project_id = draft.project_id
         AND base_binding.profile_id = draft.base_profile_id
         AND base_binding.profile_family_id = draft.profile_family_id
        LEFT JOIN push_evaluation_profiles base_profile
          ON base_profile.project_id = base_binding.project_id
         AND base_profile.id = base_binding.profile_id
        """;

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;
    private final TransactionalOperator transactions;

    public PostgresPushProfileDraftRepository(
        DatabaseClient database,
        ObjectMapper objectMapper,
        ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.objectMapper = Objects.requireNonNull(
            objectMapper,
            "objectMapper"
        );
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(
                transactionManager,
                "transactionManager"
            )
        );
    }

    @Override
    public Mono<ProfileDraft> createDraft(
        CreateDraftCommand command
    ) {
        Mono<ProfileDraft> write = insertFamily(command)
            .then(insertDraft(command))
            .flatMap(draft -> insertEvent(
                draft,
                "DRAFT_CREATED",
                "RECOMMENDED_PRESET",
                null,
                null,
                command.idempotencyKeyHash(),
                Map.of("apiContract", "v1"),
                command.actorId(),
                command.occurredAt()
            ).thenReturn(draft));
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
    public Mono<ProfileDraft> createVersionDraft(
        CreateVersionDraftCommand command
    ) {
        Mono<ProfileDraft> operation = advisoryLock(
            command.idempotencyKeyHash()
        )
            .then(findVersionDraftReplay(command))
            .switchIfEmpty(Mono.defer(() -> insertVersionDraft(command)
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    FailureKind.NOT_FOUND,
                    "PROFILE_FAMILY_NOT_FOUND"
                )))
                .flatMap(draft -> insertEvent(
                    draft,
                    "DRAFT_CREATED",
                    "PROFILE_VERSION_DRAFT_CREATED",
                    null,
                    null,
                    command.requestFingerprint(),
                    Map.of(
                        "apiContract", "v1",
                        "idempotencyKeyHash",
                        command.idempotencyKeyHash(),
                        "baseProfileId",
                        command.baseProfileId().toString(),
                        "baseProfileVersion",
                        command.baseProfileVersion()
                    ),
                    command.actorId(),
                    command.occurredAt()
                )
                    .thenReturn(draft))));
        return transactions.transactional(operation)
            .onErrorResume(DuplicateKeyException.class, error ->
                findVersionDraftReplay(command)
                    .switchIfEmpty(Mono.error(
                        new PushQualityFailure(
                            FailureKind.CONFLICT,
                            "PROFILE_ACTIVE_DRAFT_EXISTS"
                        )
                    )));
    }

    @Override
    public Mono<ProfileDraft> reopenAbandonedDraft(
        ReopenAbandonedDraftCommand command
    ) {
        Mono<ProfileDraft> operation = advisoryLock(
            command.idempotencyKeyHash()
        )
            .then(findReopenReplay(command))
            .switchIfEmpty(Mono.defer(() -> executeReopen(command)));
        return transactions.transactional(operation)
            .onErrorResume(
                DuplicateKeyException.class,
                error -> findReopenReplay(command)
                    .switchIfEmpty(Mono.error(new PushQualityFailure(
                        FailureKind.CONFLICT,
                        "PROFILE_ACTIVE_DRAFT_EXISTS"
                    )))
            );
    }

    @Override
    public Mono<ProfileDraft> findDraft(
        UUID projectId,
        UUID draftId
    ) {
        return database.sql("""
                SELECT %s
                %s
                 WHERE draft.project_id = :projectId
                   AND draft.id = :draftId
                   AND draft.form_schema_version = :schemaVersion
                   AND family.removed_at IS NULL
                """.formatted(DRAFT_READ_COLUMNS, DRAFT_READ_FROM))
            .bind("projectId", projectId)
            .bind("draftId", draftId)
            .bind("schemaVersion", FORM_SCHEMA_VERSION)
            .map((row, metadata) -> draft(row))
            .one();
    }

    @Override
    public Mono<ProfileDraft> updateDraft(
        UpdateDraftCommand command
    ) {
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
                        "PROFILE_FORM_UPDATED",
                        before.configFingerprint(),
                        null,
                        null,
                        Map.of("apiContract", "v1"),
                        command.actorId(),
                        command.occurredAt()
                    ))
                    .thenReturn(after)));
        return transactions.transactional(write);
    }

    @Override
    public Mono<ProfileDraft> validateDraft(
        ValidateDraftCommand command
    ) {
        Mono<ProfileDraft> operation = advisoryLock(
            command.idempotencyKeyHash()
        )
            .then(findValidationReplay(command))
            .switchIfEmpty(Mono.defer(() -> executeValidation(command)));
        return transactions.transactional(operation);
    }

    @Override
    public Mono<ProfileDraft> abandonDraft(
        AbandonDraftCommand command
    ) {
        Mono<ProfileDraft> operation = advisoryLock(
            command.idempotencyKeyHash()
        )
            .then(findAbandonReplay(command))
            .switchIfEmpty(Mono.defer(() -> executeAbandon(command)));
        return transactions.transactional(operation)
            .onErrorResume(
                DuplicateKeyException.class,
                error -> findAbandonReplay(command)
                    .switchIfEmpty(Mono.error(error))
            );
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

    private Mono<ProfileDraft> insertDraft(
        CreateDraftCommand command
    ) {
        return database.sql("""
                INSERT INTO push_evaluation_profile_drafts (
                    id, project_id, profile_family_id,
                    base_profile_id, status, preset_code,
                    form_schema_version, form_json, revision,
                    validation_state, validation_issues_json,
                    config_fingerprint, idempotency_key_hash,
                    created_by, created_at, updated_by, updated_at
                ) VALUES (
                    :id, :projectId, :familyId,
                    NULL, 'DRAFT', :presetCode,
                    :schemaVersion, :formJson, 1,
                    'DIRTY', '[]'::jsonb,
                    NULL, :idempotencyKeyHash,
                    :actorId, :occurredAt, :actorId, :occurredAt
                )
                RETURNING %s
                """.formatted(
                DRAFT_COLUMNS.replace("draft.", "")
            ))
            .bind("id", command.draftId())
            .bind("projectId", command.projectId())
            .bind("familyId", command.profileFamilyId())
            .bind("presetCode", command.form().preset().name())
            .bind("schemaVersion", FORM_SCHEMA_VERSION)
            .bind("formJson", json(command.form()))
            .bind(
                "idempotencyKeyHash",
                command.idempotencyKeyHash()
            )
            .bind("actorId", command.actorId())
            .bind("occurredAt", timestamp(command.occurredAt()))
            .map((row, metadata) -> requiredUuid(row, "id"))
            .one()
            .flatMap(id -> findDraft(command.projectId(), id));
    }

    private Mono<ProfileDraft> insertVersionDraft(
        CreateVersionDraftCommand command
    ) {
        return database.sql("""
                INSERT INTO push_evaluation_profile_drafts (
                    id, project_id, profile_family_id,
                    base_profile_id, status, preset_code,
                    form_schema_version, form_json, revision,
                    validation_state, validation_issues_json,
                    config_fingerprint, idempotency_key_hash,
                    created_by, created_at, updated_by, updated_at
                ) SELECT
                    :id, :projectId, :familyId,
                    :baseProfileId, 'DRAFT', :presetCode,
                    :schemaVersion, :formJson, 1,
                    'DIRTY', '[]'::jsonb,
                    NULL, :idempotencyKeyHash,
                    :actorId, :occurredAt, :actorId, :occurredAt
                  FROM push_evaluation_profile_families family
                 WHERE family.project_id = :projectId
                   AND family.id = :familyId
                   AND family.removed_at IS NULL
                RETURNING %s
                """.formatted(
                DRAFT_COLUMNS.replace("draft.", "")
            ))
            .bind("id", command.draftId())
            .bind("projectId", command.projectId())
            .bind("familyId", command.profileFamilyId())
            .bind("baseProfileId", command.baseProfileId())
            .bind("presetCode", command.form().preset().name())
            .bind("schemaVersion", FORM_SCHEMA_VERSION)
            .bind("formJson", json(command.form()))
            .bind(
                "idempotencyKeyHash",
                command.idempotencyKeyHash()
            )
            .bind("actorId", command.actorId())
            .bind("occurredAt", timestamp(command.occurredAt()))
            .map((row, metadata) -> requiredUuid(row, "id"))
            .one()
            .flatMap(id -> findDraft(command.projectId(), id));
    }

    private Mono<ProfileDraft> executeReopen(
        ReopenAbandonedDraftCommand command
    ) {
        return findLatestAbandonedDraft(
                command.projectId(),
                command.profileFamilyId()
            )
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                FailureKind.NOT_FOUND,
                "PROFILE_ABANDONED_DRAFT_NOT_FOUND"
            )))
            .flatMap(source -> insertReopenedDraft(source, command)
                .flatMap(after -> insertEvent(
                    after,
                    "DRAFT_CREATED",
                    "PROFILE_ABANDONED_DRAFT_REOPENED",
                    source.draft().configFingerprint(),
                    null,
                    command.requestFingerprint(),
                    Map.of(
                        "apiContract",
                        "v1",
                        "idempotencyKeyHash",
                        command.idempotencyKeyHash(),
                        "sourceDraftId",
                        source.draft().id().toString()
                    ),
                    command.actorId(),
                    command.occurredAt()
                ).thenReturn(after)));
    }

    private Mono<ReopenSource> findLatestAbandonedDraft(
        UUID projectId,
        UUID profileFamilyId
    ) {
        return database.sql("""
                SELECT %s
                %s
                 WHERE draft.project_id = :projectId
                   AND draft.profile_family_id = :profileFamilyId
                   AND draft.status = 'ABANDONED'
                   AND draft.form_schema_version = :schemaVersion
                   AND family.removed_at IS NULL
                 ORDER BY draft.updated_at DESC, draft.id
                 LIMIT 1
                """.formatted(DRAFT_READ_COLUMNS, DRAFT_READ_FROM))
            .bind("projectId", projectId)
            .bind("profileFamilyId", profileFamilyId)
            .bind("schemaVersion", FORM_SCHEMA_VERSION)
            .map((row, metadata) -> {
                ProfileDraft draft = draft(row);
                return new ReopenSource(draft, draft.baseProfileId());
            })
            .one();
    }

    private Mono<ProfileDraft> insertReopenedDraft(
        ReopenSource source,
        ReopenAbandonedDraftCommand command
    ) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                INSERT INTO push_evaluation_profile_drafts (
                    id, project_id, profile_family_id,
                    base_profile_id, status, preset_code,
                    form_schema_version, form_json, revision,
                    validation_state, validation_issues_json,
                    config_fingerprint, idempotency_key_hash,
                    created_by, created_at, updated_by, updated_at
                ) VALUES (
                    :id, :projectId, :familyId,
                    :baseProfileId, 'DRAFT', :presetCode,
                    :schemaVersion, :formJson, 1,
                    'DIRTY', '[]'::jsonb,
                    NULL, :idempotencyKeyHash,
                    :actorId, :occurredAt, :actorId, :occurredAt
                )
                RETURNING %s
                """.formatted(
                DRAFT_COLUMNS.replace("draft.", "")
            ))
            .bind("id", command.draftId())
            .bind("projectId", command.projectId())
            .bind("familyId", command.profileFamilyId())
            .bind("presetCode", source.draft().form().preset().name())
            .bind("schemaVersion", FORM_SCHEMA_VERSION)
            .bind("formJson", json(source.draft().form().forNewDraft()))
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("actorId", command.actorId())
            .bind("occurredAt", timestamp(command.occurredAt()));
        statement = bindNullable(
            statement,
            "baseProfileId",
            source.baseProfileId(),
            UUID.class
        );
        return statement
            .map((row, metadata) -> requiredUuid(row, "id"))
            .one()
            .flatMap(id -> findDraft(command.projectId(), id));
    }

    private Mono<ProfileDraft> findVersionDraftReplay(
        CreateVersionDraftCommand command
    ) {
        return database.sql("""
                SELECT event.request_fingerprint, event.draft_id,
                       event.profile_family_id,
                       event.metadata_json ->> 'baseProfileId'
                           AS base_profile_id,
                       (event.metadata_json
                           ->> 'baseProfileVersion')::INTEGER
                           AS base_profile_version
                  FROM push_evaluation_profile_events event
                 WHERE event.project_id = :projectId
                   AND event.event_type = 'DRAFT_CREATED'
                   AND event.reason_code
                       = 'PROFILE_VERSION_DRAFT_CREATED'
                   AND event.metadata_json
                           ->> 'idempotencyKeyHash' = :keyHash
                 ORDER BY event.occurred_at, event.id
                 LIMIT 1
                """)
            .bind("projectId", command.projectId())
            .bind("keyHash", command.idempotencyKeyHash())
            .map((row, metadata) -> new VersionDraftReplay(
                requiredText(row, "request_fingerprint"),
                requiredUuid(row, "draft_id"),
                requiredUuid(row, "profile_family_id"),
                UUID.fromString(requiredText(
                    row,
                    "base_profile_id"
                )),
                requiredInt(row, "base_profile_version")
            ))
            .one()
            .flatMap(replay -> {
                if (!replay.requestFingerprint().equals(
                    command.requestFingerprint()
                ) || !replay.profileFamilyId().equals(
                    command.profileFamilyId()
                ) || !replay.baseProfileId().equals(
                    command.baseProfileId()
                ) || replay.baseProfileVersion()
                    != command.baseProfileVersion()) {
                    return Mono.error(new PushQualityFailure(
                        FailureKind.CONFLICT,
                        "IDEMPOTENCY_KEY_REUSED"
                    ));
                }
                return findDraft(command.projectId(), replay.draftId());
            });
    }

    private Mono<ProfileDraft> findReopenReplay(
        ReopenAbandonedDraftCommand command
    ) {
        return database.sql("""
                SELECT event.request_fingerprint,
                       event.draft_id,
                       event.profile_family_id
                  FROM push_evaluation_profile_events event
                 WHERE event.project_id = :projectId
                   AND event.event_type = 'DRAFT_CREATED'
                   AND event.reason_code
                       = 'PROFILE_ABANDONED_DRAFT_REOPENED'
                   AND event.metadata_json
                           ->> 'idempotencyKeyHash' = :keyHash
                 ORDER BY event.occurred_at, event.id
                 LIMIT 1
                """)
            .bind("projectId", command.projectId())
            .bind("keyHash", command.idempotencyKeyHash())
            .map((row, metadata) -> new ReopenReplay(
                requiredText(row, "request_fingerprint"),
                requiredUuid(row, "draft_id"),
                requiredUuid(row, "profile_family_id")
            ))
            .one()
            .flatMap(replay -> {
                if (!replay.requestFingerprint().equals(
                    command.requestFingerprint()
                ) || !replay.profileFamilyId().equals(
                    command.profileFamilyId()
                )) {
                    return Mono.error(new PushQualityFailure(
                        FailureKind.CONFLICT,
                        "IDEMPOTENCY_KEY_REUSED"
                    ));
                }
                return findDraft(command.projectId(), replay.draftId());
            });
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
                   AND draft.form_schema_version = :schemaVersion
                   AND draft.status = 'DRAFT'
                   AND draft.revision = :expectedRevision
                RETURNING %s
                """.formatted(
                DRAFT_COLUMNS.replace("draft.", "")
            ))
            .bind("presetCode", command.form().preset().name())
            .bind("formJson", json(command.form()))
            .bind("actorId", command.actorId())
            .bind("occurredAt", timestamp(command.occurredAt()))
            .bind("projectId", command.projectId())
            .bind("draftId", command.draftId())
            .bind("schemaVersion", FORM_SCHEMA_VERSION)
            .bind("expectedRevision", command.expectedRevision())
            .map((row, metadata) -> requiredUuid(row, "id"))
            .one()
            .flatMap(id -> findDraft(command.projectId(), id));
    }

    private Mono<ProfileDraft> executeValidation(
        ValidateDraftCommand command
    ) {
        return findDraft(command.projectId(), command.draftId())
            .filter(before -> before.status() == DraftStatus.DRAFT)
            .filter(before -> before.revision()
                == command.expectedRevision())
            .flatMap(before -> updateValidation(command)
                .flatMap(after -> insertEvent(
                    after,
                    "DRAFT_VALIDATED",
                    command.validationState()
                        == ValidationState.VALID
                        ? "PROFILE_VALIDATION_PASSED"
                        : "PROFILE_VALIDATION_FAILED",
                    before.configFingerprint(),
                    after.configFingerprint(),
                    command.requestFingerprint(),
                    Map.of(
                        "apiContract",
                        "v1",
                        "idempotencyKeyHash",
                        command.idempotencyKeyHash(),
                        "expectedRevision",
                        command.expectedRevision()
                    ),
                    command.actorId(),
                    command.occurredAt()
                ).thenReturn(after)));
    }

    private Mono<ProfileDraft> updateValidation(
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
                   AND draft.form_schema_version = :schemaVersion
                   AND draft.status = 'DRAFT'
                   AND draft.revision = :expectedRevision
                RETURNING %s
                """.formatted(
                DRAFT_COLUMNS.replace("draft.", "")
            ))
            .bind(
                "validationState",
                command.validationState().name()
            )
            .bind("issuesJson", json(command.issues()))
            .bind("actorId", command.actorId())
            .bind("occurredAt", timestamp(command.occurredAt()))
            .bind("projectId", command.projectId())
            .bind("draftId", command.draftId())
            .bind("schemaVersion", FORM_SCHEMA_VERSION)
            .bind("expectedRevision", command.expectedRevision());
        statement = bindNullable(
            statement,
            "configFingerprint",
            command.configFingerprint(),
            String.class
        );
        return statement
            .map((row, metadata) -> requiredUuid(row, "id"))
            .one()
            .flatMap(id -> findDraft(command.projectId(), id));
    }

    private Mono<ProfileDraft> findValidationReplay(
        ValidateDraftCommand command
    ) {
        return database.sql("""
                SELECT event.request_fingerprint,
                       event.draft_id,
                       (event.metadata_json ->> 'expectedRevision')
                           ::BIGINT AS expected_revision
                  FROM push_evaluation_profile_events event
                 WHERE event.project_id = :projectId
                   AND event.event_type = 'DRAFT_VALIDATED'
                   AND event.metadata_json ->> 'apiContract' = 'v1'
                   AND event.metadata_json
                           ->> 'idempotencyKeyHash' = :keyHash
                 ORDER BY event.occurred_at, event.id
                 LIMIT 1
                """)
            .bind("projectId", command.projectId())
            .bind("keyHash", command.idempotencyKeyHash())
            .map((row, metadata) -> new ValidationReplay(
                requiredText(row, "request_fingerprint"),
                requiredUuid(row, "draft_id"),
                requiredLong(row, "expected_revision")
            ))
            .one()
            .flatMap(replay -> {
                if (!replay.requestFingerprint().equals(
                    command.requestFingerprint()
                ) || !replay.draftId().equals(command.draftId())
                    || replay.expectedRevision()
                    != command.expectedRevision()) {
                    return Mono.error(new PushQualityFailure(
                        FailureKind.CONFLICT,
                        "IDEMPOTENCY_KEY_REUSED"
                    ));
                }
                return findDraft(command.projectId(), replay.draftId());
            });
    }

    private Mono<Void> advisoryLock(String idempotencyKeyHash) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(
                    hashtextextended(:idempotencyKeyHash, 0)
                )
                """)
            .bind("idempotencyKeyHash", idempotencyKeyHash)
            .fetch()
            .all()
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
                   AND idempotency_key_hash = :keyHash
                """)
            .bind("projectId", command.projectId())
            .bind("keyHash", command.idempotencyKeyHash())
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
                .flatMap(after -> insertEvent(
                    after,
                    "DRAFT_ABANDONED",
                    "PROFILE_USER_ABANDONED",
                    before.configFingerprint(),
                    before.configFingerprint(),
                    command.requestFingerprint(),
                    Map.of("apiContract", "v1"),
                    command.actorId(),
                    command.occurredAt()
                )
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
                   AND draft.form_schema_version = :schemaVersion
                   AND draft.status = 'DRAFT'
                   AND draft.revision = :expectedRevision
                RETURNING %s
                """.formatted(
                DRAFT_COLUMNS.replace("draft.", "")
            ))
            .bind("actorId", command.actorId())
            .bind("occurredAt", timestamp(command.occurredAt()))
            .bind("projectId", command.projectId())
            .bind("draftId", command.draftId())
            .bind("schemaVersion", FORM_SCHEMA_VERSION)
            .bind("expectedRevision", command.expectedRevision())
            .map((row, metadata) -> requiredUuid(row, "id"))
            .one()
            .flatMap(id -> findDraft(command.projectId(), id));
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
                    :keyHash, :requestFingerprint,
                    :familyId, :draftId,
                    NULL, NULL, :actorId, :completedAt
                )
                """)
            .bind("id", UUID.randomUUID())
            .bind("projectId", command.projectId())
            .bind("keyHash", command.idempotencyKeyHash())
            .bind(
                "requestFingerprint",
                command.requestFingerprint()
            )
            .bind("familyId", draft.profileFamilyId())
            .bind("draftId", draft.id())
            .bind("actorId", command.actorId())
            .bind("completedAt", timestamp(command.occurredAt()))
            .fetch()
            .rowsUpdated()
            .then();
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
        Map<String, ?> metadata,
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
                    NULL, NULL,
                    :requestFingerprint, :metadataJson, :occurredAt
                )
                """)
            .bind("id", UUID.randomUUID())
            .bind("projectId", draft.projectId())
            .bind("familyId", draft.profileFamilyId())
            .bind("draftId", draft.id())
            .bind("eventType", eventType)
            .bind("reasonCode", reasonCode)
            .bind("actorId", actorId)
            .bind("metadataJson", json(metadata))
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
                %s
                 WHERE draft.project_id = :projectId
                   AND family.removed_at IS NULL
                   AND draft.idempotency_key_hash = :keyHash
                   AND draft.form_schema_version = :schemaVersion
                """.formatted(DRAFT_READ_COLUMNS, DRAFT_READ_FROM))
            .bind("projectId", projectId)
            .bind("keyHash", idempotencyKeyHash)
            .bind("schemaVersion", FORM_SCHEMA_VERSION)
            .map((row, metadata) -> draft(row))
            .one();
    }

    private ProfileDraft draft(Row row) {
        return new ProfileDraft(
            requiredUuid(row, "id"),
            requiredUuid(row, "project_id"),
            requiredUuid(row, "profile_family_id"),
            row.get("base_profile_id", UUID.class),
            row.get("base_profile_version", Integer.class),
            requiredEnum(row, "status", DraftStatus.class),
            requiredLong(row, "revision"),
            readJson(row.get("form_json"), ConfigurableProfileForm.class),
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

    private Json json(Object value) {
        try {
            return Json.of(objectMapper.writeValueAsString(value));
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not serialize profile value",
                error
            );
        }
    }

    private <T> T readJson(Object value, Class<T> type) {
        try {
            return objectMapper.readValue(jsonText(value), type);
        } catch (Exception error) {
            throw new IllegalStateException(
                "Stored profile form is invalid",
                error
            );
        }
    }

    private List<ValidationIssue> readIssues(Object value) {
        try {
            return objectMapper.readValue(jsonText(value), ISSUE_LIST);
        } catch (Exception error) {
            throw new IllegalStateException(
                "Stored profile validation issues are invalid",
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
        String value = row.get(column, String.class);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }

    private static long requiredLong(Row row, String column) {
        Object value = row.get(column);
        if (!(value instanceof Number number)) {
            throw new IllegalStateException(column + " is required");
        }
        return number.longValue();
    }

    private static int requiredInt(Row row, String column) {
        Object value = row.get(column);
        if (!(value instanceof Number number)) {
            throw new IllegalStateException(column + " is required");
        }
        return number.intValue();
    }

    private static <E extends Enum<E>> E requiredEnum(
        Row row,
        String column,
        Class<E> type
    ) {
        String value = requiredText(row, column);
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException error) {
            throw new IllegalStateException(
                column + " has unsupported value",
                error
            );
        }
    }

    private static Instant requiredInstant(Row row, String column) {
        Object value = row.get(column);
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof OffsetDateTime timestamp) {
            return timestamp.toInstant();
        }
        throw new IllegalStateException(column + " is required");
    }

    private static OffsetDateTime timestamp(Instant value) {
        return OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private record ValidationReplay(
        String requestFingerprint,
        UUID draftId,
        long expectedRevision
    ) {
    }

    private record AbandonReplay(
        String requestFingerprint,
        UUID draftId
    ) {
    }

    private record ReopenSource(
        ProfileDraft draft,
        UUID baseProfileId
    ) {
    }

    private record ReopenReplay(
        String requestFingerprint,
        UUID draftId,
        UUID profileFamilyId
    ) {
    }

    private record VersionDraftReplay(
        String requestFingerprint,
        UUID draftId,
        UUID profileFamilyId,
        UUID baseProfileId,
        int baseProfileVersion
    ) {
    }
}
