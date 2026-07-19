package com.svedentsov.qa.rag.domain.retrieval;

import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class DocumentFtsExplicitKnowledgeAclPostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    @Test
    void canonicalPredicateReturnsGlobalAndOwnedLinkedButNeverForeignOrGonePages() throws SQLException {
        try (Connection connection = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()
        )) {
            createSchema(connection);
            UUID globalPage = UUID.randomUUID();
            UUID ownedPage = UUID.randomUUID();
            UUID foreignPage = UUID.randomUUID();
            UUID gonePage = UUID.randomUUID();
            UUID inconsistentPage = UUID.randomUUID();
            UUID ownedFile = UUID.randomUUID();
            UUID foreignFile = UUID.randomUUID();
            UUID inconsistentFile = UUID.randomUUID();

            insertFile(connection, ownedFile, "owner-a");
            insertFile(connection, foreignFile, "owner-b");
            insertFile(connection, inconsistentFile, "owner-a");
            insertPage(connection, globalPage, null, null);
            insertPage(connection, ownedPage, ownedFile, "owner-a");
            insertPage(connection, foreignPage, foreignFile, "owner-b");
            insertPage(connection, gonePage, null, "owner-a");
            insertPage(connection, inconsistentPage, inconsistentFile, null);
            for (UUID pageId : List.of(
                    globalPage, ownedPage, foreignPage, gonePage, inconsistentPage
            )) {
                insertVectorDocument(connection, pageId);
            }

            List<String> params = List.of(
                    globalPage, ownedPage, foreignPage, gonePage, inconsistentPage
            ).stream().map(id -> "'" + id + "'").toList();
            String ownerPredicate = DocumentFtsAccessFilter
                    .sqlForExplicitKnowledgePages(params, "owner-a")
                    .replace(":explicitSourceOwner", "'owner-a'");
            assertThat(selectedDocumentIds(connection, ownerPredicate))
                    .containsExactlyInAnyOrder("kb::" + globalPage, "kb::" + ownedPage)
                    .doesNotContain(
                            "kb::" + foreignPage,
                            "kb::" + gonePage,
                            "kb::" + inconsistentPage
                    );

            String anonymousPredicate = DocumentFtsAccessFilter
                    .sqlForExplicitKnowledgePages(params, null);
            assertThat(selectedDocumentIds(connection, anonymousPredicate))
                    .containsExactly("kb::" + globalPage);
        }
    }

    private void createSchema(Connection connection) throws SQLException {
        execute(connection, "DROP TABLE IF EXISTS vector_store");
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
                    source_file_id UUID REFERENCES file_metadata(id),
                    source_owner_id VARCHAR(255)
                )
                """);
        execute(connection, """
                CREATE TABLE vector_store (
                    id UUID PRIMARY KEY,
                    metadata JSONB NOT NULL
                )
                """);
    }

    private void insertFile(Connection connection, UUID fileId, String owner) throws SQLException {
        execute(connection, "INSERT INTO file_metadata(id, user_name) VALUES ('%s', '%s')"
                .formatted(fileId, owner));
    }

    private void insertPage(
            Connection connection,
            UUID pageId,
            UUID fileId,
            String sourceOwner
    ) throws SQLException {
        String fileValue = fileId == null ? "NULL" : "'" + fileId + "'";
        String ownerValue = sourceOwner == null ? "NULL" : "'" + sourceOwner + "'";
        execute(connection, """
                INSERT INTO knowledge_pages(id, source_file_id, source_owner_id)
                VALUES ('%s', %s, %s)
                """.formatted(pageId, fileValue, ownerValue));
    }

    private void insertVectorDocument(Connection connection, UUID pageId) throws SQLException {
        execute(connection, """
                INSERT INTO vector_store(id, metadata)
                VALUES (gen_random_uuid(), jsonb_build_object('documentId', 'kb::%s'))
                """.formatted(pageId));
    }

    private List<String> selectedDocumentIds(Connection connection, String predicate) throws SQLException {
        List<String> ids = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT metadata ->> 'documentId'
                       FROM vector_store
                      WHERE %s
                      ORDER BY metadata ->> 'documentId'
                     """.formatted(predicate))) {
            while (result.next()) {
                ids.add(result.getString(1));
            }
        }
        return ids;
    }

    private void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
