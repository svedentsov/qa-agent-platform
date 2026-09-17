package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ReferenceType;
import com.svedentsov.qa.pushquality.domain
        .PushProjectDictionaryContracts.AbandonDictionaryDraftCommand;
import com.svedentsov.qa.pushquality.domain
        .PushProjectDictionaryContracts.CreateDictionaryDraftCommand;
import com.svedentsov.qa.pushquality.domain
        .PushProjectDictionaryContracts.PublishDictionaryDraftCommand;
import com.svedentsov.qa.pushquality.domain
        .PushProjectDictionaryContracts.DictionaryEntry;
import com.svedentsov.qa.pushquality.domain
        .PushProjectDictionaryContracts.UpdateDictionaryDraftCommand;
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
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("push-quality-postgres")
class PostgresPushProjectDictionaryRepositoryTest {

    private static final String DISPLAY_NAME = "Замены";
    private static final String DESCRIPTION =
            "Нежелательные варианты и рекомендуемые замены.";

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID OTHER_PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000002"
    );
    private static final Instant NOW =
            Instant.parse("2026-08-04T12:00:00Z");
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("push_project_dictionaries")
                    .withUsername("qa")
                    .withPassword("qa");

    private static PostgresPushProjectDictionaryRepository
            repository;
    private static MetadataBackfillSnapshot metadataBackfill;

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
                    CREATE TABLE push_evaluator_template_versions (
                        id UUID PRIMARY KEY,
                        version_number INTEGER NOT NULL,
                        content_json JSONB NOT NULL
                    );
                    CREATE TABLE push_evaluator_template_definitions (
                        evaluator_code VARCHAR(120) PRIMARY KEY,
                        label VARCHAR(200) NOT NULL,
                        lifecycle_state VARCHAR(20) NOT NULL,
                        current_version_id UUID,
                        production_version_id UUID
                    );
                    """);
            apply(
                    connection,
                    "V529__Create_tone_of_voice_project_references.sql"
            );
            convertHistoricalTablesToGenericSchema(statement);
            apply(
                    connection,
                    "V811__Rename_push_dictionary_plaintext_payload.sql"
            );
            statement.execute("""
                    INSERT INTO push_project_dictionary_versions (
                        id, project_id, dictionary_type, version, status,
                        entries_payload, entries_plaintext_sha256,
                        entries_plaintext_bytes, content_digest,
                        published_by, published_at
                    ) VALUES (
                        '90000000-0000-0000-0000-000000000001',
                        '%s', 'EDITORIAL_LEXICON', 1, 'PUBLISHED',
                        decode(repeat('01', 33), 'hex'), repeat('a', 64),
                        2, repeat('b', 64), 'historical-owner', now()
                    );
                    INSERT INTO push_project_dictionary_drafts (
                        id, project_id, dictionary_type, base_version_id,
                        status, revision, entries_payload,
                        entries_plaintext_sha256, entries_plaintext_bytes,
                        content_digest, idempotency_key_hash,
                        request_fingerprint, created_by, created_at,
                        updated_by, updated_at
                    ) VALUES (
                        '90000000-0000-0000-0000-000000000002',
                        '%s', 'PAIN_WORD_LIST', NULL, 'DRAFT', 1,
                        decode(repeat('02', 33), 'hex'), repeat('c', 64),
                        2, repeat('d', 64), repeat('e', 64),
                        repeat('f', 64), 'historical-owner', now(),
                        'historical-owner', now()
                    )
                    """.formatted(PROJECT_ID, PROJECT_ID));
            connection.setAutoCommit(false);
            try {
                apply(
                        connection,
                        "V763__Version_project_dictionary_metadata.sql"
                );
                apply(
                        connection,
                        "V765__Allow_project_dictionary_draft_abandonment.sql"
                );
                connection.commit();
            } catch (Exception error) {
                connection.rollback();
                throw error;
            } finally {
                connection.setAutoCommit(true);
            }
            try (ResultSet rows = statement.executeQuery("""
                    SELECT
                        (SELECT display_name || '|' || description
                           FROM push_project_dictionary_versions
                          WHERE id =
                            '90000000-0000-0000-0000-000000000001'),
                        (SELECT display_name || '|' || description
                           FROM push_project_dictionary_drafts
                          WHERE id =
                            '90000000-0000-0000-0000-000000000002'),
                        (SELECT tgenabled
                           FROM pg_trigger
                          WHERE tgrelid =
                            'push_project_dictionary_versions'::regclass
                            AND tgname =
                            'trg_guard_push_project_dictionary_version_update')
                    """)) {
                assertThat(rows.next()).isTrue();
                metadataBackfill = new MetadataBackfillSnapshot(
                        rows.getString(1),
                        rows.getString(2),
                        rows.getString(3)
                );
            }
        }
        ConnectionFactory connectionFactory = ConnectionFactories.get(
                "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                        + POSTGRES.getPassword() + "@"
                        + POSTGRES.getHost() + ":"
                        + POSTGRES.getMappedPort(5432) + "/"
                        + POSTGRES.getDatabaseName()
        );
        repository =
                new PostgresPushProjectDictionaryRepository(
                        DatabaseClient.create(connectionFactory),
                        new ObjectMapper().findAndRegisterModules(),
                        new PushProjectDictionaryCodec(),
                        new R2dbcTransactionManager(connectionFactory)
                );
    }

    @BeforeEach
    void clearData() throws SQLException {
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    TRUNCATE TABLE
                        push_project_dictionary_events,
                        push_project_dictionary_commands,
                        push_project_dictionary_drafts,
                        push_project_dictionary_versions,
                        push_evaluator_template_definitions,
                        push_evaluator_template_versions
                    """);
        }
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void v763BackfillsHistoricalMetadataAndRestoresTheExactGuard() {
        assertThat(metadataBackfill.versionMetadata()).isEqualTo(
                "Редакционный словарь|"
                    + "Допустимые редакционные формулировки."
        );
        assertThat(metadataBackfill.draftMetadata()).isEqualTo(
                "Нежелательные слова|"
                    + "Слова, требующие предупреждения или замены."
        );
        assertThat(metadataBackfill.triggerState()).isEqualTo("O");
    }

    @Test
    void crudPublicationReplayScopeAndImmutabilityAreDurable()
            throws Exception {
        UUID draftId = id("draft-1");
        CreateDictionaryDraftCommand create = create(
                draftId,
                null,
                "a".repeat(64),
                "b".repeat(64),
                "c".repeat(64)
        );

        var draft = repository.createDraft(create).block();
        var replay = repository.createDraft(new CreateDictionaryDraftCommand(
                id("ignored-draft"),
                PROJECT_ID,
                create.type(),
                create.displayName(),
                create.description(),
                null,
                create.entries(),
                create.contentDigest(),
                create.idempotencyKeyHash(),
                create.requestFingerprint(),
                create.actorId(),
                NOW.plusSeconds(1)
        )).block();

        assertThat(draft).isNotNull();
        assertThat(replay).isEqualTo(draft);
        assertThat(repository.findDraft(OTHER_PROJECT_ID, draftId).block())
                .isNull();
        assertThatThrownBy(() -> repository.createDraft(
                new CreateDictionaryDraftCommand(
                        id("reused-key-draft"),
                        PROJECT_ID,
                        create.type(),
                        create.displayName(),
                        create.description(),
                        null,
                        create.entries(),
                        create.contentDigest(),
                        create.idempotencyKeyHash(),
                        "d".repeat(64),
                        create.actorId(),
                        NOW.plusSeconds(2)
                )
        ).block()).isInstanceOf(PushQualityFailure.class)
                .hasMessage("IDEMPOTENCY_KEY_REUSED");

        DictionaryEntry changed = new DictionaryEntry(
                id("entry-2"),
                "старое 2",
                "новое 2",
                null
        );
        var updated = repository.updateDraft(new UpdateDictionaryDraftCommand(
                PROJECT_ID,
                draftId,
                1,
                "Обновлённые замены",
                "Обновлённое описание справочника.",
                List.of(changed),
                "e".repeat(64),
                "editor",
                NOW.plusSeconds(3)
        )).block();
        assertThat(updated).isNotNull();
        assertThat(updated.revision()).isEqualTo(2);
        assertThat(repository.updateDraft(new UpdateDictionaryDraftCommand(
                PROJECT_ID,
                draftId,
                1,
                "Обновлённые замены",
                "Обновлённое описание справочника.",
                List.of(changed),
                "e".repeat(64),
                "editor",
                NOW.plusSeconds(4)
        )).block()).isNull();

        PublishDictionaryDraftCommand publish = new PublishDictionaryDraftCommand(
                PROJECT_ID,
                draftId,
                id("version-1"),
                2,
                "f".repeat(64),
                "1".repeat(64),
                "publisher",
                NOW.plusSeconds(5)
        );
        var version = repository.publishDraft(publish).block();
        var publishReplay = repository.publishDraft(
                new PublishDictionaryDraftCommand(
                        PROJECT_ID,
                        draftId,
                        id("ignored-version"),
                        2,
                        publish.idempotencyKeyHash(),
                        publish.requestFingerprint(),
                        "publisher",
                        NOW.plusSeconds(6)
                )
        ).block();

        assertThat(version).isNotNull();
        assertThat(publishReplay).isEqualTo(version);
        assertThat(version.version()).isEqualTo(1);
        assertThat(version.entries()).containsExactly(changed);
        var publishedDraft = repository.findDraft(
                PROJECT_ID,
                draftId
        ).block();
        assertThat(publishedDraft).isNotNull();
        assertThat(publishedDraft.status().name()).isEqualTo("PUBLISHED");
        assertThat(publishedDraft.revision()).isEqualTo(3);
        assertThat(publishedDraft.displayName())
                .isEqualTo("Обновлённые замены");
        assertThat(publishedDraft.description())
                .isEqualTo("Обновлённое описание справочника.");
        assertThat(publishedDraft.entries()).containsExactly(changed);
        assertThat(singleLong("""
                SELECT revision
                  FROM push_project_dictionary_drafts
                 WHERE id = '%s'
                """.formatted(draftId))).isEqualTo(3);
        assertThat(repository.findPublished(
                OTHER_PROJECT_ID,
                version.type(),
                version.id()
        ).block()).isNull();
        assertThat(repository.listPublished(
                PROJECT_ID,
                version.type()
        ).collectList().block()).containsExactly(version);
        UUID unreadableVersionId = id("unreadable-version");
        execute("""
                INSERT INTO push_project_dictionary_versions (
                    id, project_id, dictionary_type,
                    display_name, description, version, status,
                    entries_payload, entries_plaintext_sha256,
                    entries_plaintext_bytes, content_digest,
                    published_by, published_at
                )
                SELECT '%s', project_id, dictionary_type,
                       display_name, description, version + 1,
                       status, entries_payload,
                       entries_plaintext_sha256, entries_plaintext_bytes,
                       content_digest, published_by, published_at
                  FROM push_project_dictionary_versions
                 WHERE id = '%s'
                """.formatted(unreadableVersionId, version.id()));
        assertThat(repository.listPublished(
                PROJECT_ID,
                version.type()
        ).collectList().block()).containsExactly(version);
        assertThat(singleLong("""
                SELECT count(*)
                  FROM push_project_dictionary_events
                 WHERE project_id = '%s'
                """.formatted(PROJECT_ID))).isEqualTo(3);
        assertThat(singleText("""
                SELECT to_jsonb(version_row)::text
                  FROM push_project_dictionary_versions version_row
                 WHERE id = '%s'
                """.formatted(version.id())))
                .contains("entries_payload");
        assertThat(singleText("""
                SELECT convert_from(
                    substring(entries_payload FROM 78),
                    'UTF8'
                )
                  FROM push_project_dictionary_versions
                 WHERE id = '%s'
                """.formatted(version.id())))
                .contains("старое 2", "новое 2");

        assertThatThrownBy(() -> execute("""
                UPDATE push_project_dictionary_versions
                   SET content_digest = '%s'
                 WHERE id = '%s'
                """.formatted("9".repeat(64), version.id())))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("immutable");
        assertThatThrownBy(() -> execute("""
                DELETE FROM push_project_dictionary_versions
                 WHERE id = '%s'
                """.formatted(version.id())))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("immutable");
    }

    @Test
    void abandonsOnlyTheExactDraftRevisionAndAllowsANewDraft()
            throws Exception {
        UUID draftId = id("abandon-draft");
        var created = repository.createDraft(create(
                draftId,
                null,
                "2".repeat(64),
                "3".repeat(64),
                "4".repeat(64)
        )).block();
        assertThat(created).isNotNull();

        var abandoned = repository.abandonDraft(
                new AbandonDictionaryDraftCommand(
                        PROJECT_ID,
                        draftId,
                        1,
                        "owner",
                        NOW.plusSeconds(1)
                )
        ).block();

        assertThat(abandoned).isNotNull();
        assertThat(abandoned.status().name()).isEqualTo("ABANDONED");
        assertThat(abandoned.revision()).isEqualTo(2);
        assertThat(repository.findActiveDraft(
                PROJECT_ID,
                ReferenceType.WORD_REPLACEMENTS
        ).block()).isNull();
        assertThat(repository.abandonDraft(
                new AbandonDictionaryDraftCommand(
                        PROJECT_ID,
                        draftId,
                        1,
                        "owner",
                        NOW.plusSeconds(2)
                )
        ).block()).isNull();

        var replacement = repository.createDraft(create(
                id("replacement-draft"),
                null,
                "5".repeat(64),
                "6".repeat(64),
                "7".repeat(64)
        )).block();
        assertThat(replacement).isNotNull();
        assertThat(replacement.status().name()).isEqualTo("DRAFT");
        assertThat(singleLong("""
                SELECT count(*)
                  FROM push_project_dictionary_events
                 WHERE project_id = '%s'
                   AND event_type = 'DRAFT_ABANDONED'
                """.formatted(PROJECT_ID))).isEqualTo(1);
    }

    @Test
    void exposesReverseLinksForEveryRequiredDictionaryType()
            throws Exception {
        UUID versionId = id("evaluator-version");
        execute("""
                INSERT INTO push_evaluator_template_versions (
                    id, version_number, content_json
                ) VALUES (
                    '%s', 29,
                    '{"requiredReferenceTypes":["EDITORIAL_LEXICON","EXCEPTIONS"]}'::jsonb
                );
                INSERT INTO push_evaluator_template_definitions (
                    evaluator_code, label, lifecycle_state,
                    current_version_id, production_version_id
                ) VALUES (
                    'TOV_HUMOR_SAFETY', 'Безопасность юмора', 'ACTIVE',
                    '%s', '%s'
                );
                """.formatted(versionId, versionId, versionId));

        var usages = repository.listEvaluatorUsages().collectList().block();

        assertThat(usages).hasSize(2)
            .extracting(usage -> usage.type().name())
            .containsExactly("EDITORIAL_LEXICON", "EXCEPTIONS");
        assertThat(usages).allSatisfy(usage -> {
            assertThat(usage.evaluatorCode())
                .isEqualTo("TOV_HUMOR_SAFETY");
            assertThat(usage.evaluatorLabel())
                .isEqualTo("Безопасность юмора");
            assertThat(usage.versionId()).isEqualTo(versionId);
            assertThat(usage.current()).isTrue();
            assertThat(usage.production()).isTrue();
        });
    }

    private static CreateDictionaryDraftCommand create(
            UUID draftId,
            UUID baseVersionId,
            String digest,
            String keyHash,
            String fingerprint
    ) {
        return new CreateDictionaryDraftCommand(
                draftId,
                PROJECT_ID,
                ReferenceType.WORD_REPLACEMENTS,
                DISPLAY_NAME,
                DESCRIPTION,
                baseVersionId,
                List.of(new DictionaryEntry(
                        id("entry-1"),
                        "старое",
                        "новое",
                        null
                )),
                digest,
                keyHash,
                fingerprint,
                "owner",
                NOW
        );
    }

    private static UUID id(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }

    private static Connection jdbc() throws SQLException {
        return DriverManager.getConnection(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
        );
    }

    private static void apply(Connection connection, String resource)
            throws Exception {
        try (InputStream input = Thread.currentThread()
                .getContextClassLoader()
                .getResourceAsStream("db/migration/" + resource)) {
            if (input == null) {
                throw new IllegalStateException(
                        "Missing migration " + resource
                );
            }
            String sql = new String(
                    input.readAllBytes(),
                    StandardCharsets.UTF_8
            );
            try (Statement statement = connection.createStatement()) {
                statement.execute(sql);
            }
        }
    }

    private static void convertHistoricalTablesToGenericSchema(
            Statement statement
    ) throws SQLException {
        statement.execute("""
                ALTER TABLE push_tov_project_reference_versions
                    RENAME TO push_project_dictionary_versions;
                ALTER TABLE push_tov_project_reference_drafts
                    RENAME TO push_project_dictionary_drafts;
                ALTER TABLE push_tov_project_reference_commands
                    RENAME TO push_project_dictionary_commands;
                ALTER TABLE push_tov_project_reference_events
                    RENAME TO push_project_dictionary_events;
                ALTER TABLE push_project_dictionary_versions
                    RENAME COLUMN reference_type TO dictionary_type;
                ALTER TABLE push_project_dictionary_drafts
                    RENAME COLUMN reference_type TO dictionary_type;
                ALTER TABLE push_project_dictionary_events
                    RENAME COLUMN reference_type TO dictionary_type;
                ALTER TABLE push_project_dictionary_events
                    RENAME CONSTRAINT chk_push_tov_ref_event_type
                    TO chk_push_project_dictionary_event_type;
                ALTER FUNCTION guard_push_tov_reference_version_mutation()
                    RENAME TO guard_push_project_dictionary_version_mutation;
                ALTER TRIGGER trg_guard_push_tov_reference_version_update
                    ON push_project_dictionary_versions
                    RENAME TO trg_guard_push_project_dictionary_version_update;
                CREATE OR REPLACE FUNCTION
                    guard_push_project_dictionary_version_mutation()
                RETURNS trigger
                LANGUAGE plpgsql
                AS $function$
                BEGIN
                    RAISE EXCEPTION
                        'Published project dictionary versions are immutable';
                END;
                $function$;
                """);
    }

    private static long singleLong(String sql) throws SQLException {
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static String singleText(String sql) throws SQLException {
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private record MetadataBackfillSnapshot(
            String versionMetadata,
            String draftMetadata,
            String triggerState
    ) {
    }
}
