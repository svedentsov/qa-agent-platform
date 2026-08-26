package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PushExplicitReferenceMarkersV762CleanInstallPostgresTest {

    private static final String PGVECTOR_IMAGE =
        "pgvector/pgvector:pg16@sha256:"
            + "1d533553fefe4f12e5d80c7b80622ba0c382abb5758856f"
            + "52983d8789179f0fb";
    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>(DockerImageName.parse(PGVECTOR_IMAGE)
            .asCompatibleSubstituteFor("postgres"))
            .withDatabaseName("push_quality_v762_clean")
            .withUsername("qa")
            .withPassword("qa");
    private static final PostgreSQLContainer<?> DRIFT_POSTGRES =
        new PostgreSQLContainer<>(DockerImageName.parse(PGVECTOR_IMAGE)
            .asCompatibleSubstituteFor("postgres"))
            .withDatabaseName("push_quality_v762_drift")
            .withUsername("qa")
            .withPassword("qa");
    private static final ObjectMapper MAPPER =
        new ObjectMapper().findAndRegisterModules();

    private static Map<String, HeadSnapshot> targetHeadsBefore;
    private static Map<UUID, JsonNode> immutableVersionsBefore;
    private static Map<String, JsonNode> nonTargetDefinitionsBefore;
    private static long versionCountBefore;
    private static long definitionCountBefore;

    @BeforeAll
    static void migrateCleanHistoricalCatalog() throws Exception {
        POSTGRES.start();
        migrateCleanHistoricalCatalog(POSTGRES);

        assertThat(activeDefinitionCount()).isEqualTo(72);
        targetHeadsBefore = targetHeads();
        assertThat(targetHeadsBefore).hasSize(27);
        assertThat(targetHeadsBefore.values())
            .allSatisfy(head -> assertThat(head.requiredReferenceTypes())
                .isNotEmpty());
        assertCatalogOnly();

        immutableVersionsBefore = versionRows();
        versionCountBefore = immutableVersionsBefore.size();
        definitionCountBefore = scalar("""
            SELECT count(*)
              FROM push_evaluator_template_definitions
            """);
        nonTargetDefinitionsBefore = definitionRowsExcluding(
            targetHeadsBefore.keySet()
        );

        migrateTo("762");
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
        if (DRIFT_POSTGRES.isRunning()) {
            DRIFT_POSTGRES.stop();
        }
    }

    @Test
    void cleanInstallPublishesAllDynamicTargetsAndKeepsCatalogOnly()
        throws Exception {
        assertThat(activeDefinitionCount()).isEqualTo(72);
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_template_versions
             WHERE created_by = 'explicit-reference-markers-v762'
            """)).isEqualTo(27);
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_template_versions
            """)).isEqualTo(versionCountBefore + 27);
        assertCatalogOnly();
    }

    @Test
    void cleanInstallCreatesExactImmutableSuccessorsWithEveryMarker()
        throws Exception {
        Map<String, SuccessorSnapshot> successors = successorHeads();
        assertThat(successors).hasSameSizeAs(targetHeadsBefore);
        assertThat(successors.keySet())
            .containsExactlyInAnyOrderElementsOf(targetHeadsBefore.keySet());

        targetHeadsBefore.forEach((code, base) -> {
            SuccessorSnapshot successor = successors.get(code);
            assertThat(successor).as(code).isNotNull();
            assertThat(successor.versionId()).as(code)
                .isNotEqualTo(base.versionId());
            assertThat(successor.baseVersionId()).as(code)
                .isEqualTo(base.versionId());
            assertThat(successor.versionNumber()).as(code)
                .isEqualTo(base.versionNumber() + 1);
            assertThat(successor.currentVersionId()).as(code)
                .isEqualTo(successor.versionId());
            assertThat(successor.productionVersionId()).as(code)
                .isEqualTo(successor.versionId());
            assertThat(successor.definitionRevision()).as(code)
                .isEqualTo(base.definitionRevision() + 1);
            assertThat(successor.createdBy()).as(code)
                .isEqualTo("explicit-reference-markers-v762");

            assertThat(successor.modelConfiguration()).as(code)
                .isEqualTo(base.modelConfiguration());
            assertThat(successor.runtimeConfiguration()).as(code)
                .isEqualTo(base.runtimeConfiguration());
            assertThat(withoutRenderer(successor.content())).as(code)
                .isEqualTo(withoutRenderer(base.content()));
            assertThat(successor.content().path("rendererConfiguration")
                .path("promptTemplate").asText()).as(code)
                .isEqualTo("{{additionalInstructions}}");
            assertThat(successor.content().path("rendererConfiguration")
                .path("additionalInstructions").asText()).as(code)
                .isEqualTo(successor.compiledPrompt());
            assertThat(successor.compiledPrompt()).as(code)
                .startsWith(base.compiledPrompt()
                    + "\n\n## Справочные данные\n\n");
            for (String referenceType : base.requiredReferenceTypes()) {
                assertThat(successor.compiledPrompt()).as(
                    code + ":" + referenceType
                ).contains("{{reference:" + referenceType + "}}");
            }
        });

        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_template_definitions definition
              JOIN push_evaluator_template_versions version
                ON version.id = definition.current_version_id
               AND version.id = definition.production_version_id
              CROSS JOIN LATERAL jsonb_array_elements_text(
                  coalesce(
                      version.content_json -> 'requiredReferenceTypes',
                      '[]'::jsonb
                  )
              ) reference_type
             WHERE definition.lifecycle_state = 'ACTIVE'
               AND position(
                   '{{reference:' || reference_type || '}}'
                   IN version.compiled_prompt
               ) = 0
            """)).isZero();
    }

    @Test
    void cleanInstallDoesNotMutateHistoryOrNonTargetDefinitions()
        throws Exception {
        Map<UUID, JsonNode> versionsAfter = versionRowsByIds(
            immutableVersionsBefore.keySet()
        );
        assertThat(versionsAfter).isEqualTo(immutableVersionsBefore);
        assertThat(definitionRowsExcluding(targetHeadsBefore.keySet()))
            .isEqualTo(nonTargetDefinitionsBefore);
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_template_definitions
            """)).isEqualTo(definitionCountBefore);
    }

    @Test
    void cleanInstallRejectsCurrentProductionDriftAtomically()
        throws Exception {
        DRIFT_POSTGRES.start();
        migrateCleanHistoricalCatalog(DRIFT_POSTGRES);
        assertThat(activeDefinitionCount(DRIFT_POSTGRES)).isEqualTo(72);
        assertThat(dynamicTargetCount(DRIFT_POSTGRES)).isEqualTo(27);
        assertThat(profileAuthorityCount(DRIFT_POSTGRES)).isZero();

        DriftHead drift = selectDriftCandidate(DRIFT_POSTGRES);
        assertThat(drift.productionVersionId())
            .isEqualTo(drift.currentVersionId());
        assertThat(drift.baseVersionId()).isNotNull();
        try (Connection connection = connection(DRIFT_POSTGRES);
             Statement statement = connection.createStatement()) {
            statement.execute("""
                ALTER TABLE push_evaluator_template_definitions
                    DISABLE TRIGGER
                    trg_push_evaluator_template_definitions_guarded
                """);
            statement.executeUpdate("""
                UPDATE push_evaluator_template_definitions
                   SET production_version_id = '%s'
                 WHERE evaluator_code = '%s'
                """.formatted(
                drift.baseVersionId(),
                drift.evaluatorCode().replace("'", "''")
            ));
            statement.execute("""
                ALTER TABLE push_evaluator_template_definitions
                    ENABLE TRIGGER
                    trg_push_evaluator_template_definitions_guarded
                """);
        }

        Map<UUID, JsonNode> versionsBefore = versionRows(DRIFT_POSTGRES);
        Map<String, JsonNode> definitionsBefore = definitionRows(
            DRIFT_POSTGRES
        );
        long authorityBefore = profileAuthorityCount(DRIFT_POSTGRES);

        org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> migrateTo(DRIFT_POSTGRES, "762")
        ).satisfies(error -> assertThat(sqlState(error)).isEqualTo("23514"));

        assertThat(versionRows(DRIFT_POSTGRES)).isEqualTo(versionsBefore);
        assertThat(definitionRows(DRIFT_POSTGRES))
            .isEqualTo(definitionsBefore);
        assertThat(profileAuthorityCount(DRIFT_POSTGRES))
            .isEqualTo(authorityBefore);
        assertThat(scalar(DRIFT_POSTGRES, """
            SELECT count(*)
              FROM push_evaluator_template_versions
             WHERE created_by = 'explicit-reference-markers-v762'
            """)).isZero();
        assertThat(scalar(DRIFT_POSTGRES, """
            SELECT count(*)
              FROM flyway_schema_history
             WHERE version = '762'
               AND success
            """)).isZero();
    }

    private static long activeDefinitionCount() throws SQLException {
        return activeDefinitionCount(POSTGRES);
    }

    private static long activeDefinitionCount(
        PostgreSQLContainer<?> postgres
    ) throws SQLException {
        return scalar(postgres, """
            SELECT count(*)
              FROM push_evaluator_template_definitions
             WHERE lifecycle_state = 'ACTIVE'
            """);
    }

    private static void assertCatalogOnly() throws SQLException {
        assertThat(profileAuthorityCount(POSTGRES)).isZero();
    }

    private static long profileAuthorityCount(
        PostgreSQLContainer<?> postgres
    ) throws SQLException {
        return scalar(postgres, """
            SELECT (SELECT count(*) FROM push_evaluation_profiles)
                 + (SELECT count(*)
                      FROM push_evaluator_profile_publications)
                 + (SELECT count(*)
                      FROM push_profile_publication_snapshots)
                 + (SELECT count(*)
                      FROM push_evaluation_profile_defaults)
                 + (SELECT count(*)
                      FROM push_evaluator_profile_default_events)
            """);
    }

    private static long dynamicTargetCount(
        PostgreSQLContainer<?> postgres
    ) throws SQLException {
        return scalar(postgres, """
            SELECT count(*)
              FROM push_evaluator_template_definitions definition
              JOIN push_evaluator_template_versions version
                ON version.id = definition.current_version_id
               AND version.id = definition.production_version_id
             WHERE definition.lifecycle_state = 'ACTIVE'
               AND jsonb_array_length(coalesce(
                   version.content_json -> 'requiredReferenceTypes',
                   '[]'::jsonb
               )) > 0
               AND EXISTS (
                   SELECT 1
                     FROM jsonb_array_elements_text(
                         version.content_json -> 'requiredReferenceTypes'
                     ) reference_type
                    WHERE position(
                        '{{reference:' || reference_type || '}}'
                        IN version.compiled_prompt
                    ) = 0
               )
            """);
    }

    private static Map<String, HeadSnapshot> targetHeads()
        throws Exception {
        Map<String, HeadSnapshot> result = new TreeMap<>();
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                 SELECT definition.evaluator_code,
                        definition.current_version_id,
                        definition.definition_revision,
                        version.version_number,
                        version.compiled_prompt,
                        version.content_json::text,
                        version.model_configuration_json::text,
                        version.runtime_configuration_json::text,
                        version.lint_issues_json::text
                   FROM push_evaluator_template_definitions definition
                   JOIN push_evaluator_template_versions version
                     ON version.id = definition.current_version_id
                    AND version.id = definition.production_version_id
                  WHERE definition.lifecycle_state = 'ACTIVE'
                    AND jsonb_array_length(coalesce(
                        version.content_json -> 'requiredReferenceTypes',
                        '[]'::jsonb
                    )) > 0
                    AND EXISTS (
                        SELECT 1
                          FROM jsonb_array_elements_text(
                              version.content_json ->
                                  'requiredReferenceTypes'
                          ) reference_type
                         WHERE position(
                             '{{reference:' || reference_type || '}}'
                             IN version.compiled_prompt
                         ) = 0
                    )
                  ORDER BY definition.evaluator_code
                 """)) {
            while (rows.next()) {
                JsonNode content = MAPPER.readTree(rows.getString(6));
                result.put(rows.getString(1), new HeadSnapshot(
                    rows.getObject(2, UUID.class),
                    rows.getLong(3),
                    rows.getInt(4),
                    rows.getString(5),
                    content,
                    MAPPER.readTree(rows.getString(7)),
                    MAPPER.readTree(rows.getString(8)),
                    MAPPER.readTree(rows.getString(9)),
                    referenceTypes(content)
                ));
            }
        }
        return Map.copyOf(result);
    }

    private static Map<String, SuccessorSnapshot> successorHeads()
        throws Exception {
        Map<String, SuccessorSnapshot> result = new TreeMap<>();
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                 SELECT definition.evaluator_code,
                        definition.current_version_id,
                        definition.production_version_id,
                        definition.definition_revision,
                        version.id,
                        version.base_version_id,
                        version.version_number,
                        version.compiled_prompt,
                        version.content_json::text,
                        version.model_configuration_json::text,
                        version.runtime_configuration_json::text,
                        version.lint_issues_json::text,
                        version.created_by
                   FROM push_evaluator_template_definitions definition
                   JOIN push_evaluator_template_versions version
                     ON version.id = definition.current_version_id
                    AND version.id = definition.production_version_id
                  WHERE version.created_by =
                        'explicit-reference-markers-v762'
                  ORDER BY definition.evaluator_code
                 """)) {
            while (rows.next()) {
                result.put(rows.getString(1), new SuccessorSnapshot(
                    rows.getObject(2, UUID.class),
                    rows.getObject(3, UUID.class),
                    rows.getLong(4),
                    rows.getObject(5, UUID.class),
                    rows.getObject(6, UUID.class),
                    rows.getInt(7),
                    rows.getString(8),
                    MAPPER.readTree(rows.getString(9)),
                    MAPPER.readTree(rows.getString(10)),
                    MAPPER.readTree(rows.getString(11)),
                    MAPPER.readTree(rows.getString(12)),
                    rows.getString(13)
                ));
            }
        }
        return Map.copyOf(result);
    }

    private static Set<String> referenceTypes(JsonNode content) {
        Set<String> result = new TreeSet<>();
        content.path("requiredReferenceTypes")
            .forEach(value -> result.add(value.asText()));
        return Set.copyOf(result);
    }

    private static JsonNode withoutRenderer(JsonNode content) {
        JsonNode copy = content.deepCopy();
        ((com.fasterxml.jackson.databind.node.ObjectNode) copy)
            .remove("rendererConfiguration");
        return copy;
    }

    private static Map<UUID, JsonNode> versionRows() throws Exception {
        return versionRows(POSTGRES);
    }

    private static Map<UUID, JsonNode> versionRows(
        PostgreSQLContainer<?> postgres
    ) throws Exception {
        Map<UUID, JsonNode> result = new LinkedHashMap<>();
        try (Connection connection = connection(postgres);
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                 SELECT id, to_jsonb(version)::text
                   FROM push_evaluator_template_versions version
                  ORDER BY id
                 """)) {
            while (rows.next()) {
                result.put(
                    rows.getObject(1, UUID.class),
                    MAPPER.readTree(rows.getString(2))
                );
            }
        }
        return Map.copyOf(result);
    }

    private static Map<String, JsonNode> definitionRows(
        PostgreSQLContainer<?> postgres
    ) throws Exception {
        Map<String, JsonNode> result = new TreeMap<>();
        try (Connection connection = connection(postgres);
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                 SELECT evaluator_code, to_jsonb(definition)::text
                   FROM push_evaluator_template_definitions definition
                  ORDER BY evaluator_code
                 """)) {
            while (rows.next()) {
                result.put(
                    rows.getString(1),
                    MAPPER.readTree(rows.getString(2))
                );
            }
        }
        return Map.copyOf(result);
    }

    private static Map<UUID, JsonNode> versionRowsByIds(Set<UUID> ids)
        throws Exception {
        Map<UUID, JsonNode> allRows = versionRows();
        Map<UUID, JsonNode> result = new LinkedHashMap<>();
        for (UUID id : ids) {
            assertThat(allRows).containsKey(id);
            result.put(id, allRows.get(id));
        }
        return Map.copyOf(result);
    }

    private static Map<String, JsonNode> definitionRowsExcluding(
        Set<String> excludedCodes
    ) throws Exception {
        Map<String, JsonNode> result = new TreeMap<>();
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                 SELECT evaluator_code, to_jsonb(definition)::text
                   FROM push_evaluator_template_definitions definition
                  ORDER BY evaluator_code
                 """)) {
            while (rows.next()) {
                String code = rows.getString(1);
                if (!excludedCodes.contains(code)) {
                    result.put(code, MAPPER.readTree(rows.getString(2)));
                }
            }
        }
        return Map.copyOf(result);
    }

    private static long scalar(String sql) throws SQLException {
        return scalar(POSTGRES, sql);
    }

    private static long scalar(
        PostgreSQLContainer<?> postgres,
        String sql
    ) throws SQLException {
        try (Connection connection = connection(postgres);
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static void migrateTo(String target) {
        migrateTo(POSTGRES, target);
    }

    private static void migrateTo(
        PostgreSQLContainer<?> postgres,
        String target
    ) {
        Flyway flyway = Flyway.configure()
            .dataSource(
                postgres.getJdbcUrl(),
                postgres.getUsername(),
                postgres.getPassword()
            )
            .locations("classpath:db/migration")
            .target(target)
            .outOfOrder(true)
            .validateOnMigrate(false)
            .load();
        assertThat(PushQualityMigrationTestSupport.migrateAllPending(flyway))
            .isPositive();
        flyway.validate();
    }

    private static Connection connection() throws SQLException {
        return connection(POSTGRES);
    }

    private static Connection connection(
        PostgreSQLContainer<?> postgres
    ) throws SQLException {
        return postgres.createConnection("");
    }

    private static void migrateCleanHistoricalCatalog(
        PostgreSQLContainer<?> postgres
    ) throws SQLException {
        try (Connection connection = connection(postgres);
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        migrateTo(postgres, "637");
        try (Connection connection = connection(postgres);
             Statement statement = connection.createStatement()) {
            PushQualityMigrationPostgresTest
                .insertExternallyPublishedGlobalEvaluatorBases(statement);
        }
        migrateTo(postgres, "642");
        try (Connection connection = connection(postgres);
             Statement statement = connection.createStatement()) {
            PushQualityMigrationPostgresTest
                .normalizeExternalCatalogPublicationTimes(statement);
            PushQualityMigrationPostgresTest
                .insertExternallyPublishedCurrentVersions(statement);
        }
        migrateTo(postgres, "656");
        try (Connection connection = connection(postgres);
             Statement statement = connection.createStatement()) {
            PushQualityMigrationPostgresTest
                .insertExternallyCompactedUserBenefitVersion(statement);
        }
        migrateTo(postgres, "761");
    }

    private static DriftHead selectDriftCandidate(
        PostgreSQLContainer<?> postgres
    ) throws SQLException {
        try (Connection connection = connection(postgres);
             Statement statement = connection.createStatement();
             ResultSet row = statement.executeQuery("""
                 SELECT definition.evaluator_code,
                        definition.current_version_id,
                        definition.production_version_id,
                        version.base_version_id
                   FROM push_evaluator_template_definitions definition
                   JOIN push_evaluator_template_versions version
                     ON version.id = definition.current_version_id
                    AND version.id = definition.production_version_id
                  WHERE definition.lifecycle_state = 'ACTIVE'
                    AND version.base_version_id IS NOT NULL
                    AND jsonb_array_length(coalesce(
                        version.content_json -> 'requiredReferenceTypes',
                        '[]'::jsonb
                    )) > 0
                    AND EXISTS (
                        SELECT 1
                          FROM jsonb_array_elements_text(
                              version.content_json ->
                                  'requiredReferenceTypes'
                          ) reference_type
                         WHERE position(
                             '{{reference:' || reference_type || '}}'
                             IN version.compiled_prompt
                         ) = 0
                    )
                  ORDER BY definition.evaluator_code
                  LIMIT 1
                 """)) {
            assertThat(row.next()).isTrue();
            return new DriftHead(
                row.getString(1),
                row.getObject(2, UUID.class),
                row.getObject(3, UUID.class),
                row.getObject(4, UUID.class)
            );
        }
    }

    private static String sqlState(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof SQLException sql
                && sql.getSQLState() != null) {
                return sql.getSQLState();
            }
            current = current.getCause();
        }
        return null;
    }

    private record HeadSnapshot(
        UUID versionId,
        long definitionRevision,
        int versionNumber,
        String compiledPrompt,
        JsonNode content,
        JsonNode modelConfiguration,
        JsonNode runtimeConfiguration,
        JsonNode lintIssues,
        Set<String> requiredReferenceTypes
    ) {
    }

    private record SuccessorSnapshot(
        UUID currentVersionId,
        UUID productionVersionId,
        long definitionRevision,
        UUID versionId,
        UUID baseVersionId,
        int versionNumber,
        String compiledPrompt,
        JsonNode content,
        JsonNode modelConfiguration,
        JsonNode runtimeConfiguration,
        JsonNode lintIssues,
        String createdBy
    ) {
    }

    private record DriftHead(
        String evaluatorCode,
        UUID currentVersionId,
        UUID productionVersionId,
        UUID baseVersionId
    ) {
    }
}
