package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.ArchiveGlobalEvaluatorDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.GlobalEvaluatorVersionLabel;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptLintContracts.EvaluatorPromptSlotLintIssue;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorContent;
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

/**
 * PostgreSQL owner for global immutable evaluator versions.
 */
@Repository
public class PostgresPushGlobalEvaluatorRepository
    implements PushGlobalEvaluatorPort {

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

    public PostgresPushGlobalEvaluatorRepository(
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
    public Flux<StoredGlobalEvaluatorDefinition> listDefinitions() {
        return database.sql("""
                SELECT definition.evaluator_code,
                       definition.family_code,
                       definition.label,
                       definition.description,
                       definition.lifecycle_state,
                       definition.definition_revision,
                       definition.current_version_id,
                       definition.production_version_id,
                       definition.created_by,
                       definition.created_at,
                       definition.updated_by,
                       definition.updated_at,
                       current_version.runtime_configuration_json
                           ->> 'mechanism' AS execution_mechanism
                  FROM push_evaluator_template_definitions definition
                  LEFT JOIN push_evaluator_template_versions current_version
                    ON current_version.id = definition.current_version_id
                   AND current_version.evaluator_code =
                       definition.evaluator_code
                 ORDER BY lower(definition.label),
                          definition.evaluator_code
                """)
            .map((row, metadata) -> definitionWithMechanism(row))
            .all();
    }

    @Override
    public Mono<StoredGlobalEvaluatorDefinition> findDefinition(
        String evaluatorCode
    ) {
        return database.sql("""
                SELECT definition.evaluator_code,
                       definition.family_code,
                       definition.label,
                       definition.description,
                       definition.lifecycle_state,
                       definition.definition_revision,
                       definition.current_version_id,
                       definition.production_version_id,
                       definition.created_by,
                       definition.created_at,
                       definition.updated_by,
                       definition.updated_at,
                       current_version.runtime_configuration_json
                           ->> 'mechanism' AS execution_mechanism
                  FROM push_evaluator_template_definitions definition
                  LEFT JOIN push_evaluator_template_versions current_version
                    ON current_version.id = definition.current_version_id
                   AND current_version.evaluator_code =
                       definition.evaluator_code
                 WHERE definition.evaluator_code = :evaluatorCode
                """)
            .bind("evaluatorCode", evaluatorCode)
            .map((row, metadata) -> definitionWithMechanism(row))
            .one();
    }

    @Override
    public Flux<StoredGlobalEvaluatorVersion> findHistory(String evaluatorCode) {
        return versionQuery("""
            WHERE definition.evaluator_code = :evaluatorCode
              AND (
                    version.content_json ->> 'contentVersion' NOT IN (
                        'push-evaluator-template-content-v3',
                        'push-evaluator-template-content-v4',
                        'push-evaluator-template-content-v5'
                    )
                    OR (
                        version.content_json ->> 'contentVersion'
                            <> 'push-evaluator-template-content-v5'
                        AND
                        jsonb_path_exists(
                            version.content_json,
                            '$.examples[*] ? (@.kind == "GOOD")'
                        )
                        AND jsonb_path_exists(
                            version.content_json,
                            '$.examples[*] ? (@.kind == "BAD")'
                        )
                        AND jsonb_path_exists(
                            version.content_json,
                            '$.examples[*] ? (@.kind == "BOUNDARY")'
                        )
                        AND coalesce(length(version.content_json #>>
                            '{rendererConfiguration,anchorTemplate}'), 0)
                            BETWEEN 1 AND 1000
                        AND coalesce(length(version.content_json #>>
                            '{rendererConfiguration,missingContextDecisions,noContextRequired}'), 0)
                            BETWEEN 1 AND 1000
                        AND coalesce(length(version.content_json #>>
                            '{rendererConfiguration,missingContextDecisions,notApplicable}'), 0)
                            BETWEEN 1 AND 1000
                        AND coalesce(length(version.content_json #>>
                            '{rendererConfiguration,missingContextDecisions,review}'), 0)
                            BETWEEN 1 AND 1000
                        AND coalesce(length(version.content_json #>>
                            '{rendererConfiguration,missingContextDecisions,reviewFactCheck}'), 0)
                            BETWEEN 1 AND 1000
                        AND coalesce(length(version.content_json #>>
                            '{rendererConfiguration,missingContextDecisions,deferred}'), 0)
                            BETWEEN 1 AND 1000
                        AND (
                            version.content_json ->> 'contentVersion'
                                <> 'push-evaluator-template-content-v4'
                            OR (
                                version.content_json #>>
                                    '{sourceTrace,traceVersion}'
                                    = 'push-evaluator-source-trace-v1'
                                AND CASE
                                    WHEN jsonb_typeof(version.content_json #>
                                        '{sourceTrace,sourceClauseIds}') = 'array'
                                    THEN jsonb_array_length(version.content_json #>
                                        '{sourceTrace,sourceClauseIds}')
                                        BETWEEN 1 AND 32
                                        AND NOT EXISTS (
                                            SELECT 1
                                              FROM jsonb_array_elements_text(
                                                  version.content_json #>
                                                  '{sourceTrace,sourceClauseIds}'
                                              ) AS clause(value)
                                             WHERE clause.value !~ (
                                                 '^(?:(?:PUSH|BRAND|CORPUS|'
                                                 || 'REMARKS|SAMOKAT_[0-9]{8})'
                                                 || '-[0-9]{3}|SAMOKAT-'
                                                 || '[0-9]{8}-[A-Z]'
                                                 || '[A-Z0-9-]{2,80}|E13-D'
                                                 || '[0-9]{2})$'
                                             )
                                        )
                                        AND (
                                            SELECT count(*) = count(
                                                DISTINCT clause.value
                                            )
                                              FROM jsonb_array_elements_text(
                                                  version.content_json #>
                                                  '{sourceTrace,sourceClauseIds}'
                                              ) AS clause(value)
                                        )
                                    ELSE false
                                END
                                AND CASE
                                    WHEN jsonb_typeof(version.content_json #>
                                        '{sourceTrace,sourceDigests}') = 'array'
                                    THEN jsonb_array_length(version.content_json #>
                                        '{sourceTrace,sourceDigests}')
                                        BETWEEN 1 AND 3
                                        AND NOT EXISTS (
                                            SELECT 1
                                              FROM jsonb_array_elements_text(
                                                  version.content_json #>
                                                  '{sourceTrace,sourceDigests}'
                                              ) AS source_digest(value)
                                             WHERE source_digest.value !~
                                                 '^[0-9a-f]{64}$'
                                        )
                                        AND (
                                            SELECT count(*) = count(
                                                DISTINCT source_digest.value
                                            )
                                              FROM jsonb_array_elements_text(
                                                  version.content_json #>
                                                  '{sourceTrace,sourceDigests}'
                                              ) AS source_digest(value)
                                        )
                                    ELSE false
                                END
                            )
                        )
                    )
                    OR (
                        version.content_json ->> 'contentVersion' =
                            'push-evaluator-template-content-v5'
                        AND jsonb_typeof(version.content_json -> 'examples')
                            = 'array'
                        AND jsonb_array_length(
                            version.content_json -> 'examples'
                        ) = 0
                        AND version.content_json #>> '{rendererConfiguration,configurationVersion}'
                            = 'push-evaluator-template-renderer-configuration-v3'
                        AND coalesce(length(version.content_json #>>
                            '{rendererConfiguration,anchorTemplate}'), 0)
                            BETWEEN 1 AND 1000
                        AND coalesce(length(version.content_json #>>
                            '{rendererConfiguration,missingContextDecisions,noContextRequired}'), 0)
                            BETWEEN 1 AND 1000
                        AND coalesce(length(version.content_json #>>
                            '{rendererConfiguration,missingContextDecisions,notApplicable}'), 0)
                            BETWEEN 1 AND 1000
                        AND coalesce(length(version.content_json #>>
                            '{rendererConfiguration,missingContextDecisions,review}'), 0)
                            BETWEEN 1 AND 1000
                        AND coalesce(length(version.content_json #>>
                            '{rendererConfiguration,missingContextDecisions,reviewFactCheck}'), 0)
                            BETWEEN 1 AND 1000
                        AND coalesce(length(version.content_json #>>
                            '{rendererConfiguration,missingContextDecisions,deferred}'), 0)
                            BETWEEN 1 AND 1000
                        AND version.content_json #>> '{sourceTrace,traceVersion}'
                            = 'push-evaluator-source-trace-v1'
                        AND jsonb_typeof(version.content_json #>
                            '{sourceTrace,sourceClauseIds}') = 'array'
                        AND jsonb_array_length(version.content_json #>
                            '{sourceTrace,sourceClauseIds}') BETWEEN 1 AND 32
                        AND NOT EXISTS (
                            SELECT 1
                              FROM jsonb_array_elements_text(
                                  version.content_json #>
                                  '{sourceTrace,sourceClauseIds}'
                              ) AS clause(value)
                             WHERE clause.value !~ (
                                 '^(?:(?:PUSH|BRAND|CORPUS|REMARKS|'
                                 || 'SAMOKAT_[0-9]{8})-[0-9]{3}|SAMOKAT-'
                                 || '[0-9]{8}-[A-Z][A-Z0-9-]{2,80}|E13-D'
                                 || '[0-9]{2})$'
                             )
                        )
                        AND (
                            SELECT count(*) = count(DISTINCT clause.value)
                              FROM jsonb_array_elements_text(
                                  version.content_json #>
                                  '{sourceTrace,sourceClauseIds}'
                              ) AS clause(value)
                        )
                        AND jsonb_typeof(version.content_json #>
                            '{sourceTrace,sourceDigests}') = 'array'
                        AND jsonb_array_length(version.content_json #>
                            '{sourceTrace,sourceDigests}') BETWEEN 1 AND 3
                        AND NOT EXISTS (
                            SELECT 1
                              FROM jsonb_array_elements_text(
                                  version.content_json #>
                                  '{sourceTrace,sourceDigests}'
                              ) AS source_digest(value)
                             WHERE source_digest.value !~ '^[0-9a-f]{64}$'
                        )
                        AND (
                            SELECT count(*) = count(
                                DISTINCT source_digest.value
                            )
                              FROM jsonb_array_elements_text(
                                  version.content_json #>
                                  '{sourceTrace,sourceDigests}'
                              ) AS source_digest(value)
                        )
                    )
                  )
            ORDER BY version.version_number DESC
            """, evaluatorCode, null);
    }

    @Override
    public Mono<StoredGlobalEvaluatorVersion> findVersion(
        String evaluatorCode,
        UUID versionId
    ) {
        return versionQuery("""
            WHERE definition.evaluator_code = :evaluatorCode
              AND version.id = :versionId
            """, evaluatorCode, versionId).singleOrEmpty();
    }

    @Override
    public Mono<StoredGlobalEvaluatorVersion> findProduction(String evaluatorCode) {
        return versionQuery("""
            WHERE definition.evaluator_code = :evaluatorCode
              AND version.id = definition.production_version_id
            """, evaluatorCode, null).singleOrEmpty();
    }

    @Override
    public Mono<StoredGlobalEvaluatorDefinition> createDefinition(
        CreateGlobalEvaluatorDefinitionCommand command
    ) {
        Mono<StoredGlobalEvaluatorDefinition> operation = advisoryLock(
            "definition:" + command.idempotencyKeyHash()
        ).then(replayDefinition(command))
            .switchIfEmpty(insertDefinition(command));
        return transactions.transactional(operation);
    }

    @Override
    public Mono<StoredGlobalEvaluatorDefinition> updateDefinition(
        UpdateGlobalEvaluatorDefinitionCommand command
    ) {
        Mono<StoredGlobalEvaluatorDefinition> operation = advisoryLock(
            "definition-metadata:" + command.evaluatorCode()
        ).then(lockDefinition(command.evaluatorCode())
            .switchIfEmpty(notFound())
            .flatMap(definition -> validateDefinitionUpdate(
                definition,
                command
            ))
            .flatMap(definition -> definition.label().equals(command.label())
                && definition.description().equals(command.description())
                ? Mono.just(definition)
                : updateDefinitionRow(command)));
        return transactions.transactional(operation);
    }

    @Override
    public Mono<StoredGlobalEvaluatorVersion> appendVersion(
        AppendGlobalEvaluatorVersionCommand command
    ) {
        Mono<StoredGlobalEvaluatorVersion> operation = advisoryLock(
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
    public Mono<StoredGlobalEvaluatorDefinition> moveLabel(
        MoveGlobalEvaluatorLabelCommand command
    ) {
        Mono<StoredGlobalEvaluatorDefinition> operation = advisoryLock(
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
    public Mono<StoredGlobalEvaluatorDefinition> activate(
        ActivateGlobalEvaluatorDefinitionCommand command
    ) {
        Mono<StoredGlobalEvaluatorDefinition> operation = advisoryLock(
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

    @Override
    public Mono<StoredGlobalEvaluatorDefinition> archive(
        ArchiveGlobalEvaluatorDefinitionCommand command
    ) {
        Mono<StoredGlobalEvaluatorDefinition> operation = advisoryLock(
            "archive:" + command.evaluatorCode()
        ).then(lockDefinition(command.evaluatorCode())
            .switchIfEmpty(notFound())
            .flatMap(definition -> {
                if (definition.definitionRevision()
                    != command.expectedDefinitionRevision()) {
                    return precondition(
                        "PUSH_GLOBAL_EVALUATOR_REVISION_CONFLICT"
                    );
                }
                if (definition.lifecycleState() != LifecycleState.ACTIVE) {
                    return conflict(
                        "PUSH_GLOBAL_EVALUATOR_NOT_ARCHIVABLE"
                    );
                }
                return updateArchive(command);
            }));
        return transactions.transactional(operation);
    }

    @Override
    public Mono<StoredGlobalEvaluatorDefinition> deleteDefinition(
        DeleteGlobalEvaluatorDefinitionCommand command
    ) {
        Mono<StoredGlobalEvaluatorDefinition> operation = advisoryLock(
            "delete:" + command.evaluatorCode()
        ).then(lockDefinition(command.evaluatorCode())
            .switchIfEmpty(notFound())
            .flatMap(definition -> validateDelete(
                definition,
                command
            ))
            .flatMap(definition -> hasVersions(command.evaluatorCode())
                .flatMap(hasVersions -> hasVersions
                    ? conflict(
                        "PUSH_GLOBAL_EVALUATOR_DELETE_REQUIRES_EMPTY_DRAFT"
                    )
                    : deleteDefinitionRow(command).thenReturn(definition))));
        return transactions.transactional(operation);
    }

    private Mono<StoredGlobalEvaluatorDefinition> replayDefinition(
        CreateGlobalEvaluatorDefinitionCommand command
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

    private Mono<StoredGlobalEvaluatorDefinition> insertDefinition(
        CreateGlobalEvaluatorDefinitionCommand command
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
            .switchIfEmpty(conflict("PUSH_GLOBAL_EVALUATOR_EXISTS"));
    }

    private Mono<StoredGlobalEvaluatorVersion> replayVersion(
        AppendGlobalEvaluatorVersionCommand command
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

    private Mono<StoredGlobalEvaluatorDefinition> lockDefinition(String code) {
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

    private Mono<StoredGlobalEvaluatorDefinition> validateAppend(
        StoredGlobalEvaluatorDefinition definition,
        AppendGlobalEvaluatorVersionCommand command
    ) {
        if (definition.definitionRevision()
            != command.expectedDefinitionRevision()) {
            return precondition("PUSH_GLOBAL_EVALUATOR_REVISION_CONFLICT");
        }
        UUID current = definition.currentVersionId();
        if (!Objects.equals(current, command.baseVersionId())) {
            return precondition("PUSH_GLOBAL_EVALUATOR_BASE_CONFLICT");
        }
        return Mono.just(definition);
    }

    private Mono<StoredGlobalEvaluatorDefinition> validateDefinitionUpdate(
        StoredGlobalEvaluatorDefinition definition,
        UpdateGlobalEvaluatorDefinitionCommand command
    ) {
        if (definition.definitionRevision()
            != command.expectedDefinitionRevision()) {
            return precondition("PUSH_GLOBAL_EVALUATOR_REVISION_CONFLICT");
        }
        return Mono.just(definition);
    }

    private Mono<StoredGlobalEvaluatorDefinition> validateLabelMove(
        StoredGlobalEvaluatorDefinition definition,
        MoveGlobalEvaluatorLabelCommand command
    ) {
        if (definition.definitionRevision()
            != command.expectedDefinitionRevision()) {
            return precondition("PUSH_GLOBAL_EVALUATOR_REVISION_CONFLICT");
        }
        return Mono.just(definition);
    }

    private Mono<StoredGlobalEvaluatorDefinition> validateActivation(
        StoredGlobalEvaluatorDefinition definition,
        ActivateGlobalEvaluatorDefinitionCommand command
    ) {
        if (definition.definitionRevision()
            != command.expectedDefinitionRevision()) {
            return precondition("PUSH_GLOBAL_EVALUATOR_REVISION_CONFLICT");
        }
        if (!Objects.equals(
            definition.currentVersionId(),
            command.versionId()
        ) || !Objects.equals(
            definition.productionVersionId(),
            command.versionId()
        )) {
            return precondition(
                "PUSH_GLOBAL_EVALUATOR_ACTIVATION_VERSION_CONFLICT"
            );
        }
        if (definition.lifecycleState() != LifecycleState.DRAFT
            && definition.lifecycleState() != LifecycleState.ACTIVE) {
            return conflict("PUSH_GLOBAL_EVALUATOR_NOT_ACTIVATABLE");
        }
        return Mono.just(definition);
    }

    private Mono<StoredGlobalEvaluatorDefinition> validateDelete(
        StoredGlobalEvaluatorDefinition definition,
        DeleteGlobalEvaluatorDefinitionCommand command
    ) {
        if (definition.definitionRevision()
            != command.expectedDefinitionRevision()) {
            return precondition("PUSH_GLOBAL_EVALUATOR_REVISION_CONFLICT");
        }
        if (definition.lifecycleState() != LifecycleState.DRAFT
            || definition.currentVersionId() != null
            || definition.productionVersionId() != null) {
            return conflict(
                "PUSH_GLOBAL_EVALUATOR_DELETE_REQUIRES_EMPTY_DRAFT"
            );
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
        AppendGlobalEvaluatorVersionCommand command,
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

    private Mono<Void> moveCurrent(AppendGlobalEvaluatorVersionCommand command) {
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
                "PUSH_GLOBAL_EVALUATOR_REVISION_CONFLICT"
            ))
            .then();
    }

    private Mono<StoredGlobalEvaluatorDefinition> updateDefinitionRow(
        UpdateGlobalEvaluatorDefinitionCommand command
    ) {
        return database.sql("""
                UPDATE push_evaluator_template_definitions
                   SET label = :label,
                       description = :description,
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
                """)
            .bind("label", command.label())
            .bind("description", command.description())
            .bind("actorId", command.actorId())
            .bind("occurredAt", at(command.occurredAt()))
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("expectedRevision", command.expectedDefinitionRevision())
            .map((row, metadata) -> definition(row))
            .one()
            .switchIfEmpty(precondition(
                "PUSH_GLOBAL_EVALUATOR_REVISION_CONFLICT"
            ));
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

    private Mono<Boolean> hasVersions(String evaluatorCode) {
        return database.sql("""
                SELECT EXISTS (
                    SELECT 1
                      FROM push_evaluator_template_versions
                     WHERE evaluator_code = :evaluatorCode
                ) AS present
                """)
            .bind("evaluatorCode", evaluatorCode)
            .map((row, metadata) -> Boolean.TRUE.equals(
                row.get("present", Boolean.class)
            ))
            .one();
    }

    private Mono<Void> deleteDefinitionRow(
        DeleteGlobalEvaluatorDefinitionCommand command
    ) {
        return database.sql("""
                DELETE FROM push_evaluator_template_definitions
                 WHERE evaluator_code = :evaluatorCode
                   AND lifecycle_state = 'DRAFT'
                   AND definition_revision = :expectedRevision
                   AND current_version_id IS NULL
                   AND production_version_id IS NULL
                """)
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("expectedRevision", command.expectedDefinitionRevision())
            .fetch()
            .rowsUpdated()
            .filter(count -> count == 1)
            .switchIfEmpty(precondition(
                "PUSH_GLOBAL_EVALUATOR_REVISION_CONFLICT"
            ))
            .then();
    }

    private boolean labelAlreadyPoints(
        StoredGlobalEvaluatorDefinition definition,
        MoveGlobalEvaluatorLabelCommand command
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

    private Mono<StoredGlobalEvaluatorDefinition> updateLabel(
        MoveGlobalEvaluatorLabelCommand command
    ) {
        String pointer = command.label() == GlobalEvaluatorVersionLabel.LATEST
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
                "PUSH_GLOBAL_EVALUATOR_REVISION_CONFLICT"
            ));
    }

    private Mono<StoredGlobalEvaluatorDefinition> updateActivation(
        ActivateGlobalEvaluatorDefinitionCommand command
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
                "PUSH_GLOBAL_EVALUATOR_ACTIVATION_CONFLICT"
            ));
    }

    private Mono<StoredGlobalEvaluatorDefinition> updateArchive(
        ArchiveGlobalEvaluatorDefinitionCommand command
    ) {
        return database.sql("""
                UPDATE push_evaluator_template_definitions
                   SET lifecycle_state = 'ARCHIVED',
                       definition_revision = definition_revision + 1,
                       updated_by = :actorId,
                       updated_at = :occurredAt
                 WHERE evaluator_code = :evaluatorCode
                   AND lifecycle_state = 'ACTIVE'
                   AND definition_revision = :expectedRevision
                RETURNING evaluator_code, family_code, label,
                          description, lifecycle_state,
                          definition_revision, current_version_id,
                          production_version_id, created_by,
                          created_at, updated_by, updated_at
                """)
            .bind("actorId", command.actorId())
            .bind("occurredAt", at(command.occurredAt()))
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("expectedRevision", command.expectedDefinitionRevision())
            .map((row, metadata) -> definition(row))
            .one()
            .switchIfEmpty(precondition(
                "PUSH_GLOBAL_EVALUATOR_ARCHIVE_CONFLICT"
            ));
    }

    private Flux<StoredGlobalEvaluatorVersion> versionQuery(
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

    private StoredGlobalEvaluatorDefinition definition(Row row) {
        return new StoredGlobalEvaluatorDefinition(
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

    private StoredGlobalEvaluatorDefinition definitionWithMechanism(Row row) {
        return new StoredGlobalEvaluatorDefinition(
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
            instant(row, "updated_at"),
            optionalEnumeration(
                row,
                "execution_mechanism",
                ExecutionMechanism.class
            )
        );
    }

    private StoredGlobalEvaluatorVersion version(Row row) {
        StoredGlobalEvaluatorDefinition definition = new StoredGlobalEvaluatorDefinition(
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
        return new StoredGlobalEvaluatorVersion(
            definition,
            uuid(row, "template_version_id"),
            requiredNumber(row, "version_number"),
            optionalUuid(row, "base_version_id"),
            read(row, "content_json", GlobalEvaluatorContent.class),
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
            .bind("scope", "push-global-evaluator:" + scope)
            .fetch()
            .all()
            .then();
    }

    private Json json(Object value) {
        try {
            return Json.of(objectMapper.writeValueAsString(value));
        } catch (Exception error) {
            throw new IllegalStateException(
                "Global evaluator JSON cannot be written",
                error
            );
        }
    }

    private <T> T read(Row row, String column, Class<T> type) {
        try {
            return objectMapper.readValue(jsonText(row, column), type);
        } catch (Exception error) {
            throw new IllegalStateException(
                "Global evaluator JSON cannot be read: " + column,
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
                "Global evaluator JSON cannot be read: " + column,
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

    private static <T extends Enum<T>> T optionalEnumeration(
        Row row,
        String column,
        Class<T> type
    ) {
        String value = row.get(column, String.class);
        return value == null || value.isBlank()
            ? null
            : Enum.valueOf(type, value);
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
            "PUSH_GLOBAL_EVALUATOR_NOT_FOUND"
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
