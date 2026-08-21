package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushProjectDictionaryPort;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.*;
import io.r2dbc.spi.Row;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.infrastructure.PushProjectDictionaryCipher.DictionaryArtifactCoordinate;
import static com.svedentsov.qa.pushquality.infrastructure.PushProjectDictionaryCipher.EncryptedDictionaryPayload;

/**
 * PostgreSQL adapter for project-owned dictionaries.
 */
@Repository
public class PostgresPushProjectDictionaryRepository
    implements PushProjectDictionaryPort {

    private static final Logger LOGGER = LoggerFactory.getLogger(
        PostgresPushProjectDictionaryRepository.class
    );
    private static final TypeReference<List<DictionaryEntry>> ENTRY_LIST =
        new TypeReference<>() {
        };
    private static final String DRAFT_COLUMNS = """
        draft.id, draft.project_id, draft.dictionary_type,
        draft.display_name, draft.description,
        draft.base_version_id, draft.status, draft.revision,
        draft.entries_ciphertext, draft.entries_plaintext_sha256,
        draft.entries_plaintext_bytes, draft.content_digest,
        draft.created_by, draft.created_at,
        draft.updated_by, draft.updated_at
        """;
    private static final String VERSION_COLUMNS = """
        version.id, version.project_id, version.dictionary_type,
        version.display_name, version.description,
        version.version, version.status, version.entries_ciphertext,
        version.entries_plaintext_sha256,
        version.entries_plaintext_bytes,
        version.content_digest, version.published_by,
        version.published_at
        """;

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;
    private final PushProjectDictionaryCipher cipher;
    private final TransactionalOperator transactions;

    public PostgresPushProjectDictionaryRepository(
        DatabaseClient database,
        ObjectMapper objectMapper,
        PushProjectDictionaryCipher cipher,
        ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.objectMapper = Objects.requireNonNull(
            objectMapper,
            "objectMapper"
        );
        this.cipher = Objects.requireNonNull(cipher, "cipher");
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(
                transactionManager,
                "transactionManager"
            )
        );
    }

    @Override
    public Mono<ProjectDictionaryDraft> createDraft(
        CreateDictionaryDraftCommand command
    ) {
        Mono<ProjectDictionaryDraft> write = insertDraft(command)
            .flatMap(draft -> insertEvent(
                draft.projectId(),
                draft.type(),
                draft.id(),
                null,
                "DRAFT_CREATED",
                command.actorId(),
                null,
                draft.contentDigest(),
                command.occurredAt()
            ).thenReturn(draft));
        return transactions.transactional(write)
            .onErrorResume(
                DuplicateKeyException.class,
                error -> createReplay(command)
                    .switchIfEmpty(Mono.error(
                        new PushQualityFailure(
                            FailureKind.CONFLICT,
                            "PUSH_DICTIONARY_ACTIVE_DRAFT_EXISTS"
                        )
                    ))
            );
    }

    @Override
    public Mono<ProjectDictionaryDraft> findDraft(
        UUID projectId,
        UUID draftId
    ) {
        return database.sql("""
                SELECT %s
                  FROM push_project_dictionary_drafts draft
                 WHERE draft.project_id = :projectId
                   AND draft.id = :draftId
                """.formatted(DRAFT_COLUMNS))
            .bind("projectId", projectId)
            .bind("draftId", draftId)
            .map((row, metadata) -> draft(row))
            .one();
    }

    @Override
    public Mono<ProjectDictionaryDraft> findActiveDraft(
        UUID projectId,
        ReferenceType type
    ) {
        return database.sql("""
                SELECT %s
                  FROM push_project_dictionary_drafts draft
                 WHERE draft.project_id = :projectId
                   AND draft.dictionary_type = :dictionaryType
                   AND draft.status = 'DRAFT'
                """.formatted(DRAFT_COLUMNS))
            .bind("projectId", projectId)
            .bind("dictionaryType", type.name())
            .map((row, metadata) -> draft(row))
            .one();
    }

    @Override
    public Mono<ProjectDictionaryDraft> updateDraft(
        UpdateDictionaryDraftCommand command
    ) {
        Mono<ProjectDictionaryDraft> operation = findDraft(
            command.projectId(),
            command.draftId()
        ).filter(before -> before.status() == DraftStatus.DRAFT)
            .filter(before -> before.revision()
                == command.expectedRevision())
            .flatMap(before -> executeDraftUpdate(command, before.type())
                .flatMap(after -> insertEvent(
                    after.projectId(),
                    after.type(),
                    after.id(),
                    null,
                    "DRAFT_UPDATED",
                    command.actorId(),
                    before.contentDigest(),
                    after.contentDigest(),
                    command.occurredAt()
                ).thenReturn(after)));
        return transactions.transactional(operation);
    }

    @Override
    public Mono<ProjectDictionaryDraft> abandonDraft(
        AbandonDictionaryDraftCommand command
    ) {
        Mono<ProjectDictionaryDraft> operation = findDraft(
            command.projectId(),
            command.draftId()
        ).filter(before -> before.status() == DraftStatus.DRAFT)
            .filter(before -> before.revision()
                == command.expectedRevision())
            .flatMap(before -> executeDraftAbandon(command, before)
                .flatMap(after -> insertEvent(
                    after.projectId(),
                    after.type(),
                    after.id(),
                    null,
                    "DRAFT_ABANDONED",
                    command.actorId(),
                    before.contentDigest(),
                    after.contentDigest(),
                    command.occurredAt()
                ).thenReturn(after)));
        return transactions.transactional(operation);
    }

    @Override
    public Mono<PublishedProjectDictionaryVersion> publishDraft(
        PublishDictionaryDraftCommand command
    ) {
        Mono<PublishedProjectDictionaryVersion> operation =
            findPublishReplay(command)
                .switchIfEmpty(Mono.defer(() -> publish(command)));
        return transactions.transactional(operation)
            .onErrorResume(
                DuplicateKeyException.class,
                error -> findPublishReplay(command)
                    .switchIfEmpty(Mono.error(error))
            );
    }

    @Override
    public Mono<PublishedProjectDictionaryVersion> findPublished(
        UUID projectId,
        ReferenceType type,
        UUID versionId
    ) {
        return database.sql("""
                SELECT %s
                  FROM push_project_dictionary_versions version
                 WHERE version.project_id = :projectId
                   AND version.dictionary_type = :dictionaryType
                   AND version.id = :versionId
                   AND version.status = 'PUBLISHED'
                """.formatted(VERSION_COLUMNS))
            .bind("projectId", projectId)
            .bind("dictionaryType", type.name())
            .bind("versionId", versionId)
            .map((row, metadata) -> version(row, ""))
            .one();
    }

    @Override
    public Mono<PublishedProjectDictionaryVersion> findLatestPublished(
        UUID projectId,
        ReferenceType type
    ) {
        return database.sql("""
                SELECT %s
                  FROM push_project_dictionary_versions version
                 WHERE version.project_id = :projectId
                   AND version.dictionary_type = :dictionaryType
                   AND version.status = 'PUBLISHED'
                 ORDER BY version.version DESC
                 LIMIT 1
                """.formatted(VERSION_COLUMNS))
            .bind("projectId", projectId)
            .bind("dictionaryType", type.name())
            .map((row, metadata) -> version(row, ""))
            .one();
    }

    @Override
    public Flux<PublishedProjectDictionaryVersion> listPublished(
        UUID projectId,
        ReferenceType type
    ) {
        return database.sql("""
                SELECT %s
                  FROM push_project_dictionary_versions version
                 WHERE version.project_id = :projectId
                   AND version.dictionary_type = :dictionaryType
                 ORDER BY version.version DESC
                """.formatted(VERSION_COLUMNS))
            .bind("projectId", projectId)
            .bind("dictionaryType", type.name())
            .map((row, metadata) -> readableVersion(row))
            .all()
            .filter(Optional::isPresent)
            .map(Optional::orElseThrow);
    }

    @Override
    public Flux<DictionaryEvaluatorUsage> listEvaluatorUsages() {
        return database.sql("""
                SELECT reference_type.value AS dictionary_type,
                       definition.evaluator_code,
                       definition.label AS evaluator_label,
                       definition.lifecycle_state,
                       version.id AS evaluator_version_id,
                       version.version_number,
                       definition.current_version_id = version.id
                           AS is_current,
                       definition.production_version_id = version.id
                           AS is_production
                  FROM push_evaluator_template_definitions definition
                  JOIN push_evaluator_template_versions version
                    ON version.id = definition.current_version_id
                    OR version.id = definition.production_version_id
                 CROSS JOIN LATERAL jsonb_array_elements_text(
                    COALESCE(
                        version.content_json -> 'requiredReferenceTypes',
                        '[]'::jsonb
                    )
                 ) reference_type(value)
                 ORDER BY reference_type.value,
                          lower(definition.label),
                          definition.evaluator_code,
                          version.version_number DESC
                """)
            .map((row, metadata) -> new DictionaryEvaluatorUsage(
                ReferenceType.valueOf(requiredText(
                    row,
                    "dictionary_type"
                )),
                requiredText(row, "evaluator_code"),
                requiredText(row, "evaluator_label"),
                LifecycleState.valueOf(requiredText(
                    row,
                    "lifecycle_state"
                )),
                requiredUuid(row, "evaluator_version_id"),
                requiredNumber(row, "version_number").intValue(),
                Boolean.TRUE.equals(row.get("is_current", Boolean.class)),
                Boolean.TRUE.equals(row.get("is_production", Boolean.class))
            ))
            .all();
    }

    private Optional<PublishedProjectDictionaryVersion> readableVersion(
        Row row
    ) {
        try {
            return Optional.of(version(row, ""));
        } catch (IllegalStateException error) {
            LOGGER.warn(
                "Skipping unreadable project dictionary version: "
                    + "projectId={}, dictionaryType={}, versionId={}, "
                    + "version={}",
                row.get("project_id", UUID.class),
                row.get("dictionary_type", String.class),
                row.get("id", UUID.class),
                row.get("version", Integer.class),
                error
            );
            return Optional.empty();
        }
    }

    private Mono<ProjectDictionaryDraft> insertDraft(
        CreateDictionaryDraftCommand command
    ) {
        EncryptedDictionaryPayload payload = encryptedEntries(
            command.projectId(),
            command.type(),
            "DRAFT",
            command.draftId(),
            1,
            command.contentDigest(),
            command.entries()
        );
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                INSERT INTO push_project_dictionary_drafts (
                    id, project_id, dictionary_type,
                    display_name, description, base_version_id,
                    status, revision, entries_ciphertext,
                    entries_plaintext_sha256,
                    entries_plaintext_bytes, content_digest,
                    idempotency_key_hash, request_fingerprint,
                    created_by, created_at, updated_by, updated_at
                ) VALUES (
                    :id, :projectId, :dictionaryType,
                    :displayName, :description, :baseVersionId,
                    'DRAFT', 1, :entriesCiphertext,
                    :entriesPlaintextSha256,
                    :entriesPlaintextBytes, :contentDigest,
                    :keyHash, :requestFingerprint,
                    :actorId, :occurredAt, :actorId, :occurredAt
                )
                RETURNING %s
                """.formatted(DRAFT_COLUMNS.replace("draft.", "")))
            .bind("id", command.draftId())
            .bind("projectId", command.projectId())
            .bind("dictionaryType", command.type().name())
            .bind("displayName", command.displayName())
            .bind("description", command.description())
            .bind("entriesCiphertext", payload.ciphertext())
            .bind(
                "entriesPlaintextSha256",
                payload.plaintextSha256()
            )
            .bind(
                "entriesPlaintextBytes",
                payload.plaintextBytes()
            )
            .bind("contentDigest", command.contentDigest())
            .bind("keyHash", command.idempotencyKeyHash())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("actorId", command.actorId())
            .bind("occurredAt", timestamp(command.occurredAt()));
        statement = bindNullable(
            statement,
            "baseVersionId",
            command.baseVersionId(),
            UUID.class
        );
        return statement.map((row, metadata) -> draft(row)).one();
    }

    private Mono<ProjectDictionaryDraft> executeDraftUpdate(
        UpdateDictionaryDraftCommand command,
        ReferenceType type
    ) {
        EncryptedDictionaryPayload payload = encryptedEntries(
            command.projectId(),
            type,
            "DRAFT",
            command.draftId(),
            command.expectedRevision() + 1,
            command.contentDigest(),
            command.entries()
        );
        return database.sql("""
                UPDATE push_project_dictionary_drafts draft
                   SET revision = revision + 1,
                       display_name = :displayName,
                       description = :description,
                       entries_ciphertext = :entriesCiphertext,
                       entries_plaintext_sha256 =
                           :entriesPlaintextSha256,
                       entries_plaintext_bytes =
                           :entriesPlaintextBytes,
                       content_digest = :contentDigest,
                       updated_by = :actorId,
                       updated_at = :occurredAt
                 WHERE draft.project_id = :projectId
                   AND draft.id = :draftId
                   AND draft.status = 'DRAFT'
                   AND draft.revision = :expectedRevision
                RETURNING %s
                """.formatted(DRAFT_COLUMNS.replace("draft.", "")))
            .bind("displayName", command.displayName())
            .bind("description", command.description())
            .bind("entriesCiphertext", payload.ciphertext())
            .bind(
                "entriesPlaintextSha256",
                payload.plaintextSha256()
            )
            .bind(
                "entriesPlaintextBytes",
                payload.plaintextBytes()
            )
            .bind("contentDigest", command.contentDigest())
            .bind("actorId", command.actorId())
            .bind("occurredAt", timestamp(command.occurredAt()))
            .bind("projectId", command.projectId())
            .bind("draftId", command.draftId())
            .bind("expectedRevision", command.expectedRevision())
            .map((row, metadata) -> draft(row))
            .one();
    }

    private Mono<ProjectDictionaryDraft> executeDraftAbandon(
        AbandonDictionaryDraftCommand command,
        ProjectDictionaryDraft before
    ) {
        EncryptedDictionaryPayload payload = encryptedEntries(
            command.projectId(),
            before.type(),
            "DRAFT",
            command.draftId(),
            command.expectedRevision() + 1,
            before.contentDigest(),
            before.entries()
        );
        return database.sql("""
                UPDATE push_project_dictionary_drafts draft
                   SET status = 'ABANDONED',
                       revision = revision + 1,
                       entries_ciphertext = :entriesCiphertext,
                       entries_plaintext_sha256 =
                           :entriesPlaintextSha256,
                       entries_plaintext_bytes =
                           :entriesPlaintextBytes,
                       updated_by = :actorId,
                       updated_at = :occurredAt
                 WHERE draft.project_id = :projectId
                   AND draft.id = :draftId
                   AND draft.status = 'DRAFT'
                   AND draft.revision = :expectedRevision
                RETURNING %s
                """.formatted(DRAFT_COLUMNS.replace("draft.", "")))
            .bind("entriesCiphertext", payload.ciphertext())
            .bind(
                "entriesPlaintextSha256",
                payload.plaintextSha256()
            )
            .bind(
                "entriesPlaintextBytes",
                payload.plaintextBytes()
            )
            .bind("actorId", command.actorId())
            .bind("occurredAt", timestamp(command.occurredAt()))
            .bind("projectId", command.projectId())
            .bind("draftId", command.draftId())
            .bind("expectedRevision", command.expectedRevision())
            .map((row, metadata) -> draft(row))
            .one();
    }

    private Mono<PublishedProjectDictionaryVersion> publish(
        PublishDictionaryDraftCommand command
    ) {
        return findDraft(command.projectId(), command.draftId())
            .filter(draft -> draft.status() == DraftStatus.DRAFT)
            .filter(draft -> draft.revision()
                == command.expectedRevision())
            .flatMap(draft -> dictionaryLock(
                draft.projectId(),
                draft.type()
            )
                .then(nextVersion(draft.projectId(), draft.type()))
                .flatMap(number -> markPublished(command, draft)
                    .filter(updated -> updated == 1)
                    .flatMap(ignored -> insertVersion(
                        command,
                        draft,
                        number
                    ))
                    .flatMap(version -> insertPublishCommand(
                        command,
                        version.id()
                    ).then(insertEvent(
                            draft.projectId(),
                            draft.type(),
                            draft.id(),
                            version.id(),
                            "VERSION_PUBLISHED",
                            command.actorId(),
                            draft.contentDigest(),
                            version.contentDigest(),
                            command.occurredAt()
                        ))
                        .thenReturn(version))));
    }

    private Mono<Void> dictionaryLock(
        UUID projectId,
        ReferenceType type
    ) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(
                    hashtextextended(
                        CAST(:projectId AS text) || ':'
                            || :dictionaryType,
                        529
                    )
                )
                """)
            .bind("projectId", projectId)
            .bind("dictionaryType", type.name())
            .map((row, metadata) -> Boolean.TRUE)
            .one()
            .then();
    }

    private Mono<Integer> nextVersion(
        UUID projectId,
        ReferenceType type
    ) {
        return database.sql("""
                SELECT COALESCE(MAX(version), 0) + 1 AS next_version
                  FROM push_project_dictionary_versions
                 WHERE project_id = :projectId
                   AND dictionary_type = :dictionaryType
                """)
            .bind("projectId", projectId)
            .bind("dictionaryType", type.name())
            .map((row, metadata) -> requiredNumber(
                row,
                "next_version"
            ).intValue())
            .one();
    }

    private Mono<PublishedProjectDictionaryVersion> insertVersion(
        PublishDictionaryDraftCommand command,
        ProjectDictionaryDraft draft,
        int number
    ) {
        EncryptedDictionaryPayload payload = encryptedEntries(
            command.projectId(),
            draft.type(),
            "VERSION",
            command.versionId(),
            number,
            draft.contentDigest(),
            draft.entries()
        );
        return database.sql("""
                INSERT INTO push_project_dictionary_versions (
                    id, project_id, dictionary_type,
                    display_name, description, version, status,
                    entries_ciphertext, entries_plaintext_sha256,
                    entries_plaintext_bytes, content_digest,
                    published_by, published_at
                ) VALUES (
                    :id, :projectId, :dictionaryType,
                    :displayName, :description, :version,
                    'PUBLISHED', :entriesCiphertext,
                    :entriesPlaintextSha256,
                    :entriesPlaintextBytes, :contentDigest,
                    :actorId, :occurredAt
                )
                RETURNING %s
                """.formatted(VERSION_COLUMNS.replace(
                "version.",
                ""
            )))
            .bind("id", command.versionId())
            .bind("projectId", command.projectId())
            .bind("dictionaryType", draft.type().name())
            .bind("displayName", draft.displayName())
            .bind("description", draft.description())
            .bind("version", number)
            .bind("entriesCiphertext", payload.ciphertext())
            .bind(
                "entriesPlaintextSha256",
                payload.plaintextSha256()
            )
            .bind(
                "entriesPlaintextBytes",
                payload.plaintextBytes()
            )
            .bind("contentDigest", draft.contentDigest())
            .bind("actorId", command.actorId())
            .bind("occurredAt", timestamp(command.occurredAt()))
            .map((row, metadata) -> version(row, ""))
            .one();
    }

    private Mono<Long> markPublished(
        PublishDictionaryDraftCommand command,
        ProjectDictionaryDraft draft
    ) {
        EncryptedDictionaryPayload payload = encryptedEntries(
            command.projectId(),
            draft.type(),
            "DRAFT",
            command.draftId(),
            command.expectedRevision() + 1,
            draft.contentDigest(),
            draft.entries()
        );
        return database.sql("""
                UPDATE push_project_dictionary_drafts
                   SET status = 'PUBLISHED',
                       revision = revision + 1,
                       entries_ciphertext = :entriesCiphertext,
                       entries_plaintext_sha256 =
                           :entriesPlaintextSha256,
                       entries_plaintext_bytes =
                           :entriesPlaintextBytes,
                       updated_by = :actorId,
                       updated_at = :occurredAt
                 WHERE project_id = :projectId
                   AND id = :draftId
                   AND status = 'DRAFT'
                   AND revision = :expectedRevision
                """)
            .bind("entriesCiphertext", payload.ciphertext())
            .bind(
                "entriesPlaintextSha256",
                payload.plaintextSha256()
            )
            .bind(
                "entriesPlaintextBytes",
                payload.plaintextBytes()
            )
            .bind("actorId", command.actorId())
            .bind("occurredAt", timestamp(command.occurredAt()))
            .bind("projectId", command.projectId())
            .bind("draftId", command.draftId())
            .bind("expectedRevision", command.expectedRevision())
            .fetch()
            .rowsUpdated();
    }

    private Mono<Void> insertPublishCommand(
        PublishDictionaryDraftCommand command,
        UUID versionId
    ) {
        return database.sql("""
                INSERT INTO push_project_dictionary_commands (
                    project_id, operation, idempotency_key_hash,
                    request_fingerprint, draft_id,
                    result_version_id, actor_id, occurred_at
                ) VALUES (
                    :projectId, 'PUBLISH', :keyHash,
                    :requestFingerprint, :draftId,
                    :versionId, :actorId, :occurredAt
                )
                """)
            .bind("projectId", command.projectId())
            .bind("keyHash", command.idempotencyKeyHash())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("draftId", command.draftId())
            .bind("versionId", versionId)
            .bind("actorId", command.actorId())
            .bind("occurredAt", timestamp(command.occurredAt()))
            .fetch()
            .rowsUpdated()
            .then();
    }

    private Mono<ProjectDictionaryDraft> createReplay(
        CreateDictionaryDraftCommand command
    ) {
        return database.sql("""
                SELECT %s, draft.request_fingerprint
                  FROM push_project_dictionary_drafts draft
                 WHERE draft.project_id = :projectId
                   AND draft.idempotency_key_hash = :keyHash
                """.formatted(DRAFT_COLUMNS))
            .bind("projectId", command.projectId())
            .bind("keyHash", command.idempotencyKeyHash())
            .map((row, metadata) -> new DraftReplay(
                requiredText(row, "request_fingerprint"),
                draft(row)
            ))
            .one()
            .flatMap(replay -> {
                if (!replay.requestFingerprint().equals(
                    command.requestFingerprint()
                )) {
                    return Mono.error(new PushQualityFailure(
                        FailureKind.CONFLICT,
                        "IDEMPOTENCY_KEY_REUSED"
                    ));
                }
                return Mono.just(replay.draft());
            });
    }

    private Mono<PublishedProjectDictionaryVersion> findPublishReplay(
        PublishDictionaryDraftCommand command
    ) {
        return database.sql("""
                SELECT command.request_fingerprint,
                       %s
                  FROM push_project_dictionary_commands command
                  JOIN push_project_dictionary_versions version
                    ON version.project_id = command.project_id
                   AND version.id = command.result_version_id
                 WHERE command.project_id = :projectId
                   AND command.operation = 'PUBLISH'
                   AND command.idempotency_key_hash = :keyHash
                """.formatted(VERSION_COLUMNS))
            .bind("projectId", command.projectId())
            .bind("keyHash", command.idempotencyKeyHash())
            .map((row, metadata) -> new PublishReplay(
                requiredText(row, "request_fingerprint"),
                version(row, "")
            ))
            .one()
            .flatMap(replay -> {
                if (!replay.requestFingerprint().equals(
                    command.requestFingerprint()
                )) {
                    return Mono.error(new PushQualityFailure(
                        FailureKind.CONFLICT,
                        "IDEMPOTENCY_KEY_REUSED"
                    ));
                }
                return Mono.just(replay.version());
            });
    }

    private Mono<Void> insertEvent(
        UUID projectId,
        ReferenceType type,
        UUID draftId,
        UUID versionId,
        String eventType,
        String actorId,
        String oldDigest,
        String newDigest,
        Instant occurredAt
    ) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                INSERT INTO push_project_dictionary_events (
                    id, project_id, dictionary_type, draft_id,
                    version_id, event_type, actor_id,
                    old_content_digest, new_content_digest,
                    occurred_at
                ) VALUES (
                    :id, :projectId, :dictionaryType, :draftId,
                    :versionId, :eventType, :actorId,
                    :oldDigest, :newDigest, :occurredAt
                )
                """)
            .bind("id", UUID.randomUUID())
            .bind("projectId", projectId)
            .bind("dictionaryType", type.name())
            .bind("draftId", draftId)
            .bind("eventType", eventType)
            .bind("actorId", actorId)
            .bind("newDigest", newDigest)
            .bind("occurredAt", timestamp(occurredAt));
        statement = bindNullable(
            statement,
            "versionId",
            versionId,
            UUID.class
        );
        statement = bindNullable(
            statement,
            "oldDigest",
            oldDigest,
            String.class
        );
        return statement.fetch().rowsUpdated().then();
    }

    private ProjectDictionaryDraft draft(Row row) {
        UUID id = requiredUuid(row, "id");
        UUID projectId = requiredUuid(row, "project_id");
        ReferenceType type = ReferenceType.valueOf(requiredText(
            row,
            "dictionary_type"
        ));
        long revision = requiredNumber(row, "revision").longValue();
        String contentDigest = requiredText(row, "content_digest");
        return new ProjectDictionaryDraft(
            id,
            projectId,
            type,
            requiredText(row, "display_name"),
            requiredText(row, "description"),
            row.get("base_version_id", UUID.class),
            DraftStatus.valueOf(requiredText(row, "status")),
            revision,
            readEntries(row, new DictionaryArtifactCoordinate(
                projectId,
                type,
                "DRAFT",
                id,
                revision,
                contentDigest
            )),
            contentDigest,
            requiredText(row, "created_by"),
            requiredInstant(row, "created_at"),
            requiredText(row, "updated_by"),
            requiredInstant(row, "updated_at")
        );
    }

    private PublishedProjectDictionaryVersion version(
        Row row,
        String prefix
    ) {
        UUID id = requiredUuid(row, prefix + "id");
        UUID projectId = requiredUuid(row, prefix + "project_id");
        ReferenceType type = ReferenceType.valueOf(requiredText(
            row,
            prefix + "dictionary_type"
        ));
        int version = requiredNumber(
            row,
            prefix + "version"
        ).intValue();
        String contentDigest = requiredText(
            row,
            prefix + "content_digest"
        );
        return new PublishedProjectDictionaryVersion(
            id,
            projectId,
            type,
            requiredText(row, prefix + "display_name"),
            requiredText(row, prefix + "description"),
            version,
            VersionStatus.valueOf(requiredText(
                row,
                prefix + "status"
            )),
            readEntries(row, new DictionaryArtifactCoordinate(
                projectId,
                type,
                "VERSION",
                id,
                version,
                contentDigest
            )),
            contentDigest,
            requiredText(row, prefix + "published_by"),
            requiredInstant(row, prefix + "published_at")
        );
    }

    private EncryptedDictionaryPayload encryptedEntries(
        UUID projectId,
        ReferenceType type,
        String subjectKind,
        UUID subjectId,
        long revision,
        String contentDigest,
        List<DictionaryEntry> entries
    ) {
        try {
            byte[] plaintext = objectMapper.writeValueAsBytes(entries);
            try {
                return cipher.encrypt(
                    new DictionaryArtifactCoordinate(
                        projectId,
                        type,
                        subjectKind,
                        subjectId,
                        revision,
                        contentDigest
                    ),
                    plaintext
                );
            } finally {
                java.util.Arrays.fill(plaintext, (byte) 0);
            }
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not encode project dictionary",
                error
            );
        }
    }

    private List<DictionaryEntry> readEntries(
        Row row,
        DictionaryArtifactCoordinate coordinate
    ) {
        byte[] plaintext = cipher.decrypt(
            coordinate,
            requiredBytes(row, "entries_ciphertext"),
            requiredText(row, "entries_plaintext_sha256"),
            requiredNumber(
                row,
                "entries_plaintext_bytes"
            ).intValue()
        );
        try {
            return objectMapper.readValue(plaintext, ENTRY_LIST);
        } catch (Exception error) {
            throw new IllegalStateException(
                "Stored project dictionary entries are invalid",
                error
            );
        } finally {
            java.util.Arrays.fill(plaintext, (byte) 0);
        }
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

    private static Number requiredNumber(Row row, String column) {
        Number value = row.get(column, Number.class);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }

    private static byte[] requiredBytes(Row row, String column) {
        byte[] value = row.get(column, byte[].class);
        if (value == null || value.length == 0) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }

    private static Instant requiredInstant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value.toInstant();
    }

    private static OffsetDateTime timestamp(Instant value) {
        return OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private record DraftReplay(
        String requestFingerprint,
        ProjectDictionaryDraft draft
    ) {
    }

    private record PublishReplay(
        String requestFingerprint,
        PublishedProjectDictionaryVersion version
    ) {
    }
}
