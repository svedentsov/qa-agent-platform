package com.svedentsov.qa.orchestration.runtime.source.ingestion.worker;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.DatabaseSourceIngestionRepository;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceIngestionLifecycleService;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceIngestionOutboxEvent;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill.DatabaseLegacySourceBackfillPersistence;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill.LegacyFileBackfillOutcome;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill.LegacyFileRecord;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill.LegacyKnowledgePageRecord;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill.LegacyRawArtifact;
import com.svedentsov.qa.rag.domain.retrieval.DocumentFtsRepository;
import io.r2dbc.postgresql.PostgresqlConnectionConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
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
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
class SourceIngestionWorkerPostgresIntegrationTest {

    private static final String V321 = "/db/migration/V321__Create_agent_source_registry.sql";
    private static final String V322 = "/db/migration/V322__Create_agent_source_ingestion_outbox.sql";
    private static final String V323 = "/db/migration/V323__Create_agent_source_legacy_origin_lineage.sql";
    private static final String V326 = "/db/migration/V326__Create_agent_source_file_upload_receipts.sql";
    private static final String V327 = "/db/migration/V327__Create_agent_source_ingestion_worker_receipts.sql";
    private static final String V354 = "/db/migration/V354__Version_source_ingestion_events.sql";

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    private DatabaseClient databaseClient;
    private DatabaseSourceIngestionRepository ingestionRepository;
    private SourceIngestionLifecycleService lifecycleService;
    private DatabaseSourceIngestionWorkRepository workRepository;
    private SourceIngestionStageFinalizer finalizer;
    private DatabaseLegacySourceBackfillPersistence backfillPersistence;
    private TransactionalOperator transaction;

    @BeforeAll
    static void migrate() throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
            execute(connection, "CREATE TABLE chat_sessions(session_id UUID PRIMARY KEY)");
            execute(connection, """
                    CREATE TABLE file_metadata (
                        id UUID PRIMARY KEY, user_name VARCHAR(255) NOT NULL,
                        file_name VARCHAR(255) NOT NULL, file_path TEXT NOT NULL,
                        mime_type VARCHAR(255) NOT NULL, file_size BIGINT NOT NULL,
                        created_at TIMESTAMPTZ NOT NULL, updated_at TIMESTAMPTZ NOT NULL,
                        project_id UUID, space_id UUID
                    )
                    """);
            execute(connection, """
                    CREATE TABLE knowledge_pages (
                        id UUID PRIMARY KEY, title VARCHAR(255) NOT NULL, content TEXT NOT NULL,
                        status VARCHAR(32), error_message TEXT, source_file_id UUID,
                        source_owner_id VARCHAR(255), space_id UUID,
                        created_at TIMESTAMPTZ NOT NULL, updated_at TIMESTAMPTZ NOT NULL
                    )
                    """);
            execute(connection, """
                    CREATE TABLE vector_store (
                        id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                        content TEXT NOT NULL,
                        metadata JSONB NOT NULL
                    )
                    """);
            execute(connection, """
                    CREATE TABLE rag_fast_facts (
                        id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                        document_id TEXT NOT NULL,
                        source_version TEXT,
                        metadata JSONB NOT NULL DEFAULT '{}'::jsonb
                    )
                    """);
            applyMigration(connection, V321);
            applyMigration(connection, V322);
            applyMigration(connection, V323);
            applyMigration(connection, V326);
            applyMigration(connection, V327);
            applyMigration(connection, V354);
        }
    }

    @BeforeEach
    void setUp() throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    TRUNCATE TABLE
                        agent_source_indexing_receipts,
                        agent_source_extraction_results,
                        agent_source_file_upload_receipts,
                        agent_source_legacy_version_lineage,
                        agent_source_legacy_origins,
                        agent_source_ingestion_outbox,
                        agent_session_artifact_bindings,
                        agent_source_versions,
                        agent_sources,
                        agent_source_backfill_runs,
                        rag_fast_facts,
                        vector_store,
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
        databaseClient = DatabaseClient.create(connectionFactory);
        ingestionRepository = new DatabaseSourceIngestionRepository(databaseClient);
        lifecycleService = new SourceIngestionLifecycleService(ingestionRepository);
        workRepository = new DatabaseSourceIngestionWorkRepository(databaseClient);
        finalizer = new SourceIngestionStageFinalizer(workRepository, lifecycleService);
        backfillPersistence = new DatabaseLegacySourceBackfillPersistence(databaseClient);
        transaction = TransactionalOperator.create(new R2dbcTransactionManager(connectionFactory));
    }

    @Test
    void preUpgradeBackfillRunsThroughBothWorkerStagesAndReplacesNumericGrounding() throws Exception {
        LegacyFixture fixture = insertLegacyFixture("pre-upgrade exact answer");
        LegacyFileBackfillOutcome migrated = backfillPersistence.migrateVerifiedRaw(
                fixture.file(),
                fixture.raw(),
                List.of(fixture.page()),
                fixture.backfillRunId()
        ).block();
        assertThat(migrated).isNotNull();
        assertThat(value("SELECT status FROM agent_source_versions")).isEqualTo("UPLOADED");
        assertThat(value("SELECT stage FROM agent_source_ingestion_outbox"))
                .isEqualTo("EXTRACTION");

        insertLegacyNumericArtifacts(fixture.page().pageId(), fixture.file().fileId());

        SourceIngestionOutboxEvent extractionClaim = lifecycleService
                .claimNext("worker-a", Duration.ofMinutes(5)).block();
        assertThat(extractionClaim).isNotNull();
        lifecycleService.markClaimStarted(extractionClaim).block();
        SourceIngestionWorkItem item = workRepository.findCanonicalWorkItem(extractionClaim).block();
        assertThat(item).isNotNull();
        SourceIngestionPayload.parse(new ObjectMapper(), extractionClaim)
                .requireExactLineage(extractionClaim, item);
        SourceExtractionDraft draft = new SourceExtractionDraft(
                fixture.extractedContent(), sha256(fixture.extractedContent()),
                fixture.extractedContent().codePointCount(0, fixture.extractedContent().length()),
                fixture.extractedContent().getBytes(StandardCharsets.UTF_8).length,
                SourceArtifactExtractionService.PARSER_ID
        );
        SourceIngestionOutboxEvent indexingEvent = transaction.transactional(
                finalizer.completeExtraction(extractionClaim, item, draft)
        ).block();
        assertThat(indexingEvent).isNotNull();
        assertThat(value("SELECT status FROM agent_source_versions")).isEqualTo("INDEXING");

        SourceIngestionOutboxEvent indexingClaim = lifecycleService
                .claimNext("worker-a", Duration.ofMinutes(5)).block();
        assertThat(indexingClaim).isNotNull();
        lifecycleService.markClaimStarted(indexingClaim).block();
        SourceExtractionResult extraction = workRepository.findExtraction(item).block();
        assertThat(extraction).isNotNull();

        replaceWithCanonicalIndexedArtifacts(item, fixture.extractedContent());
        assertThat(workRepository.countIndexedChunks(item).block()).isEqualTo(1L);
        assertThat(workRepository.countConflictingIndexedArtifacts(item).block()).isZero();
        transaction.transactional(finalizer.completeIndexing(
                indexingClaim, item, extraction, 1
        )).block();

        assertThat(value("SELECT status FROM agent_source_versions")).isEqualTo("READY");
        assertThat(value("SELECT status FROM knowledge_pages")).isEqualTo("SUCCESS");
        assertThat(count("agent_source_extraction_results")).isEqualTo(1);
        assertThat(count("agent_source_indexing_receipts")).isEqualTo(1);
        assertThat(count("vector_store")).isEqualTo(1);
        assertThat(value("SELECT metadata ->> 'version_id' FROM vector_store"))
                .isEqualTo(item.versionId().toString());
        assertThat(value("SELECT source_version FROM rag_fast_facts"))
                .isEqualTo(item.versionId().toString());

        DocumentFtsRepository fts = new DocumentFtsRepository(databaseClient, new ObjectMapper());
        List<Document> grounded = fts.findIndexedByExplicitSources(
                List.of(item.knowledgePageId()),
                List.of(item.fileId()),
                10,
                null,
                item.ownerId()
        ).block();
        assertThat(grounded).hasSize(1);
        assertThat(grounded.getFirst().getText()).isEqualTo(fixture.extractedContent());
        assertThat(grounded.getFirst().getMetadata())
                .containsEntry("source_id", item.sourceId().toString())
                .containsEntry("version_id", item.versionId().toString())
                .containsEntry("content_hash", item.contentHash());
    }

    @Test
    void expiredClaimCannotPublishExtractionUnderTheReclaimedLease() throws Exception {
        LegacyFixture fixture = insertLegacyFixture("lease race");
        backfillPersistence.migrateVerifiedRaw(
                fixture.file(), fixture.raw(), List.of(fixture.page()), fixture.backfillRunId()
        ).block();
        Instant firstClaimAt = Instant.now();
        SourceIngestionOutboxEvent stale = ingestionRepository.claimNext(
                "crashed", firstClaimAt, Duration.ofMillis(10)
        ).block();
        assertThat(stale).isNotNull();
        lifecycleService.markClaimStarted(stale).block();
        SourceIngestionOutboxEvent owner = ingestionRepository.claimNext(
                "recovery", firstClaimAt.plusSeconds(1), Duration.ofMinutes(5)
        ).block();
        assertThat(owner).isNotNull();
        assertThat(owner.claimToken()).isNotEqualTo(stale.claimToken());
        SourceIngestionWorkItem item = workRepository.findCanonicalWorkItem(owner).block();
        SourceExtractionDraft draft = new SourceExtractionDraft(
                "lease race", sha256("lease race"), 10, 10, SourceArtifactExtractionService.PARSER_ID
        );

        assertThatThrownBy(() -> workRepository.saveExtraction(stale, item, draft).block())
                .hasMessageContaining("source extraction result does not match the claimed immutable lineage");
        assertThat(count("agent_source_extraction_results")).isZero();
        assertThat(workRepository.saveExtraction(owner, item, draft).block()).isNotNull();
    }

    @Test
    void deferredGuardRejectsReadyVersionWhenLegacyLineageIsAddedLaterInTransaction() throws Exception {
        assertThatThrownBy(() -> insertReadyBeforeLegacyLineageInOneTransaction())
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("cannot be committed without an indexing receipt");
    }

    private LegacyFixture insertLegacyFixture(String extractedContent) throws SQLException {
        UUID fileId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        Instant now = Instant.now();
        String rawHash = "a".repeat(64);
        String storageUri = "file:///internal/legacy-" + fileId + ".txt";
        executeJdbc("""
                INSERT INTO file_metadata(
                    id, user_name, file_name, file_path, mime_type, file_size,
                    created_at, updated_at
                ) VALUES ('%s', 'owner-a', 'legacy.txt', 'legacy-path', 'text/plain', 42, now(), now());
                INSERT INTO knowledge_pages(
                    id, title, content, status, source_file_id, source_owner_id, created_at, updated_at
                ) VALUES ('%s', 'legacy.txt', 'old content', 'SUCCESS', '%s', 'owner-a', now(), now());
                INSERT INTO agent_source_backfill_runs(
                    run_id, run_key, status, started_at, created_at, updated_at
                ) VALUES ('%s', 'run-%s', 'RUNNING', now(), now(), now());
                """.formatted(fileId, pageId, fileId, runId, runId));
        LegacyFileRecord file = new LegacyFileRecord(
                fileId, "owner-a", "legacy.txt", "legacy-path", "text/plain", 42L,
                now.minusSeconds(10), now, null, null
        );
        LegacyRawArtifact raw = new LegacyRawArtifact(
                "legacy-path", storageUri, 42, rawHash
        );
        return new LegacyFixture(
                file,
                new LegacyKnowledgePageRecord(pageId, fileId, now),
                raw,
                runId,
                extractedContent
        );
    }

    private void insertLegacyNumericArtifacts(UUID pageId, UUID fileId) throws SQLException {
        String documentId = "kb::" + pageId;
        executeJdbc("""
                INSERT INTO vector_store(content, metadata) VALUES (
                    'stale pre-upgrade answer',
                    jsonb_build_object(
                        'documentId', '%s', 'version_id', '584', 'source_version', '584',
                        'doc_type', 'user_file', 'source_file_id', '%s', 'file_id', '%s',
                        'page_id', '%s', 'source_owner_id', 'owner-a', 'index_status', 'INDEXED',
                        'source', 'legacy.txt'
                    )
                );
                INSERT INTO rag_fast_facts(document_id, source_version, metadata) VALUES (
                    '%s', '584', jsonb_build_object('version_id', '584')
                );
                """.formatted(documentId, fileId, fileId, pageId, documentId));
    }

    private void replaceWithCanonicalIndexedArtifacts(
            SourceIngestionWorkItem item,
            String content
    ) throws SQLException {
        executeJdbc("""
                DELETE FROM vector_store WHERE metadata ->> 'documentId' = '%s';
                DELETE FROM rag_fast_facts WHERE document_id = '%s';
                INSERT INTO vector_store(content, metadata) VALUES (
                    '%s',
                    jsonb_build_object(
                        'documentId', '%s', 'source_id', '%s', 'version_id', '%s',
                        'source_version', '%s', 'content_hash', '%s', 'doc_type', 'user_file',
                        'source_file_id', '%s', 'file_id', '%s', 'page_id', '%s',
                        'source_owner_id', '%s', 'index_status', 'INDEXED', 'source', 'legacy.txt'
                    )
                );
                INSERT INTO rag_fast_facts(document_id, source_version, metadata) VALUES (
                    '%s', '%s', jsonb_build_object(
                        'source_id', '%s', 'version_id', '%s', 'content_hash', '%s'
                    )
                );
                """.formatted(
                item.documentId(), item.documentId(), content.replace("'", "''"),
                item.documentId(), item.sourceId(), item.versionId(), item.versionId(),
                item.contentHash(), item.fileId(), item.fileId(), item.knowledgePageId(),
                item.ownerId(), item.documentId(), item.versionId(), item.sourceId(),
                item.versionId(), item.contentHash()
        ));
    }

    private void insertReadyBeforeLegacyLineageInOneTransaction() throws SQLException {
        UUID sourceId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        try (Connection connection = jdbcConnection()) {
            connection.setAutoCommit(false);
            try {
                execute(connection, """
                        INSERT INTO agent_source_backfill_runs(
                            run_id, run_key, status, started_at, created_at, updated_at
                        ) VALUES ('%s', 'deferred-%s', 'RUNNING', now(), now(), now())
                        """.formatted(runId, runId));
                execute(connection, """
                        INSERT INTO agent_sources(
                            source_id, owner_id, access_scope, display_name, normalized_name
                        ) VALUES ('%s', 'owner-a', 'OWNER', 'deferred.txt', 'deferred.txt')
                        """.formatted(sourceId));
                execute(connection, """
                        INSERT INTO agent_source_versions(
                            version_id, source_id, version_number, content_hash, storage_uri,
                            mime_type, content_size_bytes, status, ready_at
                        ) VALUES ('%s', '%s', 1, '%s', 'file:///deferred.txt',
                                  'text/plain', 1, 'READY', now())
                        """.formatted(versionId, sourceId, "c".repeat(64)));
                execute(connection, """
                        INSERT INTO agent_source_legacy_origins(
                            origin_type, origin_id, source_id, canonical_origin_type,
                            canonical_origin_id, relation_type, state,
                            last_observed_content_hash, last_version_id,
                            first_backfill_run_id, last_backfill_run_id
                        ) VALUES (
                            'FILE_METADATA', '%s', '%s', 'FILE_METADATA', '%s',
                            'CANONICAL', 'MIGRATED', '%s', '%s', '%s', '%s'
                        )
                        """.formatted(
                        fileId, sourceId, fileId, "c".repeat(64), versionId, runId, runId
                ));
                execute(connection, """
                        INSERT INTO agent_source_legacy_version_lineage(
                            origin_type, origin_id, source_id, version_id, version_number,
                            content_hash, storage_uri, raw_size_bytes, backfill_run_id
                        ) VALUES (
                            'FILE_METADATA', '%s', '%s', '%s', 1,
                            '%s', 'file:///deferred.txt', 1, '%s'
                        )
                        """.formatted(fileId, sourceId, versionId, "c".repeat(64), runId));
                connection.commit();
            } catch (SQLException error) {
                connection.rollback();
                throw error;
            }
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

    private long count(String table) throws SQLException {
        return Long.parseLong(value("SELECT count(*) FROM " + table));
    }

    private void executeJdbc(String sql) throws SQLException {
        try (Connection connection = jdbcConnection()) {
            for (String statement : splitStatements(sql)) {
                execute(connection, statement);
            }
        }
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

    private static void execute(Connection connection, String sql) throws SQLException {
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
            char character = sql.charAt(index);
            if (lineComment) {
                current.append(character);
                if (character == '\n' || character == '\r') lineComment = false;
                continue;
            }
            if (!dollarQuoted && !singleQuoted && character == '-'
                    && index + 1 < sql.length() && sql.charAt(index + 1) == '-') {
                lineComment = true;
                current.append("--");
                index++;
                continue;
            }
            if (!singleQuoted && index + 1 < sql.length()
                    && character == '$' && sql.charAt(index + 1) == '$') {
                dollarQuoted = !dollarQuoted;
                current.append("$$");
                index++;
                continue;
            }
            if (!dollarQuoted && character == '\'') {
                current.append(character);
                if (singleQuoted && index + 1 < sql.length() && sql.charAt(index + 1) == '\'') {
                    current.append('\'');
                    index++;
                    continue;
                }
                singleQuoted = !singleQuoted;
                continue;
            }
            if (character == ';' && !dollarQuoted && !singleQuoted) {
                statements.add(current.toString());
                current.setLength(0);
                continue;
            }
            current.append(character);
        }
        if (!current.isEmpty()) statements.add(current.toString());
        return statements;
    }

    private static String resource(String path) {
        try (InputStream stream = SourceIngestionWorkerPostgresIntegrationTest.class
                .getResourceAsStream(path)) {
            assertThat(stream).as("migration resource %s", path).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Could not read " + path, error);
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private record LegacyFixture(
            LegacyFileRecord file,
            LegacyKnowledgePageRecord page,
            LegacyRawArtifact raw,
            UUID backfillRunId,
            String extractedContent
    ) {
    }
}
