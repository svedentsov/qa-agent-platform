package com.svedentsov.qa.knowledge.service;

import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
class KnowledgePageOwnerMigrationPostgresSmokeTest {

    private static final String MIGRATION =
            "/db/migration/V324__Protect_file_backed_knowledge_page_ownership.sql";

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    @Test
    void deletingSourceFileCannotDowngradePrivatePageToGlobal() throws SQLException {
        try (Connection connection = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()
        )) {
            createPrerequisites(connection);
            UUID sourceFileId = UUID.randomUUID();
            UUID pageId = UUID.randomUUID();
            execute(connection, "INSERT INTO file_metadata(id, user_name) VALUES ('%s', 'owner-a')"
                    .formatted(sourceFileId));
            execute(connection, "INSERT INTO knowledge_pages(id, source_file_id) VALUES ('%s', '%s')"
                    .formatted(pageId, sourceFileId));

            applyMigration(connection);
            applyMigration(connection);
            assertThat(owner(connection, pageId)).isEqualTo("owner-a");

            UUID standalonePageId = UUID.randomUUID();
            execute(connection, """
                    INSERT INTO knowledge_pages(id, source_owner_id)
                    VALUES ('%s', 'spoofed-owner')
                    """.formatted(standalonePageId));
            assertThat(owner(connection, standalonePageId)).isNull();

            execute(connection, "DELETE FROM file_metadata WHERE id = '%s'".formatted(sourceFileId));
            assertThat(sourceFileId(connection, pageId)).isNull();
            assertThat(owner(connection, pageId)).isEqualTo("owner-a");

            execute(connection, "UPDATE knowledge_pages SET source_owner_id = NULL WHERE id = '%s'"
                    .formatted(pageId));
            assertThat(owner(connection, pageId)).isEqualTo("owner-a");

            UUID foreignFileId = UUID.randomUUID();
            execute(connection, "INSERT INTO file_metadata(id, user_name) VALUES ('%s', 'owner-b')"
                    .formatted(foreignFileId));
            assertThatThrownBy(() -> execute(connection, """
                    UPDATE knowledge_pages
                       SET source_file_id = '%s'
                     WHERE id = '%s'
                    """.formatted(foreignFileId, pageId)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("ownership cannot be transferred");
        }
    }

    private void createPrerequisites(Connection connection) throws SQLException {
        execute(connection, "DROP TABLE IF EXISTS knowledge_pages");
        execute(connection, "DROP TABLE IF EXISTS file_metadata");
        execute(connection, """
                CREATE TABLE file_metadata (
                    id UUID PRIMARY KEY,
                    user_name VARCHAR(255) NOT NULL
                )
                """);
        execute(connection, """
                CREATE TABLE knowledge_pages (
                    id UUID PRIMARY KEY,
                    source_file_id UUID REFERENCES file_metadata(id) ON DELETE SET NULL
                )
                """);
    }

    private String owner(Connection connection, UUID pageId) throws SQLException {
        return nullableString(connection, "source_owner_id", pageId);
    }

    private UUID sourceFileId(Connection connection, UUID pageId) throws SQLException {
        String value = nullableString(connection, "source_file_id", pageId);
        return value == null ? null : UUID.fromString(value);
    }

    private String nullableString(Connection connection, String column, UUID pageId) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT " + column + " FROM knowledge_pages WHERE id = '" + pageId + "'"
             )) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private void applyMigration(Connection connection) throws SQLException {
        for (String statement : splitStatements(resource())) {
            execute(connection, statement);
        }
    }

    private void execute(Connection connection, String statementText) throws SQLException {
        String sql = statementText == null ? "" : statementText.trim();
        if (sql.isBlank()) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private List<String> splitStatements(String sql) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean dollarQuoted = false;
        boolean singleQuoted = false;
        for (int index = 0; index < sql.length(); index++) {
            if (!singleQuoted && index + 1 < sql.length()
                    && sql.charAt(index) == '$' && sql.charAt(index + 1) == '$') {
                dollarQuoted = !dollarQuoted;
                current.append("$$");
                index++;
                continue;
            }
            char currentChar = sql.charAt(index);
            if (!dollarQuoted && currentChar == '\'') {
                current.append(currentChar);
                if (singleQuoted && index + 1 < sql.length() && sql.charAt(index + 1) == '\'') {
                    current.append('\'');
                    index++;
                    continue;
                }
                singleQuoted = !singleQuoted;
                continue;
            }
            if (currentChar == ';' && !dollarQuoted && !singleQuoted) {
                statements.add(current.toString());
                current.setLength(0);
                continue;
            }
            current.append(currentChar);
        }
        if (!current.isEmpty()) {
            statements.add(current.toString());
        }
        return statements;
    }

    private String resource() {
        try (InputStream stream = getClass().getResourceAsStream(MIGRATION)) {
            assertThat(stream).as("migration resource %s", MIGRATION).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Could not read " + MIGRATION, error);
        }
    }
}
