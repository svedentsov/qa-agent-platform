package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Checks the activation migration against isolated PostgreSQL rows. */
@Tag("push-quality-postgres")
@Testcontainers
class PushProfileActivationMigrationPostgresTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>("postgres:16-alpine");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void upgradesOnlyMutableDraftsAndPreservesConfiguration() throws Exception {
        try (Connection connection = connection()) {
            createTemporaryDraftTable(connection);
            UUID draftId = UUID.randomUUID();
            UUID publishedId = UUID.randomUUID();
            JsonNode form = historicalForm(true);
            insert(connection, draftId, "DRAFT", form);
            insert(connection, publishedId, "PUBLISHED", form);

            applyMigration(connection);

            try (PreparedStatement query = connection.prepareStatement("""
                SELECT status, form_json::text AS form, revision,
                       validation_state, config_fingerprint
                  FROM push_evaluation_profile_drafts WHERE id = ?
                """)) {
                query.setObject(1, draftId);
                try (ResultSet row = query.executeQuery()) {
                    assertThat(row.next()).isTrue();
                    JsonNode upgraded = MAPPER.readTree(row.getString("form"));
                    assertThat(upgraded.path("schemaVersion").asText())
                        .isEqualTo("push-evaluation-profile-v2");
                    assertThat(upgraded.path("evaluatorBindings").get(0)
                        .path("enabled").asBoolean()).isTrue();
                    JsonNode formula = upgraded.path("scoreFormula");
                    assertThat(formula.path("schemaVersion").asText())
                        .isEqualTo("push-profile-score-formula-v3");
                    assertThat(formula.path("groups").get(0)
                        .path("enabled").asBoolean()).isTrue();
                    assertThat(formula.path("evaluatorWeights").get(0)
                        .path("enabled").asBoolean()).isTrue();
                    assertThat(formula.path("groups").get(0)
                        .path("weight").asInt()).isEqualTo(63);
                    assertThat(row.getLong("revision")).isEqualTo(4);
                    assertThat(row.getString("validation_state"))
                        .isEqualTo("DIRTY");
                    assertThat(row.getString("config_fingerprint")).isNull();
                }
                query.setObject(1, publishedId);
                try (ResultSet row = query.executeQuery()) {
                    assertThat(row.next()).isTrue();
                    assertThat(MAPPER.readTree(row.getString("form")))
                        .isEqualTo(form);
                    assertThat(row.getLong("revision")).isEqualTo(3);
                    assertThat(row.getString("validation_state"))
                        .isEqualTo("VALID");
                    assertThat(row.getString("config_fingerprint"))
                        .isEqualTo("a".repeat(64));
                }
            }
        }
    }

    @Test
    void malformedDraftFailsBeforeAnyRowIsUpdated() throws Exception {
        try (Connection connection = connection()) {
            createTemporaryDraftTable(connection);
            UUID goodId = UUID.randomUUID();
            UUID malformedId = UUID.randomUUID();
            insert(connection, goodId, "DRAFT", historicalForm(true));
            insert(connection, malformedId, "DRAFT", historicalForm(false));

            assertThatThrownBy(() -> applyMigration(connection))
                .isInstanceOf(SQLException.class)
                .satisfies(error -> assertThat(((SQLException) error)
                    .getSQLState()).isEqualTo("23514"));
            try (Statement statement = connection.createStatement();
                 ResultSet rows = statement.executeQuery("""
                     SELECT count(*) FROM push_evaluation_profile_drafts
                      WHERE form_json ->> 'schemaVersion'
                          = 'push-evaluation-profile-v1'
                     """)) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getLong(1)).isEqualTo(2);
            }
        }
    }

    private static JsonNode historicalForm(boolean valid) {
        ObjectNode form = MAPPER.createObjectNode();
        form.put("schemaVersion", "push-evaluation-profile-v1");
        form.putArray("evaluatorBindings").addObject()
            .put("evaluatorCode", "CHECK_A");
        ObjectNode formula = form.putObject("scoreFormula");
        formula.put("schemaVersion", "push-profile-score-formula-v2");
        ObjectNode group = formula.putArray("groups").addObject();
        group.put("groupId", "GROUP_A");
        group.put("weight", 63);
        if (!valid) {
            group.put("enabled", true);
        }
        formula.putArray("evaluatorWeights").addObject()
            .put("evaluatorCode", "CHECK_A");
        return form;
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(
            POSTGRES.getJdbcUrl(),
            POSTGRES.getUsername(),
            POSTGRES.getPassword()
        );
    }

    private static void createTemporaryDraftTable(Connection connection)
        throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("""
                CREATE TEMP TABLE push_evaluation_profile_drafts (
                    id uuid PRIMARY KEY,
                    status text NOT NULL,
                    form_json jsonb NOT NULL,
                    revision bigint NOT NULL,
                    validation_state text NOT NULL,
                    validation_issues_json jsonb NOT NULL,
                    config_fingerprint text,
                    updated_by text NOT NULL,
                    updated_at timestamptz NOT NULL
                )
                """);
        }
    }

    private static void insert(
        Connection connection,
        UUID id,
        String status,
        JsonNode form
    ) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement("""
            INSERT INTO push_evaluation_profile_drafts (
                id, status, form_json, revision, validation_state,
                validation_issues_json, config_fingerprint,
                updated_by, updated_at
            ) VALUES (?, ?, ?::jsonb, 3, 'VALID', '[]'::jsonb,
                      repeat('a', 64), 'original', CURRENT_TIMESTAMP)
            """)) {
            insert.setObject(1, id);
            insert.setString(2, status);
            insert.setString(3, form.toString());
            insert.executeUpdate();
        }
    }

    private static void applyMigration(Connection connection)
        throws Exception {
        try (InputStream source = PushProfileActivationMigrationPostgresTest
            .class.getClassLoader().getResourceAsStream(
                "db/migration/V912__Persist_profile_group_and_evaluator_activation.sql"
            )) {
            assertThat(source).isNotNull();
            String sql = new String(source.readAllBytes(), StandardCharsets.UTF_8);
            try (Statement statement = connection.createStatement()) {
                statement.execute(sql);
            }
        }
    }
}
