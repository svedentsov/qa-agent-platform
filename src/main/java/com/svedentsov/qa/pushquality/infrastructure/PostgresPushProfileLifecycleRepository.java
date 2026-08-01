package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushProfileLifecyclePort;
import com.svedentsov.qa.pushquality.application.PushProfilePageWindow;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.AiMode;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.CheckType;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.CompiledProfile;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfilePromptSnapshot;
import com.svedentsov.qa.pushquality.domain.PushProfileLifecycleContracts.AvailabilityStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileLifecycleContracts.ProfileVersionView;
import com.svedentsov.qa.pushquality.domain.PushProfileLifecycleContracts.PublishProfileCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileLifecycleContracts.VersionCommand;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.PromptProtection;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.PromptQualityState;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.PromptSource;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.PROFILE_SCHEMA_VERSION;

/** PostgreSQL owner for publication, default and retirement transactions. */
@Repository
public class PostgresPushProfileLifecycleRepository
        implements PushProfileLifecyclePort {

    private static final String VERSION_COLUMNS = """
            binding.project_id,
            family.id AS profile_family_id,
            profile.id AS profile_id,
            profile.version AS profile_version,
            profile.name AS profile_name,
            COALESCE((
                SELECT published_draft.form_json ->> 'description'
                  FROM push_evaluation_profile_events publish_event
                  JOIN push_evaluation_profile_drafts published_draft
                    ON published_draft.project_id = publish_event.project_id
                   AND published_draft.id = publish_event.draft_id
                 WHERE publish_event.project_id = binding.project_id
                   AND publish_event.profile_family_id = family.id
                   AND publish_event.profile_id = profile.id
                   AND publish_event.event_type = 'PROFILE_PUBLISHED'
                 ORDER BY publish_event.occurred_at DESC, publish_event.id
                 LIMIT 1
            ), '') AS profile_description,
            binding.availability_status,
            binding.profile_schema_version,
            profile.config_fingerprint,
            profile.thresholds_json ->> 'aiMode' AS ai_mode,
            defaults.profile_id IS NOT NULL AS is_default,
            profile.created_by AS published_by,
            binding.published_at,
            binding.retired_by,
            binding.retired_at,
            binding.retirement_reason_code
            """;

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;
    private final TransactionalOperator transactions;

    public PostgresPushProfileLifecycleRepository(
            DatabaseClient database,
            ObjectMapper objectMapper,
            ReactiveTransactionManager transactionManager
    ) {
        this.database = database;
        this.objectMapper = objectMapper;
        this.transactions = TransactionalOperator.create(transactionManager);
    }

    @Override
    public Flux<ProfileVersionView> listVersions(
            UUID projectId,
            UUID profileFamilyId,
            PushProfilePageWindow page
    ) {
        return database.sql("""
                        SELECT %s
                          FROM push_evaluation_profile_version_bindings binding
                          JOIN push_evaluation_profiles profile
                            ON profile.project_id = binding.project_id
                           AND profile.id = binding.profile_id
                          JOIN push_evaluation_profile_families family
                            ON family.project_id = binding.project_id
                           AND family.id = binding.profile_family_id
                          LEFT JOIN push_evaluation_profile_defaults defaults
                            ON defaults.project_id = binding.project_id
                           AND defaults.profile_id = binding.profile_id
                         WHERE binding.project_id = :projectId
                           AND binding.profile_family_id = :profileFamilyId
                         ORDER BY profile.version DESC, profile.id
                         LIMIT :limit
                        OFFSET :offset
                        """.formatted(VERSION_COLUMNS))
                .bind("projectId", projectId)
                .bind("profileFamilyId", profileFamilyId)
                .bind("limit", page.limit())
                .bind("offset", page.offset())
                .map((row, metadata) -> versionRow(row))
                .all()
                .concatMap(this::hydrate);
    }

    @Override
    public Mono<ProfileVersionView> findVersion(
            UUID projectId,
            UUID profileFamilyId,
            int version
    ) {
        return versionByFamilyAndNumber(
                projectId,
                profileFamilyId,
                version
        ).flatMap(this::hydrate);
    }

    @Override
    public Mono<ProfileVersionView> publish(PublishProfileCommand command) {
        Mono<ProfileVersionView> operation = lockFamilyForDraft(
                command.projectId(),
                command.draftId()
        ).flatMap(familyId -> replay(
                command.projectId(),
                "PUBLISH",
                command.idempotencyKeyHash(),
                command.requestFingerprint()
        ).flatMap(replay -> versionByProfile(
                command.projectId(),
                replay.profileId()
        )).switchIfEmpty(publishFresh(command, familyId)));
        return transactions.transactional(operation);
    }

    @Override
    public Mono<ProfileVersionView> makeDefault(VersionCommand command) {
        Mono<ProfileVersionView> operation = lockFamily(
                command.projectId(),
                command.profileFamilyId()
        ).flatMap(ignored -> replay(
                command.projectId(),
                "MAKE_DEFAULT",
                command.idempotencyKeyHash(),
                command.requestFingerprint()
        ).flatMap(replay -> versionByProfile(
                command.projectId(),
                replay.profileId()
        )).switchIfEmpty(versionByFamilyAndNumber(
                command.projectId(),
                command.profileFamilyId(),
                command.version()
        ).flatMap(target -> {
            if (target.availabilityStatus()
                    != AvailabilityStatus.PUBLISHED) {
                return Mono.error(new PushQualityFailure(
                        FailureKind.CONFLICT,
                        "PUBLISHED_PROFILE_REQUIRED"
                ));
            }
            return upsertDefault(command, target)
                    .then(updateFamily(command))
                    .then(insertLifecycleEvent(
                            command,
                            target,
                            "DEFAULT_CHANGED",
                            "DEFAULT_PROFILE_SELECTED"
                    ))
                    .then(insertCommand(
                            command,
                            "MAKE_DEFAULT",
                            target
                    ))
                    .then(versionByProfile(
                            command.projectId(),
                            target.profileId()
                    ));
        })));
        return transactions.transactional(operation);
    }

    @Override
    public Mono<ProfileVersionView> retire(VersionCommand command) {
        Mono<ProfileVersionView> operation = lockFamily(
                command.projectId(),
                command.profileFamilyId()
        ).flatMap(ignored -> replay(
                command.projectId(),
                "RETIRE",
                command.idempotencyKeyHash(),
                command.requestFingerprint()
        ).flatMap(replay -> versionByProfile(
                command.projectId(),
                replay.profileId()
        )).switchIfEmpty(versionByFamilyAndNumber(
                command.projectId(),
                command.profileFamilyId(),
                command.version()
        ).flatMap(target -> {
            if (target.defaultProfile()) {
                return Mono.error(new PushQualityFailure(
                        FailureKind.CONFLICT,
                        "DEFAULT_PROFILE_CANNOT_BE_RETIRED"
                ));
            }
            if (target.availabilityStatus()
                    != AvailabilityStatus.PUBLISHED) {
                return Mono.error(new PushQualityFailure(
                        FailureKind.CONFLICT,
                        "PROFILE_ALREADY_RETIRED"
                ));
            }
            return retireBinding(command, target)
                    .filter(updated -> updated == 1)
                    .switchIfEmpty(Mono.error(new PushQualityFailure(
                            FailureKind.CONFLICT,
                            "PROFILE_RETIREMENT_CONFLICT"
                    )))
                    .then(updateFamily(command))
                    .then(insertLifecycleEvent(
                            command,
                            target,
                            "PROFILE_RETIRED",
                            command.reasonCode()
                    ))
                    .then(insertCommand(command, "RETIRE", target))
                    .then(versionByProfile(
                            command.projectId(),
                            target.profileId()
                    ));
        })));
        return transactions.transactional(operation);
    }

    private Mono<ProfileVersionView> publishFresh(
            PublishProfileCommand command,
            UUID familyId
    ) {
        return lockDraft(command.projectId(), command.draftId())
                .flatMap(draft -> {
                    if (!"DRAFT".equals(draft.status())) {
                        return Mono.error(new PushQualityFailure(
                                FailureKind.CONFLICT,
                                "PUBLISHED_PROFILE_IMMUTABLE"
                        ));
                    }
                    if (draft.revision() != command.expectedRevision()) {
                        return Mono.error(new PushQualityFailure(
                                FailureKind.PRECONDITION_FAILED,
                                "DRAFT_VERSION_CONFLICT"
                        ));
                    }
                    if (!"VALID".equals(draft.validationState())
                            || draft.configFingerprint() == null
                            || !draft.configFingerprint().equals(
                            command.compiledProfile().configFingerprint())) {
                        return Mono.error(new PushQualityFailure(
                                FailureKind.UNPROCESSABLE_ENTITY,
                                "DRAFT_VALIDATION_REQUIRED"
                        ));
                    }
                    return nextVersion(command.projectId(), familyId)
                            .flatMap(version -> persistPublishedVersion(
                                    command,
                                    familyId,
                                    version
                            ));
                });
    }

    private Mono<ProfileVersionView> persistPublishedVersion(
            PublishProfileCommand command,
            UUID familyId,
            int version
    ) {
        UUID profileId = UUID.randomUUID();
        CompiledProfile compiled = command.compiledProfile();
        return insertProfile(command, profileId, version)
                .then(insertVersionBinding(
                        command,
                        familyId,
                        profileId
                ))
                .thenMany(Flux.fromIterable(compiled.prompts()))
                .concatMap(prompt -> insertPublishedPrompt(
                        command,
                        profileId,
                        prompt
                ))
                .then(updatePublishedDraft(command))
                .filter(updated -> updated == 1)
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                        FailureKind.PRECONDITION_FAILED,
                        "DRAFT_VERSION_CONFLICT"
                )))
                .then(updatePublishedFamily(command, familyId))
                .then(insertPublishEvent(
                        command,
                        familyId,
                        profileId,
                        version
                ))
                .then(insertPublishCommand(
                        command,
                        familyId,
                        profileId,
                        version
                ))
                .then(versionByProfile(command.projectId(), profileId));
    }

    private Mono<UUID> lockFamilyForDraft(UUID projectId, UUID draftId) {
        return database.sql("""
                        SELECT family.id
                          FROM push_evaluation_profile_drafts draft
                          JOIN push_evaluation_profile_families family
                            ON family.project_id = draft.project_id
                           AND family.id = draft.profile_family_id
                         WHERE draft.project_id = :projectId
                           AND draft.id = :draftId
                         FOR UPDATE OF family
                        """)
                .bind("projectId", projectId)
                .bind("draftId", draftId)
                .map((row, metadata) -> requiredUuid(row, "id"))
                .one();
    }

    private Mono<UUID> lockFamily(UUID projectId, UUID familyId) {
        return database.sql("""
                        SELECT id
                          FROM push_evaluation_profile_families
                         WHERE project_id = :projectId
                           AND id = :familyId
                         FOR UPDATE
                        """)
                .bind("projectId", projectId)
                .bind("familyId", familyId)
                .map((row, metadata) -> requiredUuid(row, "id"))
                .one();
    }

    private Mono<DraftLock> lockDraft(UUID projectId, UUID draftId) {
        return database.sql("""
                        SELECT status, revision, validation_state,
                               config_fingerprint
                          FROM push_evaluation_profile_drafts
                         WHERE project_id = :projectId
                           AND id = :draftId
                         FOR UPDATE
                        """)
                .bind("projectId", projectId)
                .bind("draftId", draftId)
                .map((row, metadata) -> new DraftLock(
                        requiredText(row, "status"),
                        requiredLong(row, "revision"),
                        requiredText(row, "validation_state"),
                        row.get("config_fingerprint", String.class)
                ))
                .one();
    }

    private Mono<CommandReplay> replay(
            UUID projectId,
            String operation,
            String idempotencyKeyHash,
            String requestFingerprint
    ) {
        return database.sql("""
                        SELECT request_fingerprint, profile_id
                          FROM push_evaluation_profile_commands
                         WHERE project_id = :projectId
                           AND operation = :operation
                           AND idempotency_key_hash = :idempotencyKeyHash
                        """)
                .bind("projectId", projectId)
                .bind("operation", operation)
                .bind("idempotencyKeyHash", idempotencyKeyHash)
                .map((row, metadata) -> new CommandReplay(
                        requiredText(row, "request_fingerprint"),
                        requiredUuid(row, "profile_id")
                ))
                .one()
                .flatMap(replay -> replay.requestFingerprint().equals(
                        requestFingerprint
                ) ? Mono.just(replay) : Mono.error(new PushQualityFailure(
                        FailureKind.CONFLICT,
                        "IDEMPOTENCY_KEY_REUSED"
                )));
    }

    private Mono<Integer> nextVersion(UUID projectId, UUID familyId) {
        return database.sql("""
                        SELECT COALESCE(max(profile.version), 0) + 1 AS next_version
                          FROM push_evaluation_profile_version_bindings binding
                          JOIN push_evaluation_profiles profile
                            ON profile.project_id = binding.project_id
                           AND profile.id = binding.profile_id
                         WHERE binding.project_id = :projectId
                           AND binding.profile_family_id = :familyId
                        """)
                .bind("projectId", projectId)
                .bind("familyId", familyId)
                .map((row, metadata) -> requiredInt(row, "next_version"))
                .one();
    }

    private Mono<Void> insertProfile(
            PublishProfileCommand command,
            UUID profileId,
            int version
    ) {
        CompiledProfile compiled = command.compiledProfile();
        return database.sql("""
                        INSERT INTO push_evaluation_profiles (
                            id, project_id, name, version, status,
                            profile_schema_version, platform_profile,
                            brand_policy, rules_json, thresholds_json,
                            model_capability_profile, calibration_policy,
                            config_fingerprint, created_by,
                            created_at, updated_at
                        ) VALUES (
                            :id, :projectId, :name, :version, 'PUBLISHED',
                            :schemaVersion, :platformProfile,
                            :brandPolicy, :rulesJson, :thresholdsJson,
                            :modelProfile, :calibrationPolicy,
                            :configFingerprint, :actorId,
                            :occurredAt, :occurredAt
                        )
                        """)
                .bind("id", profileId)
                .bind("projectId", command.projectId())
                .bind("name", command.form().name())
                .bind("version", version)
                .bind("schemaVersion", PROFILE_SCHEMA_VERSION)
                .bind("platformProfile", json(compiled.platformProfile()))
                .bind("brandPolicy", json(compiled.brandPolicy()))
                .bind("rulesJson", json(compiled.rules()))
                .bind("thresholdsJson", json(compiled.thresholds()))
                .bind(
                        "modelProfile",
                        json(compiled.modelCapabilityProfile())
                )
                .bind(
                        "calibrationPolicy",
                        json(compiled.calibrationPolicy())
                )
                .bind(
                        "configFingerprint",
                        compiled.configFingerprint()
                )
                .bind("actorId", command.actorId())
                .bind("occurredAt", timestamp(command.occurredAt()))
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Void> insertVersionBinding(
            PublishProfileCommand command,
            UUID familyId,
            UUID profileId
    ) {
        return database.sql("""
                        INSERT INTO push_evaluation_profile_version_bindings (
                            profile_id, project_id, profile_family_id,
                            availability_status, profile_schema_version,
                            published_at, retired_by, retired_at,
                            retirement_reason_code
                        ) VALUES (
                            :profileId, :projectId, :familyId,
                            'PUBLISHED', :schemaVersion,
                            :publishedAt, NULL, NULL, NULL
                        )
                        """)
                .bind("profileId", profileId)
                .bind("projectId", command.projectId())
                .bind("familyId", familyId)
                .bind("schemaVersion", PROFILE_SCHEMA_VERSION)
                .bind("publishedAt", timestamp(command.occurredAt()))
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Void> insertPublishedPrompt(
            PublishProfileCommand command,
            UUID profileId,
            ProfilePromptSnapshot prompt
    ) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                        INSERT INTO push_evaluation_profile_version_task_bindings (
                            project_id, profile_id, task_type, source_type,
                            task_profile_version_id, prompt_version_number,
                            built_in_prompt_version, prompt_digest,
                            safety_envelope_version,
                            rubric_version, rubric_digest,
                            output_schema_version, output_schema_digest,
                            model_binding_version, protection_json,
                            quality_state_at_publication
                        ) VALUES (
                            :projectId, :profileId, :taskType, :sourceType,
                            :taskProfileVersionId, :promptVersionNumber,
                            :builtInPromptVersion, :promptDigest,
                            :safetyEnvelopeVersion,
                            :rubricVersion, :rubricDigest,
                            :outputSchemaVersion, :outputSchemaDigest,
                            :modelBindingVersion, :protectionJson,
                            :qualityState
                        )
                        """)
                .bind("projectId", command.projectId())
                .bind("profileId", profileId)
                .bind("taskType", prompt.checkType().taskType())
                .bind("sourceType", prompt.source().name())
                .bind("promptDigest", prompt.promptDigest())
                .bind(
                        "safetyEnvelopeVersion",
                        prompt.protection().safetyEnvelopeVersion()
                )
                .bind("rubricVersion", prompt.protection().rubricVersion())
                .bind("rubricDigest", prompt.protection().rubricDigest())
                .bind(
                        "outputSchemaVersion",
                        prompt.protection().outputSchemaVersion()
                )
                .bind(
                        "outputSchemaDigest",
                        prompt.protection().outputSchemaDigest()
                )
                .bind(
                        "modelBindingVersion",
                        prompt.protection().modelBindingVersion()
                )
                .bind("protectionJson", json(prompt.protection()))
                .bind("qualityState", prompt.qualityState().name());
        statement = bindNullable(
                statement,
                "taskProfileVersionId",
                prompt.promptVersionId(),
                UUID.class
        );
        statement = bindNullable(
                statement,
                "promptVersionNumber",
                prompt.promptVersion(),
                Integer.class
        );
        statement = bindNullable(
                statement,
                "builtInPromptVersion",
                prompt.builtInVersion(),
                String.class
        );
        return statement.fetch().rowsUpdated().then();
    }

    private Mono<Long> updatePublishedDraft(PublishProfileCommand command) {
        return database.sql("""
                        UPDATE push_evaluation_profile_drafts
                           SET status = 'PUBLISHED',
                               revision = revision + 1,
                               updated_by = :actorId,
                               updated_at = :occurredAt
                         WHERE project_id = :projectId
                           AND id = :draftId
                           AND status = 'DRAFT'
                           AND revision = :expectedRevision
                        """)
                .bind("actorId", command.actorId())
                .bind("occurredAt", timestamp(command.occurredAt()))
                .bind("projectId", command.projectId())
                .bind("draftId", command.draftId())
                .bind("expectedRevision", command.expectedRevision())
                .fetch()
                .rowsUpdated();
    }

    private Mono<Void> updatePublishedFamily(
            PublishProfileCommand command,
            UUID familyId
    ) {
        return database.sql("""
                        UPDATE push_evaluation_profile_families
                           SET display_name = :name,
                               description = :description,
                               updated_by = :actorId,
                               updated_at = :occurredAt
                         WHERE project_id = :projectId
                           AND id = :familyId
                        """)
                .bind("name", command.form().name())
                .bind("description", command.form().description())
                .bind("actorId", command.actorId())
                .bind("occurredAt", timestamp(command.occurredAt()))
                .bind("projectId", command.projectId())
                .bind("familyId", familyId)
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Void> insertPublishEvent(
            PublishProfileCommand command,
            UUID familyId,
            UUID profileId,
            int version
    ) {
        Map<String, String> promptDigests = new LinkedHashMap<>();
        command.compiledProfile().prompts().forEach(prompt ->
                promptDigests.put(
                        prompt.checkType().taskType(),
                        prompt.promptDigest()
                ));
        return database.sql("""
                        INSERT INTO push_evaluation_profile_events (
                            id, project_id, profile_family_id, draft_id,
                            profile_id, event_type, reason_code, actor_id,
                            old_config_fingerprint, new_config_fingerprint,
                            old_prompt_digest, new_prompt_digest,
                            request_fingerprint, metadata_json, occurred_at
                        ) VALUES (
                            :id, :projectId, :familyId, :draftId,
                            :profileId, 'PROFILE_PUBLISHED',
                            'PROFILE_VALIDATED_AND_PUBLISHED', :actorId,
                            NULL, :configFingerprint,
                            NULL, NULL, :requestFingerprint,
                            :metadataJson, :occurredAt
                        )
                        """)
                .bind("id", UUID.randomUUID())
                .bind("projectId", command.projectId())
                .bind("familyId", familyId)
                .bind("draftId", command.draftId())
                .bind("profileId", profileId)
                .bind("actorId", command.actorId())
                .bind(
                        "configFingerprint",
                        command.compiledProfile().configFingerprint()
                )
                .bind("requestFingerprint", command.requestFingerprint())
                .bind("metadataJson", json(Map.of(
                        "profileVersion", version,
                        "promptDigests", promptDigests
                )))
                .bind("occurredAt", timestamp(command.occurredAt()))
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Void> insertPublishCommand(
            PublishProfileCommand command,
            UUID familyId,
            UUID profileId,
            int version
    ) {
        return insertCommand(
                command.projectId(),
                "PUBLISH",
                command.idempotencyKeyHash(),
                command.requestFingerprint(),
                familyId,
                command.draftId(),
                profileId,
                version,
                command.actorId(),
                command.occurredAt()
        );
    }

    private Mono<Void> upsertDefault(
            VersionCommand command,
            VersionRow target
    ) {
        return database.sql("""
                        INSERT INTO push_evaluation_profile_defaults (
                            project_id, profile_family_id, profile_id,
                            set_by, set_at
                        ) VALUES (
                            :projectId, :familyId, :profileId,
                            :actorId, :occurredAt
                        )
                        ON CONFLICT (project_id)
                        DO UPDATE SET
                            profile_family_id = EXCLUDED.profile_family_id,
                            profile_id = EXCLUDED.profile_id,
                            set_by = EXCLUDED.set_by,
                            set_at = EXCLUDED.set_at
                        """)
                .bind("projectId", command.projectId())
                .bind("familyId", command.profileFamilyId())
                .bind("profileId", target.profileId())
                .bind("actorId", command.actorId())
                .bind("occurredAt", timestamp(command.occurredAt()))
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Long> retireBinding(
            VersionCommand command,
            VersionRow target
    ) {
        return database.sql("""
                        UPDATE push_evaluation_profile_version_bindings
                           SET availability_status = 'RETIRED',
                               retired_by = :actorId,
                               retired_at = :occurredAt,
                               retirement_reason_code = :reasonCode
                         WHERE project_id = :projectId
                           AND profile_id = :profileId
                           AND availability_status = 'PUBLISHED'
                        """)
                .bind("actorId", command.actorId())
                .bind("occurredAt", timestamp(command.occurredAt()))
                .bind("reasonCode", command.reasonCode())
                .bind("projectId", command.projectId())
                .bind("profileId", target.profileId())
                .fetch()
                .rowsUpdated();
    }

    private Mono<Void> updateFamily(VersionCommand command) {
        return database.sql("""
                        UPDATE push_evaluation_profile_families
                           SET updated_by = :actorId,
                               updated_at = :occurredAt
                         WHERE project_id = :projectId
                           AND id = :familyId
                        """)
                .bind("actorId", command.actorId())
                .bind("occurredAt", timestamp(command.occurredAt()))
                .bind("projectId", command.projectId())
                .bind("familyId", command.profileFamilyId())
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Void> insertLifecycleEvent(
            VersionCommand command,
            VersionRow target,
            String eventType,
            String reasonCode
    ) {
        return database.sql("""
                        INSERT INTO push_evaluation_profile_events (
                            id, project_id, profile_family_id, draft_id,
                            profile_id, event_type, reason_code, actor_id,
                            old_config_fingerprint, new_config_fingerprint,
                            old_prompt_digest, new_prompt_digest,
                            request_fingerprint, metadata_json, occurred_at
                        ) VALUES (
                            :id, :projectId, :familyId, NULL,
                            :profileId, :eventType, :reasonCode, :actorId,
                            :configFingerprint, :configFingerprint,
                            NULL, NULL, :requestFingerprint,
                            :metadataJson, :occurredAt
                        )
                        """)
                .bind("id", UUID.randomUUID())
                .bind("projectId", command.projectId())
                .bind("familyId", command.profileFamilyId())
                .bind("profileId", target.profileId())
                .bind("eventType", eventType)
                .bind("reasonCode", reasonCode)
                .bind("actorId", command.actorId())
                .bind("configFingerprint", target.configFingerprint())
                .bind("requestFingerprint", command.requestFingerprint())
                .bind("metadataJson", json(Map.of(
                        "profileVersion", target.version()
                )))
                .bind("occurredAt", timestamp(command.occurredAt()))
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Void> insertCommand(
            VersionCommand command,
            String operation,
            VersionRow target
    ) {
        return insertCommand(
                command.projectId(),
                operation,
                command.idempotencyKeyHash(),
                command.requestFingerprint(),
                command.profileFamilyId(),
                null,
                target.profileId(),
                target.version(),
                command.actorId(),
                command.occurredAt()
        );
    }

    private Mono<Void> insertCommand(
            UUID projectId,
            String operation,
            String idempotencyKeyHash,
            String requestFingerprint,
            UUID familyId,
            UUID draftId,
            UUID profileId,
            int version,
            String actorId,
            Instant completedAt
    ) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                        INSERT INTO push_evaluation_profile_commands (
                            id, project_id, operation,
                            idempotency_key_hash, request_fingerprint,
                            profile_family_id, draft_id, profile_id,
                            profile_version, actor_id, completed_at
                        ) VALUES (
                            :id, :projectId, :operation,
                            :idempotencyKeyHash, :requestFingerprint,
                            :familyId, :draftId, :profileId,
                            :profileVersion, :actorId, :completedAt
                        )
                        """)
                .bind("id", UUID.randomUUID())
                .bind("projectId", projectId)
                .bind("operation", operation)
                .bind("idempotencyKeyHash", idempotencyKeyHash)
                .bind("requestFingerprint", requestFingerprint)
                .bind("familyId", familyId)
                .bind("profileId", profileId)
                .bind("profileVersion", version)
                .bind("actorId", actorId)
                .bind("completedAt", timestamp(completedAt));
        statement = bindNullable(
                statement,
                "draftId",
                draftId,
                UUID.class
        );
        return statement.fetch().rowsUpdated().then();
    }

    private Mono<ProfileVersionView> versionByProfile(
            UUID projectId,
            UUID profileId
    ) {
        return database.sql("""
                        SELECT %s
                          FROM push_evaluation_profile_version_bindings binding
                          JOIN push_evaluation_profiles profile
                            ON profile.project_id = binding.project_id
                           AND profile.id = binding.profile_id
                          JOIN push_evaluation_profile_families family
                            ON family.project_id = binding.project_id
                           AND family.id = binding.profile_family_id
                          LEFT JOIN push_evaluation_profile_defaults defaults
                            ON defaults.project_id = binding.project_id
                           AND defaults.profile_id = binding.profile_id
                         WHERE binding.project_id = :projectId
                           AND binding.profile_id = :profileId
                        """.formatted(VERSION_COLUMNS))
                .bind("projectId", projectId)
                .bind("profileId", profileId)
                .map((row, metadata) -> versionRow(row))
                .one()
                .flatMap(this::hydrate);
    }

    private Mono<VersionRow> versionByFamilyAndNumber(
            UUID projectId,
            UUID familyId,
            int version
    ) {
        return database.sql("""
                        SELECT %s
                          FROM push_evaluation_profile_version_bindings binding
                          JOIN push_evaluation_profiles profile
                            ON profile.project_id = binding.project_id
                           AND profile.id = binding.profile_id
                          JOIN push_evaluation_profile_families family
                            ON family.project_id = binding.project_id
                           AND family.id = binding.profile_family_id
                          LEFT JOIN push_evaluation_profile_defaults defaults
                            ON defaults.project_id = binding.project_id
                           AND defaults.profile_id = binding.profile_id
                         WHERE binding.project_id = :projectId
                           AND binding.profile_family_id = :familyId
                           AND profile.version = :version
                        """.formatted(VERSION_COLUMNS))
                .bind("projectId", projectId)
                .bind("familyId", familyId)
                .bind("version", version)
                .map((row, metadata) -> versionRow(row))
                .one();
    }

    private Mono<ProfileVersionView> hydrate(VersionRow row) {
        return promptBindings(row.projectId(), row.profileId())
                .collectList()
                .map(prompts -> {
                    boolean exact = prompts.size() == CheckType.values().length;
                    if (PROFILE_SCHEMA_VERSION.equals(row.profileSchemaVersion())
                            && !exact) {
                        throw new IllegalStateException(
                                "Published v2 profile prompt lineage is incomplete"
                        );
                    }
                    if (!prompts.isEmpty() && !exact) {
                        throw new IllegalStateException(
                                "Published profile prompt lineage is partial"
                        );
                    }
                    return new ProfileVersionView(
                            row.profileFamilyId(),
                            row.profileId(),
                            row.version(),
                            row.name(),
                            row.description(),
                            row.availabilityStatus(),
                            row.profileSchemaVersion(),
                            row.configFingerprint(),
                            row.aiMode(),
                            row.defaultProfile(),
                            exact,
                            prompts,
                            row.publishedBy(),
                            row.publishedAt(),
                            row.retiredBy(),
                            row.retiredAt(),
                            row.retirementReasonCode()
                    );
                });
    }

    private Flux<ProfilePromptSnapshot> promptBindings(
            UUID projectId,
            UUID profileId
    ) {
        return database.sql("""
                        SELECT task_type, source_type,
                               task_profile_version_id,
                               prompt_version_number,
                               built_in_prompt_version, prompt_digest,
                               quality_state_at_publication,
                               protection_json
                          FROM push_evaluation_profile_version_task_bindings
                         WHERE project_id = :projectId
                           AND profile_id = :profileId
                         ORDER BY task_type
                        """)
                .bind("projectId", projectId)
                .bind("profileId", profileId)
                .map((row, metadata) -> new ProfilePromptSnapshot(
                        checkType(requiredText(row, "task_type")),
                        requiredEnum(row, "source_type", PromptSource.class),
                        row.get("task_profile_version_id", UUID.class),
                        nullableInt(row.get("prompt_version_number")),
                        row.get("built_in_prompt_version", String.class),
                        requiredText(row, "prompt_digest"),
                        requiredEnum(
                                row,
                                "quality_state_at_publication",
                                PromptQualityState.class
                        ),
                        readJson(
                                row.get("protection_json"),
                                PromptProtection.class
                        )
                ))
                .all();
    }

    private VersionRow versionRow(Row row) {
        String aiMode = row.get("ai_mode", String.class);
        return new VersionRow(
                requiredUuid(row, "project_id"),
                requiredUuid(row, "profile_family_id"),
                requiredUuid(row, "profile_id"),
                requiredInt(row, "profile_version"),
                requiredText(row, "profile_name"),
                text(row, "profile_description"),
                requiredEnum(
                        row,
                        "availability_status",
                        AvailabilityStatus.class
                ),
                requiredText(row, "profile_schema_version"),
                requiredText(row, "config_fingerprint"),
                safeAiMode(aiMode),
                requiredBoolean(row, "is_default"),
                requiredText(row, "published_by"),
                requiredInstant(row, "published_at"),
                row.get("retired_by", String.class),
                nullableInstant(row.get("retired_at")),
                row.get("retirement_reason_code", String.class)
        );
    }

    private Json json(Object value) {
        try {
            return Json.of(objectMapper.writeValueAsString(value));
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not serialize Push profile lifecycle metadata",
                    error
            );
        }
    }

    private <T> T readJson(Object value, Class<T> type) {
        try {
            String text = value instanceof Json postgres
                    ? postgres.asString()
                    : String.valueOf(value);
            return objectMapper.readValue(text, type);
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Stored Push profile lifecycle metadata is invalid",
                    error
            );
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

    private static CheckType checkType(String taskType) {
        for (CheckType check : CheckType.values()) {
            if (check.taskType().equals(taskType)) {
                return check;
            }
        }
        throw new IllegalStateException(
                "Unknown published prompt task type: " + taskType
        );
    }

    private static AiMode safeAiMode(String value) {
        if (value == null || value.isBlank()) {
            return AiMode.ADVISORY;
        }
        try {
            return AiMode.valueOf(value);
        } catch (IllegalArgumentException ignored) {
            return AiMode.ADVISORY;
        }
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

    private static String text(Row row, String column) {
        String value = row.get(column, String.class);
        return value == null ? "" : value;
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

    private static Integer nullableInt(Object value) {
        return value instanceof Number number ? number.intValue() : null;
    }

    private static boolean requiredBoolean(Row row, String column) {
        Boolean value = row.get(column, Boolean.class);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }

    private static Instant requiredInstant(Row row, String column) {
        Instant value = nullableInstant(row.get(column));
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }

    private static Instant nullableInstant(Object value) {
        if (value instanceof OffsetDateTime offset) {
            return offset.toInstant();
        }
        return value instanceof Instant instant ? instant : null;
    }

    private static <E extends Enum<E>> E requiredEnum(
            Row row,
            String column,
            Class<E> type
    ) {
        return Enum.valueOf(type, requiredText(row, column));
    }

    private static OffsetDateTime timestamp(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private record DraftLock(
            String status,
            long revision,
            String validationState,
            String configFingerprint
    ) {
    }

    private record CommandReplay(
            String requestFingerprint,
            UUID profileId
    ) {
    }

    private record VersionRow(
            UUID projectId,
            UUID profileFamilyId,
            UUID profileId,
            int version,
            String name,
            String description,
            AvailabilityStatus availabilityStatus,
            String profileSchemaVersion,
            String configFingerprint,
            AiMode aiMode,
            boolean defaultProfile,
            String publishedBy,
            Instant publishedAt,
            String retiredBy,
            Instant retiredAt,
            String retirementReasonCode
    ) {
    }
}
