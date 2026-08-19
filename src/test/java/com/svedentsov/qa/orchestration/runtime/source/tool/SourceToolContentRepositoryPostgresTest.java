package com.svedentsov.qa.orchestration.runtime.source.tool;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.evidence.EvidenceRetrievalMethod;
import com.svedentsov.qa.orchestration.runtime.source.SourceHandle;
import com.svedentsov.qa.orchestration.runtime.source.SourceLifecycleStatus;
import com.svedentsov.qa.shared.security.RequestIdentity;
import io.r2dbc.postgresql.PostgresqlConnectionConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Testcontainers(disabledWithoutDocker = true)
class SourceToolContentRepositoryPostgresTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final RequestIdentity ALICE = new RequestIdentity(
            "alice@example.test", "alice-id", List.of(), List.of(), List.of(), List.of()
    );
    private static final RequestIdentity BOB = new RequestIdentity(
            "bob@example.test", "bob-id", List.of(), List.of(), List.of(), List.of()
    );

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("pgvector/pgvector:pg16")
            .withDatabaseName("source_tools")
            .withUsername("qa")
            .withPassword("qa");

    private static DatabaseClient database;
    private SourceToolContentRepository repository;

    @BeforeAll
    static void createSchema() throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, "CREATE EXTENSION IF NOT EXISTS vector");
            execute(connection, """
                    CREATE TABLE agent_sources (
                        source_id UUID PRIMARY KEY,
                        owner_id TEXT NOT NULL,
                        tenant_id TEXT,
                        project_id UUID,
                        space_id UUID,
                        access_scope TEXT NOT NULL,
                        deleted_at TIMESTAMPTZ
                    )
                    """);
            execute(connection, """
                    CREATE TABLE knowledge_space_memberships (
                        space_id UUID NOT NULL,
                        user_id UUID NOT NULL,
                        permission TEXT NOT NULL,
                        revoked_at TIMESTAMPTZ
                    )
                    """);
            execute(connection, """
                    CREATE TABLE agent_source_versions (
                        version_id UUID PRIMARY KEY,
                        source_id UUID NOT NULL,
                        content_hash TEXT NOT NULL,
                        status TEXT NOT NULL,
                        deleted_at TIMESTAMPTZ
                    )
                    """);
            execute(connection, """
                    CREATE TABLE agent_source_grants (
                        source_id UUID NOT NULL,
                        grantee_user_id UUID NOT NULL,
                        permission TEXT NOT NULL,
                        revoked_at TIMESTAMPTZ
                    )
                    """);
            execute(connection, """
                    CREATE TABLE agent_source_extraction_results (
                        source_id UUID NOT NULL,
                        version_id UUID NOT NULL,
                        extracted_content TEXT NOT NULL
                    )
                    """);
            execute(connection, """
                    CREATE TABLE agent_chat_branches (
                        branch_id UUID PRIMARY KEY,
                        session_id UUID NOT NULL,
                        active BOOLEAN NOT NULL
                    )
                    """);
            execute(connection, """
                    CREATE TABLE agent_session_artifact_bindings (
                        session_id UUID NOT NULL,
                        branch_id UUID NOT NULL,
                        turn_id UUID NOT NULL,
                        source_id UUID NOT NULL,
                        version_id UUID NOT NULL,
                        active BOOLEAN NOT NULL
                    )
                    """);
            execute(connection, """
                    CREATE TABLE vector_store (
                        id UUID PRIMARY KEY,
                        content TEXT,
                        metadata JSONB,
                        embedding vector(1024)
                    )
                    """);
            applyMigration(connection, "/db/migration/V4__Add_full_text_search.sql");
        }
        PostgresqlConnectionFactory factory = new PostgresqlConnectionFactory(
                PostgresqlConnectionConfiguration.builder()
                        .host(postgres.getHost())
                        .port(postgres.getFirstMappedPort())
                        .database(postgres.getDatabaseName())
                        .username(postgres.getUsername())
                        .password(postgres.getPassword())
                        .build()
        );
        database = DatabaseClient.create(factory);
    }

    @BeforeEach
    void clear() {
        database.sql("""
                        TRUNCATE vector_store,
                                 agent_source_extraction_results,
                                 agent_source_grants,
                                 agent_session_artifact_bindings,
                                 agent_chat_branches,
                                 agent_source_versions,
                                 agent_sources
                        """)
                .then()
                .block(TIMEOUT);
        repository = new SourceToolContentRepository(database, Optional.empty());
    }

    @Test
    void everyRawAndFtsReadRechecksCurrentAclAndExactImmutableLineage() {
        Fixture fixture = fixture("alpha", "alice-id", "a".repeat(64),
                "Immutable release threshold is 73 and only this version says so.", true, true);

        SourceToolContentRepository.RawSlice raw = repository.readRaw(
                fixture.correlation(), ALICE, fixture.handle(), 0, 200, 200
        ).block(TIMEOUT);
        List<SourceToolContentRepository.SearchHit> fts = repository.searchFts(
                fixture.correlation(), ALICE, fixture.handle(), "threshold 73", 3, 200, 200
        ).block(TIMEOUT);
        SourceToolContentRepository.RawSlice forbiddenRaw = repository.readRaw(
                fixture.correlation(), BOB, fixture.handle(), 0, 200, 200
        ).block(TIMEOUT);
        List<SourceToolContentRepository.SearchHit> forbiddenFts = repository.searchFts(
                fixture.correlation(), BOB, fixture.handle(), "threshold 73", 3, 200, 200
        ).block(TIMEOUT);
        SourceHandle stale = handle(
                fixture.sourceId(), fixture.versionId(), "f".repeat(64), "alpha.txt", 200
        );

        assertThat(raw).isNotNull();
        assertThat(raw.excerpt()).contains("threshold is 73");
        assertThat(fts).singleElement().satisfies(hit -> {
            assertThat(hit.retrievalMethod()).isEqualTo(EvidenceRetrievalMethod.FTS);
            assertThat(hit.chunkId()).isEqualTo("alpha-chunk");
            assertThat(hit.excerpt()).contains("threshold is 73");
        });
        assertThat(forbiddenRaw).isNull();
        assertThat(forbiddenFts).isEmpty();
        assertThat(repository.readRaw(
                fixture.correlation(), ALICE, stale, 0, 200, 200
        ).block(TIMEOUT)).isNull();
    }

    @Test
    void explicitGrantAllowsReadAndImmediateRevocationClosesEveryContentPath() {
        Fixture fixture = fixture(
                "shared",
                "alice-id",
                "7".repeat(64),
                "shared service tier is aurora-read",
                true,
                true
        );
        UUID granteeId = UUID.randomUUID();
        RequestIdentity grantee = new RequestIdentity(
                "renamed-grantee", granteeId.toString(), List.of(), List.of(), List.of(), List.of()
        );
        database.sql("""
                        INSERT INTO agent_source_grants(source_id, grantee_user_id, permission)
                        VALUES (:sourceId, :granteeUserId, 'READ')
                        """)
                .bind("sourceId", fixture.sourceId())
                .bind("granteeUserId", granteeId)
                .then()
                .block(TIMEOUT);

        assertThat(repository.readRaw(
                fixture.correlation(), grantee, fixture.handle(), 0, 200, 200
        ).block(TIMEOUT)).isNotNull();
        assertThat(repository.searchFts(
                fixture.correlation(), grantee, fixture.handle(), "aurora read", 3, 200, 200
        ).block(TIMEOUT)).isNotEmpty();

        database.sql("""
                        UPDATE agent_source_grants
                           SET revoked_at = now()
                         WHERE source_id = :sourceId
                           AND grantee_user_id = :granteeUserId
                        """)
                .bind("sourceId", fixture.sourceId())
                .bind("granteeUserId", granteeId)
                .then()
                .block(TIMEOUT);

        assertThat(repository.readRaw(
                fixture.correlation(), grantee, fixture.handle(), 0, 200, 200
        ).block(TIMEOUT)).isNull();
        assertThat(repository.searchRaw(
                fixture.correlation(), grantee, fixture.handle(), "aurora read", 3, 200, 200
        ).block(TIMEOUT)).isEmpty();
        assertThat(repository.searchFts(
                fixture.correlation(), grantee, fixture.handle(), "aurora read", 3, 200, 200
        ).block(TIMEOUT)).isEmpty();
    }

    @Test
    void rawFallbackHandlesIndexLagLateCheckpointNoMatchAndStrictPayloadBounds() {
        Fixture fixture = fixture(
                "lagged",
                "alice-id",
                "b".repeat(64),
                "prefix 😀 searchable-late-fact suffix " + "Ж".repeat(200),
                false,
                false
        );

        assertThat(repository.readRaw(
                fixture.correlation(), ALICE, fixture.handle(), 0, 100, 20
        ).block(TIMEOUT)).isNull();

        insertExtraction(fixture, "prefix 😀 searchable-late-fact suffix " + "Ж".repeat(200));
        List<SourceToolContentRepository.SearchHit> raw = repository.searchRaw(
                fixture.correlation(), ALICE, fixture.handle(), "searchable late fact", 2, 40, 24
        ).block(TIMEOUT);
        List<SourceToolContentRepository.SearchHit> absent = repository.searchRaw(
                fixture.correlation(), ALICE, fixture.handle(), "definitely-absent", 2, 40, 24
        ).block(TIMEOUT);
        SourceToolContentRepository.RawSlice bounded = repository.readRaw(
                fixture.correlation(), ALICE, fixture.handle(), 0, 100, 7
        ).block(TIMEOUT);

        assertThat(raw).isNotEmpty();
        assertThat(raw.getFirst().retrievalMethod()).isEqualTo(EvidenceRetrievalMethod.RAW);
        assertThat(raw.getFirst().excerpt().getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(24);
        assertThat(absent).isEmpty();
        assertThat(bounded.excerpt().getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(7);
        assertThat(bounded.chunkId()).startsWith("raw:0:");
    }

    @Test
    void sameNamedVersionsAndVectorSearchStayPinnedToExactVersionAndHash() {
        Fixture versionOne = fixture(
                "same-name-v1", "alice-id", "c".repeat(64),
                "old unique vector evidence", true, true
        );
        UUID versionTwoId = UUID.randomUUID();
        String versionTwoHash = "d".repeat(64);
        insertVersion(
                versionOne.sourceId(), versionTwoId, versionTwoHash,
                "new unique vector evidence", versionOne.correlation(), true, true, "same-name-v2-chunk"
        );
        SourceHandle versionTwo = handle(
                versionOne.sourceId(), versionTwoId, versionTwoHash, "same-name.txt", 100
        );

        SourceToolContentRepository.RawSlice oldRaw = repository.readRaw(
                versionOne.correlation(), ALICE, versionOne.handle(), 0, 100, 100
        ).block(TIMEOUT);
        SourceToolContentRepository.RawSlice newRaw = repository.readRaw(
                versionOne.correlation(), ALICE, versionTwo, 0, 100, 100
        ).block(TIMEOUT);

        EmbeddingModel embeddings = mock(EmbeddingModel.class);
        float[] vector = new float[1024];
        vector[0] = 1.0f;
        when(embeddings.embed("vector evidence")).thenReturn(vector);
        SourceToolContentRepository vectorRepository = new SourceToolContentRepository(
                database,
                Optional.of(embeddings)
        );
        List<SourceToolContentRepository.SearchHit> vectorHits = vectorRepository.searchVector(
                versionOne.correlation(), ALICE, versionTwo, "vector evidence", 2, 100, 100
        ).block(TIMEOUT);

        assertThat(oldRaw.excerpt()).contains("old unique").doesNotContain("new unique");
        assertThat(newRaw.excerpt()).contains("new unique").doesNotContain("old unique");
        assertThat(vectorHits).singleElement().satisfies(hit -> {
            assertThat(hit.chunkId()).isEqualTo("same-name-v2-chunk");
            assertThat(hit.retrievalMethod()).isEqualTo(EvidenceRetrievalMethod.VECTOR);
        });
    }

    @Test
    void activeBranchCannotReadSessionUniqueSourceBoundOnlyToInactiveBranch() {
        UUID session = UUID.randomUUID();
        UUID activeBranch = UUID.randomUUID();
        UUID inactiveBranch = UUID.randomUUID();
        UUID source = UUID.randomUUID();
        UUID version = UUID.randomUUID();
        String hash = "e".repeat(64);
        String content = "inactive branch secret must never cross the branch boundary";
        AgentRuntimeCorrelationIds activeCorrelation = correlation(session, activeBranch, UUID.randomUUID());
        SourceHandle handle = handle(source, version, hash, "inactive-only.txt", content.length());

        database.sql("""
                        INSERT INTO agent_sources(source_id, owner_id, access_scope)
                        VALUES (:sourceId, 'alice-id', 'OWNER')
                        """)
                .bind("sourceId", source)
                .then()
                .then(database.sql("""
                                INSERT INTO agent_chat_branches(branch_id, session_id, active)
                                VALUES (:activeBranch, :sessionId, TRUE),
                                       (:inactiveBranch, :sessionId, FALSE)
                                """)
                        .bind("activeBranch", activeBranch)
                        .bind("inactiveBranch", inactiveBranch)
                        .bind("sessionId", session)
                        .then())
                .then(database.sql("""
                                INSERT INTO agent_source_versions(version_id, source_id, content_hash, status)
                                VALUES (:versionId, :sourceId, :contentHash, 'READY')
                                """)
                        .bind("versionId", version)
                        .bind("sourceId", source)
                        .bind("contentHash", hash)
                        .then())
                .then(database.sql("""
                                INSERT INTO agent_session_artifact_bindings(
                                    session_id, branch_id, turn_id, source_id, version_id, active
                                ) VALUES (:sessionId, :inactiveBranch, :turnId, :sourceId, :versionId, TRUE)
                                """)
                        .bind("sessionId", session)
                        .bind("inactiveBranch", inactiveBranch)
                        .bind("turnId", UUID.randomUUID())
                        .bind("sourceId", source)
                        .bind("versionId", version)
                        .then())
                .then(database.sql("""
                                INSERT INTO agent_source_extraction_results(source_id, version_id, extracted_content)
                                VALUES (:sourceId, :versionId, :content)
                                """)
                        .bind("sourceId", source)
                        .bind("versionId", version)
                        .bind("content", content)
                        .then())
                .then(database.sql("""
                                INSERT INTO vector_store(id, content, metadata, embedding)
                                VALUES (
                                    :id, :content,
                                    CAST(:metadata AS jsonb), CAST(:embedding AS vector)
                                )
                                """)
                        .bind("id", UUID.randomUUID())
                        .bind("content", content)
                        .bind("metadata", """
                                {"source_id":"%s","version_id":"%s","content_hash":"%s","index_status":"INDEXED","chunkId":"inactive-only"}
                                """.formatted(source, version, hash).trim())
                        .bind("embedding", vectorLiteral())
                        .then())
                .block(TIMEOUT);

        EmbeddingModel embeddings = mock(EmbeddingModel.class);
        float[] vector = new float[1024];
        vector[0] = 1.0f;
        when(embeddings.embed("branch secret")).thenReturn(vector);
        SourceToolContentRepository vectorRepository = new SourceToolContentRepository(
                database,
                Optional.of(embeddings)
        );

        assertThat(repository.readRaw(activeCorrelation, ALICE, handle, 0, 200, 200).block(TIMEOUT)).isNull();
        assertThat(repository.searchRaw(activeCorrelation, ALICE, handle, "branch secret", 3, 200, 200)
                .block(TIMEOUT)).isEmpty();
        assertThat(repository.searchFts(activeCorrelation, ALICE, handle, "branch secret", 3, 200, 200)
                .block(TIMEOUT)).isEmpty();
        assertThat(vectorRepository.searchVector(activeCorrelation, ALICE, handle, "branch secret", 3, 200, 200)
                .block(TIMEOUT)).isEmpty();
    }

    @Test
    void acceptedTurnKeepsExactBranchScopeAfterSwitchButNewBranchCannotSeeIt() {
        Fixture acceptedOnA = fixture(
                "accepted-a", "alice-id", "9".repeat(64),
                "pinned fact remains available to the already accepted run", true, true
        );
        UUID branchB = UUID.randomUUID();
        database.sql("""
                        UPDATE agent_session_artifact_bindings
                           SET active = FALSE
                         WHERE session_id = :sessionId
                           AND branch_id = :branchA
                           AND turn_id = :turnA
                        """)
                .bind("sessionId", acceptedOnA.correlation().sessionId())
                .bind("branchA", acceptedOnA.correlation().branchId())
                .bind("turnA", acceptedOnA.correlation().turnId())
                .then()
                .then(database.sql("""
                                UPDATE agent_chat_branches
                                   SET active = FALSE
                                 WHERE session_id = :sessionId
                                   AND branch_id = :branchA
                                """)
                        .bind("sessionId", acceptedOnA.correlation().sessionId())
                        .bind("branchA", acceptedOnA.correlation().branchId())
                        .then())
                .then(database.sql("""
                                INSERT INTO agent_chat_branches(branch_id, session_id, active)
                                VALUES (:branchB, :sessionId, TRUE)
                                """)
                        .bind("branchB", branchB)
                        .bind("sessionId", acceptedOnA.correlation().sessionId())
                        .then())
                .block(TIMEOUT);

        AgentRuntimeCorrelationIds newFollowUpOnB = correlation(
                acceptedOnA.correlation().sessionId(),
                branchB,
                UUID.randomUUID()
        );

        assertThat(repository.readRaw(
                acceptedOnA.correlation(), ALICE, acceptedOnA.handle(), 0, 200, 200
        ).block(TIMEOUT)).isNotNull();
        assertThat(repository.searchFts(
                acceptedOnA.correlation(), ALICE, acceptedOnA.handle(), "pinned fact", 3, 200, 200
        ).block(TIMEOUT)).isNotEmpty();
        assertThat(repository.readRaw(
                newFollowUpOnB, ALICE, acceptedOnA.handle(), 0, 200, 200
        ).block(TIMEOUT)).isNull();
        assertThat(repository.searchFts(
                newFollowUpOnB, ALICE, acceptedOnA.handle(), "pinned fact", 3, 200, 200
        ).block(TIMEOUT)).isEmpty();
    }

    private Fixture fixture(
            String label,
            String owner,
            String hash,
            String content,
            boolean extraction,
            boolean indexed
    ) {
        UUID session = UUID.randomUUID();
        UUID branch = UUID.randomUUID();
        UUID turn = UUID.randomUUID();
        UUID source = UUID.randomUUID();
        UUID version = UUID.randomUUID();
        AgentRuntimeCorrelationIds correlation = correlation(session, branch, turn);
        database.sql("""
                        INSERT INTO agent_sources(source_id, owner_id, access_scope)
                        VALUES (:sourceId, :ownerId, 'OWNER')
                        """)
                .bind("sourceId", source)
                .bind("ownerId", owner)
                .then()
                .then(database.sql("""
                                INSERT INTO agent_chat_branches(branch_id, session_id, active)
                                VALUES (:branchId, :sessionId, TRUE)
                                """)
                        .bind("branchId", branch)
                        .bind("sessionId", session)
                        .then())
                .block(TIMEOUT);
        insertVersion(source, version, hash, content, correlation, extraction, indexed, label + "-chunk");
        return new Fixture(
                source,
                version,
                hash,
                correlation,
                handle(source, version, hash, label + ".txt", content.getBytes(StandardCharsets.UTF_8).length)
        );
    }

    private void insertVersion(
            UUID source,
            UUID version,
            String hash,
            String content,
            AgentRuntimeCorrelationIds correlation,
            boolean extraction,
            boolean indexed,
            String chunkId
    ) {
        database.sql("""
                        INSERT INTO agent_source_versions(version_id, source_id, content_hash, status)
                        VALUES (:versionId, :sourceId, :contentHash, 'READY')
                        """)
                .bind("versionId", version)
                .bind("sourceId", source)
                .bind("contentHash", hash)
                .then()
                .then(database.sql("""
                                INSERT INTO agent_session_artifact_bindings(
                                    session_id, branch_id, turn_id, source_id, version_id, active
                                ) VALUES (:sessionId, :branchId, :turnId, :sourceId, :versionId, TRUE)
                                """)
                        .bind("sessionId", correlation.sessionId())
                        .bind("branchId", correlation.branchId())
                        .bind("turnId", correlation.turnId())
                        .bind("sourceId", source)
                        .bind("versionId", version)
                        .then())
                .block(TIMEOUT);
        Fixture coordinates = new Fixture(
                source, version, hash, correlation,
                handle(source, version, hash, "source.txt", content.getBytes(StandardCharsets.UTF_8).length)
        );
        if (extraction) {
            insertExtraction(coordinates, content);
        }
        if (indexed) {
            String metadata = """
                    {"source_id":"%s","version_id":"%s","content_hash":"%s","index_status":"INDEXED","chunkId":"%s"}
                    """.formatted(source, version, hash, chunkId).trim();
            String vector = vectorLiteral();
            database.sql("""
                            INSERT INTO vector_store(id, content, metadata, embedding)
                            VALUES (:id, :content, CAST(:metadata AS jsonb), CAST(:embedding AS vector))
                            """)
                    .bind("id", UUID.randomUUID())
                    .bind("content", content)
                    .bind("metadata", metadata)
                    .bind("embedding", vector)
                    .then()
                    .block(TIMEOUT);
        }
    }

    private void insertExtraction(Fixture fixture, String content) {
        database.sql("""
                        INSERT INTO agent_source_extraction_results(source_id, version_id, extracted_content)
                        VALUES (:sourceId, :versionId, :content)
                        """)
                .bind("sourceId", fixture.sourceId())
                .bind("versionId", fixture.versionId())
                .bind("content", content)
                .then()
                .block(TIMEOUT);
    }

    private static SourceHandle handle(
            UUID source,
            UUID version,
            String hash,
            String name,
            long size
    ) {
        Instant created = Instant.parse("2026-07-10T00:00:00Z");
        return new SourceHandle(
                source, version, name, List.of(name), hash, "text/plain", size,
                SourceLifecycleStatus.READY, null, null, created, created.plusSeconds(1)
        );
    }

    private static AgentRuntimeCorrelationIds correlation(UUID session, UUID branch, UUID turn) {
        return AgentRuntimeCorrelationIds.forAcceptedTurn(
                        new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                                new AgentRuntimeCorrelationIds.SessionId(session),
                                new AgentRuntimeCorrelationIds.BranchId(branch),
                                new AgentRuntimeCorrelationIds.TurnId(turn)
                        ),
                        new AgentRuntimeCorrelationIds.TaskId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                        null,
                        null
                )
                .withNewToolCallId();
    }

    private static String vectorLiteral() {
        float[] vector = new float[1024];
        vector[0] = 1.0f;
        return Arrays.toString(vector);
    }

    private static Connection jdbcConnection() throws SQLException {
        return DriverManager.getConnection(
                postgres.getJdbcUrl(),
                postgres.getUsername(),
                postgres.getPassword()
        );
    }

    private static void applyMigration(Connection connection, String path) throws SQLException {
        try (InputStream stream = SourceToolContentRepositoryPostgresTest.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new IllegalStateException("Missing migration " + path);
            }
            execute(connection, new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private record Fixture(
            UUID sourceId,
            UUID versionId,
            String contentHash,
            AgentRuntimeCorrelationIds correlation,
            SourceHandle handle
    ) {
    }
}
