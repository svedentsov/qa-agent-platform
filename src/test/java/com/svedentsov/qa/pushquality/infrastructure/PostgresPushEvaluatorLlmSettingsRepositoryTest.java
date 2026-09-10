package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluatorLlmSettingsPort.SavedSettings;
import com.svedentsov.qa.pushquality.application.PushEvaluatorLlmSettingsPort.Values;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushLlmProvider;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Signal;
import reactor.core.scheduler.Schedulers;

import java.math.BigDecimal;
import java.sql.*;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("push-quality-postgres")
class PostgresPushEvaluatorLlmSettingsRepositoryTest {

    private static final UUID PROJECT = UUID.fromString(
        "cc080000-0000-0000-0000-000000000001"
    );
    private static final String EVALUATOR = "LLM_SETTINGS_TEST";
    private static final DockerImageName IMAGE = DockerImageName
        .parse("pgvector/pgvector:pg16")
        .asCompatibleSubstituteFor("postgres");
    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>(IMAGE)
            .withDatabaseName("qa_push_llm_settings")
            .withUsername("qa")
            .withPassword("qa");

    private static PostgresPushEvaluatorLlmSettingsRepository repository;

    @BeforeAll
    static void prepare() throws SQLException {
        POSTGRES.start();
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        Flyway flyway = Flyway.configure()
            .dataSource(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
            )
            .locations("classpath:db/migration")
            .load();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);
        seed();

        ConnectionFactory factory = ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                + POSTGRES.getPassword() + "@" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/"
                + POSTGRES.getDatabaseName()
        );
        repository = new PostgresPushEvaluatorLlmSettingsRepository(
            DatabaseClient.create(factory),
            new R2dbcTransactionManager(factory)
        );
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void projectVersionsAreAppendOnlyAndStaleRevisionCannotOverwrite() {
        Values first = values("gpt-oss:20b", "0.35");
        Values second = values("gpt-oss:20b", "0");

        SavedSettings revisionOne = repository.appendProject(
            PROJECT, 0, first, "operator-a"
        ).block();
        SavedSettings revisionTwo = repository.appendProject(
            PROJECT, 1, second, "operator-b"
        ).block();

        assertThat(revisionOne).isNotNull();
        assertThat(revisionOne.revision()).isOne();
        assertThat(revisionTwo).isNotNull();
        assertThat(revisionTwo.revision()).isEqualTo(2);
        assertThat(repository.findProject(PROJECT).block())
            .isEqualTo(revisionTwo);
        assertThat(count("push_project_llm_setting_versions")).isEqualTo(2);

        assertThatThrownBy(() -> repository.appendProject(
            PROJECT, 1, first, "stale-operator"
        ).block())
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("PUSH_LLM_PROJECT_SETTINGS_REVISION_CONFLICT");
        assertThat(count("push_project_llm_setting_versions")).isEqualTo(2);

        assertThatThrownBy(() -> execute("""
            UPDATE push_project_llm_setting_versions
               SET temperature = 1
             WHERE project_id = '%s'
               AND revision = 1
            """.formatted(PROJECT)))
            .hasMessageContaining("Project LLM setting history is immutable");
    }

    @Test
    void concurrentEvaluatorWritersHaveOneWinnerAndInheritanceIsATombstone() {
        List<Signal<SavedSettings>> concurrent = Flux.merge(
                repository.appendEvaluator(
                    PROJECT,
                    EVALUATOR,
                    0,
                    values("gpt-oss:20b", "0.2"),
                    true,
                    "operator-a"
                ).materialize().subscribeOn(Schedulers.parallel()),
                repository.appendEvaluator(
                    PROJECT,
                    EVALUATOR,
                    0,
                    values("gpt-oss:20b", "0.7"),
                    true,
                    "operator-b"
                ).materialize().subscribeOn(Schedulers.parallel())
            )
            .collectList()
            .block();

        assertThat(concurrent).isNotNull();
        assertThat(concurrent.stream().filter(Signal::hasValue).count())
            .isOne();
        assertThat(concurrent.stream().filter(Signal::isOnError).count())
            .isOne();
        Throwable conflict = concurrent.stream()
            .filter(Signal::isOnError)
            .map(Signal::getThrowable)
            .findFirst()
            .orElseThrow();
        assertThat(conflict).isInstanceOf(PushQualityFailure.class)
            .hasMessage("PUSH_LLM_EVALUATOR_SETTINGS_REVISION_CONFLICT");
        assertThat(count("push_evaluator_llm_setting_versions")).isOne();

        SavedSettings inherited = repository.appendEvaluator(
            PROJECT,
            EVALUATOR,
            1,
            null,
            false,
            "operator-c"
        ).block();
        assertThat(inherited).isNotNull();
        assertThat(inherited.revision()).isEqualTo(2);
        assertThat(inherited.active()).isFalse();
        assertThat(inherited.values()).isNull();
        assertThat(repository.findEvaluator(PROJECT, EVALUATOR).block())
            .isEqualTo(inherited);
        assertThat(count("push_evaluator_llm_setting_versions")).isEqualTo(2);

        assertThatThrownBy(() -> execute("""
            INSERT INTO push_evaluator_llm_setting_versions(
                project_id,evaluator_code,revision,active,
                provider,model_name,temperature,created_by)
            VALUES('%s','%s',3,TRUE,NULL,NULL,NULL,'invalid')
            """.formatted(PROJECT, EVALUATOR)))
            .hasMessageContaining("chk_push_evaluator_llm_setting_state");
    }

    private static Values values(String model, String temperature) {
        return new Values(
            PushLlmProvider.OLLAMA,
            model,
            new BigDecimal(temperature)
        );
    }

    private static void seed() throws SQLException {
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement()) {
            statement.execute("""
                INSERT INTO test_case_projects(id,name,created_by)
                VALUES('%s','LLM settings test','migration-test')
                """.formatted(PROJECT));
            statement.execute("""
                INSERT INTO push_evaluator_template_definitions(
                    evaluator_code,family_code,label,description,
                    lifecycle_state,definition_revision,
                    current_version_id,production_version_id,
                    idempotency_key_hash,request_fingerprint,
                    created_by,created_at,updated_by,updated_at)
                VALUES('%s','LLM_SETTINGS','LLM settings','LLM settings test',
                    'ACTIVE',1,NULL,NULL,'%s','%s','migration-test',
                    TIMESTAMPTZ '2026-09-11 00:00:00+00','migration-test',
                    TIMESTAMPTZ '2026-09-11 00:00:00+00')
                """.formatted(EVALUATOR, "a".repeat(64), "b".repeat(64)));
        }
    }

    private static long count(String table) {
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                 "SELECT count(*) FROM " + table
             )) {
            result.next();
            return result.getLong(1);
        } catch (SQLException error) {
            throw new IllegalStateException(error);
        }
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static Connection jdbc() throws SQLException {
        return DriverManager.getConnection(
            POSTGRES.getJdbcUrl(),
            POSTGRES.getUsername(),
            POSTGRES.getPassword()
        );
    }
}
