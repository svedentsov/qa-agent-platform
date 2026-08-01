package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushProfilePromptPort;
import com.svedentsov.qa.pushquality.application.PushProfilePromptPort
        .PromptArtifactReservation;
import com.svedentsov.qa.pushquality.application.PushProfilePromptPort
        .PublishedPromptBinding;
import com.svedentsov.qa.pushquality.application.PushProfilePromptPort
        .PublishPromptVersionCommand;
import com.svedentsov.qa.pushquality.application.PushProfilePromptPort
        .ReservePromptArtifactCommand;
import com.svedentsov.qa.pushquality.application.PushProfilePromptPort
        .StoredPromptVersion;
import com.svedentsov.qa.pushquality.application.PushProfilePromptPort
        .StoredPromptMaterial;
import com.svedentsov.qa.pushquality.application
        .PushProfilePromptArtifactPort.StoredPromptArtifact;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptLintIssue;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptProtection;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptQualityState;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptSource;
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
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PROMPT_AAD_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PROMPT_ENVELOPE_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PROMPT_KEY_VERSION;

/** PostgreSQL lifecycle owner for encrypted builder prompt versions. */
@Repository
public class PostgresPushProfilePromptRepository
        implements PushProfilePromptPort {

    private static final TypeReference<List<PromptLintIssue>> LINT_ISSUES =
            new TypeReference<>() {
            };

    private static final String CURRENT_COLUMNS = """
            draft.project_id,
            draft.id AS draft_id,
            draft.profile_family_id,
            draft.revision AS draft_revision,
            task_family.id AS task_profile_family_id,
            version.task_type,
            version.id AS prompt_version_id,
            version.version_number AS prompt_version,
            version.base_version_id,
            artifact.id AS artifact_id,
            artifact.artifact_locator,
            artifact.plaintext_sha256,
            artifact.plaintext_bytes,
            version.protection_json,
            version.quality_state,
            version.lint_issues_json,
            binding.updated_by,
            binding.updated_at
            """;

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;
    private final TransactionalOperator transactions;

    public PostgresPushProfilePromptRepository(
            DatabaseClient database,
            ObjectMapper objectMapper,
            ReactiveTransactionManager transactionManager
    ) {
        this.database = database;
        this.objectMapper = objectMapper;
        this.transactions = TransactionalOperator.create(transactionManager);
    }

    @Override
    public Mono<StoredPromptVersion> findCurrent(
            UUID projectId,
            UUID draftId,
            SemanticTaskType taskType
    ) {
        return currentQuery(projectId, draftId)
                .filter(version -> version.taskType() == taskType)
                .singleOrEmpty();
    }

    @Override
    public Flux<StoredPromptVersion> findCurrent(
            UUID projectId,
            UUID draftId
    ) {
        return currentQuery(projectId, draftId);
    }

    @Override
    public Mono<StoredPromptMaterial> findMaterial(
            UUID projectId,
            UUID promptVersionId
    ) {
        return database.sql("""
                        SELECT version.project_id,
                               task_family.evaluation_profile_family_id
                                   AS profile_family_id,
                               task_family.id AS task_profile_family_id,
                               version.task_type,
                               version.id AS prompt_version_id,
                               version.version_number AS prompt_version,
                               artifact.id AS artifact_id,
                               artifact.artifact_locator,
                               artifact.plaintext_sha256,
                               artifact.plaintext_bytes
                          FROM push_semantic_task_profile_versions version
                          JOIN push_semantic_task_profile_families task_family
                            ON task_family.project_id = version.project_id
                           AND task_family.id = version.task_profile_family_id
                          JOIN push_semantic_prompt_artifacts artifact
                            ON artifact.project_id = version.project_id
                           AND artifact.id = version.prompt_artifact_id
                           AND artifact.lifecycle_state = 'PUBLISHED'
                         WHERE version.project_id = :projectId
                           AND version.id = :promptVersionId
                        """)
                .bind("projectId", projectId)
                .bind("promptVersionId", promptVersionId)
                .map((row, metadata) -> new StoredPromptMaterial(
                        requiredUuid(row, "project_id"),
                        requiredUuid(row, "profile_family_id"),
                        requiredUuid(row, "task_profile_family_id"),
                        requiredEnum(
                                row,
                                "task_type",
                                SemanticTaskType.class
                        ),
                        requiredUuid(row, "prompt_version_id"),
                        requiredInt(row, "prompt_version"),
                        requiredUuid(row, "artifact_id"),
                        new StoredPromptArtifact(
                                requiredText(row, "artifact_locator"),
                                requiredText(row, "plaintext_sha256"),
                                requiredInt(row, "plaintext_bytes")
                        )
                ))
                .one();
    }

    @Override
    public Mono<PublishedPromptBinding> findPublishedBinding(
            UUID projectId,
            UUID profileId,
            SemanticTaskType taskType
    ) {
        return database.sql("""
                        SELECT project_id, profile_id, task_type, source_type,
                               task_profile_version_id AS prompt_version_id,
                               prompt_version_number,
                               built_in_prompt_version, prompt_digest
                          FROM push_evaluation_profile_version_task_bindings
                         WHERE project_id = :projectId
                           AND profile_id = :profileId
                           AND task_type = :taskType
                        """)
                .bind("projectId", projectId)
                .bind("profileId", profileId)
                .bind("taskType", taskType.name())
                .map((row, metadata) -> new PublishedPromptBinding(
                        requiredUuid(row, "project_id"),
                        requiredUuid(row, "profile_id"),
                        requiredEnum(
                                row,
                                "task_type",
                                SemanticTaskType.class
                        ),
                        requiredEnum(row, "source_type", PromptSource.class),
                        row.get("prompt_version_id", UUID.class),
                        row.get("prompt_version_number", Integer.class),
                        row.get("built_in_prompt_version", String.class),
                        requiredText(row, "prompt_digest")
                ))
                .one();
    }

    @Override
    public Mono<PromptArtifactReservation> reserve(
            ReservePromptArtifactCommand command
    ) {
        Mono<PromptArtifactReservation> operation = lockDraft(
                command.projectId(),
                command.draftId()
        )
                .filter(draft -> draft.revision()
                        == command.expectedDraftRevision())
                .flatMap(draft -> ensureTaskFamily(command, draft)
                        .flatMap(taskFamilyId -> currentBinding(
                                command.projectId(),
                                command.draftId(),
                                command.taskType()
                        )
                                .defaultIfEmpty(CurrentBinding.empty())
                                .flatMap(previous -> insertReservation(
                                        command,
                                        draft,
                                        taskFamilyId
                                ).thenReturn(new PromptArtifactReservation(
                                        command.projectId(),
                                        command.draftId(),
                                        draft.profileFamilyId(),
                                        taskFamilyId,
                                        command.taskType(),
                                        command.expectedDraftRevision(),
                                        command.artifactId(),
                                        command.reservationToken(),
                                        previous.versionId(),
                                        previous.promptDigest()
                                )))));
        return transactions.transactional(operation);
    }

    @Override
    public Mono<StoredPromptVersion> publish(
            PublishPromptVersionCommand command
    ) {
        PromptArtifactReservation reservation = command.reservation();
        Mono<StoredPromptVersion> operation = lockDraft(
                reservation.projectId(),
                reservation.draftId()
        )
                .filter(draft -> draft.profileFamilyId().equals(
                        reservation.profileFamilyId()
                ))
                .filter(draft -> draft.revision()
                        == reservation.expectedDraftRevision())
                .flatMap(draft -> nextVersion(reservation)
                        .flatMap(versionNumber -> publishArtifact(
                                command
                        ).filter(updated -> updated == 1)
                                .flatMap(ignored -> insertVersion(
                                        command,
                                        versionNumber
                                ))
                                .flatMap(versionId -> bindVersion(
                                        command,
                                        versionId
                                ).then(updateDraft(command))
                                        .filter(updated -> updated == 1)
                                        .then(updateFamily(command))
                                        .then(insertEvent(
                                                command,
                                                versionNumber
                                        ))
                                        .then(findCurrent(
                                                reservation.projectId(),
                                                reservation.draftId(),
                                                reservation.taskType()
                                        )))));
        return transactions.transactional(operation);
    }

    @Override
    public Mono<Void> failReservation(
            UUID projectId,
            UUID reservationToken,
            Instant failedAt
    ) {
        return database.sql("""
                        UPDATE push_semantic_prompt_artifacts
                           SET lifecycle_state = 'FAILED',
                               failed_at = :failedAt
                         WHERE project_id = :projectId
                           AND reservation_token = :reservationToken
                           AND lifecycle_state = 'RESERVED'
                        """)
                .bind("failedAt", timestamp(failedAt))
                .bind("projectId", projectId)
                .bind("reservationToken", reservationToken)
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Flux<StoredPromptVersion> currentQuery(
            UUID projectId,
            UUID draftId
    ) {
        return database.sql("""
                        SELECT %s
                          FROM push_evaluation_profile_drafts draft
                          JOIN push_evaluation_profile_draft_task_bindings binding
                            ON binding.project_id = draft.project_id
                           AND binding.draft_id = draft.id
                          JOIN push_semantic_task_profile_versions version
                            ON version.project_id = binding.project_id
                           AND version.id = binding.task_profile_version_id
                          JOIN push_semantic_task_profile_families task_family
                            ON task_family.project_id = version.project_id
                           AND task_family.id = version.task_profile_family_id
                          JOIN push_semantic_prompt_artifacts artifact
                            ON artifact.project_id = version.project_id
                           AND artifact.id = version.prompt_artifact_id
                           AND artifact.lifecycle_state = 'PUBLISHED'
                         WHERE draft.project_id = :projectId
                           AND draft.id = :draftId
                         ORDER BY version.task_type
                        """.formatted(CURRENT_COLUMNS))
                .bind("projectId", projectId)
                .bind("draftId", draftId)
                .map((row, metadata) -> storedVersion(row))
                .all();
    }

    private Mono<DraftLock> lockDraft(UUID projectId, UUID draftId) {
        return database.sql("""
                        SELECT profile_family_id, revision, status
                          FROM push_evaluation_profile_drafts
                         WHERE project_id = :projectId
                           AND id = :draftId
                           AND status = 'DRAFT'
                         FOR UPDATE
                        """)
                .bind("projectId", projectId)
                .bind("draftId", draftId)
                .map((row, metadata) -> new DraftLock(
                        requiredUuid(row, "profile_family_id"),
                        requiredLong(row, "revision")
                ))
                .one();
    }

    private Mono<UUID> ensureTaskFamily(
            ReservePromptArtifactCommand command,
            DraftLock draft
    ) {
        UUID candidateId = UUID.randomUUID();
        String stableKey = "builder:" + draft.profileFamilyId()
                + ":" + command.taskType();
        return database.sql("""
                        WITH inserted AS (
                            INSERT INTO push_semantic_task_profile_families (
                                id, project_id,
                                evaluation_profile_family_id, task_type,
                                stable_key, created_by, created_at
                            ) VALUES (
                                :id, :projectId, :profileFamilyId, :taskType,
                                :stableKey, :actorId, :occurredAt
                            )
                            ON CONFLICT (
                                project_id,
                                evaluation_profile_family_id,
                                task_type
                            ) DO NOTHING
                            RETURNING id
                        )
                        SELECT id FROM inserted
                        UNION ALL
                        SELECT id
                          FROM push_semantic_task_profile_families
                         WHERE project_id = :projectId
                           AND evaluation_profile_family_id = :profileFamilyId
                           AND task_type = :taskType
                        LIMIT 1
                        """)
                .bind("id", candidateId)
                .bind("projectId", command.projectId())
                .bind("profileFamilyId", draft.profileFamilyId())
                .bind("taskType", command.taskType().name())
                .bind("stableKey", stableKey)
                .bind("actorId", command.actorId())
                .bind("occurredAt", timestamp(command.occurredAt()))
                .map((row, metadata) -> requiredUuid(row, "id"))
                .one();
    }

    private Mono<CurrentBinding> currentBinding(
            UUID projectId,
            UUID draftId,
            SemanticTaskType taskType
    ) {
        return database.sql("""
                        SELECT version.id AS version_id,
                               version.prompt_digest
                          FROM push_evaluation_profile_draft_task_bindings binding
                          JOIN push_semantic_task_profile_versions version
                            ON version.project_id = binding.project_id
                           AND version.id = binding.task_profile_version_id
                         WHERE binding.project_id = :projectId
                           AND binding.draft_id = :draftId
                           AND binding.task_type = :taskType
                        """)
                .bind("projectId", projectId)
                .bind("draftId", draftId)
                .bind("taskType", taskType.name())
                .map((row, metadata) -> new CurrentBinding(
                        requiredUuid(row, "version_id"),
                        requiredText(row, "prompt_digest")
                ))
                .one();
    }

    private Mono<Void> insertReservation(
            ReservePromptArtifactCommand command,
            DraftLock draft,
            UUID taskFamilyId
    ) {
        return database.sql("""
                        INSERT INTO push_semantic_prompt_artifacts (
                            id, project_id, task_profile_family_id, task_type,
                            lifecycle_state, artifact_locator,
                            plaintext_sha256, plaintext_bytes,
                            key_version, aad_version, envelope_version,
                            reservation_token, reserved_at,
                            published_at, failed_at
                        ) VALUES (
                            :id, :projectId, :taskFamilyId, :taskType,
                            'RESERVED', NULL, :digest, :promptBytes,
                            :keyVersion, :aadVersion, :envelopeVersion,
                            :reservationToken, :reservedAt, NULL, NULL
                        )
                        """)
                .bind("id", command.artifactId())
                .bind("projectId", command.projectId())
                .bind("taskFamilyId", taskFamilyId)
                .bind("taskType", command.taskType().name())
                .bind("digest", command.promptDigest())
                .bind("promptBytes", command.promptBytes())
                .bind("keyVersion", PROMPT_KEY_VERSION)
                .bind("aadVersion", PROMPT_AAD_VERSION)
                .bind("envelopeVersion", PROMPT_ENVELOPE_VERSION)
                .bind("reservationToken", command.reservationToken())
                .bind("reservedAt", timestamp(command.occurredAt()))
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Integer> nextVersion(
            PromptArtifactReservation reservation
    ) {
        return database.sql("""
                        SELECT COALESCE(max(version_number), 0) + 1 AS next_version
                          FROM push_semantic_task_profile_versions
                         WHERE project_id = :projectId
                           AND task_profile_family_id = :taskFamilyId
                        """)
                .bind("projectId", reservation.projectId())
                .bind("taskFamilyId", reservation.taskProfileFamilyId())
                .map((row, metadata) -> requiredInt(row, "next_version"))
                .one();
    }

    private Mono<Long> publishArtifact(PublishPromptVersionCommand command) {
        PromptArtifactReservation reservation = command.reservation();
        return database.sql("""
                        UPDATE push_semantic_prompt_artifacts
                           SET lifecycle_state = 'PUBLISHED',
                               artifact_locator = :locator,
                               published_at = :publishedAt
                         WHERE project_id = :projectId
                           AND id = :artifactId
                           AND reservation_token = :reservationToken
                           AND lifecycle_state = 'RESERVED'
                           AND plaintext_sha256 = :digest
                           AND plaintext_bytes = :promptBytes
                        """)
                .bind("locator", command.storedArtifact().locator())
                .bind("publishedAt", timestamp(command.occurredAt()))
                .bind("projectId", reservation.projectId())
                .bind("artifactId", reservation.artifactId())
                .bind("reservationToken", reservation.reservationToken())
                .bind("digest", command.storedArtifact().plaintextSha256())
                .bind("promptBytes", command.storedArtifact().plaintextBytes())
                .fetch()
                .rowsUpdated();
    }

    private Mono<UUID> insertVersion(
            PublishPromptVersionCommand command,
            int versionNumber
    ) {
        PromptArtifactReservation reservation = command.reservation();
        PromptProtection protection = command.protection();
        UUID versionId = UUID.randomUUID();
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                        INSERT INTO push_semantic_task_profile_versions (
                            id, project_id, task_profile_family_id, task_type,
                            version_number, base_version_id,
                            prompt_artifact_id, prompt_digest,
                            safety_envelope_version,
                            rubric_version, rubric_digest,
                            output_schema_version, output_schema_digest,
                            model_binding_version, quality_state,
                            protection_json, lint_issues_json,
                            created_by, created_at
                        ) VALUES (
                            :id, :projectId, :taskFamilyId, :taskType,
                            :versionNumber, :baseVersionId,
                            :artifactId, :promptDigest,
                            :safetyEnvelopeVersion,
                            :rubricVersion, :rubricDigest,
                            :outputSchemaVersion, :outputSchemaDigest,
                            :modelBindingVersion, 'NEEDS_CHECK',
                            :protectionJson, :lintIssuesJson,
                            :actorId, :occurredAt
                        )
                        """)
                .bind("id", versionId)
                .bind("projectId", reservation.projectId())
                .bind("taskFamilyId", reservation.taskProfileFamilyId())
                .bind("taskType", reservation.taskType().name())
                .bind("versionNumber", versionNumber)
                .bind("artifactId", reservation.artifactId())
                .bind("promptDigest", command.storedArtifact()
                        .plaintextSha256())
                .bind("safetyEnvelopeVersion", protection
                        .safetyEnvelopeVersion())
                .bind("rubricVersion", protection.rubricVersion())
                .bind("rubricDigest", protection.rubricDigest())
                .bind("outputSchemaVersion", protection
                        .outputSchemaVersion())
                .bind("outputSchemaDigest", protection
                        .outputSchemaDigest())
                .bind("modelBindingVersion", protection
                        .modelBindingVersion())
                .bind("protectionJson", json(protection))
                .bind("lintIssuesJson", json(command.lintIssues()))
                .bind("actorId", command.actorId())
                .bind("occurredAt", timestamp(command.occurredAt()));
        statement = bindNullable(
                statement,
                "baseVersionId",
                reservation.basePromptVersionId(),
                UUID.class
        );
        return statement.fetch()
                .rowsUpdated()
                .filter(updated -> updated == 1)
                .thenReturn(versionId);
    }

    private Mono<Void> bindVersion(
            PublishPromptVersionCommand command,
            UUID versionId
    ) {
        PromptArtifactReservation reservation = command.reservation();
        return database.sql("""
                        INSERT INTO push_evaluation_profile_draft_task_bindings (
                            project_id, draft_id, task_type,
                            task_profile_version_id, binding_revision,
                            updated_by, updated_at
                        ) VALUES (
                            :projectId, :draftId, :taskType,
                            :versionId, 1, :actorId, :occurredAt
                        )
                        ON CONFLICT (project_id, draft_id, task_type)
                        DO UPDATE
                           SET task_profile_version_id = EXCLUDED.task_profile_version_id,
                               binding_revision =
                                   push_evaluation_profile_draft_task_bindings.binding_revision + 1,
                               updated_by = EXCLUDED.updated_by,
                               updated_at = EXCLUDED.updated_at
                        """)
                .bind("projectId", reservation.projectId())
                .bind("draftId", reservation.draftId())
                .bind("taskType", reservation.taskType().name())
                .bind("versionId", versionId)
                .bind("actorId", command.actorId())
                .bind("occurredAt", timestamp(command.occurredAt()))
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Long> updateDraft(PublishPromptVersionCommand command) {
        PromptArtifactReservation reservation = command.reservation();
        return database.sql("""
                        UPDATE push_evaluation_profile_drafts
                           SET revision = revision + 1,
                               validation_state = 'DIRTY',
                               validation_issues_json = '[]'::jsonb,
                               config_fingerprint = NULL,
                               updated_by = :actorId,
                               updated_at = :occurredAt
                         WHERE project_id = :projectId
                           AND id = :draftId
                           AND status = 'DRAFT'
                           AND revision = :expectedRevision
                        """)
                .bind("actorId", command.actorId())
                .bind("occurredAt", timestamp(command.occurredAt()))
                .bind("projectId", reservation.projectId())
                .bind("draftId", reservation.draftId())
                .bind("expectedRevision", reservation
                        .expectedDraftRevision())
                .fetch()
                .rowsUpdated();
    }

    private Mono<Void> updateFamily(PublishPromptVersionCommand command) {
        PromptArtifactReservation reservation = command.reservation();
        return database.sql("""
                        UPDATE push_evaluation_profile_families
                           SET updated_by = :actorId,
                               updated_at = :occurredAt
                         WHERE project_id = :projectId
                           AND id = :profileFamilyId
                        """)
                .bind("actorId", command.actorId())
                .bind("occurredAt", timestamp(command.occurredAt()))
                .bind("projectId", reservation.projectId())
                .bind("profileFamilyId", reservation.profileFamilyId())
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Void> insertEvent(
            PublishPromptVersionCommand command,
            int versionNumber
    ) {
        PromptArtifactReservation reservation = command.reservation();
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                        INSERT INTO push_evaluation_profile_events (
                            id, project_id, profile_family_id, draft_id,
                            profile_id, event_type, reason_code, actor_id,
                            old_config_fingerprint, new_config_fingerprint,
                            old_prompt_digest, new_prompt_digest,
                            request_fingerprint, metadata_json, occurred_at
                        ) VALUES (
                            :id, :projectId, :profileFamilyId, :draftId,
                            NULL, 'PROMPT_UPDATED', 'RAW_PROMPT_UPDATED',
                            :actorId, NULL, NULL,
                            :oldPromptDigest, :newPromptDigest,
                            NULL, :metadataJson, :occurredAt
                        )
                        """)
                .bind("id", UUID.randomUUID())
                .bind("projectId", reservation.projectId())
                .bind("profileFamilyId", reservation.profileFamilyId())
                .bind("draftId", reservation.draftId())
                .bind("actorId", command.actorId())
                .bind("newPromptDigest", command.storedArtifact()
                        .plaintextSha256())
                .bind("metadataJson", json(Map.of(
                        "taskType", reservation.taskType().name(),
                        "promptVersion", versionNumber
                )))
                .bind("occurredAt", timestamp(command.occurredAt()));
        statement = bindNullable(
                statement,
                "oldPromptDigest",
                reservation.previousPromptDigest(),
                String.class
        );
        return statement.fetch().rowsUpdated().then();
    }

    private StoredPromptVersion storedVersion(Row row) {
        StoredPromptArtifact artifact = new StoredPromptArtifact(
                requiredText(row, "artifact_locator"),
                requiredText(row, "plaintext_sha256"),
                requiredInt(row, "plaintext_bytes")
        );
        return new StoredPromptVersion(
                requiredUuid(row, "project_id"),
                requiredUuid(row, "draft_id"),
                requiredUuid(row, "profile_family_id"),
                requiredUuid(row, "task_profile_family_id"),
                requiredEnum(row, "task_type", SemanticTaskType.class),
                requiredLong(row, "draft_revision"),
                requiredUuid(row, "prompt_version_id"),
                requiredInt(row, "prompt_version"),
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
                requiredText(row, "updated_by"),
                requiredInstant(row, "updated_at")
        );
    }

    private Json json(Object value) {
        try {
            return Json.of(objectMapper.writeValueAsString(value));
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not serialize Push profile prompt metadata",
                    error
            );
        }
    }

    private <T> T readJson(Object value, Class<T> type) {
        try {
            return objectMapper.readValue(jsonText(value), type);
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Stored Push profile prompt metadata is invalid",
                    error
            );
        }
    }

    private <T> T readJson(Object value, TypeReference<T> type) {
        try {
            return objectMapper.readValue(jsonText(value), type);
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Stored Push profile prompt metadata is invalid",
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
        return Enum.valueOf(
                type,
                requiredText(row, column)
        );
    }

    private static OffsetDateTime timestamp(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private record DraftLock(UUID profileFamilyId, long revision) {
    }

    private record CurrentBinding(UUID versionId, String promptDigest) {
        private static CurrentBinding empty() {
            return new CurrentBinding(null, null);
        }
    }
}
