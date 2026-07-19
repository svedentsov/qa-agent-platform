package com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill;

import com.svedentsov.qa.orchestration.runtime.source.ingestion.LegacySourceBackfillDiagnostics;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.assistant.contract.AssistantSafePathPolicy;
import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.DatabaseSourceIngestionRepository;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceBackfillRun;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceBackfillService;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceBackfillStatus;
import com.svedentsov.qa.web.application.storage.LocalArtifactStorage;
import com.svedentsov.qa.web.infrastructure.config.FileManagerProperties;
import io.r2dbc.postgresql.PostgresqlConnectionConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.net.URI;
import java.security.MessageDigest;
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
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class LegacySourceBackfillPostgresIntegrationTest {

    private static final String V321 = "/db/migration/V321__Create_agent_source_registry.sql";
    private static final String V322 = "/db/migration/V322__Create_agent_source_ingestion_outbox.sql";
    private static final String V354 = "/db/migration/V354__Version_source_ingestion_events.sql";
    private static final String V323 = "/db/migration/V323__Create_agent_source_legacy_origin_lineage.sql";

    private static final UUID VALID_FILE_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID MISSING_FILE_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID PAGE_ID = UUID.fromString("00000000-0000-0000-0000-000000000101");

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    @TempDir
    Path uploadRoot;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private LegacySourceBackfillCoordinator coordinator;
    private LocalArtifactStorage artifactStorage;
    private PostgresqlConnectionFactory connectionFactory;
    private DatabaseClient databaseClient;
    private FileManagerProperties fileManagerProperties;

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
            applyMigration(connection, V323);
            applyMigration(connection, V354);
        }
    }

    @BeforeEach
    void setUp() throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, "DELETE FROM agent_source_legacy_version_lineage");
            execute(connection, "DELETE FROM agent_source_legacy_origins");
            execute(connection, "DELETE FROM agent_source_ingestion_outbox");
            execute(connection, "DELETE FROM agent_session_artifact_bindings");
            execute(connection, "UPDATE agent_sources SET current_version_id = NULL");
            execute(connection, "DELETE FROM agent_source_versions");
            execute(connection, "DELETE FROM agent_sources");
            execute(connection, "DELETE FROM agent_source_backfill_runs");
            execute(connection, "DELETE FROM knowledge_pages");
            execute(connection, "DELETE FROM file_metadata");
        }

        fileManagerProperties = new FileManagerProperties();
        fileManagerProperties.setUploadDir(uploadRoot.toString());
        artifactStorage = new LocalArtifactStorage(fileManagerProperties, new AssistantSafePathPolicy());
        artifactStorage.initialize();

        connectionFactory = new PostgresqlConnectionFactory(
                PostgresqlConnectionConfiguration.builder()
                        .host(postgres.getHost())
                        .port(postgres.getFirstMappedPort())
                        .database(postgres.getDatabaseName())
                        .username(postgres.getUsername())
                        .password(postgres.getPassword())
                        .build()
        );
        databaseClient = DatabaseClient.create(connectionFactory);
        coordinator = newCoordinator();
    }

    private LegacySourceBackfillCoordinator newCoordinator() {
        DatabaseSourceIngestionRepository ingestionRepository =
                new DatabaseSourceIngestionRepository(databaseClient);
        SourceBackfillService backfillService = new SourceBackfillService(ingestionRepository);
        DatabaseLegacySourceBackfillPersistence persistence =
                new DatabaseLegacySourceBackfillPersistence(databaseClient);
        LegacySourceBackfillItemService itemService =
                new LegacySourceBackfillItemService(persistence, artifactStorage, fileManagerProperties);
        return new LegacySourceBackfillCoordinator(
                persistence, itemService, backfillService, objectMapper
        );
    }

    @Test
    void firstRunRerunChangedContentAndMissingRawKeepExactLineageAndCounters() throws Exception {
        byte[] firstBytes = "version-one-from-raw".getBytes(StandardCharsets.UTF_8);
        String validLocation = artifactStorage.allocate("legacy-guide.txt");
        Files.write(Path.of(validLocation), firstBytes);
        String missingLocation = artifactStorage.allocate("missing-guide.txt");
        insertFile(VALID_FILE_ID, "guide.txt", validLocation, 999);
        insertFile(MISSING_FILE_ID, "missing.txt", missingLocation, 777);
        insertPage(PAGE_ID, VALID_FILE_ID);

        SourceBackfillRun firstRun = run("legacy-files-first");
        assertRun(firstRun, SourceBackfillStatus.COMPLETED_WITH_QUARANTINE, 2, 1, 1, 1, 0);
        assertThat(count("agent_sources")).isEqualTo(2);
        assertThat(count("agent_source_versions")).isEqualTo(1);
        assertThat(count("agent_source_legacy_version_lineage")).isEqualTo(1);
        assertThat(count("agent_source_legacy_origins")).isEqualTo(3);
        assertThat(count("agent_source_ingestion_outbox")).isEqualTo(1);
        assertThat(value("SELECT status FROM agent_source_versions")).isEqualTo("UPLOADED");

        UUID fileSourceId = originUuid("FILE_METADATA", VALID_FILE_ID, "source_id");
        UUID pageSourceId = originUuid("KNOWLEDGE_PAGE", PAGE_ID, "source_id");
        UUID firstVersionId = originUuid("FILE_METADATA", VALID_FILE_ID, "last_version_id");
        String firstVersionStorageUri = value("""
                SELECT storage_uri FROM agent_source_versions WHERE version_id = '%s'
                """.formatted(firstVersionId));
        assertThat(pageSourceId).isEqualTo(fileSourceId);
        assertThat(originUuid("KNOWLEDGE_PAGE", PAGE_ID, "last_version_id"))
                .isEqualTo(firstVersionId);
        assertThat(value("""
                SELECT content_hash FROM agent_source_versions WHERE version_id = '%s'
                """.formatted(firstVersionId))).isEqualTo(sha256(firstBytes));
        assertThat(longValue("""
                SELECT content_size_bytes FROM agent_source_versions WHERE version_id = '%s'
                """.formatted(firstVersionId))).isEqualTo(firstBytes.length);
        assertThat(value("""
                SELECT state FROM agent_source_legacy_origins
                WHERE origin_type = 'FILE_METADATA' AND origin_id = '%s'
                """.formatted(MISSING_FILE_ID))).isEqualTo("QUARANTINED");
        assertThat(value("""
                SELECT failure_code FROM agent_source_legacy_origins
                WHERE origin_type = 'FILE_METADATA' AND origin_id = '%s'
                """.formatted(MISSING_FILE_ID))).isEqualTo(SourceFailureCode.SOURCE_GONE.name());
        assertThat(originUuid("FILE_METADATA", MISSING_FILE_ID, "last_version_id")).isNull();

        SourceBackfillRun rerun = run("legacy-files-rerun");
        assertRun(rerun, SourceBackfillStatus.COMPLETED_WITH_QUARANTINE, 2, 0, 1, 1, 0);
        assertThat(count("agent_sources")).isEqualTo(2);
        assertThat(count("agent_source_versions")).isEqualTo(1);
        assertThat(count("agent_source_legacy_version_lineage")).isEqualTo(1);
        assertThat(count("agent_source_ingestion_outbox")).isEqualTo(1);
        assertThat(originUuid("FILE_METADATA", VALID_FILE_ID, "source_id")).isEqualTo(fileSourceId);
        assertThat(originUuid("FILE_METADATA", VALID_FILE_ID, "last_version_id"))
                .isEqualTo(firstVersionId);

        byte[] changedBytes = "version-two-is-different".getBytes(StandardCharsets.UTF_8);
        Files.write(Path.of(validLocation), changedBytes);
        updateLegacyFileTimestamp(VALID_FILE_ID);

        SourceBackfillRun changedRun = run("legacy-files-changed");
        assertRun(changedRun, SourceBackfillStatus.COMPLETED_WITH_QUARANTINE, 2, 1, 1, 1, 0);
        assertThat(count("agent_sources")).isEqualTo(2);
        assertThat(count("agent_source_versions")).isEqualTo(2);
        assertThat(count("agent_source_legacy_version_lineage")).isEqualTo(2);
        assertThat(count("agent_source_ingestion_outbox")).isEqualTo(2);
        UUID secondVersionId = originUuid("FILE_METADATA", VALID_FILE_ID, "last_version_id");
        assertThat(secondVersionId).isNotEqualTo(firstVersionId);
        assertThat(originUuid("FILE_METADATA", VALID_FILE_ID, "source_id")).isEqualTo(fileSourceId);
        assertThat(originUuid("KNOWLEDGE_PAGE", PAGE_ID, "last_version_id"))
                .isEqualTo(secondVersionId);
        assertThat(originUuid("FILE_METADATA", VALID_FILE_ID, "last_version_id"))
                .isEqualTo(originUuidBySource(fileSourceId, "current_version_id"));
        assertThat(value("""
                SELECT content_hash FROM agent_source_versions WHERE version_id = '%s'
                """.formatted(secondVersionId))).isEqualTo(sha256(changedBytes));
        assertThat(longValue("""
                SELECT version_number FROM agent_source_versions WHERE version_id = '%s'
                """.formatted(secondVersionId))).isEqualTo(2);
        assertThat(originUuidFromLineage(secondVersionId, "previous_version_id"))
                .isEqualTo(firstVersionId);
        assertThat(Files.readAllBytes(Path.of(URI.create(firstVersionStorageUri))))
                .isEqualTo(firstBytes);
    }

    @Test
    void outsideRootRawIsQuarantinedWithoutVersionOrFabricatedHash() throws Exception {
        UUID fileId = UUID.fromString("00000000-0000-0000-0000-000000000003");
        String outsideLocation = uploadRoot.resolve("..").resolve("outside-secret.txt").normalize().toString();
        insertFile(fileId, "outside.txt", outsideLocation, 123);

        SourceBackfillRun run = run("legacy-outside-root");

        assertRun(run, SourceBackfillStatus.COMPLETED_WITH_QUARANTINE, 1, 0, 0, 1, 0);
        assertThat(count("agent_sources")).isEqualTo(1);
        assertThat(count("agent_source_versions")).isZero();
        assertThat(count("agent_source_legacy_version_lineage")).isZero();
        assertThat(value("""
                SELECT failure_code FROM agent_source_legacy_origins
                WHERE origin_type = 'FILE_METADATA' AND origin_id = '%s'
                """.formatted(fileId))).isEqualTo(SourceFailureCode.SOURCE_FORBIDDEN.name());
        assertThat(value("""
                SELECT last_observed_content_hash FROM agent_source_legacy_origins
                WHERE origin_type = 'FILE_METADATA' AND origin_id = '%s'
                """.formatted(fileId))).isNull();
    }

    @Test
    void boundedInvocationResumesAfterCoordinatorRestartAndStableRunKeyIsIdempotent() throws Exception {
        byte[] content = "restart-safe-source".getBytes(StandardCharsets.UTF_8);
        String validLocation = artifactStorage.allocate("restart-safe.txt");
        Files.write(Path.of(validLocation), content);
        String missingLocation = artifactStorage.allocate("restart-missing.txt");
        insertFile(VALID_FILE_ID, "restart-safe.txt", validLocation, content.length);
        insertFile(MISSING_FILE_ID, "restart-missing.txt", missingLocation, 42);

        String runKey = "legacy-source-stable-run";
        SourceBackfillRun firstBatch = coordinator.runBatch(runKey, 1)
                .block(Duration.ofSeconds(30));

        assertThat(firstBatch).isNotNull();
        assertRun(firstBatch, SourceBackfillStatus.RUNNING, 1, 1, 0, 0, 0);
        UUID durableRunId = firstBatch.runId();

        LegacySourceBackfillCoordinator restartedCoordinator = newCoordinator();
        SourceBackfillRun resumed = restartedCoordinator.runBatch(runKey, 1)
                .block(Duration.ofSeconds(30));

        assertThat(resumed).isNotNull();
        assertThat(resumed.runId()).isEqualTo(durableRunId);
        assertRun(resumed, SourceBackfillStatus.COMPLETED_WITH_QUARANTINE, 2, 1, 0, 1, 0);
        assertThat(count("agent_source_backfill_runs")).isEqualTo(1);
        assertThat(count("agent_source_versions")).isEqualTo(1);
        assertThat(count("agent_source_ingestion_outbox")).isEqualTo(1);

        SourceBackfillRun replay = restartedCoordinator.runBatch(runKey, 1)
                .block(Duration.ofSeconds(30));

        assertThat(replay).isEqualTo(resumed);
        assertThat(count("agent_source_backfill_runs")).isEqualTo(1);
        assertThat(count("agent_source_versions")).isEqualTo(1);
        assertThat(count("agent_source_ingestion_outbox")).isEqualTo(1);

        long optimisticVersionBeforeStatus = longValue("""
                SELECT optimistic_version FROM agent_source_backfill_runs
                WHERE run_key = 'legacy-source-stable-run'
                """);
        LegacySourceBackfillProperties operationProperties = new LegacySourceBackfillProperties();
        operationProperties.setRunKey(runKey);
        LegacySourceBackfillOperationsService operationsService =
                new LegacySourceBackfillOperationsService(
                        restartedCoordinator,
                        new LegacySourceBackfillAdvisoryLock(connectionFactory),
                        new DatabaseSourceIngestionRepository(databaseClient),
                        new LegacySourceBackfillDiagnosticsRepository(databaseClient),
                        operationProperties,
                        objectMapper
                );
        LegacySourceBackfillDiagnostics diagnostics = operationsService.status()
                .block(Duration.ofSeconds(10));

        assertThat(diagnostics).isNotNull();
        assertThat(diagnostics.run().runId()).isEqualTo(durableRunId);
        assertThat(diagnostics.run().lastFileId()).isEqualTo(MISSING_FILE_ID);
        assertThat(diagnostics.queue().extractionPending()).isEqualTo(1);
        assertThat(diagnostics.queue().deadLettered()).isZero();
        assertThat(longValue("""
                SELECT optimistic_version FROM agent_source_backfill_runs
                WHERE run_key = 'legacy-source-stable-run'
                """)).isEqualTo(optimisticVersionBeforeStatus);
    }

    @Test
    void advisoryLockAllowsOneNodeAtATimeAndIsReleasedAfterCompletion() {
        long lockKey = 731_052_219_114_979_438L;
        LegacySourceBackfillAdvisoryLock firstNode =
                new LegacySourceBackfillAdvisoryLock(connectionFactory);
        LegacySourceBackfillAdvisoryLock secondNode =
                new LegacySourceBackfillAdvisoryLock(connectionFactory);
        Sinks.One<Void> firstNodeEntered = Sinks.one();
        Sinks.One<Void> releaseFirstNode = Sinks.one();

        var firstResult = firstNode.withLock(lockKey, () -> {
                    firstNodeEntered.tryEmitEmpty();
                    return releaseFirstNode.asMono().thenReturn("first");
                })
                .toFuture();

        firstNodeEntered.asMono().block(Duration.ofSeconds(10));
        String concurrentResult = secondNode.withLock(lockKey, () -> Mono.just("second"))
                .block(Duration.ofSeconds(10));

        assertThat(concurrentResult).isNull();
        releaseFirstNode.tryEmitEmpty();
        assertThat(firstResult.join()).isEqualTo("first");
        assertThat(secondNode.withLock(lockKey, () -> Mono.just("second"))
                .block(Duration.ofSeconds(10))).isEqualTo("second");
    }

    private SourceBackfillRun run(String runKey) {
        SourceBackfillRun run = coordinator.run(runKey).block(Duration.ofSeconds(30));
        assertThat(run).isNotNull();
        return run;
    }

    private void assertRun(
            SourceBackfillRun run,
            SourceBackfillStatus status,
            long discovered,
            long migrated,
            long reconciled,
            long quarantined,
            long failed
    ) throws Exception {
        assertThat(run.status()).isEqualTo(status);
        assertThat(run.counters().discovered()).isEqualTo(discovered);
        assertThat(run.counters().migrated()).isEqualTo(migrated);
        assertThat(run.counters().reconciled()).isEqualTo(reconciled);
        assertThat(run.counters().quarantined()).isEqualTo(quarantined);
        assertThat(run.counters().failed()).isEqualTo(failed);
        JsonNode checkpoint = objectMapper.readTree(run.checkpointJson());
        assertThat(checkpoint.path("discovered").asLong()).isEqualTo(discovered);
        assertThat(checkpoint.path("migrated").asLong()).isEqualTo(migrated);
        assertThat(checkpoint.path("reconciled").asLong()).isEqualTo(reconciled);
        assertThat(checkpoint.path("quarantined").asLong()).isEqualTo(quarantined);
        assertThat(checkpoint.path("failed").asLong()).isEqualTo(failed);
    }

    private void insertFile(UUID id, String name, String location, long declaredSize) throws SQLException {
        try (Connection connection = jdbcConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     INSERT INTO file_metadata(
                         id, user_name, file_name, file_path, mime_type, file_size, created_at, updated_at
                     ) VALUES (?, 'owner-a', ?, ?, 'text/plain', ?, ?, ?)
                     """)) {
            OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
            statement.setObject(1, id);
            statement.setString(2, name);
            statement.setString(3, location);
            statement.setLong(4, declaredSize);
            statement.setObject(5, now.minusMinutes(1));
            statement.setObject(6, now);
            statement.executeUpdate();
        }
    }

    private void insertPage(UUID pageId, UUID fileId) throws SQLException {
        try (Connection connection = jdbcConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     INSERT INTO knowledge_pages(
                         id, title, content, source_file_id, created_at, updated_at
                     ) VALUES (?, 'Guide', 'cached extracted text', ?, now(), now())
                     """)) {
            statement.setObject(1, pageId);
            statement.setObject(2, fileId);
            statement.executeUpdate();
        }
    }

    private void updateLegacyFileTimestamp(UUID fileId) throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    UPDATE file_metadata SET updated_at = now() + interval '1 second' WHERE id = '%s'
                    """.formatted(fileId));
        }
    }

    private int count(String relation) throws SQLException {
        return Math.toIntExact(longValue("SELECT count(*) FROM " + relation));
    }

    private long longValue(String sql) throws SQLException {
        try (Connection connection = jdbcConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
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

    private UUID originUuid(String type, UUID originId, String column) throws SQLException {
        return uuidValue("""
                SELECT %s FROM agent_source_legacy_origins
                WHERE origin_type = '%s' AND origin_id = '%s'
                """.formatted(column, type, originId));
    }

    private UUID originUuidBySource(UUID sourceId, String column) throws SQLException {
        return uuidValue("SELECT " + column + " FROM agent_sources WHERE source_id = '" + sourceId + "'");
    }

    private UUID originUuidFromLineage(UUID versionId, String column) throws SQLException {
        return uuidValue("SELECT " + column + " FROM agent_source_legacy_version_lineage WHERE version_id = '"
                + versionId + "'");
    }

    private UUID uuidValue(String sql) throws SQLException {
        try (Connection connection = jdbcConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getObject(1, UUID.class);
        }
    }

    private static String sha256(byte[] content) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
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
            if (!dollarQuoted && !singleQuoted && currentChar == '-'
                    && index + 1 < sql.length() && sql.charAt(index + 1) == '-') {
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
        try (InputStream stream = LegacySourceBackfillPostgresIntegrationTest.class.getResourceAsStream(path)) {
            assertThat(stream).as("migration resource %s", path).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Could not read " + path, error);
        }
    }
}
