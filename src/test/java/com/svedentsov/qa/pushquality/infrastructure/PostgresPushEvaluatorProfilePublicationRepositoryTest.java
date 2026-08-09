package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application
        .PushEvaluatorExecutionPlan;
import com.svedentsov.qa.pushquality.application
        .PushEvaluatorProfilePublicationCompiler;
import com.svedentsov.qa.pushquality.domain.PushEvaluationProfileSchemaCatalog;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .RUNTIME_CONFIGURATION_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("push-quality-postgres")
class PostgresPushEvaluatorProfilePublicationRepositoryTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID PROFILE_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000002"
    );
    private static final UUID PROFILE_FAMILY_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000003"
    );
    private static final UUID FIRST_VERSION_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private static final UUID SECOND_VERSION_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000002"
    );
    private static final Instant NOW = Instant.parse("2026-08-07T00:00:00Z");
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("push_v1_publications")
                    .withUsername("qa")
                    .withPassword("qa");

    private static PostgresPushEvaluatorProfilePublicationRepository repository;
    private final PushEvaluatorProfilePublicationCompiler compiler =
            new PushEvaluatorProfilePublicationCompiler();

    @BeforeAll
    static void prepareDatabase() throws Exception {
        POSTGRES.start();
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
            statement.execute("CREATE TABLE test_case_projects "
                    + "(id UUID PRIMARY KEY)");
            statement.execute("CREATE TABLE push_evaluation_profiles "
                    + "(id UUID PRIMARY KEY)");
            statement.execute("""
                    CREATE OR REPLACE FUNCTION reject_pushquality_append_only_mutation()
                    RETURNS trigger LANGUAGE plpgsql AS $$
                    BEGIN
                        RAISE EXCEPTION 'append-only' USING ERRCODE = '23514';
                    END $$
                    """);
            apply(connection,
                    "V555__Create_push_evaluator_profile_v4_publications.sql");
            apply(connection,
                    "V560__Add_v4_runtime_configuration_snapshots.sql");
            apply(connection,
                    "V564__Allow_v1_configurable_evaluator_publications.sql");
            statement.execute("ALTER TABLE "
                    + "push_evaluator_profile_v4_publications "
                    + "RENAME TO push_evaluator_profile_publications");
        }
        ConnectionFactory connectionFactory = ConnectionFactories.get(
                "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                        + POSTGRES.getPassword() + "@" + POSTGRES.getHost()
                        + ":" + POSTGRES.getMappedPort(5432) + "/"
                        + POSTGRES.getDatabaseName()
        );
        repository = new PostgresPushEvaluatorProfilePublicationRepository(
                DatabaseClient.create(connectionFactory),
                new ObjectMapper().findAndRegisterModules()
        );
    }

    @BeforeEach
    void reset() throws Exception {
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement()) {
            statement.execute("TRUNCATE push_evaluator_profile_publications");
            statement.execute("TRUNCATE push_evaluation_profiles, "
                    + "test_case_projects CASCADE");
            statement.execute("INSERT INTO test_case_projects VALUES ('"
                    + PROJECT_ID + "')");
            statement.execute("INSERT INTO push_evaluation_profiles VALUES ('"
                    + PROFILE_ID + "')");
        }
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void roundTripsExactBindingsAndReplaysOnlyTheSamePublication() {
        List<EvaluatorBinding> bindings = List.of(
                binding("TOV_POLITE_YOU", FIRST_VERSION_ID, 3, "a"),
                binding("TOV_TITLE_LENGTH", SECOND_VERSION_ID, 7, "b")
        );
        var publication = publication(bindings);

        var stored = repository.append(publication, "migration-worker").block();
        assertThat(stored).isNotNull();
        var found = repository.find(PROJECT_ID, PROFILE_ID, 1).block();
        var foundById = repository.findById(
                PROJECT_ID,
                stored.id()
        ).block();
        var replay = repository.append(
                publication,
                "another-replay-actor"
        ).block();

        assertThat(found).isEqualTo(stored);
        assertThat(foundById).isEqualTo(stored);
        assertThat(replay).isEqualTo(stored);
        assertThat(stored.publication()).isEqualTo(publication);
        assertThat(stored.publication().bindings())
                .containsExactlyElementsOf(bindings);
        assertThat(stored.publication().executionPlanDigest()).isEqualTo(
                PushEvaluatorExecutionPlan.compileBindings(bindings).digest()
        );
        assertThat(stored.publication().runtimeConfiguration())
                .isEqualTo(runtime(bindings));
        assertThat(stored.publication().hasStandaloneRuntimeConfiguration())
                .isTrue();
        assertThat(stored.publishedBy()).isEqualTo("migration-worker");

        List<EvaluatorBinding> changedExactVersion = List.of(
                binding(
                        "TOV_POLITE_YOU",
                        UUID.fromString(
                                "20000000-0000-0000-0000-000000000099"
                        ),
                        4,
                        "d"
                ),
                bindings.get(1)
        );
        var conflict = publication(changedExactVersion);
        assertThat(conflict.executionPlanDigest()).isEqualTo(
                publication.executionPlanDigest()
        );
        assertThatThrownBy(() -> repository.append(
                        conflict,
                        "migration-worker"
                ).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(
                        "replay conflicts with stored lineage"
                );
    }

    private com.svedentsov.qa.pushquality.domain
            .PushEvaluatorProfileContracts.Publication publication(
            List<EvaluatorBinding> bindings
    ) {
        return compiler.compileBindings(
                PROJECT_ID,
                PROFILE_ID,
                1,
                bindings,
                runtime(bindings),
                NOW
        );
    }

    private static RuntimeConfiguration runtime(
            List<EvaluatorBinding> bindings
    ) {
        return new RuntimeConfiguration(
                RUNTIME_CONFIGURATION_VERSION,
                PROFILE_FAMILY_ID,
                PushEvaluationProfileSchemaCatalog.CURRENT,
                "f".repeat(64),
                "DECISION",
                null,
                EvaluatorPromptLineage.materialized(
                        bindings,
                        "c".repeat(64)
                )
        );
    }

    private static EvaluatorBinding binding(
            String code,
            UUID versionId,
            int version,
            String digestCharacter
    ) {
        String digest = digestCharacter.repeat(64);
        return new EvaluatorBinding(
                code,
                "TONE_OF_VOICE",
                CONFIGURABLE_EVALUATOR_EXECUTE,
                versionId,
                version,
                digest,
                "evaluator-version:" + versionId + ":" + version,
                digest,
                PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
        );
    }

    private static Connection jdbc() throws Exception {
        return DriverManager.getConnection(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
        );
    }

    private static void apply(Connection connection, String migration)
            throws Exception {
        try (InputStream input = Thread.currentThread().getContextClassLoader()
                .getResourceAsStream("db/migration/" + migration)) {
            assertThat(input).isNotNull();
            String sql = new String(
                    input.readAllBytes(),
                    StandardCharsets.UTF_8
            );
            try (Statement statement = connection.createStatement()) {
                statement.execute(sql);
            }
        }
    }
}
