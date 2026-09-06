package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application
        .PushEvaluatorProfilePublicationCompiler;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .PublishedProfile;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Proves a V1 run resolves prompt lineage without retired profile tables. */
@Tag("push-quality-postgres")
class PostgresPushProfileRunPromptRepositoryEvaluatorTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000011"
    );
    private static final UUID PROFILE_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000012"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000013"
    );
    private static final String CONFIG_FINGERPRINT = "a".repeat(64);
    private static final Instant NOW = Instant.parse("2026-08-07T00:00:00Z");
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("push_v1_run_prompt")
                    .withUsername("qa")
                    .withPassword("qa");

    private static DatabaseClient database;
    private static ObjectMapper mapper;
    private static PostgresPushProfileRunPromptRepository repository;

    @BeforeAll
    static void prepareDatabase() {
        POSTGRES.start();
        ConnectionFactory connectionFactory = ConnectionFactories.get(
                "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                        + POSTGRES.getPassword() + "@" + POSTGRES.getHost()
                        + ":" + POSTGRES.getMappedPort(5432) + "/"
                        + POSTGRES.getDatabaseName()
        );
        database = DatabaseClient.create(connectionFactory);
        mapper = new ObjectMapper().findAndRegisterModules();
        database.sql("""
                        CREATE TABLE push_evaluation_runs (
                            id UUID PRIMARY KEY,
                            project_id UUID NOT NULL,
                            config_fingerprint CHAR(64) NOT NULL,
                            started_at TIMESTAMPTZ NOT NULL,
                            input_snapshot_json JSONB NOT NULL,
                            evaluator_test_run_id UUID
                        )
                        """).fetch().rowsUpdated().block();
        database.sql("""
            CREATE TABLE push_evaluator_test_runs(id UUID PRIMARY KEY,project_id UUID NOT NULL,
                execution_material JSONB,dependency_snapshot JSONB,request_fingerprint CHAR(64))
            """).fetch().rowsUpdated().block();
        repository = new PostgresPushProfileRunPromptRepository(
                database,
                mapper
        );
    }

    @BeforeEach
    void reset() throws Exception {
        database.sql("TRUNCATE push_evaluation_runs")
                .fetch()
                .rowsUpdated()
                .block();
        database.sql("""
                        INSERT INTO push_evaluation_runs (
                            id, project_id, config_fingerprint, started_at,
                            input_snapshot_json
                        ) VALUES (
                            :id, :projectId, :fingerprint, :startedAt,
                            :snapshot
                        )
                        """)
                .bind("id", RUN_ID)
                .bind("projectId", PROJECT_ID)
                .bind("fingerprint", CONFIG_FINGERPRINT)
                .bind("startedAt", NOW)
                .bind("snapshot", Json.of(mapper.writeValueAsString(
                        java.util.Map.of("profileRuntime", runtime())
                )))
                .fetch()
                .rowsUpdated()
                .block();
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void resolvesV1PromptLineageWithoutAnyLegacyProfileTable() {
        var source = repository.findSource(
                PROJECT_ID,
                RUN_ID,
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                CONFIG_FINGERPRINT
        ).block();
        assertThat(source).isNotNull();
        var selection = source.publication();

        assertThat(selection).isNotNull();
        assertThat(selection.bindings().getFirst().taskType()).isEqualTo(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        );
        assertThat(selection.hasRuntimeConfiguration()).isTrue();
    }

    private static ProfileRuntimeSnapshot runtime() {
        PublishedProfile source = new PublishedProfile(
                PROFILE_ID,
                PROJECT_ID,
                UUID.fromString("10000000-0000-0000-0000-000000000014"),
                1,
                "PUBLISHED",
                "push-evaluation-profile-v1",
                "b".repeat(64),
                "ADVISORY",
                true,
                null
        );
        var publication = new PushEvaluatorProfilePublicationCompiler()
                .compileBindings(
                        PROJECT_ID,
                        PROFILE_ID,
                        1,
                        List.of(new PushEvaluatorProfileContracts.EvaluatorBinding(
                                "TOV_TITLE_LENGTH",
                                "TONE_OF_VOICE",
                                com.svedentsov.qa.pushquality.domain
                                        .PushSemanticRubricContracts.SemanticTaskType
                                        .CONFIGURABLE_EVALUATOR_EXECUTE,
                                UUID.fromString(
                                        "10000000-0000-0000-0000-000000000001"
                                ),
                                1,
                                "a".repeat(64)
                        )),
                        PushEvaluatorProfileContracts
                                .RuntimeConfiguration.from(source),
                        NOW
                );
        return new ProfileRuntimeSnapshot(
                "push-profile-run-lineage-v1",
                PROFILE_ID,
                source.profileFamilyId(),
                1,
                source.profileSchemaVersion(),
                source.configFingerprint(),
                source.requestedAiMode(),
                "ADVISORY",
                NOW,
                null,
                publication,
                java.util.Map.of()
        );
    }
}
