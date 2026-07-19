package com.svedentsov.qa.orchestration.runtime.source.ingestion.upload;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.DatabaseSourceIngestionRepository;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.FileSourceIdentity;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceIngestionOutboxEvent;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceIngestionStage;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill.DatabaseLegacySourceBackfillPersistence;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill.LegacyFileBackfillOutcome;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill.LegacyFileRecord;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill.LegacyKnowledgePageRecord;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill.LegacyRawArtifact;
import io.r2dbc.postgresql.PostgresqlConnectionConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
class FileSourceUploadWriterPostgresIntegrationTest {

    private static final String V321 = "/db/migration/V321__Create_agent_source_registry.sql";
    private static final String V322 = "/db/migration/V322__Create_agent_source_ingestion_outbox.sql";
    private static final String V354 = "/db/migration/V354__Version_source_ingestion_events.sql";
    private static final String V323 = "/db/migration/V323__Create_agent_source_legacy_origin_lineage.sql";
    private static final String V326 = "/db/migration/V326__Create_agent_source_file_upload_receipts.sql";

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    private final ObjectMapper objectMapper = new ObjectMapper();

    private DatabaseFileSourceUploadWriter writer;
    private DatabaseSourceIngestionRepository ingestionRepository;
    private DatabaseLegacySourceBackfillPersistence backfillPersistence;
    private TransactionalOperator transaction;

    @BeforeAll
    static void migrate() throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
            execute(connection, "CREATE TABLE chat_sessions(session_id UUID PRIMARY KEY)");
            execute(connection, """
                    CREATE TABLE file_metadata (
                        id UUID PRIMARY KEY,
                        user_name VARCHAR(255) NOT NULL,
                        file_name VARCHAR(255) NOT NULL,
                        file_path VARCHAR(1024) NOT NULL,
                        mime_type VARCHAR(100) NOT NULL,
                        file_size BIGINT NOT NULL,
                        created_at TIMESTAMPTZ NOT NULL,
                        updated_at TIMESTAMPTZ NOT NULL,
                        project_id UUID,
                        space_id UUID
                    )
                    """);
            execute(connection, """
                    CREATE TABLE knowledge_pages (
                        id UUID PRIMARY KEY,
                        title VARCHAR(255) NOT NULL,
                        content TEXT NOT NULL,
                        source_file_id UUID,
                        created_at TIMESTAMPTZ NOT NULL,
                        updated_at TIMESTAMPTZ NOT NULL
                    )
                    """);
            applyMigration(connection, V321);
            applyMigration(connection, V322);
            applyMigration(connection, V323);
            applyMigration(connection, V326);
            applyMigration(connection, V326);
            applyMigration(connection, V354);
        }
    }

    @BeforeEach
    void setUp() throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    TRUNCATE TABLE
                        agent_source_file_upload_receipts,
                        agent_source_legacy_version_lineage,
                        agent_source_legacy_origins,
                        agent_source_ingestion_outbox,
                        agent_session_artifact_bindings,
                        agent_source_versions,
                        agent_sources,
                        agent_source_backfill_runs,
                        knowledge_pages,
                        file_metadata
                    CASCADE
                    """);
        }

        PostgresqlConnectionFactory connectionFactory = new PostgresqlConnectionFactory(
                PostgresqlConnectionConfiguration.builder()
                        .host(postgres.getHost())
                        .port(postgres.getFirstMappedPort())
                        .database(postgres.getDatabaseName())
                        .username(postgres.getUsername())
                        .password(postgres.getPassword())
                        .build()
        );
        DatabaseClient databaseClient = DatabaseClient.create(connectionFactory);
        ingestionRepository = new DatabaseSourceIngestionRepository(databaseClient);
        writer = new DatabaseFileSourceUploadWriter(databaseClient, ingestionRepository, objectMapper);
        backfillPersistence = new DatabaseLegacySourceBackfillPersistence(databaseClient);
        transaction = TransactionalOperator.create(new R2dbcTransactionManager(connectionFactory));
    }

    @Test
    void liveUploadIsIdempotentVersionedAndPropagatesCanonicalLineageToIndexing() throws Exception {
        UUID fileId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID spaceId = UUID.randomUUID();
        insertLegacyRows(fileId, pageId, "owner-a", projectId, spaceId);
        FileSourceUploadRegistration firstUpload = registration(
                fileId,
                pageId,
                "owner-a",
                projectId,
                spaceId,
                "file:///uploads/immutable-first.txt",
                "a".repeat(64),
                21
        );

        FileSourceUploadReceipt first = block(writer.register(firstUpload));
        FileSourceUploadReceipt replay = block(writer.register(firstUpload));

        assertThat(first.newlyCreated()).isTrue();
        assertThat(replay.newlyCreated()).isFalse();
        assertThat(replay.receiptId()).isEqualTo(first.receiptId());
        assertThat(replay.versionId()).isEqualTo(first.versionId());
        assertThat(rowCount("agent_sources")).isEqualTo(1);
        assertThat(rowCount("agent_source_versions")).isEqualTo(1);
        assertThat(rowCount("agent_source_ingestion_outbox")).isEqualTo(1);
        assertThat(rowCount("agent_source_file_upload_receipts")).isEqualTo(1);
        assertThat(value("SELECT owner_id FROM agent_sources")).isEqualTo("owner-a");
        assertThat(value("SELECT access_scope FROM agent_sources")).isEqualTo("PROJECT");
        assertThat(uuidValue("SELECT project_id FROM agent_sources")).isEqualTo(projectId);
        assertThat(uuidValue("SELECT space_id FROM agent_sources")).isEqualTo(spaceId);

        JsonNode extractionPayload = objectMapper.readTree(value("""
                SELECT payload::text FROM agent_source_ingestion_outbox WHERE stage = 'EXTRACTION'
                """));
        assertCanonicalPayload(extractionPayload, first, firstUpload);

        SourceIngestionOutboxEvent indexing = block(ingestionRepository.enqueue(
                first.sourceId(),
                first.versionId(),
                SourceIngestionStage.INDEXING,
                "{\"chunkCount\":7,\"contentHash\":\"forged\"}",
                Instant.now(),
                5
        ));
        JsonNode indexingPayload = objectMapper.readTree(indexing.payloadJson());
        assertCanonicalPayload(indexingPayload, first, firstUpload);
        assertThat(indexingPayload.path("chunkCount").asInt()).isEqualTo(7);

        FileSourceUploadRegistration secondUpload = registration(
                fileId,
                pageId,
                "owner-a",
                projectId,
                spaceId,
                "file:///uploads/immutable-second.txt",
                "b".repeat(64),
                34
        );
        FileSourceUploadReceipt second = block(writer.register(secondUpload));

        assertThat(second.sourceId()).isEqualTo(first.sourceId());
        assertThat(second.versionId()).isNotEqualTo(first.versionId());
        assertThat(second.versionNumber()).isEqualTo(2);
        assertThat(rowCount("agent_source_versions")).isEqualTo(2);
        assertThat(rowCount("agent_source_file_upload_receipts")).isEqualTo(2);
        assertThat(uuidValue("SELECT current_version_id FROM agent_sources"))
                .isEqualTo(second.versionId());
        assertThat(value("""
                SELECT storage_uri FROM agent_source_versions WHERE version_id = '%s'
                """.formatted(first.versionId()))).isEqualTo(firstUpload.storageUri());
    }

    @Test
    void registryFailureRollsBackSourceVersionOriginOutboxAndReceiptAsOneUnit() throws SQLException {
        UUID fileId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        insertLegacyRows(fileId, pageId, "owner-a", null, null);
        FileSourceUploadRegistration upload = registration(
                fileId,
                pageId,
                "owner-a",
                null,
                null,
                "file:///uploads/rollback.txt",
                "c".repeat(64),
                12
        );

        assertThatThrownBy(() -> transaction.transactional(
                        writer.register(upload)
                                .then(Mono.error(new IllegalStateException("force rollback")))
                )
                .block(Duration.ofSeconds(15)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("force rollback");

        assertThat(rowCount("agent_sources")).isZero();
        assertThat(rowCount("agent_source_versions")).isZero();
        assertThat(rowCount("agent_source_legacy_origins")).isZero();
        assertThat(rowCount("agent_source_ingestion_outbox")).isZero();
        assertThat(rowCount("agent_source_file_upload_receipts")).isZero();
    }

    @Test
    void existingCanonicalAclAndPageLineageCannotBeTransferred() throws SQLException {
        UUID fileId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UUID existingSourceId = UUID.randomUUID();
        UUID otherFileId = UUID.randomUUID();
        insertLegacyRows(fileId, pageId, "owner-a", null, null);
        insertExistingCanonicalOrigin(existingSourceId, fileId, "owner-a");

        FileSourceUploadRegistration wrongOwner = registration(
                fileId,
                pageId,
                "owner-b",
                null,
                null,
                "file:///uploads/wrong-owner.txt",
                "d".repeat(64),
                5
        );
        assertThatThrownBy(() -> transaction.transactional(writer.register(wrongOwner))
                        .block(Duration.ofSeconds(15)))
                .isInstanceOf(FileSourceUploadConflictException.class)
                .hasMessageContaining("ACL");
        assertThat(value("SELECT owner_id FROM agent_sources")).isEqualTo("owner-a");
        assertThat(rowCount("agent_source_versions")).isZero();

        FileSourceUploadRegistration wrongScope = registration(
                fileId,
                pageId,
                "owner-a",
                UUID.randomUUID(),
                null,
                "file:///uploads/wrong-scope.txt",
                "9".repeat(64),
                6
        );
        assertThatThrownBy(() -> transaction.transactional(writer.register(wrongScope))
                        .block(Duration.ofSeconds(15)))
                .isInstanceOf(FileSourceUploadConflictException.class)
                .hasMessageContaining("ACL");
        assertThat(value("SELECT access_scope FROM agent_sources WHERE source_id = '"
                + existingSourceId + "'"))
                .isEqualTo("OWNER");
        assertThat(rowCount("agent_source_versions")).isZero();

        UUID otherSourceId = UUID.randomUUID();
        insertExistingCanonicalOrigin(otherSourceId, otherFileId, "owner-z");
        executeJdbc("""
                INSERT INTO agent_source_legacy_origins(
                    origin_type, origin_id, source_id,
                    canonical_origin_type, canonical_origin_id,
                    relation_type, state, created_at, updated_at
                ) VALUES (
                    'KNOWLEDGE_PAGE', '%s', '%s',
                    'FILE_METADATA', '%s',
                    'DERIVED', 'RECONCILED', now(), now()
                )
                """.formatted(pageId, otherSourceId, otherFileId));

        FileSourceUploadRegistration pageTransfer = registration(
                fileId,
                pageId,
                "owner-a",
                null,
                null,
                "file:///uploads/page-transfer.txt",
                "e".repeat(64),
                8
        );
        assertThatThrownBy(() -> transaction.transactional(writer.register(pageTransfer))
                        .block(Duration.ofSeconds(15)))
                .isInstanceOf(FileSourceUploadConflictException.class)
                .hasMessageContaining("KNOWLEDGE_PAGE");
        assertThat(rowCount("agent_source_versions")).isZero();
        assertThat(value("""
                SELECT canonical_origin_id::text
                FROM agent_source_legacy_origins
                WHERE origin_type = 'KNOWLEDGE_PAGE' AND origin_id = '%s'
                """.formatted(pageId))).isEqualTo(otherFileId.toString());
    }

    @Test
    void preExistingOriginIdentityWinsOverFallbackDerivation() throws SQLException {
        UUID fileId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UUID existingSourceId = UUID.randomUUID();
        assertThat(existingSourceId).isNotEqualTo(FileSourceIdentity.forFileMetadata(fileId));
        insertLegacyRows(fileId, pageId, "owner-a", null, null);
        insertExistingCanonicalOrigin(existingSourceId, fileId, "owner-a");
        FileSourceUploadRegistration upload = registration(
                fileId,
                pageId,
                "owner-a",
                null,
                null,
                "file:///uploads/existing-origin.txt",
                "8".repeat(64),
                17
        );

        FileSourceUploadReceipt receipt = block(writer.register(upload));

        assertThat(receipt.sourceId()).isEqualTo(existingSourceId);
        assertThat(uuidValue("""
                SELECT source_id FROM agent_source_legacy_origins
                WHERE origin_type = 'FILE_METADATA' AND origin_id = '%s'
                """.formatted(fileId))).isEqualTo(existingSourceId);
    }

    @Test
    void uploadBeforeBackfillReusesActiveVersionWithoutDuplicate() throws SQLException {
        UUID fileId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        insertLegacyRows(fileId, pageId, "owner-a", null, null);
        FileSourceUploadRegistration upload = registration(
                fileId,
                pageId,
                "owner-a",
                null,
                null,
                "file:///uploads/live-before-backfill.txt",
                "f".repeat(64),
                19
        );
        FileSourceUploadReceipt live = block(writer.register(upload));
        UUID runId = insertBackfillRun("upload-before-backfill");

        LegacyFileBackfillOutcome backfilled = block(backfillPersistence.migrateVerifiedRaw(
                legacyFile(fileId, upload),
                new LegacyRawArtifact(
                        "C:/uploads/temporary-snapshot.artifact",
                        "file:///uploads/temporary-snapshot.artifact",
                        upload.contentSizeBytes(),
                        upload.contentHash()
                ),
                List.of(new LegacyKnowledgePageRecord(pageId, fileId, upload.legacyUpdatedAt())),
                runId
        ));

        assertThat(backfilled.versionCreated()).isFalse();
        assertThat(backfilled.sourceId()).isEqualTo(live.sourceId());
        assertThat(backfilled.versionId()).isEqualTo(live.versionId());
        assertThat(rowCount("agent_source_versions")).isEqualTo(1);
        assertThat(rowCount("agent_source_legacy_version_lineage")).isZero();
        assertThat(rowCount("agent_source_ingestion_outbox")).isEqualTo(1);
        assertThat(value("""
                SELECT payload ->> 'storageUri'
                FROM agent_source_ingestion_outbox
                WHERE version_id = '%s' AND stage = 'EXTRACTION'
                """.formatted(live.versionId()))).isEqualTo(upload.storageUri());
    }

    @Test
    void backfillBeforeUploadKeepsExistingSourceIdentityAndAddsNextImmutableVersion() throws SQLException {
        UUID fileId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        insertLegacyRows(fileId, pageId, "owner-a", null, null);
        UUID runId = insertBackfillRun("backfill-before-upload");
        FileSourceUploadRegistration firstShape = registration(
                fileId,
                pageId,
                "owner-a",
                null,
                null,
                "file:///uploads/live-after-backfill.txt",
                "1".repeat(64),
                25
        );
        LegacyFileBackfillOutcome backfilled = block(backfillPersistence.migrateVerifiedRaw(
                legacyFile(fileId, firstShape),
                new LegacyRawArtifact(
                        "C:/uploads/backfill-snapshot.artifact",
                        "file:///uploads/backfill-snapshot.artifact",
                        11,
                        "0".repeat(64)
                ),
                List.of(new LegacyKnowledgePageRecord(pageId, fileId, firstShape.legacyUpdatedAt())),
                runId
        ));

        FileSourceUploadReceipt live = block(writer.register(firstShape));

        assertThat(backfilled.versionCreated()).isTrue();
        assertThat(live.sourceId()).isEqualTo(backfilled.sourceId());
        assertThat(live.sourceId()).isEqualTo(FileSourceIdentity.forFileMetadata(fileId));
        assertThat(live.versionNumber()).isEqualTo(2);
        assertThat(rowCount("agent_source_versions")).isEqualTo(2);
        assertThat(uuidValue("SELECT current_version_id FROM agent_sources"))
                .isEqualTo(live.versionId());
        assertThat(uuidValue("""
                SELECT last_version_id FROM agent_source_legacy_origins
                WHERE origin_type = 'FILE_METADATA' AND origin_id = '%s'
                """.formatted(fileId))).isEqualTo(live.versionId());
    }

    private void assertCanonicalPayload(
            JsonNode payload,
            FileSourceUploadReceipt receipt,
            FileSourceUploadRegistration upload
    ) {
        assertThat(payload.path("schemaVersion").asInt()).isEqualTo(1);
        assertThat(payload.path("sourceId").asText()).isEqualTo(receipt.sourceId().toString());
        assertThat(payload.path("versionId").asText()).isEqualTo(receipt.versionId().toString());
        assertThat(payload.path("contentHash").asText()).isEqualTo(upload.contentHash());
        assertThat(payload.path("fileId").asText()).isEqualTo(upload.fileId().toString());
        assertThat(payload.path("knowledgePageId").asText())
                .isEqualTo(upload.knowledgePageId().toString());
        assertThat(payload.path("storageUri").asText()).isEqualTo(upload.storageUri());
        assertThat(payload.path("contentSizeBytes").asLong()).isEqualTo(upload.contentSizeBytes());
        assertThat(payload.path("mimeType").asText()).isEqualTo(upload.mimeType());
    }

    private FileSourceUploadRegistration registration(
            UUID fileId,
            UUID pageId,
            String owner,
            UUID projectId,
            UUID spaceId,
            String storageUri,
            String hash,
            long size
    ) {
        return new FileSourceUploadRegistration(
                fileId,
                pageId,
                owner,
                "guide.txt",
                "text/plain",
                projectId,
                spaceId,
                storageUri,
                size,
                hash,
                Instant.parse("2026-07-10T00:00:00Z")
        );
    }

    private LegacyFileRecord legacyFile(UUID fileId, FileSourceUploadRegistration upload) {
        return new LegacyFileRecord(
                fileId,
                upload.ownerId(),
                upload.displayName(),
                upload.storageUri(),
                upload.mimeType(),
                upload.contentSizeBytes(),
                upload.legacyUpdatedAt().minusSeconds(1),
                upload.legacyUpdatedAt(),
                upload.projectId(),
                upload.spaceId()
        );
    }

    private void insertLegacyRows(
            UUID fileId,
            UUID pageId,
            String owner,
            UUID projectId,
            UUID spaceId
    ) throws SQLException {
        try (Connection connection = jdbcConnection();
             PreparedStatement file = connection.prepareStatement("""
                     INSERT INTO file_metadata(
                         id, user_name, file_name, file_path, mime_type, file_size,
                         created_at, updated_at, project_id, space_id
                     ) VALUES (?, ?, 'guide.txt', 'C:/uploads/legacy-guide.txt', 'text/plain', 1,
                               now() - interval '1 minute', now(), ?, ?)
                     """)) {
            file.setObject(1, fileId);
            file.setString(2, owner);
            file.setObject(3, projectId);
            file.setObject(4, spaceId);
            file.executeUpdate();
        }
        try (Connection connection = jdbcConnection();
             PreparedStatement page = connection.prepareStatement("""
                     INSERT INTO knowledge_pages(
                         id, title, content, source_file_id, created_at, updated_at
                     ) VALUES (?, 'Guide', 'cached content', ?, now(), now())
                     """)) {
            page.setObject(1, pageId);
            page.setObject(2, fileId);
            page.executeUpdate();
        }
    }

    private void insertExistingCanonicalOrigin(UUID sourceId, UUID fileId, String owner)
            throws SQLException {
        executeJdbc("""
                INSERT INTO agent_sources(
                    source_id, owner_id, access_scope, display_name, normalized_name
                ) VALUES ('%s', '%s', 'OWNER', 'guide.txt', 'guide.txt')
                """.formatted(sourceId, owner));
        executeJdbc("""
                INSERT INTO agent_source_legacy_origins(
                    origin_type, origin_id, source_id,
                    canonical_origin_type, canonical_origin_id,
                    relation_type, state, created_at, updated_at
                ) VALUES (
                    'FILE_METADATA', '%s', '%s',
                    'FILE_METADATA', '%s',
                    'CANONICAL', 'DISCOVERED', now(), now()
                )
                """.formatted(fileId, sourceId, fileId));
    }

    private UUID insertBackfillRun(String key) throws SQLException {
        UUID runId = UUID.randomUUID();
        executeJdbc("""
                INSERT INTO agent_source_backfill_runs(
                    run_id, run_key, status, started_at, created_at, updated_at
                ) VALUES ('%s', '%s', 'RUNNING', now(), now(), now())
                """.formatted(runId, key));
        return runId;
    }

    private int rowCount(String relation) throws SQLException {
        try (Connection connection = jdbcConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT count(*) FROM " + relation)) {
            assertThat(result.next()).isTrue();
            return result.getInt(1);
        }
    }

    private String value(String sql) throws SQLException {
        try (Connection connection = jdbcConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private UUID uuidValue(String sql) throws SQLException {
        try (Connection connection = jdbcConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getObject(1, UUID.class);
        }
    }

    private void executeJdbc(String sql) throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, sql);
        }
    }

    private static <T> T block(Mono<T> publisher) {
        T value = publisher.block(Duration.ofSeconds(15));
        assertThat(value).isNotNull();
        return value;
    }

    private static Connection jdbcConnection() throws SQLException {
        return DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()
        );
    }

    private static void applyMigration(Connection connection, String resource) throws SQLException {
        for (String statement : splitStatements(resource(resource))) {
            execute(connection, statement);
        }
    }

    private static void execute(Connection connection, String statementText) throws SQLException {
        String sql = statementText == null ? "" : statementText.trim();
        if (sql.isBlank()) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static List<String> splitStatements(String sql) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean dollarQuoted = false;
        boolean singleQuoted = false;
        boolean lineComment = false;
        for (int index = 0; index < sql.length(); index++) {
            char currentChar = sql.charAt(index);
            if (lineComment) {
                current.append(currentChar);
                if (currentChar == '\n' || currentChar == '\r') {
                    lineComment = false;
                }
                continue;
            }
            if (!dollarQuoted && !singleQuoted
                    && currentChar == '-'
                    && index + 1 < sql.length()
                    && sql.charAt(index + 1) == '-') {
                lineComment = true;
                current.append("--");
                index++;
                continue;
            }
            if (!singleQuoted && index + 1 < sql.length()
                    && currentChar == '$' && sql.charAt(index + 1) == '$') {
                dollarQuoted = !dollarQuoted;
                current.append("$$");
                index++;
                continue;
            }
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

    private static String resource(String path) {
        try (InputStream stream = FileSourceUploadWriterPostgresIntegrationTest.class
                .getResourceAsStream(path)) {
            assertThat(stream).as("migration resource %s", path).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Could not read " + path, error);
        }
    }
}
