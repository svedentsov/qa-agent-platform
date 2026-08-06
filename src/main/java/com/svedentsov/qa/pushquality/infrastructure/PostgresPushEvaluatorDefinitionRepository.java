package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .ActivateDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .ArchiveDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .CreateDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .DeleteDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .DeletedEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .MutationMetadata;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .RestoreDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .StoredEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .UpdateDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .OwnershipKind;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/** PostgreSQL owner for project evaluator definitions and lifecycle events. */
@Repository
public class PostgresPushEvaluatorDefinitionRepository
        implements PushEvaluatorDefinitionPort {

    private static final String COLUMNS = """
            project_id, evaluator_code, family_code, ownership_kind,
            lifecycle_state, restore_state, label, description,
            definition_revision, ever_bound, ever_executed,
            created_by, created_at, updated_by, updated_at,
            archived_by, archived_at, archive_reason
            """;

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;
    private final TransactionalOperator transactions;

    public PostgresPushEvaluatorDefinitionRepository(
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
                Objects.requireNonNull(transactionManager, "transactionManager")
        );
    }

    @Override
    public Flux<StoredEvaluatorDefinition> findAll(UUID projectId) {
        return database.sql("""
                        SELECT %s
                          FROM push_evaluator_definitions
                         WHERE project_id = :projectId
                         ORDER BY updated_at DESC, evaluator_code
                        """.formatted(COLUMNS))
                .bind("projectId", projectId)
                .map((row, metadata) -> definition(row))
                .all();
    }

    @Override
    public Mono<StoredEvaluatorDefinition> find(
            UUID projectId,
            String evaluatorCode
    ) {
        return database.sql("""
                        SELECT %s
                          FROM push_evaluator_definitions
                         WHERE project_id = :projectId
                           AND evaluator_code = :evaluatorCode
                        """.formatted(COLUMNS))
                .bind("projectId", projectId)
                .bind("evaluatorCode", evaluatorCode)
                .map((row, metadata) -> definition(row))
                .one();
    }

    @Override
    public Mono<Boolean> hasPromptDefinition(
            UUID projectId,
            String evaluatorCode
    ) {
        return database.sql("""
                        SELECT EXISTS (
                            SELECT 1
                              FROM push_evaluator_prompt_definitions
                             WHERE project_id = :projectId
                               AND evaluator_code = :evaluatorCode
                        ) AS present
                        """)
                .bind("projectId", projectId)
                .bind("evaluatorCode", evaluatorCode)
                .map((row, metadata) -> Boolean.TRUE.equals(
                        row.get("present", Boolean.class)
                ))
                .one();
    }

    @Override
    public Mono<StoredEvaluatorDefinition> create(
            CreateDefinitionCommand command
    ) {
        return definitionMutation(
                command.definition().projectId(),
                command.metadata(),
                "CREATED",
                () -> insert(command.definition())
                        .switchIfEmpty(conflict("PUSH_EVALUATOR_ALREADY_EXISTS"))
                        .flatMap(created -> insertEvent(
                                "CREATED",
                                null,
                                created,
                                command.metadata()
                        ).thenReturn(created))
        );
    }

    @Override
    public Mono<StoredEvaluatorDefinition> update(
            UpdateDefinitionCommand command
    ) {
        return definitionMutation(
                command.projectId(),
                command.metadata(),
                "METADATA_UPDATED",
                () -> ensureVirtual(command.virtualPackagedDefinition())
                        .then(lock(command.projectId(), command.evaluatorCode()))
                        .switchIfEmpty(notFound())
                        .flatMap(before -> {
                            requireRevision(before, command.expectedRevision());
                            return database.sql("""
                                            UPDATE push_evaluator_definitions
                                               SET label = :label,
                                                   description = :description,
                                                   definition_revision = definition_revision + 1,
                                                   updated_by = :actorId,
                                                   updated_at = :occurredAt
                                             WHERE project_id = :projectId
                                               AND evaluator_code = :evaluatorCode
                                               AND definition_revision = :expectedRevision
                                            RETURNING %s
                                            """.formatted(COLUMNS))
                                    .bind("label", command.label())
                                    .bind("description", command.description())
                                    .bind("actorId", command.metadata().actorId())
                                    .bind("occurredAt", timestamp(
                                            command.metadata().occurredAt()
                                    ))
                                    .bind("projectId", command.projectId())
                                    .bind("evaluatorCode", command.evaluatorCode())
                                    .bind("expectedRevision", command.expectedRevision())
                                    .map((row, metadata) -> definition(row))
                                    .one()
                                    .switchIfEmpty(preconditionFailed())
                                    .flatMap(after -> insertEvent(
                                            "METADATA_UPDATED",
                                            before,
                                            after,
                                            command.metadata()
                                    ).thenReturn(after));
                        })
        );
    }

    @Override
    public Mono<StoredEvaluatorDefinition> archive(
            ArchiveDefinitionCommand command
    ) {
        return definitionMutation(
                command.projectId(),
                command.metadata(),
                "ARCHIVED",
                () -> ensureVirtual(command.virtualPackagedDefinition())
                        .then(lock(command.projectId(), command.evaluatorCode()))
                        .switchIfEmpty(notFound())
                        .flatMap(before -> {
                            requireRevision(before, command.expectedRevision());
                            if (before.lifecycleState()
                                    == LifecycleState.ARCHIVED) {
                                return conflict("PUSH_EVALUATOR_ALREADY_ARCHIVED");
                            }
                            return database.sql("""
                                            UPDATE push_evaluator_definitions
                                               SET lifecycle_state = 'ARCHIVED',
                                                   restore_state = lifecycle_state,
                                                   definition_revision = definition_revision + 1,
                                                   updated_by = :actorId,
                                                   updated_at = :occurredAt,
                                                   archived_by = :actorId,
                                                   archived_at = :occurredAt,
                                                   archive_reason = :reason
                                             WHERE project_id = :projectId
                                               AND evaluator_code = :evaluatorCode
                                               AND definition_revision = :expectedRevision
                                            RETURNING %s
                                            """.formatted(COLUMNS))
                                    .bind("actorId", command.metadata().actorId())
                                    .bind("occurredAt", timestamp(
                                            command.metadata().occurredAt()
                                    ))
                                    .bind("reason", command.metadata().reason())
                                    .bind("projectId", command.projectId())
                                    .bind("evaluatorCode", command.evaluatorCode())
                                    .bind("expectedRevision", command.expectedRevision())
                                    .map((row, metadata) -> definition(row))
                                    .one()
                                    .switchIfEmpty(preconditionFailed())
                                    .flatMap(after -> insertEvent(
                                            "ARCHIVED",
                                            before,
                                            after,
                                            command.metadata()
                                    ).thenReturn(after));
                        })
        );
    }

    @Override
    public Mono<StoredEvaluatorDefinition> activate(
            ActivateDefinitionCommand command
    ) {
        return definitionMutation(
                command.projectId(),
                command.metadata(),
                "ACTIVATED",
                () -> lock(command.projectId(), command.evaluatorCode())
                        .switchIfEmpty(notFound())
                        .flatMap(before -> {
                            requireRevision(before, command.expectedRevision());
                            if (before.lifecycleState()
                                    != LifecycleState.DRAFT) {
                                return conflict(
                                        "PUSH_EVALUATOR_NOT_DRAFT"
                                );
                            }
                            return lockActivationVersion(
                                    before,
                                    command.evaluatorVersionId()
                            ).then(database.sql("""
                                            UPDATE push_evaluator_definitions
                                               SET lifecycle_state = 'ACTIVE',
                                                   definition_revision = definition_revision + 1,
                                                   updated_by = :actorId,
                                                   updated_at = :occurredAt
                                             WHERE project_id = :projectId
                                               AND evaluator_code = :evaluatorCode
                                               AND definition_revision = :expectedRevision
                                            RETURNING %s
                                            """.formatted(COLUMNS))
                                    .bind(
                                            "actorId",
                                            command.metadata().actorId()
                                    )
                                    .bind(
                                            "occurredAt",
                                            timestamp(command.metadata()
                                                    .occurredAt())
                                    )
                                    .bind("projectId", command.projectId())
                                    .bind(
                                            "evaluatorCode",
                                            command.evaluatorCode()
                                    )
                                    .bind(
                                            "expectedRevision",
                                            command.expectedRevision()
                                    )
                                    .map((row, metadata) -> definition(row))
                                    .one()
                                    .switchIfEmpty(preconditionFailed())
                                    .flatMap(after -> insertEvent(
                                            "ACTIVATED",
                                            before,
                                            after,
                                            command.metadata()
                                    ).thenReturn(after)));
                        })
        );
    }

    private Mono<Void> lockActivationVersion(
            StoredEvaluatorDefinition definition,
            UUID evaluatorVersionId
    ) {
        return database.sql("""
                        SELECT version.id
                          FROM push_evaluator_prompt_definitions prompt_definition
                          JOIN push_evaluator_prompt_versions version
                            ON version.project_id = prompt_definition.project_id
                           AND version.evaluator_code = prompt_definition.evaluator_code
                           AND version.id = :evaluatorVersionId
                         WHERE prompt_definition.project_id = :projectId
                           AND prompt_definition.evaluator_code = :evaluatorCode
                           AND prompt_definition.family_code = :familyCode
                           AND prompt_definition.task_type =
                               'CONFIGURABLE_EVALUATOR_EXECUTE'
                           AND prompt_definition.current_version_id =
                               :evaluatorVersionId
                           AND prompt_definition.production_version_id =
                               :evaluatorVersionId
                           AND version.runtime_configuration_json
                               ->> 'mechanism' = 'LLM'
                         FOR UPDATE OF prompt_definition
                        """)
                .bind("projectId", definition.projectId())
                .bind("evaluatorCode", definition.evaluatorCode())
                .bind("familyCode", definition.familyCode())
                .bind("evaluatorVersionId", evaluatorVersionId)
                .map((row, metadata) -> row.get("id", UUID.class))
                .one()
                .switchIfEmpty(conflict(
                        "PUSH_EVALUATOR_ACTIVATION_NOT_READY"
                ))
                .then();
    }

    @Override
    public Mono<StoredEvaluatorDefinition> restore(
            RestoreDefinitionCommand command
    ) {
        return definitionMutation(
                command.projectId(),
                command.metadata(),
                "RESTORED",
                () -> lock(command.projectId(), command.evaluatorCode())
                        .switchIfEmpty(notFound())
                        .flatMap(before -> {
                            requireRevision(before, command.expectedRevision());
                            if (before.lifecycleState()
                                    != LifecycleState.ARCHIVED) {
                                return conflict("PUSH_EVALUATOR_NOT_ARCHIVED");
                            }
                            return database.sql("""
                                            UPDATE push_evaluator_definitions
                                               SET lifecycle_state = restore_state,
                                                   restore_state = NULL,
                                                   definition_revision = definition_revision + 1,
                                                   updated_by = :actorId,
                                                   updated_at = :occurredAt,
                                                   archived_by = NULL,
                                                   archived_at = NULL,
                                                   archive_reason = NULL
                                             WHERE project_id = :projectId
                                               AND evaluator_code = :evaluatorCode
                                               AND definition_revision = :expectedRevision
                                            RETURNING %s
                                            """.formatted(COLUMNS))
                                    .bind("actorId", command.metadata().actorId())
                                    .bind("occurredAt", timestamp(
                                            command.metadata().occurredAt()
                                    ))
                                    .bind("projectId", command.projectId())
                                    .bind("evaluatorCode", command.evaluatorCode())
                                    .bind("expectedRevision", command.expectedRevision())
                                    .map((row, metadata) -> definition(row))
                                    .one()
                                    .switchIfEmpty(preconditionFailed())
                                    .flatMap(after -> insertEvent(
                                            "RESTORED",
                                            before,
                                            after,
                                            command.metadata()
                                    ).thenReturn(after));
                        })
        );
    }

    @Override
    public Mono<DeletedEvaluatorDefinition> delete(
            DeleteDefinitionCommand command
    ) {
        Mono<DeleteOutcome> operation = advisoryLock(
                        command.projectId(),
                        command.metadata().idempotencyKeyHash()
                )
                .then(replay(command.projectId(), command.metadata()))
                .flatMap(replay -> replayDeleted(command.metadata(), replay))
                .map(DeleteOutcome::deleted)
                .switchIfEmpty(lock(
                                command.projectId(),
                                command.evaluatorCode()
                        )
                        .switchIfEmpty(notFound())
                        .flatMap(before -> {
                            requireRevision(before, command.expectedRevision());
                            return hasPromptDefinition(
                                            command.projectId(),
                                            command.evaluatorCode()
                                    )
                                    .flatMap(hasPrompt -> {
                                        if (before.ownership()
                                                != OwnershipKind.PROJECT
                                                || before.lifecycleState()
                                                != LifecycleState.DRAFT
                                                || before.everBound()
                                                || before.everExecuted()
                                                || hasPrompt) {
                                            return insertEvent(
                                                    "DELETE_REJECTED",
                                                    before,
                                                    before,
                                                    command.metadata()
                                            ).thenReturn(
                                                    DeleteOutcome.rejectedOutcome()
                                            );
                                        }
                                        return database.sql("""
                                                        DELETE FROM push_evaluator_definitions
                                                         WHERE project_id = :projectId
                                                           AND evaluator_code = :evaluatorCode
                                                           AND definition_revision = :expectedRevision
                                                        """)
                                                .bind("projectId", command.projectId())
                                                .bind("evaluatorCode", command.evaluatorCode())
                                                .bind("expectedRevision", command.expectedRevision())
                                                .fetch()
                                                .rowsUpdated()
                                                .filter(count -> count == 1)
                                                .switchIfEmpty(preconditionFailed())
                                                .flatMap(ignored -> insertEvent(
                                                        "DELETED",
                                                        before,
                                                        null,
                                                        command.metadata()
                                                ))
                                                .thenReturn(DeleteOutcome.deleted(
                                                        new DeletedEvaluatorDefinition(
                                                                command.projectId(),
                                                                command.evaluatorCode(),
                                                                command.metadata().eventId(),
                                                                command.metadata().occurredAt()
                                                        )
                                                ));
                                    });
                        }));
        return transactions.transactional(operation)
                .flatMap(outcome -> outcome.rejected()
                        ? Mono.error(archiveRequired())
                        : Mono.just(outcome.deleted()));
    }

    @Override
    public Mono<Void> recordDeleteRejected(
            DeleteDefinitionCommand command,
            StoredEvaluatorDefinition definition
    ) {
        Mono<Void> operation = advisoryLock(
                        command.projectId(),
                        command.metadata().idempotencyKeyHash()
                )
                .then(replay(command.projectId(), command.metadata()))
                .flatMap(replay -> validateReplay(
                        command.metadata(),
                        "DELETE_REJECTED",
                        replay
                ).then())
                .switchIfEmpty(insertEvent(
                        "DELETE_REJECTED",
                        definition,
                        definition,
                        command.metadata()
                ).then());
        return transactions.transactional(operation);
    }

    private Mono<StoredEvaluatorDefinition> definitionMutation(
            UUID projectId,
            MutationMetadata metadata,
            String eventType,
            Supplier<Mono<StoredEvaluatorDefinition>> operation
    ) {
        Mono<StoredEvaluatorDefinition> guarded = advisoryLock(
                        projectId,
                        metadata.idempotencyKeyHash()
                )
                .then(replay(projectId, metadata))
                .flatMap(replay -> replayDefinition(
                        metadata,
                        eventType,
                        replay
                ))
                .switchIfEmpty(Mono.defer(operation));
        return transactions.transactional(guarded);
    }

    private Mono<StoredEvaluatorDefinition> insert(
            StoredEvaluatorDefinition definition
    ) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                        INSERT INTO push_evaluator_definitions (
                            project_id, evaluator_code, family_code,
                            ownership_kind, lifecycle_state, restore_state,
                            label, description, definition_revision,
                            ever_bound, ever_executed,
                            created_by, created_at, updated_by, updated_at,
                            archived_by, archived_at, archive_reason
                        ) VALUES (
                            :projectId, :evaluatorCode, :familyCode,
                            :ownership, :lifecycleState, :restoreState,
                            :label, :description, :definitionRevision,
                            :everBound, :everExecuted,
                            :createdBy, :createdAt, :updatedBy, :updatedAt,
                            :archivedBy, :archivedAt, :archiveReason
                        )
                        ON CONFLICT (project_id, evaluator_code) DO NOTHING
                        RETURNING %s
                        """.formatted(COLUMNS))
                .bind("projectId", definition.projectId())
                .bind("evaluatorCode", definition.evaluatorCode())
                .bind("familyCode", definition.familyCode())
                .bind("ownership", definition.ownership().name())
                .bind("lifecycleState", definition.lifecycleState().name())
                .bind("label", definition.label())
                .bind("description", definition.description())
                .bind("definitionRevision", definition.definitionRevision())
                .bind("everBound", definition.everBound())
                .bind("everExecuted", definition.everExecuted())
                .bind("createdBy", definition.createdBy())
                .bind("createdAt", timestamp(definition.createdAt()))
                .bind("updatedBy", definition.updatedBy())
                .bind("updatedAt", timestamp(definition.updatedAt()));
        statement = bindNullable(
                statement,
                "restoreState",
                definition.restoreState() == null
                        ? null : definition.restoreState().name(),
                String.class
        );
        statement = bindNullable(
                statement,
                "archivedBy",
                definition.archivedBy(),
                String.class
        );
        statement = bindNullable(
                statement,
                "archivedAt",
                definition.archivedAt() == null
                        ? null : timestamp(definition.archivedAt()),
                OffsetDateTime.class
        );
        statement = bindNullable(
                statement,
                "archiveReason",
                definition.archiveReason(),
                String.class
        );
        return statement.map((row, metadata) -> definition(row)).one();
    }

    private Mono<Void> ensureVirtual(StoredEvaluatorDefinition definition) {
        return definition == null
                ? Mono.empty()
                : insert(definition).then();
    }

    private Mono<StoredEvaluatorDefinition> lock(
            UUID projectId,
            String evaluatorCode
    ) {
        return database.sql("""
                        SELECT %s
                          FROM push_evaluator_definitions
                         WHERE project_id = :projectId
                           AND evaluator_code = :evaluatorCode
                           FOR UPDATE
                        """.formatted(COLUMNS))
                .bind("projectId", projectId)
                .bind("evaluatorCode", evaluatorCode)
                .map((row, metadata) -> definition(row))
                .one();
    }

    private Mono<Void> insertEvent(
            String eventType,
            StoredEvaluatorDefinition before,
            StoredEvaluatorDefinition after,
            MutationMetadata metadata
    ) {
        StoredEvaluatorDefinition coordinate = after == null ? before : after;
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                        INSERT INTO push_evaluator_definition_events (
                            id, project_id, evaluator_code, event_type,
                            definition_revision, before_json, after_json,
                            actor_id, reason, correlation_id,
                            idempotency_key_hash, request_fingerprint,
                            occurred_at
                        ) VALUES (
                            :id, :projectId, :evaluatorCode, :eventType,
                            :definitionRevision, :beforeJson, :afterJson,
                            :actorId, :reason, :correlationId,
                            :idempotencyKeyHash, :requestFingerprint,
                            :occurredAt
                        )
                        """)
                .bind("id", metadata.eventId())
                .bind("projectId", coordinate.projectId())
                .bind("evaluatorCode", coordinate.evaluatorCode())
                .bind("eventType", eventType)
                .bind("definitionRevision", coordinate.definitionRevision())
                .bind("actorId", metadata.actorId())
                .bind("correlationId", metadata.correlationId())
                .bind("idempotencyKeyHash", metadata.idempotencyKeyHash())
                .bind("requestFingerprint", metadata.requestFingerprint())
                .bind("occurredAt", timestamp(metadata.occurredAt()));
        statement = bindNullable(
                statement,
                "beforeJson",
                before == null ? null : json(before),
                Json.class
        );
        statement = bindNullable(
                statement,
                "afterJson",
                after == null ? null : json(after),
                Json.class
        );
        statement = bindNullable(
                statement,
                "reason",
                metadata.reason(),
                String.class
        );
        return statement.fetch().rowsUpdated().then();
    }

    private Mono<Replay> replay(
            UUID projectId,
            MutationMetadata metadata
    ) {
        return database.sql("""
                        SELECT id, project_id, evaluator_code, event_type,
                               request_fingerprint, before_json, after_json,
                               occurred_at
                          FROM push_evaluator_definition_events
                         WHERE project_id = :projectId
                           AND idempotency_key_hash = :idempotencyKeyHash
                        """)
                .bind("projectId", projectId)
                .bind("idempotencyKeyHash", metadata.idempotencyKeyHash())
                .map((row, ignored) -> new Replay(
                        uuid(row, "id"),
                        uuid(row, "project_id"),
                        text(row, "evaluator_code"),
                        text(row, "event_type"),
                        text(row, "request_fingerprint"),
                        jsonText(row, "before_json"),
                        jsonText(row, "after_json"),
                        instant(row, "occurred_at")
                ))
                .one();
    }

    private Mono<StoredEvaluatorDefinition> replayDefinition(
            MutationMetadata metadata,
            String eventType,
            Replay replay
    ) {
        return validateReplay(metadata, eventType, replay)
                .then(Mono.fromCallable(() -> decode(replay.afterJson())));
    }

    private Mono<DeletedEvaluatorDefinition> replayDeleted(
            MutationMetadata metadata,
            Replay replay
    ) {
        return validateReplay(metadata, "DELETED", replay)
                .thenReturn(new DeletedEvaluatorDefinition(
                        replay.projectId(),
                        replay.evaluatorCode(),
                        replay.eventId(),
                        replay.occurredAt()
                ));
    }

    private Mono<Void> validateReplay(
            MutationMetadata metadata,
            String eventType,
            Replay replay
    ) {
        if (!replay.requestFingerprint().equals(metadata.requestFingerprint())
                || !replay.eventType().equals(eventType)) {
            return conflict("IDEMPOTENCY_KEY_REUSED").then();
        }
        return Mono.empty();
    }

    private Mono<Void> advisoryLock(
            UUID projectId,
            String idempotencyKeyHash
    ) {
        return database.sql("""
                        SELECT pg_advisory_xact_lock(
                            hashtextextended(:scope, 0)
                        )
                        """)
                .bind("scope", projectId + ":" + idempotencyKeyHash)
                .fetch()
                .all()
                .then();
    }

    private StoredEvaluatorDefinition definition(Row row) {
        return new StoredEvaluatorDefinition(
                uuid(row, "project_id"),
                text(row, "evaluator_code"),
                text(row, "family_code"),
                enumeration(row, "ownership_kind", OwnershipKind.class),
                enumeration(row, "lifecycle_state", LifecycleState.class),
                optionalEnum(row, "restore_state", LifecycleState.class),
                text(row, "label"),
                text(row, "description"),
                number(row, "definition_revision"),
                Boolean.TRUE.equals(row.get("ever_bound", Boolean.class)),
                Boolean.TRUE.equals(row.get("ever_executed", Boolean.class)),
                text(row, "created_by"),
                instant(row, "created_at"),
                text(row, "updated_by"),
                instant(row, "updated_at"),
                row.get("archived_by", String.class),
                optionalInstant(row, "archived_at"),
                row.get("archive_reason", String.class)
        );
    }

    private Json json(StoredEvaluatorDefinition definition) {
        try {
            return Json.of(objectMapper.writeValueAsString(definition));
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not encode Push evaluator definition event",
                    error
            );
        }
    }

    private StoredEvaluatorDefinition decode(String value) {
        if (value == null) {
            throw new IllegalStateException(
                    "Push evaluator definition replay has no result"
            );
        }
        try {
            return objectMapper.readValue(
                    value,
                    StoredEvaluatorDefinition.class
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not decode Push evaluator definition replay",
                    error
            );
        }
    }

    private static String jsonText(Row row, String column) {
        Json value = row.get(column, Json.class);
        return value == null ? null : value.asString();
    }

    private static UUID uuid(Row row, String column) {
        return Objects.requireNonNull(row.get(column, UUID.class), column);
    }

    private static String text(Row row, String column) {
        return Objects.requireNonNull(row.get(column, String.class), column);
    }

    private static long number(Row row, String column) {
        Long value = row.get(column, Long.class);
        return Objects.requireNonNull(value, column);
    }

    private static Instant instant(Row row, String column) {
        return Objects.requireNonNull(
                row.get(column, OffsetDateTime.class),
                column
        ).toInstant();
    }

    private static Instant optionalInstant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static <E extends Enum<E>> E enumeration(
            Row row,
            String column,
            Class<E> type
    ) {
        return Enum.valueOf(type, text(row, column));
    }

    private static <E extends Enum<E>> E optionalEnum(
            Row row,
            String column,
            Class<E> type
    ) {
        String value = row.get(column, String.class);
        return value == null ? null : Enum.valueOf(type, value);
    }

    private static OffsetDateTime timestamp(Instant value) {
        return OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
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

    private static void requireRevision(
            StoredEvaluatorDefinition definition,
            long expectedRevision
    ) {
        if (definition.definitionRevision() != expectedRevision) {
            throw new PushQualityFailure(
                    PushQualityFailure.FailureKind.PRECONDITION_FAILED,
                    "PUSH_EVALUATOR_DEFINITION_CONFLICT"
            );
        }
    }

    private static <T> Mono<T> notFound() {
        return Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.NOT_FOUND,
                "PUSH_EVALUATOR_NOT_FOUND"
        ));
    }

    private static <T> Mono<T> preconditionFailed() {
        return Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.PRECONDITION_FAILED,
                "PUSH_EVALUATOR_DEFINITION_CONFLICT"
        ));
    }

    private static <T> Mono<T> conflict(String code) {
        return Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.CONFLICT,
                code
        ));
    }

    private static PushQualityFailure archiveRequired() {
        return new PushQualityFailure(
                PushQualityFailure.FailureKind.CONFLICT,
                "ARCHIVE_REQUIRED"
        );
    }

    private record Replay(
            UUID eventId,
            UUID projectId,
            String evaluatorCode,
            String eventType,
            String requestFingerprint,
            String beforeJson,
            String afterJson,
            Instant occurredAt
    ) {
    }

    private record DeleteOutcome(
            DeletedEvaluatorDefinition deleted,
            boolean rejected
    ) {

        static DeleteOutcome deleted(DeletedEvaluatorDefinition deleted) {
            return new DeleteOutcome(
                    Objects.requireNonNull(deleted, "deleted"),
                    false
            );
        }

        static DeleteOutcome rejectedOutcome() {
            return new DeleteOutcome(null, true);
        }
    }
}
