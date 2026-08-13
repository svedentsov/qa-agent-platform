package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .ActivateDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .ArchiveDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .CreateDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .DeleteDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .MutationMetadata;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .MakeDraftDefinitionCommand;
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
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

@Tag("push-quality-postgres")
class PostgresPushEvaluatorDefinitionRepositoryTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000201"
    );
    private static final UUID OTHER_PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000202"
    );
    private static final String CODE = "TOV_CUSTOM_BRAND_PROMISE";
    private static final Instant NOW = Instant.parse("2026-08-05T12:00:00Z");
    private static final UUID ACTIVATION_VERSION_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000201"
    );
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("push_evaluator_definitions")
                    .withUsername("qa")
                    .withPassword("qa");

    private static PostgresPushEvaluatorDefinitionRepository repository;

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
                    CREATE TABLE push_evaluator_prompt_definitions (
                        project_id UUID NOT NULL,
                        evaluator_code VARCHAR(120) NOT NULL,
                        family_code VARCHAR(80) NOT NULL,
                        task_type VARCHAR(64) NOT NULL,
                        current_version_id UUID,
                        production_version_id UUID,
                        PRIMARY KEY (project_id, evaluator_code)
                    )
                    """);
            statement.execute("""
                    CREATE OR REPLACE FUNCTION
                        reject_pushquality_append_only_mutation()
                    RETURNS trigger
                    LANGUAGE plpgsql
                    AS $$
                    BEGIN
                        RAISE EXCEPTION 'append-only' USING ERRCODE = '23514';
                    END
                    $$
                    """);
            apply(connection);
            statement.execute("""
                    ALTER TABLE push_evaluator_definitions
                    DROP CONSTRAINT chk_push_evaluator_definition_lifecycle,
                    ADD CONSTRAINT chk_push_evaluator_definition_lifecycle
                    CHECK (
                        lifecycle_state IN ('DRAFT', 'ACTIVE', 'ARCHIVED')
                        AND (restore_state IS NULL OR restore_state = ANY (
                            ARRAY['DRAFT'::VARCHAR, 'ACTIVE'::VARCHAR]
                        ))
                        AND (
                            (lifecycle_state = 'ARCHIVED'
                                AND restore_state IS NOT NULL
                                AND archived_by IS NOT NULL
                                AND archived_at IS NOT NULL
                                AND archive_reason IS NOT NULL
                                AND btrim(archive_reason) <> '')
                            OR
                            (lifecycle_state <> 'ARCHIVED'
                                AND restore_state IS NULL
                                AND archived_by IS NULL
                                AND archived_at IS NULL
                                AND archive_reason IS NULL)
                        )
                    )
                    """);
            statement.execute("""
                    ALTER TABLE push_evaluator_definition_events
                    DROP CONSTRAINT chk_push_evaluator_definition_event_type,
                    ADD CONSTRAINT chk_push_evaluator_definition_event_type
                    CHECK (event_type IN (
                        'CREATED', 'METADATA_UPDATED', 'ACTIVATED', 'MADE_DRAFT',
                        'ARCHIVED', 'RESTORED', 'DELETED', 'DELETE_REJECTED'
                    ))
                    """);
            statement.execute("""
                    CREATE TABLE push_evaluator_prompt_versions (
                        id UUID PRIMARY KEY,
                        project_id UUID NOT NULL,
                        evaluator_code VARCHAR(120) NOT NULL,
                        runtime_configuration_json JSONB NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE push_profile_publication_snapshots (
                        id UUID PRIMARY KEY,
                        project_id UUID NOT NULL,
                        snapshot_version VARCHAR(120) NOT NULL,
                        form_schema_version VARCHAR(120) NOT NULL,
                        profile_schema_version VARCHAR(120) NOT NULL,
                        policy_version VARCHAR(120) NOT NULL,
                        score_definition_version VARCHAR(120) NOT NULL,
                        publication_snapshot_json JSONB NOT NULL,
                        CONSTRAINT chk_push_profile_snapshot_versions CHECK (
                            snapshot_version =
                                'push-profile-publication-snapshot-v1'
                            AND form_schema_version =
                                'push-profile-builder-form-v1'
                            AND profile_schema_version =
                                'push-evaluation-profile-v1'
                            AND jsonb_typeof(
                                publication_snapshot_json
                                    -> 'resolvedEvaluators'
                            ) = 'array'
                            AND jsonb_array_length(
                                publication_snapshot_json
                                    -> 'resolvedEvaluators'
                            ) > 0
                            AND NOT jsonb_path_exists(
                                publication_snapshot_json,
                                '$."resolvedEvaluators"[*]?(!(exists (@."versionBinding")))'
                            )
                            AND NOT jsonb_path_exists(
                                publication_snapshot_json,
                                '$."resolvedEvaluators"[*]."versionBinding"?(@.type() != "object")'
                            )
                        )
                    )
                    """);
            statement.execute("""
                    CREATE FUNCTION guard_push_profile_evaluator_lifecycle()
                    RETURNS trigger
                    LANGUAGE plpgsql
                    AS $$
                    DECLARE
                        bound_definition RECORD;
                    BEGIN
                        FOR bound_definition IN
                            SELECT definition.evaluator_code,
                                   definition.lifecycle_state
                              FROM jsonb_array_elements(
                                   NEW.publication_snapshot_json
                                       -> 'resolvedEvaluators'
                                   ) evaluator
                              JOIN push_evaluator_definitions definition
                                ON definition.project_id = NEW.project_id
                               AND definition.evaluator_code =
                                   evaluator ->> 'evaluatorCode'
                             FOR SHARE OF definition
                        LOOP
                            IF bound_definition.lifecycle_state = 'ARCHIVED'
                            THEN
                                RAISE EXCEPTION
                                    'archived Push evaluator cannot be newly bound: %',
                                    bound_definition.evaluator_code
                                    USING ERRCODE = '23514';
                            END IF;
                        END LOOP;
                        RETURN NEW;
                    END
                    $$
                    """);
            statement.execute("""
                    CREATE TRIGGER trg_push_profile_evaluator_lifecycle
                    BEFORE INSERT ON push_profile_publication_snapshots
                    FOR EACH ROW
                    EXECUTE FUNCTION guard_push_profile_evaluator_lifecycle()
                    """);
            statement.execute("""
                    CREATE TRIGGER trg_push_profile_snapshots_append_only
                    BEFORE UPDATE OR DELETE
                    ON push_profile_publication_snapshots
                    FOR EACH ROW
                    EXECUTE FUNCTION reject_pushquality_append_only_mutation()
                    """);
        }
        ConnectionFactory connections = ConnectionFactories.get(
                "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                        + POSTGRES.getPassword() + "@" + POSTGRES.getHost()
                        + ":" + POSTGRES.getMappedPort(5432) + "/"
                        + POSTGRES.getDatabaseName()
        );
        repository = new PostgresPushEvaluatorDefinitionRepository(
                DatabaseClient.create(connections),
                new ObjectMapper().findAndRegisterModules(),
                new R2dbcTransactionManager(connections)
        );
    }

    @BeforeEach
    void clean() throws Exception {
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    TRUNCATE TABLE
                        push_profile_publication_snapshots,
                        push_evaluator_definition_events,
                        push_evaluator_definitions,
                        push_evaluator_prompt_versions,
                        push_evaluator_prompt_definitions
                    """);
        }
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void persistsVersionedLifecycleAndReplaysCreateIdempotently()
            throws Exception {
        StoredEvaluatorDefinition draft = draft();
        MutationMetadata create = metadata("create", "create-request");

        StoredEvaluatorDefinition first = repository.create(
                new CreateDefinitionCommand(draft, create)
        ).block();
        StoredEvaluatorDefinition replay = repository.create(
                new CreateDefinitionCommand(draft, create)
        ).block();

        assertThat(first).isEqualTo(draft);
        assertThat(replay).isEqualTo(draft);

        StoredEvaluatorDefinition updated = repository.update(
                new UpdateDefinitionCommand(
                        PROJECT_ID,
                        CODE,
                        1,
                        "Обновлённое название",
                        "Обновлённое описание проверки.",
                        null,
                        metadata("update", "update-request")
                )
        ).block();
        assertThat(updated).isNotNull();
        assertThat(updated.definitionRevision()).isEqualTo(2);

        StoredEvaluatorDefinition archived = repository.archive(
                new ArchiveDefinitionCommand(
                        PROJECT_ID,
                        CODE,
                        2,
                        null,
                        metadata("archive", "archive-request", "Не нужна")
                )
        ).block();
        assertThat(archived).isNotNull();
        assertThat(archived.lifecycleState())
                .isEqualTo(LifecycleState.ARCHIVED);
        assertThat(archived.restoreState()).isEqualTo(LifecycleState.DRAFT);

        StoredEvaluatorDefinition restored = repository.restore(
                new RestoreDefinitionCommand(
                        PROJECT_ID,
                        CODE,
                        3,
                        metadata("restore", "restore-request")
                )
        ).block();
        assertThat(restored).isNotNull();
        assertThat(restored.lifecycleState()).isEqualTo(LifecycleState.DRAFT);
        assertThat(restored.definitionRevision()).isEqualTo(4);
        assertThat(eventCount()).isEqualTo(4);
    }

    @Test
    void activatesOnlyTheExactCurrentProductionLlmVersion()
            throws Exception {
        repository.create(new CreateDefinitionCommand(
                draft(),
                metadata("create", "activation-create-request")
        )).block();
        try (Connection connection = jdbc()) {
            insertActivationPrompt(connection, true);
        }

        StoredEvaluatorDefinition active = repository.activate(
                new ActivateDefinitionCommand(
                        PROJECT_ID,
                        CODE,
                        1,
                        ACTIVATION_VERSION_ID,
                        metadata("activate", "activation-request")
                )
        ).block();

        assertThat(active).isNotNull();
        assertThat(active.lifecycleState()).isEqualTo(LifecycleState.ACTIVE);
        assertThat(active.definitionRevision()).isEqualTo(2);
        assertThat(eventCount()).isEqualTo(2);
    }

    @Test
    void quarantinesOnlyAnActivePackagedDefinition() throws Exception {
        StoredEvaluatorDefinition packagedDraft = new StoredEvaluatorDefinition(
                PROJECT_ID,
                CODE,
                "TONE_OF_VOICE",
                OwnershipKind.PACKAGED,
                LifecycleState.DRAFT,
                null,
                "Проверка",
                "Проверка с обязательным справочником.",
                1,
                false,
                false,
                "test",
                NOW,
                "test",
                NOW,
                null,
                null,
                null
        );
        repository.create(new CreateDefinitionCommand(
                packagedDraft,
                metadata("create", "quarantine-create-request")
        )).block();
        try (Connection connection = jdbc()) {
            insertActivationPrompt(connection, true);
        }
        StoredEvaluatorDefinition active = repository.activate(
                new ActivateDefinitionCommand(
                        PROJECT_ID,
                        CODE,
                        1,
                        ACTIVATION_VERSION_ID,
                        metadata("activate", "quarantine-activate-request")
                )
        ).block();

        StoredEvaluatorDefinition quarantined = repository.makeDraft(
                new MakeDraftDefinitionCommand(
                        PROJECT_ID,
                        CODE,
                        active.definitionRevision(),
                        metadata("quarantine", "quarantine-request")
                )
        ).block();

        assertThat(quarantined).isNotNull();
        assertThat(quarantined.lifecycleState())
                .isEqualTo(LifecycleState.DRAFT);
        assertThat(quarantined.definitionRevision()).isEqualTo(3);
        assertThat(eventCount()).isEqualTo(3);
    }

    @Test
    void activationFailsClosedWhenProductionChangesWhileCommandWaits()
            throws Exception {
        repository.create(new CreateDefinitionCommand(
                draft(),
                metadata("create", "activation-race-create-request")
        )).block();
        try (Connection connection = jdbc()) {
            insertActivationPrompt(connection, true);
        }

        try (Connection promptMutation = jdbc();
             Statement statement = promptMutation.createStatement()) {
            promptMutation.setAutoCommit(false);
            statement.executeQuery("""
                    SELECT evaluator_code
                      FROM push_evaluator_prompt_definitions
                     WHERE project_id = '%s'
                       AND evaluator_code = '%s'
                     FOR UPDATE
                    """.formatted(PROJECT_ID, CODE)).close();
            statement.executeUpdate("""
                    UPDATE push_evaluator_prompt_definitions
                       SET production_version_id = NULL
                     WHERE project_id = '%s'
                       AND evaluator_code = '%s'
                    """.formatted(PROJECT_ID, CODE));

            CountDownLatch activationStarted = new CountDownLatch(1);
            CompletableFuture<StoredEvaluatorDefinition> activation =
                    CompletableFuture.supplyAsync(() -> {
                        activationStarted.countDown();
                        return repository.activate(
                                new ActivateDefinitionCommand(
                                        PROJECT_ID,
                                        CODE,
                                        1,
                                        ACTIVATION_VERSION_ID,
                                        metadata(
                                                "activate-race",
                                                "activation-race-request"
                                        )
                                )
                        ).block();
                    });
            assertThat(activationStarted.await(1, TimeUnit.SECONDS)).isTrue();
            try {
                assertThatThrownBy(() -> activation.get(
                        250,
                        TimeUnit.MILLISECONDS
                )).isInstanceOf(java.util.concurrent.TimeoutException.class);
            } finally {
                promptMutation.commit();
            }
            assertThatThrownBy(() -> activation.get(5, TimeUnit.SECONDS))
                    .hasRootCauseInstanceOf(PushQualityFailure.class)
                    .hasRootCauseMessage(
                            "PUSH_EVALUATOR_ACTIVATION_NOT_READY"
                    );
        }

        assertThat(repository.find(PROJECT_ID, CODE).block()
                .lifecycleState()).isEqualTo(LifecycleState.DRAFT);
    }

    @Test
    void guardedDeleteIsProjectScopedAndLeavesAppendOnlyReceipt()
            throws Exception {
        repository.create(new CreateDefinitionCommand(
                draft(),
                metadata("create", "delete-create-request")
        )).block();
        MutationMetadata deletion = metadata(
                "delete",
                "delete-request",
                "Ошибочный черновик"
        );

        var receipt = repository.delete(new DeleteDefinitionCommand(
                PROJECT_ID,
                CODE,
                1,
                deletion
        )).block();

        assertThat(receipt).isNotNull();
        assertThat(receipt.eventId()).isEqualTo(deletion.eventId());
        assertThat(repository.find(PROJECT_ID, CODE).blockOptional()).isEmpty();
        assertThat(repository.find(OTHER_PROJECT_ID, CODE).blockOptional())
                .isEmpty();
        assertThat(eventCount()).isEqualTo(2);
    }

    @Test
    void promptDefinitionMakesDeletionFailClosedAndAuditable()
            throws Exception {
        repository.create(new CreateDefinitionCommand(
                draft(),
                metadata("create", "prompt-create-request")
        )).block();
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    INSERT INTO push_evaluator_prompt_definitions(
                        project_id, evaluator_code, family_code, task_type
                    ) VALUES (
                        '%s', '%s', 'TONE_OF_VOICE',
                        'CONFIGURABLE_EVALUATOR_EXECUTE'
                    )
                    """.formatted(PROJECT_ID, CODE));
        }

        assertThatThrownBy(() -> repository.delete(
                new DeleteDefinitionCommand(
                        PROJECT_ID,
                        CODE,
                        1,
                        metadata(
                                "delete",
                                "blocked-delete-request",
                                "Очистка"
                        )
                )
        ).block()).isInstanceOf(PushQualityFailure.class)
                .hasMessage("ARCHIVE_REQUIRED");

        assertThat(repository.find(PROJECT_ID, CODE).blockOptional())
                .isPresent();
        assertThat(eventCount()).isEqualTo(2);
    }

    @Test
    void serializesPublicationBeforeArchiveAndRejectsPublicationAfterArchive()
            throws Exception {
        repository.create(new CreateDefinitionCommand(
                draft(),
                metadata("create", "race-create-request")
        )).block();

        try (Connection publication = jdbc()) {
            publication.setAutoCommit(false);
            insertPublicationSnapshot(publication, UUID.randomUUID());

            CountDownLatch archiveStarted = new CountDownLatch(1);
            CompletableFuture<StoredEvaluatorDefinition> archive =
                    CompletableFuture.supplyAsync(() -> {
                        archiveStarted.countDown();
                        return repository.archive(new ArchiveDefinitionCommand(
                                PROJECT_ID,
                                CODE,
                                1,
                                null,
                                metadata(
                                        "archive",
                                        "race-archive-request",
                                        "Проверка lifecycle fence"
                                )
                        )).block();
                    });
            assertThat(archiveStarted.await(1, TimeUnit.SECONDS)).isTrue();

            try {
                assertThatThrownBy(() -> archive.get(250, TimeUnit.MILLISECONDS))
                        .isInstanceOf(java.util.concurrent.TimeoutException.class);
            } finally {
                publication.commit();
            }

            StoredEvaluatorDefinition archived = archive.get(5, TimeUnit.SECONDS);
            assertThat(archived.lifecycleState())
                    .isEqualTo(LifecycleState.ARCHIVED);
        }
        assertThat(snapshotCount()).isEqualTo(1);

        try (Connection publication = jdbc()) {
            SQLException failure = catchThrowableOfType(
                    () -> insertPublicationSnapshot(publication, UUID.randomUUID()),
                    SQLException.class
            );
            assertThat(failure != null).isTrue();
            assertThat(failure.getSQLState()).isEqualTo("23514");
            assertThat(failure.getMessage())
                    .contains("archived Push evaluator cannot be newly bound");
        }
    }

    private static StoredEvaluatorDefinition draft() {
        return new StoredEvaluatorDefinition(
                PROJECT_ID,
                CODE,
                "TONE_OF_VOICE",
                OwnershipKind.PROJECT,
                LifecycleState.DRAFT,
                null,
                "Обещания бренда",
                "Проверяет соответствие обещаний бренда.",
                1,
                false,
                false,
                "user-id",
                NOW,
                "user-id",
                NOW,
                null,
                null,
                null
        );
    }

    private static void insertActivationPrompt(
            Connection connection,
            boolean production
    ) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("""
                    INSERT INTO push_evaluator_prompt_definitions(
                        project_id, evaluator_code, family_code, task_type,
                        current_version_id, production_version_id
                    ) VALUES (
                        '%s', '%s', 'TONE_OF_VOICE',
                        'CONFIGURABLE_EVALUATOR_EXECUTE', '%s', %s
                    )
                    """.formatted(
                    PROJECT_ID,
                    CODE,
                    ACTIVATION_VERSION_ID,
                    production ? "'" + ACTIVATION_VERSION_ID + "'" : "NULL"
            ));
            statement.execute("""
                    INSERT INTO push_evaluator_prompt_versions(
                        id, project_id, evaluator_code,
                        runtime_configuration_json
                    ) VALUES (
                        '%s', '%s', '%s', '{"mechanism":"LLM"}'::jsonb
                    )
                    """.formatted(ACTIVATION_VERSION_ID, PROJECT_ID, CODE));
        }
    }

    private static MutationMetadata metadata(String seed, String fingerprint) {
        return metadata(seed, fingerprint, null);
    }

    private static MutationMetadata metadata(
            String seed,
            String fingerprint,
            String reason
    ) {
        return new MutationMetadata(
                UUID.nameUUIDFromBytes((seed + "-event").getBytes(
                        StandardCharsets.UTF_8
                )),
                UUID.nameUUIDFromBytes((seed + "-correlation").getBytes(
                        StandardCharsets.UTF_8
                )),
                "user-id",
                NOW,
                hex(seed),
                hex(fingerprint),
                reason
        );
    }

    private static String hex(String seed) {
        return String.format("%064x", new java.math.BigInteger(
                1,
                seed.getBytes(StandardCharsets.UTF_8)
        ));
    }

    private static long eventCount() throws Exception {
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement();
             var result = statement.executeQuery(
                     "SELECT count(*) FROM push_evaluator_definition_events"
             )) {
            result.next();
            return result.getLong(1);
        }
    }

    private static void insertPublicationSnapshot(
            Connection connection,
            UUID snapshotId
    ) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("""
                    INSERT INTO push_profile_publication_snapshots(
                        id,
                        project_id,
                        snapshot_version,
                        form_schema_version,
                        profile_schema_version,
                        policy_version,
                        score_definition_version,
                        publication_snapshot_json
                    ) VALUES (
                        '%s',
                        '%s',
                        'push-profile-publication-snapshot-v1',
                        'push-profile-builder-form-v1',
                        'push-evaluation-profile-v1',
                        'policy-v1',
                        'score-v1',
                        '{"resolvedEvaluators":[{"evaluatorCode":"%s","versionBinding":{}}]}'::jsonb
                    )
                    """.formatted(snapshotId, PROJECT_ID, CODE));
        }
    }

    private static long snapshotCount() throws Exception {
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement();
             var result = statement.executeQuery(
                     "SELECT count(*) FROM push_profile_publication_snapshots"
             )) {
            result.next();
            return result.getLong(1);
        }
    }

    private static Connection jdbc() throws Exception {
        return DriverManager.getConnection(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
        );
    }

    private static void apply(Connection connection) throws Exception {
        applyMigration(connection,
                "V546__Create_push_evaluator_definition_lifecycle.sql");
        applyMigration(connection,
                "V553__Generalize_push_evaluator_definition_families.sql");
        applyMigration(connection,
                "V584__Remove_push_evaluator_implementation_key.sql");
    }

    private static void applyMigration(
            Connection connection,
            String migration
    ) throws Exception {
        try (InputStream stream = PostgresPushEvaluatorDefinitionRepositoryTest
                .class
                .getClassLoader()
                .getResourceAsStream(
                        "db/migration/" + migration
                )) {
            if (stream == null) {
                throw new IllegalStateException("Missing migration: " + migration);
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
