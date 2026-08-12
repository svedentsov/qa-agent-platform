package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTemplatePort;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTemplatePort.ActivateTemplateDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTemplatePort.AppendTemplateVersionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTemplatePort.CreateTemplateDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTemplatePort.MoveTemplateLabelCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTemplatePort.StoredTemplateDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTemplatePort.StoredTemplateVersion;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.PromptVersionLabel;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptLintContracts.EvaluatorPromptSlotLintIssue;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts.TemplateContent;

import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.DatabaseClient.GenericExecuteSpec;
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
import java.util.UUID;

/** PostgreSQL owner for global immutable evaluator template versions. */
@Repository
public class PostgresPushEvaluatorTemplateRepository
        implements PushEvaluatorTemplatePort {

    private static final TypeReference<List<EvaluatorPromptSlotLintIssue>>
            LINT_ISSUES = new TypeReference<>() {
            };
    private static final String VERSION_COLUMNS = """
            definition.evaluator_code,
            definition.family_code,
            definition.label,
            definition.description,
            definition.lifecycle_state,
            definition.definition_revision,
            definition.current_version_id,
            definition.production_version_id,
            definition.created_by AS definition_created_by,
            definition.created_at AS definition_created_at,
            definition.updated_by,
            definition.updated_at,
            version.id AS template_version_id,
            version.version_number,
            version.base_version_id,
            version.content_json,
            version.compiled_prompt,
            version.content_digest,
            version.prompt_digest,
            version.model_configuration_json,
            version.runtime_configuration_json,
            version.lint_issues_json,
            (definition.current_version_id = version.id) AS is_current,
            (definition.production_version_id = version.id) AS is_production,
            version.created_by AS version_created_by,
            version.created_at AS version_created_at
            """;

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;
    private final TransactionalOperator transactions;

    public PostgresPushEvaluatorTemplateRepository(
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
    public Flux<StoredTemplateDefinition> listDefinitions() {
        return database.sql("""
                        SELECT evaluator_code, family_code, label, description,
                               lifecycle_state, definition_revision,
                               current_version_id, production_version_id,
                               created_by, created_at, updated_by, updated_at
                          FROM push_evaluator_template_definitions
                         ORDER BY lower(label), evaluator_code
                        """)
                .map((row, metadata) -> definition(row))
                .all();
    }

    @Override
    public Mono<StoredTemplateDefinition> findDefinition(
            String evaluatorCode
    ) {
        return database.sql("""
                        SELECT evaluator_code, family_code, label, description,
                               lifecycle_state, definition_revision,
                               current_version_id, production_version_id,
                               created_by, created_at, updated_by, updated_at
                          FROM push_evaluator_template_definitions
                         WHERE evaluator_code = :evaluatorCode
                        """)
                .bind("evaluatorCode", evaluatorCode)
                .map((row, metadata) -> definition(row))
                .one();
    }

    @Override
    public Flux<StoredTemplateVersion> findHistory(String evaluatorCode) {
        return versionQuery("""
                        WHERE definition.evaluator_code = :evaluatorCode
                        ORDER BY version.version_number DESC
                        """, evaluatorCode, null);
    }

    @Override
    public Mono<StoredTemplateVersion> findVersion(
            String evaluatorCode,
            UUID versionId
    ) {
        return versionQuery("""
                        WHERE definition.evaluator_code = :evaluatorCode
                          AND version.id = :versionId
                        """, evaluatorCode, versionId).singleOrEmpty();
    }

    @Override
    public Mono<StoredTemplateVersion> findProduction(String evaluatorCode) {
        return versionQuery("""
                        WHERE definition.evaluator_code = :evaluatorCode
                          AND version.id = definition.production_version_id
                        """, evaluatorCode, null).singleOrEmpty();
    }

    @Override
    public Mono<StoredTemplateDefinition> createDefinition(
            CreateTemplateDefinitionCommand command
    ) {
        Mono<StoredTemplateDefinition> operation = advisoryLock(
                "definition:" + command.idempotencyKeyHash()
        ).then(replayDefinition(command))
                .switchIfEmpty(insertDefinition(command));
        return transactions.transactional(operation);
    }

    @Override
    public Mono<StoredTemplateVersion> appendVersion(
            AppendTemplateVersionCommand command
    ) {
        Mono<StoredTemplateVersion> operation = advisoryLock(
                "version:" + command.evaluatorCode() + ":"
                        + command.idempotencyKeyHash()
        ).then(replayVersion(command))
                .switchIfEmpty(lockDefinition(command.evaluatorCode())
                        .switchIfEmpty(notFound())
                        .flatMap(definition -> validateAppend(
                                definition,
                                command
                        ))
                        .flatMap(definition -> nextVersionNumber(
                                command.evaluatorCode()
                        ).flatMap(version -> insertVersion(
                                command,
                                version
                        ).then(moveCurrent(command))
                                .then(findVersion(
                                        command.evaluatorCode(),
                                        command.versionId()
                                )))));
        return transactions.transactional(operation);
    }

    @Override
    public Mono<StoredTemplateDefinition> moveLabel(
            MoveTemplateLabelCommand command
    ) {
        Mono<StoredTemplateDefinition> operation = advisoryLock(
                "label:" + command.evaluatorCode()
        ).then(lockDefinition(command.evaluatorCode())
                .switchIfEmpty(notFound())
                .flatMap(definition -> validateLabelMove(
                        definition,
                        command
                ))
                .flatMap(definition -> labelAlreadyPoints(
                        definition,
                        command
                ) ? Mono.just(definition) : versionExists(
                        command.evaluatorCode(),
                        command.versionId()
                ).filter(Boolean::booleanValue)
                        .switchIfEmpty(notFound())
                        .then(updateLabel(command))));
        return transactions.transactional(operation);
    }

    @Override
    public Mono<StoredTemplateDefinition> activate(
            ActivateTemplateDefinitionCommand command
    ) {
        Mono<StoredTemplateDefinition> operation = advisoryLock(
                "activate:" + command.evaluatorCode()
        ).then(lockDefinition(command.evaluatorCode())
                .switchIfEmpty(notFound())
                .flatMap(definition -> validateActivation(
                        definition,
                        command
                ))
                .flatMap(definition ->
                        definition.lifecycleState() == LifecycleState.ACTIVE
                                ? Mono.just(definition)
                                : updateActivation(command)));
        return transactions.transactional(operation);
    }

    private Mono<StoredTemplateDefinition> replayDefinition(
            CreateTemplateDefinitionCommand command
    ) {
        return database.sql("""
                        SELECT evaluator_code, request_fingerprint
                          FROM push_evaluator_template_definitions
                         WHERE idempotency_key_hash = :idempotencyKeyHash
                        """)
                .bind("idempotencyKeyHash", command.idempotencyKeyHash())
                .map((row, metadata) -> new Replay(
                        text(row, "evaluator_code"),
                        text(row, "request_fingerprint")
                ))
                .one()
                .flatMap(replay -> {
                    if (!replay.requestFingerprint().equals(
                            command.requestFingerprint()
                    )) {
                        return conflict("IDEMPOTENCY_KEY_REUSED");
                    }
                    return findDefinition(replay.evaluatorCode());
                });
    }

    private Mono<StoredTemplateDefinition> insertDefinition(
            CreateTemplateDefinitionCommand command
    ) {
        return database.sql("""
                        INSERT INTO push_evaluator_template_definitions (
                            evaluator_code, family_code, label, description,
                            lifecycle_state, definition_revision,
                            current_version_id, production_version_id,
                            idempotency_key_hash, request_fingerprint,
                            created_by, created_at, updated_by, updated_at
                        ) VALUES (
                            :evaluatorCode, :familyCode, :label, :description,
                            :lifecycleState, 1, NULL, NULL,
                            :idempotencyKeyHash, :requestFingerprint,
                            :actorId, :occurredAt, :actorId, :occurredAt
                        )
                        ON CONFLICT DO NOTHING
                        RETURNING evaluator_code
                        """)
                .bind("evaluatorCode", command.evaluatorCode())
                .bind("familyCode", command.familyCode())
                .bind("label", command.label())
                .bind("description", command.description())
                .bind("lifecycleState", command.lifecycleState().name())
                .bind("idempotencyKeyHash", command.idempotencyKeyHash())
                .bind("requestFingerprint", command.requestFingerprint())
                .bind("actorId", command.actorId())
                .bind("occurredAt", at(command.occurredAt()))
                .map((row, metadata) -> text(row, "evaluator_code"))
                .one()
                .flatMap(this::findDefinition)
                .switchIfEmpty(conflict("PUSH_EVALUATOR_TEMPLATE_EXISTS"));
    }

    private Mono<StoredTemplateVersion> replayVersion(
            AppendTemplateVersionCommand command
    ) {
        return database.sql("""
                        SELECT id, request_fingerprint
                          FROM push_evaluator_template_versions
                         WHERE evaluator_code = :evaluatorCode
                           AND idempotency_key_hash = :idempotencyKeyHash
                        """)
                .bind("evaluatorCode", command.evaluatorCode())
                .bind("idempotencyKeyHash", command.idempotencyKeyHash())
                .map((row, metadata) -> new VersionReplay(
                        uuid(row, "id"),
                        text(row, "request_fingerprint")
                ))
                .one()
                .flatMap(replay -> {
                    if (!replay.requestFingerprint().equals(
                            command.requestFingerprint()
                    )) {
                        return conflict("IDEMPOTENCY_KEY_REUSED");
                    }
                    return findVersion(
                            command.evaluatorCode(),
                            replay.versionId()
                    );
                });
    }

    private Mono<StoredTemplateDefinition> lockDefinition(String code) {
        return database.sql("""
                        SELECT evaluator_code, family_code, label, description,
                               lifecycle_state, definition_revision,
                               current_version_id, production_version_id,
                               created_by, created_at, updated_by, updated_at
                          FROM push_evaluator_template_definitions
                         WHERE evaluator_code = :evaluatorCode
                         FOR UPDATE
                        """)
                .bind("evaluatorCode", code)
                .map((row, metadata) -> definition(row))
                .one();
    }

    private Mono<StoredTemplateDefinition> validateAppend(
            StoredTemplateDefinition definition,
            AppendTemplateVersionCommand command
    ) {
        if (definition.definitionRevision()
                != command.expectedDefinitionRevision()) {
            return precondition("PUSH_EVALUATOR_TEMPLATE_REVISION_CONFLICT");
        }
        UUID current = definition.currentVersionId();
        if (!Objects.equals(current, command.baseVersionId())) {
            return precondition("PUSH_EVALUATOR_TEMPLATE_BASE_CONFLICT");
        }
        return Mono.just(definition);
    }

    private Mono<StoredTemplateDefinition> validateLabelMove(
            StoredTemplateDefinition definition,
            MoveTemplateLabelCommand command
    ) {
        if (definition.definitionRevision()
                != command.expectedDefinitionRevision()) {
            return precondition("PUSH_EVALUATOR_TEMPLATE_REVISION_CONFLICT");
        }
        return Mono.just(definition);
    }

    private Mono<StoredTemplateDefinition> validateActivation(
            StoredTemplateDefinition definition,
            ActivateTemplateDefinitionCommand command
    ) {
        if (definition.definitionRevision()
                != command.expectedDefinitionRevision()) {
            return precondition("PUSH_EVALUATOR_TEMPLATE_REVISION_CONFLICT");
        }
        if (!Objects.equals(
                definition.currentVersionId(),
                command.versionId()
        ) || !Objects.equals(
                definition.productionVersionId(),
                command.versionId()
        )) {
            return precondition(
                    "PUSH_EVALUATOR_TEMPLATE_ACTIVATION_VERSION_CONFLICT"
            );
        }
        if (definition.lifecycleState() != LifecycleState.DRAFT
                && definition.lifecycleState() != LifecycleState.ACTIVE) {
            return conflict("PUSH_EVALUATOR_TEMPLATE_NOT_ACTIVATABLE");
        }
        return Mono.just(definition);
    }

    private Mono<Integer> nextVersionNumber(String evaluatorCode) {
        return database.sql("""
                        SELECT COALESCE(MAX(version_number), 0) + 1 AS next
                          FROM push_evaluator_template_versions
                         WHERE evaluator_code = :evaluatorCode
                        """)
                .bind("evaluatorCode", evaluatorCode)
                .map((row, metadata) -> requiredNumber(row, "next"))
                .one();
    }

    private Mono<Void> insertVersion(
            AppendTemplateVersionCommand command,
            int version
    ) {
        GenericExecuteSpec sql = database.sql("""
                        INSERT INTO push_evaluator_template_versions (
                            id, evaluator_code, version_number,
                            base_version_id, content_version, content_json,
                            compiled_prompt, content_digest, prompt_digest,
                            model_configuration_json,
                            runtime_configuration_json, lint_issues_json,
                            idempotency_key_hash, request_fingerprint,
                            created_by, created_at
                        ) VALUES (
                            :versionId, :evaluatorCode, :versionNumber,
                            :baseVersionId, :contentVersion, :contentJson,
                            :compiledPrompt, :contentDigest, :promptDigest,
                            :modelConfigurationJson,
                            :runtimeConfigurationJson, :lintIssuesJson,
                            :idempotencyKeyHash, :requestFingerprint,
                            :actorId, :occurredAt
                        )
                        """)
                .bind("versionId", command.versionId())
                .bind("evaluatorCode", command.evaluatorCode())
                .bind("versionNumber", version)
                .bind("contentVersion", command.content().contentVersion())
                .bind("contentJson", json(command.content()))
                .bind("compiledPrompt", command.compiledPrompt())
                .bind("contentDigest", command.contentDigest())
                .bind("promptDigest", command.promptDigest())
                .bind(
                        "modelConfigurationJson",
                        json(command.modelConfiguration())
                )
                .bind(
                        "runtimeConfigurationJson",
                        json(command.runtimeConfiguration())
                )
                .bind("lintIssuesJson", json(command.lintIssues()))
                .bind("idempotencyKeyHash", command.idempotencyKeyHash())
                .bind("requestFingerprint", command.requestFingerprint())
                .bind("actorId", command.actorId())
                .bind("occurredAt", at(command.occurredAt()));
        sql = bindNullable(sql, "baseVersionId", command.baseVersionId());
        return sql.fetch().rowsUpdated().then();
    }

    private Mono<Void> moveCurrent(AppendTemplateVersionCommand command) {
        return database.sql("""
                        UPDATE push_evaluator_template_definitions
                           SET current_version_id = :versionId,
                               definition_revision = definition_revision + 1,
                               updated_by = :actorId,
                               updated_at = :occurredAt
                         WHERE evaluator_code = :evaluatorCode
                           AND definition_revision = :expectedRevision
                        """)
                .bind("versionId", command.versionId())
                .bind("actorId", command.actorId())
                .bind("occurredAt", at(command.occurredAt()))
                .bind("evaluatorCode", command.evaluatorCode())
                .bind("expectedRevision", command.expectedDefinitionRevision())
                .fetch()
                .rowsUpdated()
                .filter(count -> count == 1)
                .switchIfEmpty(precondition(
                        "PUSH_EVALUATOR_TEMPLATE_REVISION_CONFLICT"
                ))
                .then();
    }

    private Mono<Boolean> versionExists(String code, UUID versionId) {
        return database.sql("""
                        SELECT EXISTS (
                            SELECT 1
                              FROM push_evaluator_template_versions
                             WHERE evaluator_code = :evaluatorCode
                               AND id = :versionId
                        ) AS present
                        """)
                .bind("evaluatorCode", code)
                .bind("versionId", versionId)
                .map((row, metadata) -> Boolean.TRUE.equals(
                        row.get("present", Boolean.class)
                ))
                .one();
    }

    private boolean labelAlreadyPoints(
            StoredTemplateDefinition definition,
            MoveTemplateLabelCommand command
    ) {
        return switch (command.label()) {
            case LATEST -> Objects.equals(
                    definition.currentVersionId(),
                    command.versionId()
            );
            case PRODUCTION -> Objects.equals(
                    definition.productionVersionId(),
                    command.versionId()
            );
        };
    }

    private Mono<StoredTemplateDefinition> updateLabel(
            MoveTemplateLabelCommand command
    ) {
        String pointer = command.label() == PromptVersionLabel.LATEST
                ? "current_version_id" : "production_version_id";
        return database.sql("""
                        UPDATE push_evaluator_template_definitions
                           SET %s = :versionId,
                               definition_revision = definition_revision + 1,
                               updated_by = :actorId,
                               updated_at = :occurredAt
                         WHERE evaluator_code = :evaluatorCode
                           AND definition_revision = :expectedRevision
                        RETURNING evaluator_code, family_code, label,
                                  description, lifecycle_state,
                                  definition_revision, current_version_id,
                                  production_version_id, created_by,
                                  created_at, updated_by, updated_at
                        """.formatted(pointer))
                .bind("versionId", command.versionId())
                .bind("actorId", command.actorId())
                .bind("occurredAt", at(command.occurredAt()))
                .bind("evaluatorCode", command.evaluatorCode())
                .bind("expectedRevision", command.expectedDefinitionRevision())
                .map((row, metadata) -> definition(row))
                .one()
                .switchIfEmpty(precondition(
                        "PUSH_EVALUATOR_TEMPLATE_REVISION_CONFLICT"
                ));
    }

    private Mono<StoredTemplateDefinition> updateActivation(
            ActivateTemplateDefinitionCommand command
    ) {
        return database.sql("""
                        UPDATE push_evaluator_template_definitions
                           SET lifecycle_state = 'ACTIVE',
                               definition_revision = definition_revision + 1,
                               updated_by = :actorId,
                               updated_at = :occurredAt
                         WHERE evaluator_code = :evaluatorCode
                           AND lifecycle_state = 'DRAFT'
                           AND definition_revision = :expectedRevision
                           AND current_version_id = :versionId
                           AND production_version_id = :versionId
                        RETURNING evaluator_code, family_code, label,
                                  description, lifecycle_state,
                                  definition_revision, current_version_id,
                                  production_version_id, created_by,
                                  created_at, updated_by, updated_at
                        """)
                .bind("actorId", command.actorId())
                .bind("occurredAt", at(command.occurredAt()))
                .bind("evaluatorCode", command.evaluatorCode())
                .bind(
                        "expectedRevision",
                        command.expectedDefinitionRevision()
                )
                .bind("versionId", command.versionId())
                .map((row, metadata) -> definition(row))
                .one()
                .switchIfEmpty(precondition(
                        "PUSH_EVALUATOR_TEMPLATE_ACTIVATION_CONFLICT"
                ));
    }

    private Flux<StoredTemplateVersion> versionQuery(
            String predicate,
            String evaluatorCode,
            UUID versionId
    ) {
        GenericExecuteSpec sql = database.sql("""
                        SELECT %s
                          FROM push_evaluator_template_definitions definition
                          JOIN push_evaluator_template_versions version
                            ON version.evaluator_code =
                               definition.evaluator_code
                        %s
                        """.formatted(VERSION_COLUMNS, predicate))
                .bind("evaluatorCode", evaluatorCode);
        if (versionId != null) {
            sql = sql.bind("versionId", versionId);
        }
        return sql.map((row, metadata) -> version(row)).all();
    }

    private StoredTemplateDefinition definition(Row row) {
        return new StoredTemplateDefinition(
                text(row, "evaluator_code"),
                text(row, "family_code"),
                text(row, "label"),
                text(row, "description"),
                enumeration(row, "lifecycle_state", LifecycleState.class),
                requiredLong(row, "definition_revision"),
                optionalUuid(row, "current_version_id"),
                optionalUuid(row, "production_version_id"),
                text(row, "created_by"),
                instant(row, "created_at"),
                text(row, "updated_by"),
                instant(row, "updated_at")
        );
    }

    private StoredTemplateVersion version(Row row) {
        StoredTemplateDefinition definition = new StoredTemplateDefinition(
                text(row, "evaluator_code"),
                text(row, "family_code"),
                text(row, "label"),
                text(row, "description"),
                enumeration(row, "lifecycle_state", LifecycleState.class),
                requiredLong(row, "definition_revision"),
                optionalUuid(row, "current_version_id"),
                optionalUuid(row, "production_version_id"),
                text(row, "definition_created_by"),
                instant(row, "definition_created_at"),
                text(row, "updated_by"),
                instant(row, "updated_at")
        );
        return new StoredTemplateVersion(
                definition,
                uuid(row, "template_version_id"),
                requiredNumber(row, "version_number"),
                optionalUuid(row, "base_version_id"),
                read(row, "content_json", TemplateContent.class),
                text(row, "compiled_prompt"),
                text(row, "content_digest"),
                text(row, "prompt_digest"),
                read(
                        row,
                        "model_configuration_json",
                        ModelConfiguration.class
                ),
                read(
                        row,
                        "runtime_configuration_json",
                        RuntimeConfiguration.class
                ),
                read(row, "lint_issues_json", LINT_ISSUES),
                Boolean.TRUE.equals(row.get("is_current", Boolean.class)),
                Boolean.TRUE.equals(row.get("is_production", Boolean.class)),
                text(row, "version_created_by"),
                instant(row, "version_created_at")
        );
    }

    private Mono<Void> advisoryLock(String scope) {
        return database.sql("""
                        SELECT pg_advisory_xact_lock(
                            hashtextextended(:scope, 0)
                        )
                        """)
                .bind("scope", "push-evaluator-template:" + scope)
                .fetch()
                .all()
                .then();
    }

    private Json json(Object value) {
        try {
            return Json.of(objectMapper.writeValueAsString(value));
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Evaluator template JSON cannot be written",
                    error
            );
        }
    }

    private <T> T read(Row row, String column, Class<T> type) {
        try {
            return objectMapper.readValue(jsonText(row, column), type);
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Evaluator template JSON cannot be read: " + column,
                    error
            );
        }
    }

    private <T> T read(
            Row row,
            String column,
            TypeReference<T> type
    ) {
        try {
            return objectMapper.readValue(jsonText(row, column), type);
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Evaluator template JSON cannot be read: " + column,
                    error
            );
        }
    }

    private static String jsonText(Row row, String column) {
        Json value = row.get(column, Json.class);
        if (value != null) {
            return value.asString();
        }
        return text(row, column);
    }

    private static GenericExecuteSpec bindNullable(
            GenericExecuteSpec sql,
            String name,
            UUID value
    ) {
        return value == null
                ? sql.bindNull(name, UUID.class)
                : sql.bind(name, value);
    }

    private static OffsetDateTime at(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        if (value == null) {
            throw new IllegalStateException(column + " is missing");
        }
        return value.toInstant();
    }

    private static UUID uuid(Row row, String column) {
        UUID value = row.get(column, UUID.class);
        if (value == null) {
            throw new IllegalStateException(column + " is missing");
        }
        return value;
    }

    private static UUID optionalUuid(Row row, String column) {
        return row.get(column, UUID.class);
    }

    private static String text(Row row, String column) {
        String value = row.get(column, String.class);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(column + " is missing");
        }
        return value;
    }

    private static int requiredNumber(Row row, String column) {
        Number value = row.get(column, Number.class);
        if (value == null) {
            throw new IllegalStateException(column + " is missing");
        }
        return value.intValue();
    }

    private static long requiredLong(Row row, String column) {
        Number value = row.get(column, Number.class);
        if (value == null) {
            throw new IllegalStateException(column + " is missing");
        }
        return value.longValue();
    }

    private static <T extends Enum<T>> T enumeration(
            Row row,
            String column,
            Class<T> type
    ) {
        return Enum.valueOf(type, text(row, column));
    }

    private static <T> Mono<T> conflict(String reason) {
        return Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.CONFLICT,
                reason
        ));
    }

    private static <T> Mono<T> precondition(String reason) {
        return Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.PRECONDITION_FAILED,
                reason
        ));
    }

    private static <T> Mono<T> notFound() {
        return Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.NOT_FOUND,
                "PUSH_EVALUATOR_TEMPLATE_NOT_FOUND"
        ));
    }

    private record Replay(
            String evaluatorCode,
            String requestFingerprint
    ) {
    }

    private record VersionReplay(
            UUID versionId,
            String requestFingerprint
    ) {
    }
}
