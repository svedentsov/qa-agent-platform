package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProfileBuilderCompiler;
import com.svedentsov.qa.pushquality.application.PushProfilePageWindow;
import com.svedentsov.qa.pushquality.application.PushProfilePromptService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushProfilePreviewArtifactPort
        .PreviewArtifactCoordinate;
import com.svedentsov.qa.pushquality.application.PushProfilePreviewArtifactPort
        .StoredPreviewArtifact;
import com.svedentsov.qa.pushquality.application.PushProfilePreviewPort
        .CompletePreviewCommand;
import com.svedentsov.qa.pushquality.application.PushProfilePreviewPort
        .StartPreviewCommand;
import com.svedentsov.qa.pushquality.application.PushProfilePromptArtifactPort
        .StoredPromptArtifact;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.PushProfileCalibrationPort
        .CompleteCalibrationCommand;
import com.svedentsov.qa.pushquality.application.PushProfileCalibrationPort
        .StartCalibrationCommand;
import com.svedentsov.qa.pushquality.application.PushProfilePromptCompiler;
import com.svedentsov.qa.pushquality.application.PushProfilePromptPort
        .PublishPromptVersionCommand;
import com.svedentsov.qa.pushquality.application.PushProfilePromptPort
        .ReservePromptArtifactCommand;
import com.svedentsov.qa.pushquality.application.PushSemanticOutputSchemaRegistry;
import com.svedentsov.qa.pushquality.application.PushSemanticRubricRegistry;
import com.svedentsov.qa.pushquality.application.PushSemanticTaskContractRegistry;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.CreateDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.AbandonDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.CheckType;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.PresetCode;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfilePromptSnapshot;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.UpdateDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ValidateDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ValidationState;
import com.svedentsov.qa.pushquality.domain.PushProfileLifecycleContracts.PublishProfileCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileLifecycleContracts.VersionCommand;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.PromptQualityState;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.PromptSource;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .DifferenceDirection;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .PreviewDifference;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .PreviewMode;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .PrivateInputLifecycle;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .ProfilePreview;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .CalibrationAggregate;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .CheckKind;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .JobStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .PromptBinding;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
         .SemanticTaskType;
import com.svedentsov.qa.shared.security.RequestIdentity;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Mono;

import java.io.InputStream;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.Duration;
import java.time.Clock;
import java.time.ZoneOffset;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static com.svedentsov.qa.pushquality.domain
        .PushProfilePreviewContracts.ANALYSIS_COVERAGE;
import static com.svedentsov.qa.pushquality.domain
        .PushProfilePreviewContracts.CATALOG_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushProfilePreviewContracts.CONTRACT_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushProfilePreviewContracts.DISCLAIMER;

@Tag("push-quality-postgres")
class PostgresPushProfileBuilderRepositoryTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID OTHER_PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000002"
    );
    private static final Instant NOW =
            Instant.parse("2026-08-02T15:00:00Z");
    private static final ObjectMapper OBJECT_MAPPER =
            new ObjectMapper().findAndRegisterModules();
    private static final PushProfileBuilderCompiler COMPILER =
            new PushProfileBuilderCompiler(OBJECT_MAPPER);
    private static final PushProfilePromptCompiler PROMPT_COMPILER =
            new PushProfilePromptCompiler(
                    new PushSemanticTaskContractRegistry(
                            new PushSemanticRubricRegistry(),
                            new PushSemanticOutputSchemaRegistry()
                    )
            );

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("push_profile_builder_repository")
                    .withUsername("qa")
                    .withPassword("qa");

    private static PostgresPushProfileBuilderRepository repository;
    private static PostgresPushProfilePromptRepository promptRepository;
    private static PostgresPushProfileLifecycleRepository lifecycleRepository;
    private static PostgresPushProfileCalibrationRepository
            calibrationRepository;
    private static PostgresPushProfilePreviewRepository previewRepository;
    private static PostgresPushProfileRunPromptRepository
            runPromptRepository;

    @TempDir
    Path promptStorageRoot;

    @BeforeAll
    static void prepareDatabase() throws Exception {
        POSTGRES.start();
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
            statement.execute("""
                    CREATE TABLE test_case_projects (
                        id UUID PRIMARY KEY
                    )
                    """);
            statement.execute("""
                    INSERT INTO test_case_projects(id)
                    VALUES ('%s'), ('%s')
                    """.formatted(PROJECT_ID, OTHER_PROJECT_ID));
            statement.execute("""
                    CREATE TABLE push_evaluation_profiles (
                        id UUID PRIMARY KEY,
                        project_id UUID NOT NULL
                            REFERENCES test_case_projects(id),
                        name VARCHAR(160) NOT NULL,
                        version INTEGER NOT NULL,
                        status VARCHAR(24) NOT NULL,
                        profile_schema_version VARCHAR(80) NOT NULL,
                        platform_profile JSONB NOT NULL,
                        brand_policy JSONB NOT NULL,
                        rules_json JSONB NOT NULL,
                        thresholds_json JSONB NOT NULL,
                        model_capability_profile JSONB NOT NULL,
                        calibration_policy JSONB NOT NULL,
                        config_fingerprint VARCHAR(64) NOT NULL,
                        created_by VARCHAR(255) NOT NULL,
                        created_at TIMESTAMPTZ NOT NULL,
                        updated_at TIMESTAMPTZ NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE push_evaluation_runs (
                        id UUID PRIMARY KEY,
                        project_id UUID NOT NULL
                            REFERENCES test_case_projects(id),
                        profile_id UUID
                            REFERENCES push_evaluation_profiles(id),
                        started_at TIMESTAMPTZ,
                        config_fingerprint VARCHAR(64),
                        input_snapshot_json JSONB NOT NULL DEFAULT '{}'::jsonb
                    )
                    """);
            statement.execute("""
                    CREATE OR REPLACE FUNCTION
                        reject_pushquality_append_only_mutation()
                    RETURNS trigger
                    LANGUAGE plpgsql
                    AS $$
                    BEGIN
                        RAISE EXCEPTION 'push quality record is append-only'
                            USING ERRCODE = '23514';
                    END
                    $$
                    """);
            apply(
                    connection,
                    "V514__Create_push_evaluation_profile_builder_foundation.sql"
            );
            apply(
                    connection,
                    "V516__Create_push_profile_prompt_versions.sql"
            );
            apply(
                    connection,
                    "V517__Create_push_profile_publication_lifecycle.sql"
            );
            apply(
                    connection,
                    "V518__Create_push_profile_calibration_jobs.sql"
            );
            apply(
                    connection,
                    "V519__Create_push_profile_preview_lifecycle.sql"
            );
        }

        ConnectionFactory connectionFactory = ConnectionFactories.get(
                "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                        + POSTGRES.getPassword() + "@"
                        + POSTGRES.getHost() + ":"
                        + POSTGRES.getMappedPort(5432) + "/"
                        + POSTGRES.getDatabaseName()
        );
        repository = new PostgresPushProfileBuilderRepository(
                DatabaseClient.create(connectionFactory),
                OBJECT_MAPPER,
                new R2dbcTransactionManager(connectionFactory)
        );
        promptRepository = new PostgresPushProfilePromptRepository(
                DatabaseClient.create(connectionFactory),
                OBJECT_MAPPER,
                new R2dbcTransactionManager(connectionFactory)
        );
        lifecycleRepository = new PostgresPushProfileLifecycleRepository(
                DatabaseClient.create(connectionFactory),
                OBJECT_MAPPER,
                new R2dbcTransactionManager(connectionFactory)
        );
        calibrationRepository = new PostgresPushProfileCalibrationRepository(
                DatabaseClient.create(connectionFactory),
                OBJECT_MAPPER,
                new R2dbcTransactionManager(connectionFactory)
        );
        previewRepository = new PostgresPushProfilePreviewRepository(
                DatabaseClient.create(connectionFactory),
                OBJECT_MAPPER,
                new R2dbcTransactionManager(connectionFactory)
        );
        runPromptRepository = new PostgresPushProfileRunPromptRepository(
                DatabaseClient.create(connectionFactory),
                OBJECT_MAPPER
        );
    }

    @BeforeEach
    void clearData() throws SQLException {
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    TRUNCATE TABLE
                        push_profile_preview_requests,
                        push_semantic_acceptance_corpora,
                        push_semantic_calibration_jobs,
                        push_evaluation_profile_events,
                        push_evaluation_profile_defaults,
                        push_evaluation_profile_commands,
                        push_evaluation_profile_version_task_bindings,
                        push_evaluation_profile_draft_task_bindings,
                        push_semantic_task_profile_versions,
                        push_semantic_prompt_artifacts,
                        push_semantic_task_profile_families,
                        push_evaluation_profile_drafts,
                        push_evaluation_profile_version_bindings,
                        push_evaluation_profile_families,
                        push_evaluation_runs,
                        push_evaluation_profiles
                    """);
            statement.execute("""
                    INSERT INTO push_semantic_acceptance_corpora (
                        id, task_type, corpus_version, manifest_digest,
                        oracle_version, locale, pool_status
                    ) VALUES (
                        '00000000-0000-0000-0000-00000000a001',
                        'CLAIM_EXTRACT',
                        'push-semantic-ru-oracle-corpus-v4',
                        '005f95557857b583b05a490894233dcef5ece6ecb0add4f2a46e589e122ec9b7',
                        'push-semantic-calibration-oracle-v3',
                        'ru-RU',
                        'AVAILABLE'
                    )
                    """);
        }
    }

    @Test
    void privatePreviewLifecycleIsDurableIdempotentAndRawTextFree()
            throws Exception {
        UUID draftId = id("private-preview-draft");
        UUID familyId = id("private-preview-family");
        createDraft(draftId, familyId, "a".repeat(64));
        Instant expiresAt = NOW.plusSeconds(3_600);
        StartPreviewCommand start = privatePreviewCommand(
                1,
                draftId,
                familyId,
                NOW,
                expiresAt
        );

        var reservation = previewRepository.reserve(start).block();

        assertThat(reservation).isNotNull();
        assertThat(reservation.created()).isTrue();
        assertThat(reservation.status().name()).isEqualTo("PROCESSING");
        Instant deletedAt = NOW.plusSeconds(2);
        ProfilePreview result = privatePreviewResult(
                start.previewId(),
                draftId,
                expiresAt,
                deletedAt
        );
        assertThat(previewRepository.complete(new CompletePreviewCommand(
                start.previewId(),
                PROJECT_ID,
                result,
                NOW.plusSeconds(3),
                deletedAt
        )).block()).isEqualTo(result);

        var replay = previewRepository.reserve(start).block();
        assertThat(replay).isNotNull();
        assertThat(replay.created()).isFalse();
        assertThat(replay.completedResult()).isEqualTo(result);
        assertThat(singleText("""
                SELECT status
                  FROM push_profile_preview_requests
                 WHERE id = '%s'
                """.formatted(start.previewId()))).isEqualTo("COMPLETED");
        assertThat(singleText("""
                SELECT to_jsonb(preview)::text
                  FROM push_profile_preview_requests preview
                 WHERE id = '%s'
                """.formatted(start.previewId())))
                .doesNotContain("Секретный заголовок")
                .doesNotContain("Секретное описание");

        StartPreviewCommand reusedKey = new StartPreviewCommand(
                id("different-preview-id"),
                start.projectId(),
                start.draftId(),
                start.draftRevision(),
                start.profileFamilyId(),
                start.mode(),
                start.catalogVersion(),
                start.syntheticExampleId(),
                new PreviewArtifactCoordinate(
                        PROJECT_ID,
                        draftId,
                        id("different-preview-id"),
                        id("different-artifact-id")
                ),
                new StoredPreviewArtifact(
                        new PreviewArtifactCoordinate(
                                PROJECT_ID,
                                draftId,
                                id("different-preview-id"),
                                id("different-artifact-id")
                        ).locator(),
                        "e".repeat(64),
                        128
                ),
                expiresAt,
                start.idempotencyKeyHash(),
                "f".repeat(64),
                start.actorId(),
                NOW.plusSeconds(4)
        );
        assertThatThrownBy(() -> previewRepository.reserve(reusedKey).block())
                .isInstanceOf(PushQualityFailure.class)
                .satisfies(error -> assertThat(
                        ((PushQualityFailure) error).kind()
                ).isEqualTo(PushQualityFailure.FailureKind.CONFLICT));
    }

    @Test
    void privatePreviewRateLimitAndExpiryAreEnforced() throws Exception {
        UUID draftId = id("rate-preview-draft");
        UUID familyId = id("rate-preview-family");
        createDraft(draftId, familyId, "b".repeat(64));

        for (int index = 1; index <= 20; index++) {
            StartPreviewCommand start = privatePreviewCommand(
                    index,
                    draftId,
                    familyId,
                    NOW.plusSeconds(index),
                    NOW.plusSeconds(600 + index)
            );
            assertThat(previewRepository.reserve(start).block())
                    .isNotNull();
        }

        StartPreviewCommand limited = privatePreviewCommand(
                21,
                draftId,
                familyId,
                NOW.plusSeconds(21),
                NOW.plusSeconds(621)
        );
        assertThatThrownBy(() -> previewRepository.reserve(limited).block())
                .isInstanceOf(PushQualityFailure.class)
                .satisfies(error -> assertThat(
                        ((PushQualityFailure) error).kind()
                ).isEqualTo(
                        PushQualityFailure.FailureKind.TOO_MANY_REQUESTS
                ));

        var expired = previewRepository.findExpired(
                NOW.plusSeconds(700),
                100
        ).collectList().block();
        assertThat(expired).hasSize(20);
        UUID expiredId = expired.getFirst().previewId();
        previewRepository.markExpired(
                expiredId,
                NOW.plusSeconds(701)
        ).block();
        assertThat(singleText("""
                SELECT status
                  FROM push_profile_preview_requests
                 WHERE id = '%s'
                """.formatted(expiredId))).isEqualTo("EXPIRED");
        assertThat(previewRepository.findExpired(
                NOW.plusSeconds(700),
                100
        ).collectList().block()).hasSize(19);
    }

    @Test
    void publishesExactFivePromptLineageIdempotentlyAndRetiresOnlyBinding()
            throws Exception {
        ProfileForm form = COMPILER.preset(PresetCode.RECOMMENDED);
        UUID familyId = UUID.fromString(
                "20000000-0000-0000-0000-000000000077"
        );
        UUID draftId = UUID.fromString(
                "30000000-0000-0000-0000-000000000077"
        );
        var created = repository.createDraft(new CreateDraftCommand(
                draftId,
                PROJECT_ID,
                familyId,
                null,
                "builder:" + familyId,
                form,
                "1".repeat(64),
                "owner-id",
                NOW
        )).block();
        assertThat(created).isNotNull();
        List<ProfilePromptSnapshot> promptBundle = builtInPrompts();
        String fingerprint = COMPILER.fingerprint(form, promptBundle);
        var validated = repository.validateDraft(new ValidateDraftCommand(
                PROJECT_ID,
                draftId,
                1,
                ValidationState.VALID,
                List.of(),
                fingerprint,
                "2".repeat(64),
                "owner-id",
                NOW.plusSeconds(1)
        )).block();
        assertThat(validated).isNotNull();

        PublishProfileCommand publish = new PublishProfileCommand(
                PROJECT_ID,
                draftId,
                2,
                form,
                COMPILER.compile(form, promptBundle),
                "3".repeat(64),
                "4".repeat(64),
                "owner-id",
                NOW.plusSeconds(2)
        );
        var first = lifecycleRepository.publish(publish).block();
        var replay = lifecycleRepository.publish(publish).block();

        assertThat(first).isNotNull();
        assertThat(replay).isNotNull();
        assertThat(replay.profileId()).isEqualTo(first.profileId());
        assertThat(first.version()).isEqualTo(1);
        assertThat(first.exactPromptLineage()).isTrue();
        assertThat(first.prompts()).hasSize(5);
        assertThat(count("push_evaluation_profiles")).isEqualTo(1);
        assertThat(count("push_evaluation_profile_commands")).isEqualTo(1);
        var publishedPrompt = promptRepository.findPublishedBinding(
                PROJECT_ID,
                first.profileId(),
                SemanticTaskType.CLAIM_EXTRACT
        ).block();
        assertThat(publishedPrompt).isNotNull();
        assertThat(publishedPrompt.profileId()).isEqualTo(first.profileId());
        assertThat(publishedPrompt.source()).isEqualTo(PromptSource.BUILT_IN);
        assertThat(publishedPrompt.builtInVersion())
                .isEqualTo(PROMPT_COMPILER.builtInPromptVersion(
                        SemanticTaskType.CLAIM_EXTRACT
                ));
        assertThat(promptRepository.findPublishedBinding(
                OTHER_PROJECT_ID,
                first.profileId(),
                SemanticTaskType.CLAIM_EXTRACT
        ).block()).isNull();

        UUID startedRunId = id("published-profile-run");
        String runConfigFingerprint = "e".repeat(64);
        insertStartedRun(
                startedRunId,
                first.profileId(),
                runConfigFingerprint,
                first.prompts()
        );
        var selectedPrompt = runPromptRepository.find(
                PROJECT_ID,
                startedRunId,
                SemanticTaskType.CLAIM_EXTRACT,
                runConfigFingerprint
        ).block();
        assertThat(selectedPrompt).isNotNull();
        assertThat(selectedPrompt.managedProfile()).isTrue();
        assertThat(selectedPrompt.prompt()).isEqualTo(new PromptBinding(
                SemanticTaskType.CLAIM_EXTRACT,
                first.prompts().getFirst().source(),
                first.prompts().getFirst().promptVersionId(),
                first.prompts().getFirst().promptVersion(),
                first.prompts().getFirst().builtInVersion(),
                first.prompts().getFirst().promptDigest(),
                first.prompts().getFirst().protection()
        ));
        assertThat(runPromptRepository.find(
                PROJECT_ID,
                startedRunId,
                SemanticTaskType.CLAIM_EXTRACT,
                "f".repeat(64)
        ).block()).isNull();

        UUID corruptedRunId = id("corrupted-profile-run");
        insertStartedRun(
                corruptedRunId,
                first.profileId(),
                runConfigFingerprint,
                first.prompts().stream()
                        .map(prompt -> prompt.checkType()
                                == CheckType.CLAIMS
                                ? new ProfilePromptSnapshot(
                                        prompt.checkType(),
                                        prompt.source(),
                                        prompt.promptVersionId(),
                                        prompt.promptVersion(),
                                        prompt.builtInVersion(),
                                        "0".repeat(64),
                                        prompt.qualityState(),
                                        prompt.protection()
                                )
                                : prompt)
                        .toList()
        );
        assertThatThrownBy(() -> runPromptRepository.find(
                PROJECT_ID,
                corruptedRunId,
                SemanticTaskType.CLAIM_EXTRACT,
                runConfigFingerprint
        ).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("does not match its immutable snapshot");

        VersionCommand retire = new VersionCommand(
                PROJECT_ID,
                familyId,
                1,
                "SUPERSEDED",
                "5".repeat(64),
                "6".repeat(64),
                "owner-id",
                NOW.plusSeconds(3)
        );
        var retired = lifecycleRepository.retire(retire).block();

        assertThat(retired).isNotNull();
        assertThat(retired.availabilityStatus().name())
                .isEqualTo("RETIRED");
        assertThat(retired.configFingerprint()).isEqualTo(fingerprint);
        assertThat(singleText("""
                SELECT status FROM push_evaluation_profiles
                 WHERE id = '%s'
                """.formatted(first.profileId()))).isEqualTo("PUBLISHED");
        assertThat(singleText("""
                SELECT availability_status
                  FROM push_evaluation_profile_version_bindings
                 WHERE profile_id = '%s'
                """.formatted(first.profileId()))).isEqualTo("RETIRED");
        assertThat(runPromptRepository.find(
                PROJECT_ID,
                startedRunId,
                SemanticTaskType.CLAIM_EXTRACT,
                runConfigFingerprint
        ).block()).isEqualTo(selectedPrompt);

        var base = repository.findPublishedBase(
                PROJECT_ID,
                first.profileId()
        ).block();
        assertThat(base).isNotNull();
        assertThat(base.profileFamilyId()).isEqualTo(familyId);
        assertThat(base.form().name()).isEqualTo(form.name());
        assertThat(COMPILER.fingerprint(base.form()))
                .isEqualTo(COMPILER.fingerprint(form));

        UUID clonedDraftId = UUID.fromString(
                "30000000-0000-0000-0000-000000000078"
        );
        CreateDraftCommand clone = new CreateDraftCommand(
                clonedDraftId,
                PROJECT_ID,
                familyId,
                first.profileId(),
                "builder:" + familyId,
                base.form(),
                "7".repeat(64),
                "owner-id",
                NOW.plusSeconds(4)
        );
        var cloned = repository.cloneDraft(clone).block();
        var cloneReplay = repository.cloneDraft(clone).block();
        assertThat(cloned).isNotNull();
        assertThat(cloneReplay).isNotNull();
        assertThat(cloneReplay.id()).isEqualTo(clonedDraftId);
        assertThat(cloned.baseProfileId()).isEqualTo(first.profileId());
        assertThat(cloned.profileFamilyId()).isEqualTo(familyId);

        AbandonDraftCommand abandon = new AbandonDraftCommand(
                PROJECT_ID,
                clonedDraftId,
                1,
                "8".repeat(64),
                "9".repeat(64),
                "owner-id",
                NOW.plusSeconds(5)
        );
        var abandoned = repository.abandonDraft(abandon).block();
        var abandonReplay = repository.abandonDraft(abandon).block();
        assertThat(abandoned).isNotNull();
        assertThat(abandonReplay).isNotNull();
        assertThat(abandoned.status().name()).isEqualTo("ABANDONED");
        assertThat(abandonReplay.id()).isEqualTo(clonedDraftId);
        assertThat(count("push_evaluation_profile_commands")).isEqualTo(3);
    }

    @Test
    void publishedVersionsKeepTheirOwnDescriptions() {
        UUID familyId = id("description-history-family");
        UUID firstDraftId = id("description-history-draft-v1");
        UUID secondDraftId = id("description-history-draft-v2");
        List<ProfilePromptSnapshot> prompts = builtInPrompts();
        ProfileForm firstForm = describe(
                COMPILER.preset(PresetCode.RECOMMENDED),
                "Immutable description v1"
        );
        String firstFingerprint = COMPILER.fingerprint(firstForm, prompts);

        repository.createDraft(new CreateDraftCommand(
                firstDraftId,
                PROJECT_ID,
                familyId,
                null,
                "builder:" + familyId,
                firstForm,
                "1".repeat(64),
                "owner-id",
                NOW
        )).block();
        repository.validateDraft(new ValidateDraftCommand(
                PROJECT_ID,
                firstDraftId,
                1,
                ValidationState.VALID,
                List.of(),
                firstFingerprint,
                "2".repeat(64),
                "owner-id",
                NOW.plusSeconds(1)
        )).block();
        var first = lifecycleRepository.publish(new PublishProfileCommand(
                PROJECT_ID,
                firstDraftId,
                2,
                firstForm,
                COMPILER.compile(firstForm, prompts),
                "3".repeat(64),
                "4".repeat(64),
                "owner-id",
                NOW.plusSeconds(2)
        )).block();
        assertThat(first).isNotNull();

        ProfileForm secondForm = describe(
                firstForm,
                "Immutable description v2"
        );
        String secondFingerprint = COMPILER.fingerprint(secondForm, prompts);
        repository.cloneDraft(new CreateDraftCommand(
                secondDraftId,
                PROJECT_ID,
                familyId,
                first.profileId(),
                "builder:" + familyId,
                secondForm,
                "5".repeat(64),
                "owner-id",
                NOW.plusSeconds(3)
        )).block();
        repository.validateDraft(new ValidateDraftCommand(
                PROJECT_ID,
                secondDraftId,
                1,
                ValidationState.VALID,
                List.of(),
                secondFingerprint,
                "6".repeat(64),
                "owner-id",
                NOW.plusSeconds(4)
        )).block();
        var second = lifecycleRepository.publish(new PublishProfileCommand(
                PROJECT_ID,
                secondDraftId,
                2,
                secondForm,
                COMPILER.compile(secondForm, prompts),
                "7".repeat(64),
                "8".repeat(64),
                "owner-id",
                NOW.plusSeconds(5)
        )).block();
        assertThat(second).isNotNull();

        var firstVersion = lifecycleRepository.findVersion(
                PROJECT_ID,
                familyId,
                1
        ).block();
        var secondVersion = lifecycleRepository.findVersion(
                PROJECT_ID,
                familyId,
                2
        ).block();
        var firstBase = repository.findPublishedBase(
                PROJECT_ID,
                first.profileId()
        ).block();
        var secondBase = repository.findPublishedBase(
                PROJECT_ID,
                second.profileId()
        ).block();

        assertThat(firstVersion).isNotNull();
        assertThat(secondVersion).isNotNull();
        assertThat(firstBase).isNotNull();
        assertThat(secondBase).isNotNull();
        assertThat(firstVersion.description())
                .isEqualTo("Immutable description v1");
        assertThat(secondVersion.description())
                .isEqualTo("Immutable description v2");
        assertThat(firstBase.form().description())
                .isEqualTo("Immutable description v1");
        assertThat(secondBase.form().description())
                .isEqualTo("Immutable description v2");
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void createReplayUpdateValidateAndCatalogStayProjectScoped()
            throws Exception {
        UUID draftId = id("draft-1");
        UUID familyId = id("family-1");
        String idempotencyHash = "a".repeat(64);
        var created = repository.createDraft(new CreateDraftCommand(
                draftId,
                PROJECT_ID,
                familyId,
                null,
                "builder:" + familyId,
                COMPILER.preset(PresetCode.RECOMMENDED),
                idempotencyHash,
                "owner-id",
                NOW
        )).block();

        assertThat(created).isNotNull();
        assertThat(created.revision()).isEqualTo(1);
        assertThat(created.validationState())
                .isEqualTo(ValidationState.DIRTY);

        var replay = repository.createDraft(new CreateDraftCommand(
                id("draft-replay"),
                PROJECT_ID,
                id("family-replay"),
                null,
                "builder:" + id("family-replay"),
                COMPILER.preset(PresetCode.PROMO),
                idempotencyHash,
                "owner-id",
                NOW.plusSeconds(1)
        )).block();
        assertThat(replay).isNotNull();
        assertThat(replay.id()).isEqualTo(draftId);
        assertThat(count("push_evaluation_profile_families")).isEqualTo(1);
        assertThat(count("push_evaluation_profile_events")).isEqualTo(1);

        ProfileForm renamed = rename(created.form(), "Проверка промо");
        var updated = repository.updateDraft(new UpdateDraftCommand(
                PROJECT_ID,
                draftId,
                1,
                renamed,
                "editor-id",
                NOW.plusSeconds(2)
        )).block();
        assertThat(updated).isNotNull();
        assertThat(updated.revision()).isEqualTo(2);
        assertThat(updated.form().name()).isEqualTo("Проверка промо");
        assertThat(repository.updateDraft(new UpdateDraftCommand(
                PROJECT_ID,
                draftId,
                1,
                renamed,
                "stale-editor",
                NOW.plusSeconds(3)
        )).block()).isNull();

        String fingerprint = COMPILER.fingerprint(renamed);
        var validated = repository.validateDraft(new ValidateDraftCommand(
                PROJECT_ID,
                draftId,
                2,
                ValidationState.VALID,
                List.of(),
                fingerprint,
                "b".repeat(64),
                "editor-id",
                NOW.plusSeconds(4)
        )).block();
        assertThat(validated).isNotNull();
        assertThat(validated.revision()).isEqualTo(3);
        assertThat(validated.configFingerprint()).isEqualTo(fingerprint);

        assertThat(repository.listFamilies(
                PROJECT_ID,
                new PushProfilePageWindow(200, 0)
        ).collectList().block())
                .singleElement()
                .satisfies(family -> {
                    assertThat(family.name()).isEqualTo("Проверка промо");
                    assertThat(family.draftId()).isEqualTo(draftId);
                    assertThat(family.draftRevision()).isEqualTo(3);
                    assertThat(family.calibrationLabel())
                            .isEqualTo("Черновик прошёл проверку");
                });
        assertThat(repository.findDraft(
                OTHER_PROJECT_ID,
                draftId
        ).block()).isNull();
        assertThat(count("push_evaluation_profile_events")).isEqualTo(3);

        assertThatThrownBy(() -> execute("""
                UPDATE push_evaluation_profile_events
                   SET reason_code = 'TAMPERED'
                """))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("append-only");
    }

    @Test
    void catalogPaginationIsProjectScopedAndMeetsTheTwoHundredFamilyBudget()
            throws Exception {
        seedCatalogFamilies(201);
        PushProfilePageWindow firstWindow = new PushProfilePageWindow(200, 0);
        PushProfilePageWindow secondWindow = new PushProfilePageWindow(200, 200);

        var firstPage = repository.listFamilies(PROJECT_ID, firstWindow)
                .collectList()
                .block();
        var secondPage = repository.listFamilies(PROJECT_ID, secondWindow)
                .collectList()
                .block();

        assertThat(firstPage).hasSize(200);
        assertThat(secondPage).hasSize(1);
        assertThat(firstPage).extracting(family -> family.familyId())
                .doesNotContain(secondPage.getFirst().familyId());
        assertThat(repository.familyExists(
                PROJECT_ID,
                secondPage.getFirst().familyId()
        ).block()).isTrue();
        assertThat(repository.familyExists(
                OTHER_PROJECT_ID,
                secondPage.getFirst().familyId()
        ).block()).isFalse();

        repository.listFamilies(PROJECT_ID, firstWindow).collectList().block();
        List<Long> samples = new ArrayList<>();
        for (int sample = 0; sample < 20; sample++) {
            long started = System.nanoTime();
            assertThat(repository.listFamilies(PROJECT_ID, firstWindow)
                    .collectList()
                    .block()).hasSize(200);
            samples.add(System.nanoTime() - started);
        }
        assertP95("catalog-200-families", samples, Duration.ofMillis(500));
    }

    @Test
    void versionHistoryReturnsOnlyTheRequestedPage() throws Exception {
        UUID familyId = id("version-page-family");
        seedLegacyProfileVersions(familyId, 26);

        var firstPage = lifecycleRepository.listVersions(
                PROJECT_ID,
                familyId,
                new PushProfilePageWindow(25, 0)
        ).collectList().block();
        var secondPage = lifecycleRepository.listVersions(
                PROJECT_ID,
                familyId,
                new PushProfilePageWindow(25, 25)
        ).collectList().block();

        assertThat(firstPage).hasSize(25);
        assertThat(firstPage.getFirst().version()).isEqualTo(26);
        assertThat(firstPage.getLast().version()).isEqualTo(2);
        assertThat(secondPage).singleElement()
                .satisfies(version -> assertThat(version.version()).isOne());
    }

    @Test
    void managementReadsWritesValidationAndEncryptedPromptSaveMeetBudgets()
            throws Exception {
        UUID draftId = id("management-budget-draft");
        UUID familyId = id("management-budget-family");
        ProfileDraft current = repository.createDraft(new CreateDraftCommand(
                draftId,
                PROJECT_ID,
                familyId,
                null,
                "builder:" + familyId,
                COMPILER.preset(PresetCode.RECOMMENDED),
                "9".repeat(64),
                "performance-owner",
                NOW
        )).block();
        assertThat(current).isNotNull();

        repository.findDraft(PROJECT_ID, draftId).block();
        List<Long> openSamples = new ArrayList<>();
        for (int sample = 0; sample < 20; sample++) {
            long started = System.nanoTime();
            assertThat(repository.findDraft(PROJECT_ID, draftId).block())
                    .isNotNull();
            openSamples.add(System.nanoTime() - started);
        }

        List<Long> saveSamples = new ArrayList<>();
        for (int sample = 0; sample < 20; sample++) {
            ProfileForm nextForm = rename(
                    current.form(),
                    "Профиль производительности " + sample
            );
            long started = System.nanoTime();
            current = repository.updateDraft(new UpdateDraftCommand(
                    PROJECT_ID,
                    draftId,
                    current.revision(),
                    nextForm,
                    "performance-owner",
                    NOW.plusSeconds(sample + 1L)
            )).block();
            saveSamples.add(System.nanoTime() - started);
            assertThat(current).isNotNull();
        }

        List<Long> validationSamples = new ArrayList<>();
        for (int sample = 0; sample < 20; sample++) {
            long started = System.nanoTime();
            current = repository.validateDraft(new ValidateDraftCommand(
                    PROJECT_ID,
                    draftId,
                    current.revision(),
                    ValidationState.VALID,
                    List.of(),
                    COMPILER.fingerprint(current.form()),
                    "8".repeat(64),
                    "performance-owner",
                    NOW.plusSeconds(sample + 30L)
            )).block();
            validationSamples.add(System.nanoTime() - started);
            assertThat(current).isNotNull();
        }

        PermissionDecisionService permissions = mock(
                PermissionDecisionService.class
        );
        PushProjectScopeAuthorizer authorizer = mock(
                PushProjectScopeAuthorizer.class
        );
        when(authorizer.requireProjectAccess(PROJECT_ID))
                .thenReturn(Mono.just(performanceIdentity()));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        String key = Base64.getEncoder().encodeToString(new byte[32]);
        var artifactStore = new EncryptedFilesystemPushProfilePromptArtifactStore(
                new PushQualityStorageProperties(
                        promptStorageRoot.toString(),
                        key
                )
        );
        var promptService = new PushProfilePromptService(
                authorizer,
                permissions,
                repository,
                promptRepository,
                artifactStore,
                PROMPT_COMPILER,
                Clock.fixed(NOW.plusSeconds(100), ZoneOffset.UTC)
        );
        List<Long> promptSamples = new ArrayList<>();
        for (int sample = 0; sample < 20; sample++) {
            String prompt = "Проверь факты в {{title}} и {{description}}. "
                    + "Версия " + sample + ".";
            long started = System.nanoTime();
            var saved = promptService.updatePrompt(
                    PROJECT_ID,
                    draftId,
                    SemanticTaskType.CLAIM_EXTRACT,
                    current.etag(),
                    prompt
            ).block();
            promptSamples.add(System.nanoTime() - started);
            assertThat(saved).isNotNull();
            current = repository.findDraft(PROJECT_ID, draftId).block();
            assertThat(current).isNotNull();
        }

        assertP95("open-draft", openSamples, Duration.ofMillis(500));
        assertP95("save-builder-step", saveSamples, Duration.ofMillis(750));
        assertP95("static-validation", validationSamples, Duration.ofSeconds(1));
        assertP95("save-encrypted-raw-prompt", promptSamples, Duration.ofSeconds(1));
    }

    @Test
    void promptReservationPublishesImmutableMetadataAndAdvancesDraft()
            throws Exception {
        UUID draftId = id("prompt-draft");
        UUID familyId = id("prompt-family");
        repository.createDraft(new CreateDraftCommand(
                draftId,
                PROJECT_ID,
                familyId,
                null,
                "builder:" + familyId,
                COMPILER.preset(PresetCode.RECOMMENDED),
                "c".repeat(64),
                "owner-id",
                NOW
        )).block();
        String promptText = "Проверь {{title}} и {{description}}.";
        byte[] promptBytes = promptText.getBytes(StandardCharsets.UTF_8);
        UUID artifactId = id("prompt-artifact");
        UUID reservationToken = id("prompt-reservation");
        var reservation = promptRepository.reserve(
                new ReservePromptArtifactCommand(
                        PROJECT_ID,
                        draftId,
                        1,
                        SemanticTaskType.CLAIM_EXTRACT,
                        PROMPT_COMPILER.digest(promptText),
                        promptBytes.length,
                        artifactId,
                        reservationToken,
                        "prompt-editor",
                        NOW.plusSeconds(1)
                )
        ).block();

        assertThat(reservation).isNotNull();
        var stored = new StoredPromptArtifact(
                reservation.coordinate().locator(),
                PROMPT_COMPILER.digest(promptText),
                promptBytes.length
        );
        var published = promptRepository.publish(
                new PublishPromptVersionCommand(
                        reservation,
                        stored,
                        PROMPT_COMPILER.protection(
                                SemanticTaskType.CLAIM_EXTRACT
                        ),
                        PROMPT_COMPILER.lint(promptText),
                        "prompt-editor",
                        NOW.plusSeconds(2)
                )
        ).block();

        assertThat(published).isNotNull();
        assertThat(published.draftRevision()).isEqualTo(2);
        assertThat(published.promptVersion()).isEqualTo(1);
        assertThat(published.promptDigest())
                .isEqualTo(PROMPT_COMPILER.digest(promptText));
        assertThat(promptRepository.findCurrent(
                PROJECT_ID,
                draftId,
                SemanticTaskType.CLAIM_EXTRACT
        ).block()).isEqualTo(published);
        assertThat(promptRepository.findCurrent(
                OTHER_PROJECT_ID,
                draftId,
                SemanticTaskType.CLAIM_EXTRACT
        ).block()).isNull();
        assertThat(repository.findDraft(PROJECT_ID, draftId)
                .block().revision()).isEqualTo(2);
        assertThat(count("push_evaluation_profile_events")).isEqualTo(2);

        assertThat(promptRepository.reserve(
                new ReservePromptArtifactCommand(
                        PROJECT_ID,
                        draftId,
                        1,
                        SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                        PROMPT_COMPILER.digest(promptText),
                        promptBytes.length,
                        id("stale-artifact"),
                        id("stale-reservation"),
                        "stale-editor",
                        NOW.plusSeconds(3)
                )
        ).block()).isNull();

        assertThatThrownBy(() -> execute("""
                UPDATE push_semantic_task_profile_versions
                   SET quality_state = 'CALIBRATED'
                """))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> execute("""
                UPDATE push_semantic_prompt_artifacts
                   SET lifecycle_state = 'FAILED',
                       artifact_locator = NULL,
                       published_at = NULL,
                       failed_at = now()
                """))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("mutation is invalid");
    }

    @Test
    void calibrationProgressIsFencedAndAcceptanceCorpusIsOneShot()
            throws Exception {
        UUID draftId = id("calibration-draft");
        UUID familyId = id("calibration-family");
        repository.createDraft(new CreateDraftCommand(
                draftId,
                PROJECT_ID,
                familyId,
                null,
                "builder:" + familyId,
                COMPILER.preset(PresetCode.RECOMMENDED),
                "d".repeat(64),
                "owner-id",
                NOW
        )).block();
        ProfilePromptSnapshot snapshot = builtInPrompts().getFirst();
        PromptBinding prompt = new PromptBinding(
                SemanticTaskType.CLAIM_EXTRACT,
                snapshot.source(),
                snapshot.promptVersionId(),
                snapshot.promptVersion(),
                snapshot.builtInVersion(),
                snapshot.promptDigest(),
                snapshot.protection()
        );
        StartCalibrationCommand development = calibrationCommand(
                id("development-job"),
                draftId,
                familyId,
                CheckKind.DEVELOPMENT,
                prompt,
                "1".repeat(64),
                "2".repeat(64),
                20
        );

        var queued = calibrationRepository.start(development).block();
        var replay = calibrationRepository.start(development).block();
        assertThat(queued).isNotNull();
        assertThat(replay).isEqualTo(queued);
        assertThat(queued.status()).isEqualTo(JobStatus.QUEUED);

        var claimed = calibrationRepository.claim(
                "calibration-worker",
                Duration.ofMinutes(2)
        ).block();
        assertThat(claimed).isNotNull();
        assertThat(calibrationRepository.renew(
                claimed,
                Duration.ofMinutes(2)
        ).block()).isTrue();
        calibrationRepository.progress(
                claimed,
                7,
                20,
                NOW.plusSeconds(1)
        ).block();
        var completedDevelopment = calibrationRepository.complete(
                new CompleteCalibrationCommand(
                        claimed,
                        JobStatus.PASSED,
                        aggregate(),
                        null,
                        NOW.plusSeconds(2),
                        null
                )
        ).block();
        assertThat(completedDevelopment).isNotNull();
        assertThat(completedDevelopment.completed()).isEqualTo(20);

        StartCalibrationCommand acceptance = calibrationCommand(
                id("acceptance-job"),
                draftId,
                familyId,
                CheckKind.ACCEPTANCE,
                prompt,
                "3".repeat(64),
                "4".repeat(64),
                1_800
        );
        assertThat(calibrationRepository.start(acceptance).block())
                .isNotNull();
        var acceptanceClaim = calibrationRepository.claim(
                "calibration-worker",
                Duration.ofMinutes(2)
        ).block();
        assertThat(acceptanceClaim).isNotNull();
        calibrationRepository.markExposed(
                acceptanceClaim,
                NOW.plusSeconds(3)
        ).block();
        calibrationRepository.markExposed(
                acceptanceClaim,
                NOW.plusSeconds(4)
        ).block();
        assertThat(singleText("""
                SELECT pool_status
                  FROM push_semantic_acceptance_corpora
                 WHERE task_type = 'CLAIM_EXTRACT'
                """)).isEqualTo("EXPOSED");

        StartCalibrationCommand secondAcceptance = calibrationCommand(
                id("acceptance-job-2"),
                draftId,
                familyId,
                CheckKind.ACCEPTANCE,
                prompt,
                "5".repeat(64),
                "6".repeat(64),
                1_800
        );
        assertThat(calibrationRepository.start(secondAcceptance).block())
                .isNull();
        assertThat(calibrationRepository.find(
                OTHER_PROJECT_ID,
                draftId,
                acceptance.jobId()
        ).block()).isNull();
        assertThat(count("push_semantic_calibration_jobs")).isEqualTo(2);
    }

    private static StartCalibrationCommand calibrationCommand(
            UUID jobId,
            UUID draftId,
            UUID familyId,
            CheckKind kind,
            PromptBinding prompt,
            String keyHash,
            String requestFingerprint,
            int total
    ) {
        return new StartCalibrationCommand(
                jobId,
                PROJECT_ID,
                draftId,
                1,
                familyId,
                kind,
                prompt,
                "a".repeat(64),
                "b".repeat(64),
                "c".repeat(64),
                "push-semantic-ru-oracle-corpus-v4",
                "005f95557857b583b05a490894233dcef5ece6ecb0add4f2a46e589e122ec9b7",
                "push-semantic-calibration-oracle-v3",
                "ru-RU",
                total,
                keyHash,
                requestFingerprint,
                "owner-id",
                NOW
        );
    }

    private static void createDraft(
            UUID draftId,
            UUID familyId,
            String idempotencyHash
    ) {
        assertThat(repository.createDraft(new CreateDraftCommand(
                draftId,
                PROJECT_ID,
                familyId,
                null,
                "builder:" + familyId,
                COMPILER.preset(PresetCode.RECOMMENDED),
                idempotencyHash,
                "owner-id",
                NOW
        )).block()).isNotNull();
    }

    private static StartPreviewCommand privatePreviewCommand(
            int sequence,
            UUID draftId,
            UUID familyId,
            Instant requestedAt,
            Instant expiresAt
    ) {
        UUID previewId = id("private-preview-" + sequence);
        PreviewArtifactCoordinate coordinate =
                new PreviewArtifactCoordinate(
                        PROJECT_ID,
                        draftId,
                        previewId,
                        id("private-artifact-" + sequence)
                );
        return new StartPreviewCommand(
                previewId,
                PROJECT_ID,
                draftId,
                1,
                familyId,
                PreviewMode.PRIVATE,
                CATALOG_VERSION,
                null,
                coordinate,
                new StoredPreviewArtifact(
                        coordinate.locator(),
                        hex(1_000 + sequence),
                        128
                ),
                expiresAt,
                hex(sequence),
                hex(2_000 + sequence),
                "preview-owner",
                requestedAt
        );
    }

    private static ProfilePreview privatePreviewResult(
            UUID previewId,
            UUID draftId,
            Instant expiresAt,
            Instant deletedAt
    ) {
        return new ProfilePreview(
                CONTRACT_VERSION,
                previewId,
                PreviewMode.PRIVATE,
                CATALOG_VERSION,
                null,
                draftId,
                1,
                null,
                List.of(),
                100,
                false,
                "Замечаний нет",
                List.of(),
                List.of(),
                new PreviewDifference(
                        DifferenceDirection.NO_CHANGE,
                        0,
                        0,
                        "Результат совпадает с базовым профилем"
                ),
                ANALYSIS_COVERAGE,
                false,
                new PrivateInputLifecycle(
                        true,
                        expiresAt,
                        deletedAt
                ),
                DISCLAIMER,
                deletedAt
        );
    }

    private static String hex(int value) {
        return "%064x".formatted(value);
    }

    private static CalibrationAggregate aggregate() {
        return new CalibrationAggregate(
                20,
                1,
                BigDecimal.ONE,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                null,
                null,
                100,
                50,
                20,
                null,
                List.of()
        );
    }

    private static ProfileForm rename(ProfileForm source, String name) {
        return new ProfileForm(
                source.schemaVersion(),
                name,
                source.description(),
                source.presetCode(),
                source.scope(),
                source.allowances(),
                source.checkStrictness(),
                source.decision()
        );
    }

    private static ProfileForm describe(
            ProfileForm source,
            String description
    ) {
        return new ProfileForm(
                source.schemaVersion(),
                source.name(),
                description,
                source.presetCode(),
                source.scope(),
                source.allowances(),
                source.checkStrictness(),
                source.decision()
        );
    }

    private static List<ProfilePromptSnapshot> builtInPrompts() {
        return List.of(CheckType.values()).stream()
                .map(check -> {
                    SemanticTaskType task = SemanticTaskType.valueOf(
                            check.taskType()
                    );
                    String prompt = PROMPT_COMPILER.builtInPrompt(task);
                    return new ProfilePromptSnapshot(
                            check,
                            PromptSource.BUILT_IN,
                            null,
                            null,
                            PROMPT_COMPILER.builtInPromptVersion(task),
                            PROMPT_COMPILER.digest(prompt),
                            PromptQualityState.NEEDS_CHECK,
                            PROMPT_COMPILER.protection(task)
                    );
                })
                .toList();
    }

    private static void assertP95(
            String operation,
            List<Long> samples,
            Duration budget
    ) {
        List<Long> ordered = new ArrayList<>(samples);
        ordered.sort(Long::compareTo);
        long p95Nanos = ordered.get(
                (int) Math.ceil(ordered.size() * 0.95d) - 1
        );
        System.out.printf(
                "PUSH_PROFILE_P95 operation=%s samples=%d actualMs=%.3f budgetMs=%d%n",
                operation,
                ordered.size(),
                p95Nanos / 1_000_000d,
                budget.toMillis()
        );
        assertThat(p95Nanos)
                .describedAs(
                        "%s p95 was %s ms",
                        operation,
                        p95Nanos / 1_000_000d
                )
                .isLessThanOrEqualTo(budget.toNanos());
    }

    private static RequestIdentity performanceIdentity() {
        return RequestIdentity.authenticated(
                "performance-owner",
                "performance-owner",
                List.of("USER"),
                List.of(),
                List.of(PROJECT_ID.toString()),
                List.of()
        );
    }

    private static void seedCatalogFamilies(int familyCount) throws Exception {
        ProfileForm form = COMPILER.preset(PresetCode.RECOMMENDED);
        String formJson = OBJECT_MAPPER.writeValueAsString(form);
        try (Connection connection = jdbc();
             PreparedStatement familyInsert = connection.prepareStatement("""
                     INSERT INTO push_evaluation_profile_families (
                         id, project_id, stable_key, display_name, description,
                         created_by, created_at, updated_by, updated_at
                     ) VALUES (?, ?, ?, ?, ?, 'performance-seed', ?,
                               'performance-seed', ?)
                     """);
             PreparedStatement draftInsert = connection.prepareStatement("""
                     INSERT INTO push_evaluation_profile_drafts (
                         id, project_id, profile_family_id, status, preset_code,
                         form_schema_version, form_json, revision,
                         validation_state, validation_issues_json,
                         idempotency_key_hash, created_by, created_at,
                         updated_by, updated_at
                     ) VALUES (?, ?, ?, 'DRAFT', 'RECOMMENDED', ?,
                               CAST(? AS jsonb), 1, 'DIRTY', '[]'::jsonb, ?,
                               'performance-seed', ?, 'performance-seed', ?)
                     """)) {
            connection.setAutoCommit(false);
            for (int index = 0; index < familyCount; index++) {
                UUID familyId = id("performance-family-" + index);
                Timestamp occurredAt = Timestamp.from(NOW.plusSeconds(index));
                familyInsert.setObject(1, familyId);
                familyInsert.setObject(2, PROJECT_ID);
                familyInsert.setString(3, "performance:" + index);
                familyInsert.setString(4, "Профиль " + index);
                familyInsert.setString(5, "Проверка производительности каталога");
                familyInsert.setTimestamp(6, occurredAt);
                familyInsert.setTimestamp(7, occurredAt);
                familyInsert.addBatch();

                draftInsert.setObject(1, id("performance-draft-" + index));
                draftInsert.setObject(2, PROJECT_ID);
                draftInsert.setObject(3, familyId);
                draftInsert.setString(4, form.schemaVersion());
                draftInsert.setString(5, formJson);
                draftInsert.setString(6, String.format("%064x", index + 1));
                draftInsert.setTimestamp(7, occurredAt);
                draftInsert.setTimestamp(8, occurredAt);
                draftInsert.addBatch();
            }
            familyInsert.executeBatch();
            draftInsert.executeBatch();
            connection.commit();
        }
    }

    private static void seedLegacyProfileVersions(
            UUID familyId,
            int versionCount
    ) throws SQLException {
        try (Connection connection = jdbc();
             PreparedStatement familyInsert = connection.prepareStatement("""
                     INSERT INTO push_evaluation_profile_families (
                         id, project_id, stable_key, display_name, description,
                         created_by, created_at, updated_by, updated_at
                     ) VALUES (?, ?, ?, 'История версий', '', 'version-seed',
                               ?, 'version-seed', ?)
                     """);
             PreparedStatement profileInsert = connection.prepareStatement("""
                     INSERT INTO push_evaluation_profiles (
                         id, project_id, name, version, status,
                         profile_schema_version, platform_profile, brand_policy,
                         rules_json, thresholds_json, model_capability_profile,
                         calibration_policy, config_fingerprint, created_by,
                         created_at, updated_at
                     ) VALUES (?, ?, 'История версий', ?, 'ACTIVE',
                               'push-evaluation-profile-v1', '{}'::jsonb,
                               '{}'::jsonb, '{}'::jsonb,
                               '{"aiMode":"ADVISORY"}'::jsonb, '{}'::jsonb,
                               '{}'::jsonb, ?, 'version-seed', ?, ?)
                     """);
             PreparedStatement bindingInsert = connection.prepareStatement("""
                     INSERT INTO push_evaluation_profile_version_bindings (
                         profile_id, project_id, profile_family_id,
                         availability_status, profile_schema_version,
                         published_at
                     ) VALUES (?, ?, ?, 'PUBLISHED',
                               'push-evaluation-profile-v1', ?)
                     """)) {
            connection.setAutoCommit(false);
            Timestamp familyTime = Timestamp.from(NOW);
            familyInsert.setObject(1, familyId);
            familyInsert.setObject(2, PROJECT_ID);
            familyInsert.setString(3, "version-page:" + familyId);
            familyInsert.setTimestamp(4, familyTime);
            familyInsert.setTimestamp(5, familyTime);
            familyInsert.executeUpdate();

            for (int version = 1; version <= versionCount; version++) {
                UUID profileId = id("version-page-profile-" + version);
                Timestamp publishedAt = Timestamp.from(NOW.plusSeconds(version));
                profileInsert.setObject(1, profileId);
                profileInsert.setObject(2, PROJECT_ID);
                profileInsert.setInt(3, version);
                profileInsert.setString(4, String.format("%064x", version));
                profileInsert.setTimestamp(5, publishedAt);
                profileInsert.setTimestamp(6, publishedAt);
                profileInsert.addBatch();

                bindingInsert.setObject(1, profileId);
                bindingInsert.setObject(2, PROJECT_ID);
                bindingInsert.setObject(3, familyId);
                bindingInsert.setTimestamp(4, publishedAt);
                bindingInsert.addBatch();
            }
            profileInsert.executeBatch();
            bindingInsert.executeBatch();
            connection.commit();
        }
    }

    private static UUID id(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }

    private static long count(String table) throws SQLException {
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT count(*) FROM " + table
             )) {
            result.next();
            return result.getLong(1);
        }
    }

    private static String singleText(String sql) throws SQLException {
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getString(1);
        }
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static void insertStartedRun(
            UUID runId,
            UUID profileId,
            String configFingerprint,
            List<ProfilePromptSnapshot> prompts
    ) throws Exception {
        List<Map<String, Object>> lineages = prompts.stream()
                .map(prompt -> Map.<String, Object>of(
                        "prompt",
                        Map.of(
                                "taskType",
                                prompt.checkType().taskType(),
                                "promptDigest",
                                prompt.promptDigest()
                        )
                ))
                .toList();
        String snapshot = OBJECT_MAPPER.writeValueAsString(Map.of(
                "profileRuntime",
                Map.of("prompts", lineages)
        ));
        try (Connection connection = jdbc();
             PreparedStatement statement = connection.prepareStatement("""
                     INSERT INTO push_evaluation_runs (
                         id, project_id, profile_id, started_at,
                         config_fingerprint, input_snapshot_json
                     ) VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb))
                     """)) {
            statement.setObject(1, runId);
            statement.setObject(2, PROJECT_ID);
            statement.setObject(3, profileId);
            statement.setObject(4, java.sql.Timestamp.from(NOW));
            statement.setString(5, configFingerprint);
            statement.setString(6, snapshot);
            assertThat(statement.executeUpdate()).isOne();
        }
    }

    private static Connection jdbc() throws SQLException {
        return DriverManager.getConnection(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
        );
    }

    private static void apply(Connection connection, String migration)
            throws Exception {
        try (InputStream stream =
                     PostgresPushProfileBuilderRepositoryTest.class
                             .getResourceAsStream(
                                     "/db/migration/" + migration
                             )) {
            if (stream == null) {
                throw new IllegalStateException(
                        "Migration not found: " + migration
                );
            }
            String sql = new String(
                    stream.readAllBytes(),
                    StandardCharsets.UTF_8
            );
            try (Statement statement = connection.createStatement()) {
                statement.execute(sql);
            }
        }
    }
}
