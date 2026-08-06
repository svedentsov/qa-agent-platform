package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application
        .PushEvaluatorPromptArtifactPort.StoredEvaluatorPromptArtifact;
import com.svedentsov.qa.pushquality.application
        .PushEvaluatorPromptVersionPort;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .EvaluatorPromptArtifactReservation;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .EvaluatorPromptUpdateReplayQuery;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .PublishEvaluatorPromptVersionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .MoveEvaluatorPromptProductionLabelCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .ReserveEvaluatorPromptArtifactCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .StoredEvaluatorPromptDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .StoredEvaluatorPromptVersion;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelBindingMode;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptProtection;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptQualityState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptLintContracts
        .EvaluatorPromptSlotLintIssue;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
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
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PROMPT_AAD_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PROMPT_ENVELOPE_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PROMPT_KEY_VERSION;

/** PostgreSQL owner for immutable evaluator prompt version metadata. */
@Repository
public class PostgresPushEvaluatorPromptVersionRepository
        implements PushEvaluatorPromptVersionPort {

    private static final TypeReference<List<EvaluatorPromptSlotLintIssue>>
            LINT_ISSUES = new TypeReference<>() {
            };

    private static final String VERSION_COLUMNS = """
            definition.project_id,
            definition.evaluator_code,
            definition.definition_revision,
            definition.current_version_id,
            definition.production_version_id,
            version.id AS evaluator_version_id,
            version.version_number,
            version.base_version_id,
            version.prompt_digest,
            version.prompt_artifact_id AS artifact_id,
            artifact.artifact_locator,
            artifact.plaintext_sha256,
            artifact.plaintext_bytes,
            version.protection_json,
            version.quality_state,
            version.lint_issues_json,
            version.model_binding_mode,
            version.model_ref,
            version.model_binding_version,
            version.model_configuration_json,
            version.runtime_configuration_json,
            version.request_fingerprint,
            (definition.current_version_id = version.id) AS is_current,
            (definition.production_version_id = version.id) AS is_production,
            version.created_by,
            version.created_at
            """;

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;
    private final TransactionalOperator transactions;

    public PostgresPushEvaluatorPromptVersionRepository(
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
    public Mono<StoredEvaluatorPromptDefinition> findDefinition(
            UUID projectId,
            String evaluatorCode
    ) {
        return database.sql("""
                        SELECT project_id, evaluator_code, family_code,
                               task_type, definition_revision,
                               current_version_id, production_version_id,
                               created_by, created_at,
                               updated_by, updated_at
                          FROM push_evaluator_prompt_definitions
                         WHERE project_id = :projectId
                           AND evaluator_code = :evaluatorCode
                        """)
                .bind("projectId", projectId)
                .bind("evaluatorCode", evaluatorCode)
                .map((row, metadata) -> definition(row))
                .one();
    }

    @Override
    public Mono<StoredEvaluatorPromptVersion> findCurrent(
            UUID projectId,
            String evaluatorCode
    ) {
        return versionQuery("""
                        WHERE definition.project_id = :projectId
                          AND definition.evaluator_code = :evaluatorCode
                          AND version.id = definition.current_version_id
                        """, projectId, evaluatorCode, null)
                .singleOrEmpty();
    }

    @Override
    public Mono<StoredEvaluatorPromptVersion> findVersion(
            UUID projectId,
            String evaluatorCode,
            UUID versionId
    ) {
        return versionQuery("""
                        WHERE definition.project_id = :projectId
                          AND definition.evaluator_code = :evaluatorCode
                          AND version.id = :versionId
                        """, projectId, evaluatorCode, versionId)
                .singleOrEmpty();
    }

    @Override
    public Flux<StoredEvaluatorPromptVersion> findHistory(
            UUID projectId,
            String evaluatorCode
    ) {
        return versionQuery("""
                        WHERE definition.project_id = :projectId
                          AND definition.evaluator_code = :evaluatorCode
                        ORDER BY version.version_number DESC
                        """, projectId, evaluatorCode, null);
    }

    @Override
    public Mono<EvaluatorPromptArtifactReservation> reserve(
            ReserveEvaluatorPromptArtifactCommand command
    ) {
        Mono<EvaluatorPromptArtifactReservation> operation =
                ensureDefinition(command)
                        .then(lockDefinition(
                                command.projectId(),
                                command.evaluatorCode()
                        ))
                        .filter(definition -> definition.definitionRevision()
                                == command.expectedDefinitionRevision())
                        .filter(definition -> expectedBase(
                                definition,
                                command.baseVersionId()
                        ))
                        .flatMap(definition -> reservation(
                                command,
                                definition
                        ));
        return transactions.transactional(operation);
    }

    @Override
    public Mono<StoredEvaluatorPromptVersion> publish(
            PublishEvaluatorPromptVersionCommand command
    ) {
        EvaluatorPromptUpdateReplayQuery replayQuery =
                new EvaluatorPromptUpdateReplayQuery(
                        command.reservation().projectId(),
                        command.reservation().evaluatorCode(),
                        command.idempotencyKeyHash(),
                        command.requestFingerprint()
                );
        return transactions.transactional(
                advisoryLock(
                        command.reservation().projectId(),
                        command.idempotencyKeyHash()
                ).then(findIdempotentUpdate(replayQuery)
                        .switchIfEmpty(executePublish(command)))
        );
    }

    @Override
    public Mono<StoredEvaluatorPromptVersion> findIdempotentUpdate(
            EvaluatorPromptUpdateReplayQuery query
    ) {
        return database.sql("""
                        SELECT id, request_fingerprint
                          FROM push_evaluator_prompt_versions
                         WHERE project_id = :projectId
                           AND evaluator_code = :evaluatorCode
                           AND idempotency_key_hash = :idempotencyKeyHash
                        """)
                .bind("projectId", query.projectId())
                .bind("evaluatorCode", query.evaluatorCode())
                .bind("idempotencyKeyHash", query.idempotencyKeyHash())
                .map((row, metadata) -> new Replay(
                        requiredUuid(row, "id"),
                        requiredText(row, "request_fingerprint")
                ))
                .one()
                .flatMap(replay -> {
                    if (!replay.requestFingerprint().equals(
                            query.requestFingerprint()
                    )) {
                        return Mono.error(new PushQualityFailure(
                                PushQualityFailure.FailureKind.CONFLICT,
                                "IDEMPOTENCY_KEY_REUSED"
                        ));
                    }
                    return findVersion(
                            query.projectId(),
                            query.evaluatorCode(),
                            replay.versionId()
                    );
                });
    }

    @Override
    public Mono<Void> failReservation(
            UUID projectId,
            UUID reservationToken,
            Instant failedAt
    ) {
        return database.sql("""
                        UPDATE push_evaluator_prompt_artifacts
                           SET lifecycle_state = 'FAILED',
                               failed_at = :failedAt
                         WHERE project_id = :projectId
                           AND reservation_token = :reservationToken
                           AND lifecycle_state = 'RESERVED'
                        """)
                .bind("projectId", projectId)
                .bind("reservationToken", reservationToken)
                .bind("failedAt", timestamp(failedAt))
                .fetch()
                .rowsUpdated()
                .then();
    }

    @Override
    public Mono<StoredEvaluatorPromptDefinition> moveProductionLabel(
            MoveEvaluatorPromptProductionLabelCommand command
    ) {
        Mono<StoredEvaluatorPromptDefinition> operation = lockDefinition(
                        command.projectId(),
                        command.evaluatorCode()
                )
                .filter(definition -> definition.definitionRevision()
                        == command.expectedDefinitionRevision())
                .flatMap(definition -> database.sql("""
                                UPDATE push_evaluator_prompt_definitions
                                   SET production_version_id = :versionId,
                                       definition_revision =
                                           definition_revision + 1,
                                       updated_by = :actorId,
                                       updated_at = :updatedAt
                                 WHERE project_id = :projectId
                                   AND evaluator_code = :evaluatorCode
                                   AND definition_revision = :expectedRevision
                                   AND production_version_id IS DISTINCT FROM
                                       :versionId
                                """)
                        .bind("versionId", command.versionId())
                        .bind("actorId", command.actorId())
                        .bind("updatedAt", timestamp(command.occurredAt()))
                        .bind("projectId", command.projectId())
                        .bind("evaluatorCode", command.evaluatorCode())
                        .bind("expectedRevision",
                                command.expectedDefinitionRevision())
                        .fetch().rowsUpdated()
                        .filter(updated -> updated == 1)
                        .flatMap(ignored -> findDefinition(
                                command.projectId(), command.evaluatorCode())));
        return transactions.transactional(operation);
    }

    private Mono<StoredEvaluatorPromptVersion> executePublish(
            PublishEvaluatorPromptVersionCommand command
    ) {
        EvaluatorPromptArtifactReservation reservation =
                command.reservation();
        return lockDefinition(
                        reservation.projectId(),
                        reservation.evaluatorCode()
                )
                .filter(definition -> definition.definitionRevision()
                        == reservation.expectedDefinitionRevision())
                .filter(definition -> Objects.equals(
                        definition.currentVersionId(),
                        reservation.expectedCurrentVersionId()
                ))
                .flatMap(definition -> publishArtifact(command)
                        .filter(updated -> updated == 1)
                        .flatMap(ignored -> insertVersion(command))
                        .filter(inserted -> inserted == 1)
                        .flatMap(ignored -> updateDefinition(command))
                        .filter(updated -> updated == 1)
                        .flatMap(ignored -> findVersion(
                                        reservation.projectId(),
                                        reservation.evaluatorCode(),
                                        reservation.versionId()
                                )
                        ));
    }

    private Mono<Void> ensureDefinition(
            ReserveEvaluatorPromptArtifactCommand command
    ) {
        return database.sql("""
                        INSERT INTO push_evaluator_prompt_definitions (
                            project_id, evaluator_code, family_code,
                            task_type, definition_revision,
                            current_version_id, production_version_id,
                            created_by, created_at,
                            updated_by, updated_at
                        ) VALUES (
                            :projectId, :evaluatorCode, :familyCode,
                            :taskType, 1, NULL, NULL, :actorId, :occurredAt,
                            :actorId, :occurredAt
                        )
                        ON CONFLICT (project_id, evaluator_code) DO NOTHING
                        """)
                .bind("projectId", command.projectId())
                .bind("evaluatorCode", command.evaluatorCode())
                .bind("familyCode", command.familyCode())
                .bind("taskType", command.taskType().name())
                .bind("actorId", command.actorId())
                .bind("occurredAt", timestamp(command.occurredAt()))
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<StoredEvaluatorPromptDefinition> lockDefinition(
            UUID projectId,
            String evaluatorCode
    ) {
        return database.sql("""
                        SELECT project_id, evaluator_code, family_code,
                               task_type, definition_revision,
                               current_version_id, production_version_id,
                               created_by, created_at,
                               updated_by, updated_at
                          FROM push_evaluator_prompt_definitions
                         WHERE project_id = :projectId
                           AND evaluator_code = :evaluatorCode
                           FOR UPDATE
                        """)
                .bind("projectId", projectId)
                .bind("evaluatorCode", evaluatorCode)
                .map((row, metadata) -> definition(row))
                .one();
    }

    private Mono<EvaluatorPromptArtifactReservation> reservation(
            ReserveEvaluatorPromptArtifactCommand command,
            StoredEvaluatorPromptDefinition definition
    ) {
        long next = definition.currentVersionId() == null
                ? 1
                : definition.definitionRevision();
        if (next > Integer.MAX_VALUE) {
            return Mono.error(new IllegalStateException(
                    "Evaluator prompt version is exhausted"
            ));
        }
        UUID versionId = UUID.randomUUID();
        return insertReservation(command)
                .filter(inserted -> inserted == 1)
                .map(ignored -> new EvaluatorPromptArtifactReservation(
                        command.projectId(),
                        command.evaluatorCode(),
                        command.expectedDefinitionRevision(),
                        definition.currentVersionId(),
                        command.baseVersionId(),
                        (int) next,
                        versionId,
                        command.artifactId(),
                        command.reservationToken(),
                        command.promptDigest(),
                        command.promptBytes()
                ));
    }

    private Mono<Long> insertReservation(
            ReserveEvaluatorPromptArtifactCommand command
    ) {
        return database.sql("""
                        INSERT INTO push_evaluator_prompt_artifacts (
                            id, project_id, evaluator_code,
                            lifecycle_state, artifact_locator,
                            plaintext_sha256, plaintext_bytes,
                            key_version, aad_version, envelope_version,
                            reservation_token, reserved_at,
                            published_at, failed_at
                        ) VALUES (
                            :artifactId, :projectId, :evaluatorCode,
                            'RESERVED', NULL,
                            :promptDigest, :promptBytes,
                            :keyVersion, :aadVersion, :envelopeVersion,
                            :reservationToken, :reservedAt,
                            NULL, NULL
                        )
                        """)
                .bind("artifactId", command.artifactId())
                .bind("projectId", command.projectId())
                .bind("evaluatorCode", command.evaluatorCode())
                .bind("promptDigest", command.promptDigest())
                .bind("promptBytes", command.promptBytes())
                .bind("keyVersion", PROMPT_KEY_VERSION)
                .bind("aadVersion", PROMPT_AAD_VERSION)
                .bind("envelopeVersion", PROMPT_ENVELOPE_VERSION)
                .bind("reservationToken", command.reservationToken())
                .bind("reservedAt", timestamp(command.occurredAt()))
                .fetch()
                .rowsUpdated();
    }

    private Mono<Long> publishArtifact(
            PublishEvaluatorPromptVersionCommand command
    ) {
        EvaluatorPromptArtifactReservation reservation =
                command.reservation();
        StoredEvaluatorPromptArtifact stored = command.storedArtifact();
        return database.sql("""
                        UPDATE push_evaluator_prompt_artifacts
                           SET lifecycle_state = 'PUBLISHED',
                               artifact_locator = :artifactLocator,
                               published_at = :publishedAt
                         WHERE id = :artifactId
                           AND project_id = :projectId
                           AND evaluator_code = :evaluatorCode
                           AND reservation_token = :reservationToken
                           AND lifecycle_state = 'RESERVED'
                           AND plaintext_sha256 = :promptDigest
                           AND plaintext_bytes = :promptBytes
                        """)
                .bind("artifactLocator", stored.locator())
                .bind("publishedAt", timestamp(command.occurredAt()))
                .bind("artifactId", reservation.artifactId())
                .bind("projectId", reservation.projectId())
                .bind("evaluatorCode", reservation.evaluatorCode())
                .bind("reservationToken", reservation.reservationToken())
                .bind("promptDigest", stored.plaintextSha256())
                .bind("promptBytes", stored.plaintextBytes())
                .fetch()
                .rowsUpdated();
    }

    private Mono<Long> insertVersion(
            PublishEvaluatorPromptVersionCommand command
    ) {
        EvaluatorPromptArtifactReservation reservation =
                command.reservation();
        PromptProtection protection = command.protection();
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                        INSERT INTO push_evaluator_prompt_versions (
                            id, project_id, evaluator_code, version_number,
                            base_version_id, prompt_artifact_id, prompt_digest,
                            safety_envelope_version,
                            rubric_version, rubric_digest,
                            output_schema_version, output_schema_digest,
                            model_binding_mode, model_ref,
                            model_binding_version, model_configuration_json,
                            runtime_configuration_json,
                            quality_state,
                            protection_json, lint_issues_json,
                            idempotency_key_hash, request_fingerprint,
                            created_by, created_at
                        ) VALUES (
                            :versionId, :projectId, :evaluatorCode,
                            :versionNumber, :baseVersionId, :artifactId,
                            :promptDigest, :safetyEnvelopeVersion,
                            :rubricVersion, :rubricDigest,
                            :outputSchemaVersion, :outputSchemaDigest,
                            :modelBindingMode, :modelRef,
                            :modelBindingVersion, :modelConfigurationJson,
                            :runtimeConfigurationJson,
                            :qualityState,
                            :protectionJson, :lintIssuesJson,
                            :idempotencyKeyHash, :requestFingerprint,
                            :actorId, :createdAt
                        )
                        """)
                .bind("versionId", reservation.versionId())
                .bind("projectId", reservation.projectId())
                .bind("evaluatorCode", reservation.evaluatorCode())
                .bind("versionNumber", reservation.version())
                .bind("artifactId", reservation.artifactId())
                .bind("promptDigest", reservation.promptDigest())
                .bind(
                        "safetyEnvelopeVersion",
                        protection.safetyEnvelopeVersion()
                )
                .bind("rubricVersion", protection.rubricVersion())
                .bind("rubricDigest", protection.rubricDigest())
                .bind(
                        "outputSchemaVersion",
                        protection.outputSchemaVersion()
                )
                .bind(
                        "outputSchemaDigest",
                        protection.outputSchemaDigest()
                )
                .bind(
                        "modelBindingMode",
                        command.modelBinding().mode().name()
                )
                .bind(
                        "modelBindingVersion",
                        command.modelBinding().bindingVersion()
                )
                .bind("modelConfigurationJson", json(
                        command.modelConfiguration()
                ))
                .bind("runtimeConfigurationJson", json(
                        command.runtimeConfiguration()
                ))
                .bind("qualityState", PromptQualityState.NEEDS_CHECK.name())
                .bind("protectionJson", json(protection))
                .bind("lintIssuesJson", json(command.lintIssues()))
                .bind("idempotencyKeyHash", command.idempotencyKeyHash())
                .bind("requestFingerprint", command.requestFingerprint())
                .bind("actorId", command.actorId())
                .bind("createdAt", timestamp(command.occurredAt()));
        statement = bindNullable(
                statement,
                "baseVersionId",
                reservation.baseVersionId(),
                UUID.class
        );
        statement = bindNullable(
                statement,
                "modelRef",
                command.modelBinding().modelRef(),
                String.class
        );
        return statement.fetch().rowsUpdated();
    }

    private Mono<Long> updateDefinition(
            PublishEvaluatorPromptVersionCommand command
    ) {
        EvaluatorPromptArtifactReservation reservation =
                command.reservation();
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                        UPDATE push_evaluator_prompt_definitions
                           SET current_version_id = :versionId,
                               production_version_id = COALESCE(
                                   production_version_id,
                                   :versionId
                               ),
                               definition_revision = definition_revision + 1,
                               updated_by = :actorId,
                               updated_at = :updatedAt
                         WHERE project_id = :projectId
                           AND evaluator_code = :evaluatorCode
                           AND definition_revision = :expectedRevision
                           AND current_version_id IS NOT DISTINCT FROM
                               :expectedCurrentVersionId
                        """)
                .bind("versionId", reservation.versionId())
                .bind("actorId", command.actorId())
                .bind("updatedAt", timestamp(command.occurredAt()))
                .bind("projectId", reservation.projectId())
                .bind("evaluatorCode", reservation.evaluatorCode())
                .bind(
                        "expectedRevision",
                        reservation.expectedDefinitionRevision()
                );
        statement = bindNullable(
                statement,
                "expectedCurrentVersionId",
                reservation.expectedCurrentVersionId(),
                UUID.class
        );
        return statement.fetch().rowsUpdated();
    }

    private Flux<StoredEvaluatorPromptVersion> versionQuery(
            String clause,
            UUID projectId,
            String evaluatorCode,
            UUID versionId
    ) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                        SELECT %s
                          FROM push_evaluator_prompt_definitions definition
                          JOIN push_evaluator_prompt_versions version
                            ON version.project_id = definition.project_id
                           AND version.evaluator_code =
                               definition.evaluator_code
                          JOIN push_evaluator_prompt_artifacts artifact
                            ON artifact.id = version.prompt_artifact_id
                           AND artifact.project_id = version.project_id
                           AND artifact.evaluator_code =
                               version.evaluator_code
                           AND artifact.lifecycle_state = 'PUBLISHED'
                        %s
                        """.formatted(VERSION_COLUMNS, clause))
                .bind("projectId", projectId)
                .bind("evaluatorCode", evaluatorCode);
        if (versionId != null) {
            statement = statement.bind("versionId", versionId);
        }
        return statement.map((row, metadata) -> version(row)).all();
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

    private StoredEvaluatorPromptDefinition definition(Row row) {
        return new StoredEvaluatorPromptDefinition(
                requiredUuid(row, "project_id"),
                requiredText(row, "evaluator_code"),
                requiredText(row, "family_code"),
                requiredEnum(row, "task_type", SemanticTaskType.class),
                requiredLong(row, "definition_revision"),
                row.get("current_version_id", UUID.class),
                row.get("production_version_id", UUID.class),
                requiredText(row, "created_by"),
                requiredInstant(row, "created_at"),
                requiredText(row, "updated_by"),
                requiredInstant(row, "updated_at")
        );
    }

    private StoredEvaluatorPromptVersion version(Row row) {
        StoredEvaluatorPromptArtifact artifact =
                new StoredEvaluatorPromptArtifact(
                        requiredText(row, "artifact_locator"),
                        requiredText(row, "plaintext_sha256"),
                        requiredInt(row, "plaintext_bytes")
                );
        String versionDigest = requiredText(row, "prompt_digest");
        if (!versionDigest.equals(artifact.plaintextSha256())) {
            throw new IllegalStateException(
                    "Stored evaluator prompt digest binding is invalid"
            );
        }
        ModelBindingMode mode = requiredEnum(
                row,
                "model_binding_mode",
                ModelBindingMode.class
        );
        return new StoredEvaluatorPromptVersion(
                requiredUuid(row, "project_id"),
                requiredText(row, "evaluator_code"),
                requiredLong(row, "definition_revision"),
                requiredUuid(row, "evaluator_version_id"),
                requiredInt(row, "version_number"),
                row.get("base_version_id", UUID.class),
                requiredUuid(row, "artifact_id"),
                artifact,
                readJson(row.get("protection_json"), PromptProtection.class),
                requiredEnum(
                        row,
                        "quality_state",
                        PromptQualityState.class
                ),
                readJson(row.get("lint_issues_json"), LINT_ISSUES),
                new ModelBinding(
                        mode,
                        row.get("model_ref", String.class),
                        requiredText(row, "model_binding_version")
                ),
                readJson(
                        row.get("model_configuration_json"),
                        ModelConfiguration.class
                ),
                readJson(
                        row.get("runtime_configuration_json"),
                        RuntimeConfiguration.class
                ),
                requiredText(row, "request_fingerprint"),
                Boolean.TRUE.equals(row.get("is_current", Boolean.class)),
                Boolean.TRUE.equals(row.get("is_production", Boolean.class)),
                requiredText(row, "created_by"),
                requiredInstant(row, "created_at")
        );
    }

    private Json json(Object value) {
        try {
            return Json.of(objectMapper.writeValueAsString(value));
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not serialize evaluator prompt metadata",
                    error
            );
        }
    }

    private <T> T readJson(Object value, Class<T> type) {
        try {
            return objectMapper.readValue(jsonText(value), type);
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Stored evaluator prompt metadata is invalid",
                    error
            );
        }
    }

    private <T> T readJson(Object value, TypeReference<T> type) {
        try {
            return objectMapper.readValue(jsonText(value), type);
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Stored evaluator prompt metadata is invalid",
                    error
            );
        }
    }

    private static String jsonText(Object value) {
        return value instanceof Json postgres
                ? postgres.asString()
                : String.valueOf(value);
    }

    private static boolean expectedBase(
            StoredEvaluatorPromptDefinition definition,
            UUID baseVersionId
    ) {
        return definition.currentVersionId() == null
                ? definition.definitionRevision() == 1
                    && baseVersionId == null
                : definition.currentVersionId().equals(baseVersionId);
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

    private static int requiredInt(Row row, String column) {
        Integer value = row.get(column, Integer.class);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }

    private static long requiredLong(Row row, String column) {
        Long value = row.get(column, Long.class);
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

    private static <E extends Enum<E>> E requiredEnum(
            Row row,
            String column,
            Class<E> type
    ) {
        return Enum.valueOf(type, requiredText(row, column));
    }

    private static OffsetDateTime timestamp(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    private record Replay(UUID versionId, String requestFingerprint) {
    }
}
