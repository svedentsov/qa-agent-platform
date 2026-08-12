package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application
    .PushEvaluatorPromptArtifactPort.StoredEvaluatorPromptArtifact;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
    .EvaluatorPromptArtifactReservation;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
    .EvaluatorPromptUpdateReplayQuery;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
    .PublishEvaluatorPromptVersionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
    .ReserveEvaluatorPromptArtifactCommand;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .ModelBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .ModelBindingMode;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptLintContracts
    .EvaluatorPromptSlotLintIssue;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
    .IssueSeverity;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
    .RawPromptSlot;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
    .SemanticTaskType;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
    .PromptProtection;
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
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
    .MAX_PROMPT_CHARACTERS;
import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
    .PROMPT_TOKEN_BUDGET;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("push-quality-postgres")
class PostgresPushEvaluatorPromptVersionRepositoryTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID OTHER_PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000002"
    );
    private static final String EVALUATOR_CODE = "TOV_FRIENDLY_TONE";
    private static final Instant NOW =
        Instant.parse("2026-08-05T12:00:00Z");
    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("push_evaluator_prompt_versions")
            .withUsername("qa")
            .withPassword("qa");

    private static PostgresPushEvaluatorPromptVersionRepository repository;
    private static UUID sourceTemplateVersionId;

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
                "V543__Create_evaluator_owned_prompt_versions.sql"
            );
            statement.execute("""
                ALTER TABLE push_evaluator_prompt_definitions
                    DROP CONSTRAINT
                        chk_push_evaluator_prompt_definition_code,
                    DROP CONSTRAINT
                        chk_push_evaluator_prompt_definition_family,
                    DROP CONSTRAINT
                        chk_push_evaluator_prompt_definition_task,
                    ADD CONSTRAINT
                        chk_push_evaluator_prompt_definition_code
                        CHECK (
                            evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$'
                        ),
                    ADD CONSTRAINT
                        chk_push_evaluator_prompt_definition_family
                        CHECK (
                            family_code ~ '^[A-Z][A-Z0-9_]{1,79}$'
                        ),
                    ADD CONSTRAINT
                        chk_push_evaluator_prompt_definition_task
                        CHECK (
                            task_type =
                                'CONFIGURABLE_EVALUATOR_EXECUTE'
                        )
                """);
            apply(
                connection,
                "V567__Version_push_evaluator_model_config_and_"
                    + "production_label.sql"
            );
            apply(
                connection,
                "V578__Store_configurable_evaluator_runtime_"
                    + "configuration.sql"
            );
            statement.execute("""
                ALTER TABLE push_evaluator_prompt_versions
                    ALTER COLUMN base_version_id DROP NOT NULL,
                    DROP CONSTRAINT
                        chk_push_evaluator_prompt_version_quality,
                    DROP CONSTRAINT
                        chk_push_evaluator_prompt_version_number,
                    ADD CONSTRAINT
                        chk_push_evaluator_prompt_version_quality
                        CHECK (
                            quality_state IN (
                                'NEEDS_CHECK',
                                'DEVELOPMENT_PASSED'
                            )
                        ),
                    ADD CONSTRAINT
                        chk_push_evaluator_prompt_version_number
                        CHECK (version_number >= 1),
                    ADD CONSTRAINT
                        chk_push_evaluator_prompt_version_lineage
                        CHECK (
                            (version_number = 1
                                AND base_version_id IS NULL)
                            OR (version_number >= 2
                                AND base_version_id IS NOT NULL)
                        )
                """);
            apply(
                connection,
                "V587__Create_database_managed_evaluator_templates.sql"
            );
            apply(
                connection,
                "V588__Version_evaluator_template_renderer_"
                    + "configuration.sql"
            );
            try (ResultSet result = statement.executeQuery("""
                SELECT production_version_id
                  FROM push_evaluator_template_definitions
                 WHERE evaluator_code = 'TOV_FRIENDLY_TONE'
                """)) {
                assertThat(result.next()).isTrue();
                sourceTemplateVersionId = result.getObject(1, UUID.class);
            }
        }
        ConnectionFactory connectionFactory = ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                + POSTGRES.getPassword() + "@"
                + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/"
                + POSTGRES.getDatabaseName()
        );
        repository = new PostgresPushEvaluatorPromptVersionRepository(
            DatabaseClient.create(connectionFactory),
            new ObjectMapper().findAndRegisterModules(),
            new R2dbcTransactionManager(connectionFactory)
        );
    }

    @BeforeEach
    void clearData() throws SQLException {
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement()) {
            statement.execute("""
                TRUNCATE TABLE
                    push_evaluator_prompt_versions,
                    push_evaluator_prompt_artifacts,
                    push_evaluator_prompt_definitions
                """);
        }
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void publishesAppendOnlyVersionsWithReplayAndProjectIsolation()
        throws Exception {
        String firstDigest = "a".repeat(64);
        var firstReservation = repository.reserve(
            new ReserveEvaluatorPromptArtifactCommand(
                PROJECT_ID,
                EVALUATOR_CODE,
                "TONE_OF_VOICE",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                1,
                null,
                firstDigest,
                128,
                id("artifact-v2"),
                id("reservation-v2"),
                "editor",
                NOW
            )
        ).block();

        assertThat(firstReservation).isNotNull();
        assertThat(firstReservation.version()).isEqualTo(1);
        var firstCommand = publish(
            firstReservation,
            firstDigest,
            ModelBindingMode.PROJECT_DEFAULT,
            null,
            "b".repeat(64),
            "c".repeat(64),
            NOW.plusSeconds(1),
            sourceTemplateVersionId
        );
        var versionOne = repository.publish(firstCommand).block();
        var replay = repository.findIdempotentUpdate(
            new EvaluatorPromptUpdateReplayQuery(
                PROJECT_ID,
                EVALUATOR_CODE,
                firstCommand.idempotencyKeyHash(),
                firstCommand.requestFingerprint()
            )
        ).block();

        assertThat(versionOne).isNotNull();
        assertThat(versionOne.version()).isEqualTo(1);
        assertThat(versionOne.definitionRevision()).isEqualTo(2);
        assertThat(versionOne.baseVersionId()).isNull();
        assertThat(versionOne.sourceTemplateVersionId()).isEqualTo(
            sourceTemplateVersionId
        );
        assertThat(versionOne.current()).isTrue();
        assertThat(versionOne.lintIssues()).singleElement()
            .satisfies(issue -> {
                assertThat(issue.slot()).isEqualTo(
                    RawPromptSlot.USER_TEMPLATE
                );
                assertThat(issue.severity()).isEqualTo(
                    IssueSeverity.WARNING
                );
                assertThat(issue.code()).isEqualTo(
                    "PROMPT_PLACEHOLDER_REVIEW"
                );
                assertThat(issue.line()).isEqualTo(7);
                assertThat(issue.column()).isEqualTo(11);
                assertThat(issue.message()).isEqualTo(
                    "Проверьте обязательный placeholder"
                );
                assertThat(issue.correction()).isEqualTo(
                    "Добавьте {{description}}"
                );
            });
        assertThat(replay).isEqualTo(versionOne);
        assertThat(repository.findCurrent(
            OTHER_PROJECT_ID,
            EVALUATOR_CODE
        ).block()).isNull();
        assertThat(repository.reserve(
            new ReserveEvaluatorPromptArtifactCommand(
                PROJECT_ID,
                EVALUATOR_CODE,
                "TONE_OF_VOICE",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                1,
                null,
                firstDigest,
                128,
                id("stale-artifact"),
                id("stale-reservation"),
                "editor",
                NOW.plusSeconds(2)
            )
        ).block()).isNull();
        assertThatThrownBy(() -> repository.findIdempotentUpdate(
            new EvaluatorPromptUpdateReplayQuery(
                PROJECT_ID,
                EVALUATOR_CODE,
                firstCommand.idempotencyKeyHash(),
                "d".repeat(64)
            )
        ).block()).isInstanceOf(PushQualityFailure.class)
            .hasMessage("IDEMPOTENCY_KEY_REUSED");

        String secondDigest = "e".repeat(64);
        var secondReservation = repository.reserve(
            new ReserveEvaluatorPromptArtifactCommand(
                PROJECT_ID,
                EVALUATOR_CODE,
                "TONE_OF_VOICE",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                2,
                versionOne.evaluatorVersionId(),
                secondDigest,
                144,
                id("artifact-v3"),
                id("reservation-v3"),
                "editor",
                NOW.plusSeconds(3)
            )
        ).block();
        var versionTwo = repository.publish(publish(
            secondReservation,
            secondDigest,
            ModelBindingMode.PINNED,
            "gpt-5-mini",
            "f".repeat(64),
            "0".repeat(64),
            NOW.plusSeconds(4)
        )).block();

        assertThat(versionTwo).isNotNull();
        assertThat(versionTwo.version()).isEqualTo(2);
        assertThat(versionTwo.definitionRevision()).isEqualTo(3);
        assertThat(versionTwo.sourceTemplateVersionId()).isEqualTo(
            sourceTemplateVersionId
        );
        assertThat(versionTwo.modelBinding().modelRef())
            .isEqualTo("gpt-5-mini");
        assertThat(repository.findHistory(
            PROJECT_ID,
            EVALUATOR_CODE
        ).collectList().block()).extracting("version")
            .containsExactly(2, 1);
        assertThat(repository.findVersion(
            PROJECT_ID,
            EVALUATOR_CODE,
            versionOne.evaluatorVersionId()
        ).block().current()).isFalse();

        assertThatThrownBy(() -> execute("""
            UPDATE push_evaluator_prompt_versions
               SET version_number = 9
             WHERE id = '%s'
            """.formatted(versionOne.evaluatorVersionId())))
            .isInstanceOf(SQLException.class)
            .satisfies(error -> assertThat(
                ((SQLException) error).getSQLState()
            ).isEqualTo("23514"));
    }

    @Test
    void failedReservationCannotBecomeAStoredVersion() {
        String digest = "1".repeat(64);
        UUID reservationToken = id("failed-reservation");
        var reservation = repository.reserve(
            new ReserveEvaluatorPromptArtifactCommand(
                PROJECT_ID,
                EVALUATOR_CODE,
                "TONE_OF_VOICE",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                1,
                null,
                digest,
                64,
                id("failed-artifact"),
                reservationToken,
                "editor",
                NOW
            )
        ).block();

        repository.failReservation(
            PROJECT_ID,
            reservationToken,
            NOW.plusSeconds(1)
        ).block();

        assertThat(repository.publish(publish(
            reservation,
            digest,
            ModelBindingMode.PROJECT_DEFAULT,
            null,
            "2".repeat(64),
            "3".repeat(64),
            NOW.plusSeconds(2)
        )).block()).isNull();
        assertThat(repository.findCurrent(
            PROJECT_ID,
            EVALUATOR_CODE
        ).block()).isNull();
    }

    private static PublishEvaluatorPromptVersionCommand publish(
        EvaluatorPromptArtifactReservation reservation,
        String digest,
        ModelBindingMode mode,
        String modelRef,
        String idempotencyKeyHash,
        String requestFingerprint,
        Instant occurredAt
    ) {
        return publish(
            reservation, digest, mode, modelRef, idempotencyKeyHash,
            requestFingerprint, occurredAt, null
        );
    }

    private static PublishEvaluatorPromptVersionCommand publish(
        EvaluatorPromptArtifactReservation reservation,
        String digest,
        ModelBindingMode mode,
        String modelRef,
        String idempotencyKeyHash,
        String requestFingerprint,
        Instant occurredAt,
        UUID sourceTemplateVersionId
    ) {
        return new PublishEvaluatorPromptVersionCommand(
            reservation,
            new StoredEvaluatorPromptArtifact(
                reservation.coordinate().locator(),
                digest,
                reservation.promptBytes()
            ),
            protection(),
            List.of(lintIssue()),
            new ModelBinding(
                mode,
                modelRef,
                "push-model-binding-v1"
            ),
            ModelConfiguration.DEFAULT,
            RuntimeConfiguration.DEFAULT_LLM,
            sourceTemplateVersionId,
            "editor",
            occurredAt,
            idempotencyKeyHash,
            requestFingerprint
        );
    }

    private static EvaluatorPromptSlotLintIssue lintIssue() {
        return new EvaluatorPromptSlotLintIssue(
            RawPromptSlot.USER_TEMPLATE,
            IssueSeverity.WARNING,
            "PROMPT_PLACEHOLDER_REVIEW",
            7,
            11,
            "Проверьте обязательный placeholder",
            "Добавьте {{description}}"
        );
    }

    private static PromptProtection protection() {
        return new PromptProtection(
            "push-safety-envelope-v1",
            "push-rubric-v1",
            "4".repeat(64),
            "push-schema-v1",
            "5".repeat(64),
            "push-model-binding-v1",
            List.of("title", "body"),
            MAX_PROMPT_CHARACTERS,
            PROMPT_TOKEN_BUDGET,
            List.of("no-chain-of-thought")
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

    private static void execute(String sql) throws SQLException {
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
