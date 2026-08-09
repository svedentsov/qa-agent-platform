package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ReferenceType;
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
            apply(
                    connection,
                    "V529__Create_tone_of_voice_project_references.sql"
            );
            convertHistoricalTablesToGenericSchema(statement);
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
                        new PushProjectDictionaryCipher(
                                new PushQualityStorageProperties(
                                        "./build/test-project-dictionaries",
                                        Base64.getEncoder().encodeToString(
                                                new byte[32]
                                        )
                                )
                        ),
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
                        push_project_dictionary_versions
                    """);
        }
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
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
        assertThat(repository.findPublished(
                OTHER_PROJECT_ID,
                version.type(),
                version.id()
        ).block()).isNull();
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
                .doesNotContain("старое 2", "новое 2")
                .contains("entries_ciphertext");

        assertThatThrownBy(() -> execute("""
                UPDATE push_project_dictionary_versions
                   SET content_digest = '%s'
                 WHERE id = '%s'
                """.formatted("9".repeat(64), version.id())))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("immutable");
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
}
