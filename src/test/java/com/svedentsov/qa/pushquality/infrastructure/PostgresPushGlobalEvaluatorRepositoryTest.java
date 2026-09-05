package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort
        .ActivateGlobalEvaluatorDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort
        .ArchiveGlobalEvaluatorDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort
        .AppendGlobalEvaluatorVersionCommand;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort
        .CreateGlobalEvaluatorDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort
        .DeleteGlobalEvaluatorDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort
        .MoveGlobalEvaluatorLabelCommand;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort
        .UpdateGlobalEvaluatorDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts
        .LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
        .MissingContextOutcome;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .GlobalEvaluatorVersionLabel;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts
        .MissingContextDecisions;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts
        .RendererConfiguration;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts
        .GlobalEvaluatorContent;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.io.InputStream;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain
        .PushGlobalEvaluatorContracts.CONTENT_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushGlobalEvaluatorContracts.RENDERER_CONFIGURATION_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushGlobalEvaluatorContracts.NUMERIC_CONTENT_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushGlobalEvaluatorContracts.NUMERIC_RENDERER_CONFIGURATION_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("push-quality-postgres")
class PostgresPushGlobalEvaluatorRepositoryTest {

    private static final String CODE = "QUALITY_ADMIN_TEMPLATE";
    private static final Instant NOW =
            Instant.parse("2026-08-10T12:00:00Z");
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("push_evaluator_templates")
                    .withUsername("qa")
                    .withPassword("qa");

    private static PostgresPushGlobalEvaluatorRepository repository;

    @BeforeAll
    static void prepareDatabase() throws Exception {
        POSTGRES.start();
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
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
            statement.execute("""
                    CREATE TABLE push_evaluator_prompt_versions (
                        id UUID PRIMARY KEY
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
            apply(
                    connection,
                    "V596__Create_numeric_evaluator_template_successors.sql"
            );
            apply(
                    connection,
                    "V725__Allow_empty_global_evaluator_draft_deletion.sql"
            );
            apply(
                    connection,
                    "V766__Allow_global_evaluator_metadata_editing.sql"
            );
            apply(
                    connection,
                    "V918__Allow_global_evaluator_archive.sql"
            );
            // This focused repository fixture intentionally stops at V596,
            // while the current runtime contract no longer contains the
            // launch selectors removed by V657. Normalize only the fixture's
            // runtime inputs so it exercises the current deserializer without
            // reintroducing backward-compatible enum values in production.
            statement.execute("""
                    ALTER TABLE push_evaluator_template_versions
                        DISABLE TRIGGER
                        trg_push_evaluator_template_versions_append_only
                    """);
            statement.execute("""
                    UPDATE push_evaluator_template_versions version
                       SET runtime_configuration_json = jsonb_set(
                           version.runtime_configuration_json,
                           '{inputs}',
                           COALESCE(
                               (
                                   SELECT jsonb_agg(
                                              input.value
                                              ORDER BY input.ordinality
                                          )
                                     FROM jsonb_array_elements(
                                         COALESCE(
                                             version.runtime_configuration_json
                                                 -> 'inputs',
                                             '[]'::jsonb
                                         )
                                     ) WITH ORDINALITY
                                         AS input(value, ordinality)
                                    WHERE input.value ->> 'source' IN (
                                        'TITLE', 'DESCRIPTION',
                                        'INSIGHT_TITLE',
                                        'INSIGHT_DESCRIPTION',
                                        'PROJECT_REFERENCE'
                                    )
                               ),
                               '[]'::jsonb
                           ),
                           true
                       )
                    """);
            statement.execute("""
                    ALTER TABLE push_evaluator_template_versions
                        ENABLE TRIGGER
                        trg_push_evaluator_template_versions_append_only
                    """);
        }
        ConnectionFactory connectionFactory = ConnectionFactories.get(
                "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                        + POSTGRES.getPassword() + "@"
                        + POSTGRES.getHost() + ":"
                        + POSTGRES.getMappedPort(5432) + "/"
                        + POSTGRES.getDatabaseName()
        );
        repository = new PostgresPushGlobalEvaluatorRepository(
                DatabaseClient.create(connectionFactory),
                new ObjectMapper().findAndRegisterModules(),
                new R2dbcTransactionManager(connectionFactory)
        );
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void remainsProxyCompatibleForTransactionalSpringRepository() {
        assertThat(Modifier.isFinal(
                PostgresPushGlobalEvaluatorRepository.class.getModifiers()
        )).isFalse();
    }

    @Test
    void grantsRuntimeDeleteOnlyForEvaluatorDefinitions() throws Exception {
        assertThat(queryInt("""
                SELECT count(*)
                  FROM information_schema.role_table_grants
                 WHERE table_schema = 'public'
                   AND table_name = 'push_evaluator_template_definitions'
                   AND grantee = 'qa_runtime'
                   AND privilege_type = 'DELETE'
                """)).isOne();
        assertThat(queryInt("""
                SELECT count(*)
                  FROM information_schema.role_table_grants
                 WHERE table_schema = 'public'
                   AND table_name = 'push_evaluator_template_versions'
                   AND grantee = 'qa_runtime'
                   AND privilege_type = 'DELETE'
                """)).isZero();
    }

    @Test
    void archivesAnActiveDefinitionWithoutChangingImmutableVersions()
            throws Exception {
        String code = "TOV_ALCOHOL_REFERENCE";
        var before = repository.findDefinition(code).block();
        assertThat(before).isNotNull();
        assertThat(before.lifecycleState()).isEqualTo(LifecycleState.ACTIVE);
        int historySize = repository.findHistory(code).collectList().block()
                .size();
        try {
            var archived = repository.archive(
                    new ArchiveGlobalEvaluatorDefinitionCommand(
                            code,
                            before.definitionRevision(),
                            "admin",
                            before.updatedAt().plusSeconds(1)
                    )
            ).block();
            assertThat(archived.lifecycleState())
                    .isEqualTo(LifecycleState.ARCHIVED);
            assertThat(archived.definitionRevision())
                    .isEqualTo(before.definitionRevision() + 1);
            assertThat(archived.productionVersionId())
                    .isEqualTo(before.productionVersionId());
            assertThat(repository.findHistory(code).collectList().block())
                    .hasSize(historySize);
            assertThatThrownBy(() -> repository.archive(
                    new ArchiveGlobalEvaluatorDefinitionCommand(
                            code,
                            before.definitionRevision(),
                            "admin",
                            before.updatedAt().plusSeconds(2)
                    )
            ).block()).isInstanceOf(PushQualityFailure.class)
                    .hasMessage("PUSH_GLOBAL_EVALUATOR_REVISION_CONFLICT");
        } finally {
            try (Connection connection = jdbc();
                 Statement statement = connection.createStatement()) {
                statement.execute("""
                        ALTER TABLE push_evaluator_template_definitions
                            DISABLE TRIGGER
                            trg_push_evaluator_template_definitions_guarded
                        """);
                statement.execute("""
                        UPDATE push_evaluator_template_definitions
                           SET lifecycle_state = 'ACTIVE',
                               definition_revision = definition_revision + 1
                         WHERE evaluator_code = 'TOV_ALCOHOL_REFERENCE'
                           AND lifecycle_state = 'ARCHIVED'
                        """);
                statement.execute("""
                        ALTER TABLE push_evaluator_template_definitions
                            ENABLE TRIGGER
                            trg_push_evaluator_template_definitions_guarded
                        """);
            }
        }
    }

    @Test
    void deletesOnlyAnEmptyRevisionMatchedDraft() {
        String code = "EMPTY_GLOBAL_DRAFT";
        var created = repository.createDefinition(
                new CreateGlobalEvaluatorDefinitionCommand(
                        code,
                        "GENERAL",
                        "Временная проверка",
                        "Пустой черновик для безопасного удаления.",
                        LifecycleState.DRAFT,
                        "admin",
                        NOW,
                        "7".repeat(64),
                        "8".repeat(64)
                )
        ).block();

        assertThat(created).isNotNull();
        var deleted = repository.deleteDefinition(
                new DeleteGlobalEvaluatorDefinitionCommand(code, 1)
        ).block();

        assertThat(deleted).isNotNull();
        assertThat(repository.findDefinition(code).block()).isNull();
        var protectedDefinition = repository.findDefinition(
                "TOV_ALCOHOL_REFERENCE"
        ).block();
        assertThat(protectedDefinition).isNotNull();
        assertThatThrownBy(() -> repository.deleteDefinition(
                new DeleteGlobalEvaluatorDefinitionCommand(
                        "TOV_ALCOHOL_REFERENCE",
                        protectedDefinition.definitionRevision()
                )
        ).block()).isInstanceOf(com.svedentsov.qa.pushquality.application
                .PushQualityFailure.class)
                .hasMessage(
                        "PUSH_GLOBAL_EVALUATOR_DELETE_REQUIRES_EMPTY_DRAFT"
                );
    }

    @Test
    void updatesDefinitionMetadataOnlyForTheExpectedRevision() {
        String code = "EDITABLE_GLOBAL_METADATA";
        var created = repository.createDefinition(
                new CreateGlobalEvaluatorDefinitionCommand(
                        code,
                        "GENERAL",
                        "Исходное название",
                        "Исходное описание.",
                        LifecycleState.DRAFT,
                        "admin",
                        NOW,
                        "c".repeat(64),
                        "d".repeat(64)
                )
        ).block();

        assertThat(created).isNotNull();
        var updated = repository.updateDefinition(
                new UpdateGlobalEvaluatorDefinitionCommand(
                        code,
                        1,
                        "  Новое название  ",
                        "  Новое описание.  ",
                        "admin",
                        NOW.plusSeconds(1)
                )
        ).block();

        assertThat(updated).isNotNull();
        assertThat(updated.label()).isEqualTo("Новое название");
        assertThat(updated.description()).isEqualTo("Новое описание.");
        assertThat(updated.definitionRevision()).isEqualTo(2);
        assertThatThrownBy(() -> repository.updateDefinition(
                new UpdateGlobalEvaluatorDefinitionCommand(
                        code,
                        1,
                        "Устаревшее название",
                        "Устаревшее описание.",
                        "admin",
                        NOW.plusSeconds(2)
                )
        ).block()).isInstanceOf(PushQualityFailure.class)
                .hasMessage("PUSH_GLOBAL_EVALUATOR_REVISION_CONFLICT");

        repository.deleteDefinition(
                new DeleteGlobalEvaluatorDefinitionCommand(code, 2)
        ).block();
    }

    @Test
    void storesImmutableVersionsLabelsAndAtomicActivation() throws Exception {
        var seededTemplates = repository.listDefinitions().collectList()
                .block();
        assertThat(seededTemplates).hasSize(51);
        assertThat(seededTemplates.stream()
                .filter(value -> value.lifecycleState()
                        == LifecycleState.ACTIVE))
                .hasSize(45);
        assertThat(seededTemplates.stream()
                .filter(value -> value.lifecycleState()
                        == LifecycleState.DRAFT))
                .hasSize(6);
        assertThat(seededTemplates).allSatisfy(value -> {
            assertThat(value.currentVersionId()).isNotNull();
            assertThat(value.productionVersionId())
                    .isEqualTo(value.currentVersionId());
            assertThat(value.executionMechanism())
                    .isEqualTo(com.svedentsov.qa.pushquality.domain
                            .PushEvaluatorPromptContracts.ExecutionMechanism
                            .LLM);
        });
        assertThat(queryInt("""
                SELECT count(DISTINCT prompt_digest)
                  FROM push_evaluator_template_versions
                """)).isEqualTo(102);
        assertThat(repository.findProduction("TOV_ALCOHOL_REFERENCE").block())
                .isNotNull()
                .satisfies(value -> {
                    assertThat(value.production()).isTrue();
                    assertThat(value.content().contentVersion())
                            .isEqualTo(NUMERIC_CONTENT_VERSION);
                    assertThat(value.content().numericRubric()).isNotNull();
                    assertThat(value.content().examples())
                            .extracting("kind")
                            .containsExactlyInAnyOrder(
                                    com.svedentsov.qa.pushquality.domain
                                            .PushGlobalEvaluatorContracts
                                            .ExampleKind.GOOD,
                                    com.svedentsov.qa.pushquality.domain
                                            .PushGlobalEvaluatorContracts
                                            .ExampleKind.BAD,
                                    com.svedentsov.qa.pushquality.domain
                                            .PushGlobalEvaluatorContracts
                                            .ExampleKind.BOUNDARY
                            );
                    assertThat(value.runtimeConfiguration()
                            .configurationVersion())
                            .isEqualTo(RuntimeConfiguration.NUMERIC_VERSION);
                    assertThat(value.content().rendererConfiguration())
                            .satisfies(configuration -> {
                                assertThat(configuration
                                        .configurationVersion())
                                        .isEqualTo(
                                                NUMERIC_RENDERER_CONFIGURATION_VERSION
                                        );
                                assertThat(configuration.promptTemplate())
                                        .contains(
                                                "{{evaluatorCode}}",
                                                "{{metricDefinition}}",
                                                "{{anchors}}",
                                                "{{examples}}"
                                        );
                            });
                });
        assertThat(queryInt("""
                SELECT count(*)
                  FROM push_evaluator_template_versions
                 WHERE content_version =
                       'push-evaluator-template-content-v1'
                """)).isEqualTo(51);

        var definition = repository.createDefinition(
                new CreateGlobalEvaluatorDefinitionCommand(
                        CODE,
                        "CONTENT_QUALITY",
                        "Административная проверка",
                        "Шаблон, созданный без пересборки приложения.",
                        LifecycleState.DRAFT,
                        "admin",
                        NOW,
                        "1".repeat(64),
                        "2".repeat(64)
                )
        ).block();

        assertThat(definition).isNotNull();
        assertThat(definition.lifecycleState()).isEqualTo(LifecycleState.DRAFT);
        assertThat(definition.definitionRevision()).isEqualTo(1);
        assertThat(definition.currentVersionId()).isNull();

        UUID versionOneId = id("template-v1");
        var versionOne = repository.appendVersion(new AppendGlobalEvaluatorVersionCommand(
                CODE,
                1,
                null,
                versionOneId,
                content("Первая цель"),
                "Выполни только видимую проверку. Первая цель.",
                "3".repeat(64),
                "4".repeat(64),
                ModelConfiguration.DEFAULT,
                RuntimeConfiguration.DEFAULT_LLM,
                List.of(),
                "admin",
                NOW.plusSeconds(1),
                "5".repeat(64),
                "6".repeat(64)
        )).block();

        assertThat(versionOne).isNotNull();
        assertThat(versionOne.version()).isEqualTo(1);
        assertThat(versionOne.current()).isTrue();
        assertThat(versionOne.production()).isFalse();
        assertThat(versionOne.definition().definitionRevision()).isEqualTo(2);

        var production = repository.moveLabel(new MoveGlobalEvaluatorLabelCommand(
                CODE,
                2,
                GlobalEvaluatorVersionLabel.PRODUCTION,
                versionOneId,
                "admin",
                NOW.plusSeconds(2)
        )).block();
        assertThat(production.productionVersionId()).isEqualTo(versionOneId);
        assertThat(production.definitionRevision()).isEqualTo(3);

        var active = repository.activate(new ActivateGlobalEvaluatorDefinitionCommand(
                CODE,
                3,
                versionOneId,
                "admin",
                NOW.plusSeconds(3)
        )).block();
        assertThat(active.lifecycleState()).isEqualTo(LifecycleState.ACTIVE);
        assertThat(active.definitionRevision()).isEqualTo(4);

        UUID versionTwoId = id("template-v2");
        var versionTwo = repository.appendVersion(new AppendGlobalEvaluatorVersionCommand(
                CODE,
                4,
                versionOneId,
                versionTwoId,
                content("Уточнённая цель"),
                "Выполни только видимую проверку. Уточнённая цель.",
                "7".repeat(64),
                "8".repeat(64),
                ModelConfiguration.DEFAULT,
                RuntimeConfiguration.DEFAULT_LLM,
                List.of(),
                "admin",
                NOW.plusSeconds(4),
                "9".repeat(64),
                "a".repeat(64)
        )).block();

        assertThat(versionTwo.version()).isEqualTo(2);
        assertThat(versionTwo.baseVersionId()).isEqualTo(versionOneId);
        assertThat(versionTwo.current()).isTrue();
        assertThat(versionTwo.production()).isFalse();
        assertThat(repository.findHistory(CODE).collectList().block())
                .extracting("version")
                .containsExactly(2, 1);

        var versionReplay = repository.appendVersion(
                new AppendGlobalEvaluatorVersionCommand(
                        CODE,
                        4,
                        versionOneId,
                        versionTwoId,
                        content("Уточнённая цель"),
                        "Выполни только видимую проверку. Уточнённая цель.",
                        "7".repeat(64),
                        "8".repeat(64),
                        ModelConfiguration.DEFAULT,
                        RuntimeConfiguration.DEFAULT_LLM,
                        List.of(),
                        "admin",
                        NOW.plusSeconds(4),
                        "9".repeat(64),
                        "a".repeat(64)
                )
        ).block();
        assertThat(versionReplay).isEqualTo(versionTwo);

        assertThatThrownBy(() -> execute("""
                UPDATE push_evaluator_template_versions
                   SET compiled_prompt = 'перезаписан'
                 WHERE id = '%s'
                """.formatted(versionOneId)))
                .isInstanceOf(SQLException.class)
                .satisfies(error -> assertThat(
                        ((SQLException) error).getSQLState()
                ).isEqualTo("23514"));
    }

    private static GlobalEvaluatorContent content(String objective) {
        return new GlobalEvaluatorContent(
                CONTENT_VERSION,
                objective,
                List.of("Всегда"),
                List.of("Верни VIOLATION при точном нарушении."),
                List.of("Иначе верни COMPLIANT."),
                List.of(),
                List.of(),
                List.of(),
                Set.of(),
                MissingContextOutcome.NO_CONTEXT_REQUIRED,
                List.of(),
                rendererConfiguration(),
                null,
                null
        );
    }

    private static RendererConfiguration rendererConfiguration() {
        return new RendererConfiguration(
                RENDERER_CONFIGURATION_VERSION,
                "{{evaluatorCode}}\n{{objective}}\n{{applicability}}\n"
                        + "{{violationCriteria}}\n{{compliantCriteria}}\n"
                        + "{{exclusions}}\n{{exceptions}}\n"
                        + "{{requiredContext}}\n{{missingContextDecision}}\n"
                        + "{{examples}}",
                "[{{item}}]",
                "<empty>",
                "{{kind}}|{{title}}|{{description}}|{{context}}|"
                        + "{{expectedOutcome}}|{{reasonCodes}}|{{evidence}}",
                "{{key}}={{value}}",
                "{{field}}={{exactExcerpt}}",
                new MissingContextDecisions(
                        "NO_CONTEXT_REQUIRED",
                        "NOT_APPLICABLE",
                        "REVIEW",
                        "REVIEW_FACT_CHECK",
                        "DEFERRED"
                )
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
                throw new IllegalStateException("Missing migration " + resource);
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

    private static int queryInt(String sql) throws SQLException {
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement();
             var result = statement.executeQuery(sql)) {
            result.next();
            return result.getInt(1);
        }
    }
}
