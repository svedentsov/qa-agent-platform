package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactoryOptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.DataScope;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.DefectCreateRequest;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.DefectDraft;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.DefectHandle;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.EvidenceIntegrity;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.EvidenceKind;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.EvidenceRef;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.ExternalDefectStatus;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.ProtectedArtifactRef;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.Severity;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class PlatformIssueDefectTrackerPostgresTest {

    private static final String NO_HASH = "0".repeat(64);

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform_j3_local_tracker")
            .withUsername("qa")
            .withPassword("qa");

    @BeforeAll
    static void migrate() throws Exception {
        try (Connection connection = connection()) {
            execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
            apply(connection, "V109__Create_issues_tables.sql");
            apply(connection, "V300__Create_agent_runtime_task_board.sql");
            apply(connection, "V315__Create_agent_task_workspaces.sql");
            apply(connection, "V366__Create_run_defect_retest_journey.sql");
            apply(connection, "V390__Create_local_j3_platform_defect_tracker.sql");
        }
    }

    @Test
    void atomicallyCreatesOneRealIssueReplaysAfterStatusChangeAndRejectsTampering()
            throws Exception {
        Fixture fixture = fixture("atomic");
        seedScope(fixture);
        PlatformIssueDefectTrackerGateway gateway = gateway(fixture, false);

        List<DefectHandle> handles = concurrently(8, () -> gateway
                .create(fixture.request()).block(Duration.ofSeconds(10)));
        assertThat(handles).doesNotContainNull().allMatch(handles.getFirst()::equals);
        DefectHandle handle = handles.getFirst();
        assertThat(handle.provider()).isEqualTo("platform-issues");
        assertThat(handle.trackerProject()).isEqualTo(fixture.projectId().toString());
        assertThat(count("issues", fixture.projectId())).isOne();
        assertThat(count("agent_workspace_j3_local_defect_bindings", fixture.workspaceId()))
                .isOne();
        assertIssueContent(fixture, handle);

        var official = gateway.fetchOfficial(handle).block(Duration.ofSeconds(10));
        assertThat(official).isNotNull();
        assertThat(official.status()).isEqualTo(ExternalDefectStatus.OPEN);
        assertThat(official.scopeHash()).isEqualTo(fixture.request().scope().scopeHash());
        assertThat(official.defectDraftHash()).isEqualTo(fixture.request().draft().draftHash());
        assertThat(official.evidence()).singleElement().satisfies(evidence -> {
            assertThat(evidence.kind()).isEqualTo(EvidenceKind.DEFECT_TRACKER);
            assertThat(evidence.integrity()).isEqualTo(EvidenceIntegrity.VERIFIED);
        });
        assertSqlState(() -> replayFunction(
                fixture, handle, fixture.request().requestedAt().plusSeconds(1)), "23505");

        execute("UPDATE issues SET status='RESOLVED' WHERE id='"
                + handle.externalDefectId() + "'");
        DefectHandle replayed = gateway.create(fixture.request()).block(Duration.ofSeconds(10));
        assertThat(replayed).isEqualTo(handle);
        var resolved = gateway.fetchOfficial(replayed).block(Duration.ofSeconds(10));
        assertThat(resolved).isNotNull();
        assertThat(resolved.handle().externalDefectId()).isEqualTo(handle.externalDefectId());
        assertThat(resolved.status()).isEqualTo(ExternalDefectStatus.RESOLVED);
        assertThat(resolved.recordDigest()).isEqualTo(official.recordDigest());
        var verifiedResolved = new DefectTrackerReceiptVerifier().verify(
                UUID.randomUUID(), fixture.request(), replayed, resolved);
        assertThat(verifiedResolved.handle().externalDefectId())
                .isEqualTo(handle.externalDefectId());
        assertThat(verifiedResolved.status()).isEqualTo(ExternalDefectStatus.RESOLVED);

        assertDirectBindingWritesAreRejected(fixture, handle);
        assertPublicFunctionExecutionWasRevoked();

        execute("UPDATE issues SET description='tampered' WHERE id='"
                + handle.externalDefectId() + "'");
        assertThatThrownBy(() -> gateway.create(fixture.request()).block(Duration.ofSeconds(10)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("J3_LOCAL_DEFECT_STORAGE_REJECTED");
        assertThatThrownBy(() -> gateway.fetchOfficial(handle).block(Duration.ofSeconds(10)))
                .isInstanceOf(SecurityException.class)
                .hasMessage("J3_LOCAL_DEFECT_OFFICIAL_BINDING_INVALID");
    }

    @Test
    void databaseRejectsForeignScopeForgedHashFutureTimeAndNonBugType() throws Exception {
        Fixture fixture = fixture("scope");
        seedScope(fixture);

        assertSqlState(() -> callFunction(
                fixture, "other-tenant", fixture.request().scope().scopeHash(),
                "BUG", fixture.request().requestedAt()), "42501");
        assertSqlState(() -> callFunction(
                fixture, fixture.request().scope().tenantId(), "f".repeat(64),
                "BUG", fixture.request().requestedAt()), "42501");
        assertSqlState(() -> callFunction(
                fixture, fixture.request().scope().tenantId(),
                fixture.request().scope().scopeHash(), "TASK",
                fixture.request().requestedAt()), "23514");
        assertSqlState(() -> callFunction(
                fixture, fixture.request().scope().tenantId(),
                fixture.request().scope().scopeHash(), "BUG",
                Instant.now().plus(Duration.ofMinutes(10))), "23514");

        assertThat(count("issues", fixture.projectId())).isZero();
        assertThat(count("agent_workspace_j3_local_defect_bindings", fixture.workspaceId()))
                .isZero();
    }

    @Test
    void gatewayRequiresExactServerReadProtectedContentAndFailsClosedOnAttachments() throws Exception {
        Fixture fixture = fixture("content");
        seedScope(fixture);
        PlatformIssueDefectTrackerGateway mismatched = gateway(fixture, true);

        assertThatThrownBy(() -> mismatched.create(fixture.request()).block(Duration.ofSeconds(10)))
                .isInstanceOf(SecurityException.class)
                .hasMessage("J3_LOCAL_DEFECT_PROTECTED_ARTIFACT_INVALID:TITLE");
        assertThat(count("issues", fixture.projectId())).isZero();

        ProtectedArtifactRef attachment = new ProtectedArtifactRef(
                "artifact:j3:attachment:" + fixture.workspaceId(), sha("attachment"),
                "application/octet-stream");
        DefectDraft source = fixture.request().draft();
        DefectDraft unhashed = new DefectDraft(
                source.scopeHash(), source.reproductionReceiptHash(), source.trackerProject(),
                source.issueType(), source.severity(), source.titleArtifact(),
                source.descriptionArtifact(), List.of(attachment), NO_HASH);
        DefectDraft withAttachment = new DefectDraft(
                unhashed.scopeHash(), unhashed.reproductionReceiptHash(),
                unhashed.trackerProject(), unhashed.issueType(), unhashed.severity(),
                unhashed.titleArtifact(), unhashed.descriptionArtifact(),
                unhashed.attachmentArtifacts(), DefectJourneyHashing.defectDraftHash(unhashed));
        DefectCreateRequest request = request(
                fixture.request().scope(), withAttachment,
                fixture.request().approvalHash(), fixture.request().requestedAt(),
                UUID.randomUUID(), "j3-local-attachment");

        assertThatThrownBy(() -> gateway(fixture, false).create(request)
                .block(Duration.ofSeconds(10)))
                .isInstanceOf(SecurityException.class)
                .hasMessage("J3_LOCAL_DEFECT_ATTACHMENT_TRUST_BOUNDARY_MISSING");
        assertThat(count("issues", fixture.projectId())).isZero();
    }

    private static PlatformIssueDefectTrackerGateway gateway(
            Fixture fixture,
            boolean tamperTitle
    ) {
        DefectProtectedArtifactContentPort content = (scope, reference, role) -> {
            String text = role == DefectProtectedArtifactContentPort.ContentRole.TITLE
                    ? fixture.title() : fixture.description();
            if (tamperTitle && role == DefectProtectedArtifactContentPort.ContentRole.TITLE) {
                text = text + " changed";
            }
            EvidenceRef evidence = new EvidenceRef(
                    UUID.nameUUIDFromBytes(("protected:" + reference.artifactId())
                            .getBytes(StandardCharsets.UTF_8)),
                    scope.scopeHash(), EvidenceKind.ARTIFACT, reference.contentHash(),
                    EvidenceIntegrity.VERIFIED, "protected-artifact-store",
                    reference.artifactId(), fixture.request().requestedAt().minusSeconds(1));
            return Mono.just(new DefectProtectedArtifactContentPort.ResolvedTextArtifact(
                    reference.artifactId(), reference.contentHash(), reference.mediaType(),
                    text, evidence));
        };
        OrchestrationTimeSource timeSource = () -> Instant.now();
        return new PlatformIssueDefectTrackerGateway(
                databaseClient(), timeSource,
                new ObjectMapper().findAndRegisterModules(), content);
    }

    private static Fixture fixture(String seed) {
        UUID projectId = UUID.nameUUIDFromBytes(("project:" + seed)
                .getBytes(StandardCharsets.UTF_8));
        UUID boardId = UUID.nameUUIDFromBytes(("board:" + seed)
                .getBytes(StandardCharsets.UTF_8));
        UUID workspaceId = UUID.nameUUIDFromBytes(("workspace:" + seed)
                .getBytes(StandardCharsets.UTF_8));
        UUID sessionId = UUID.nameUUIDFromBytes(("session:" + seed)
                .getBytes(StandardCharsets.UTF_8));
        Instant requestedAt = Instant.now().minusSeconds(30);
        DataScope scope = new DataScope("tenant-" + seed, projectId.toString(), workspaceId);
        String title = "Checkout regression " + seed;
        String description = "## Reproduction\n\nThe verified checkout scenario fails: " + seed;
        ProtectedArtifactRef titleRef = new ProtectedArtifactRef(
                "artifact:j3:title:" + workspaceId, sha(title), "text/plain");
        ProtectedArtifactRef descriptionRef = new ProtectedArtifactRef(
                "artifact:j3:description:" + workspaceId, sha(description), "text/markdown");
        DefectDraft unhashed = new DefectDraft(
                scope.scopeHash(), sha("reproduction:" + seed), projectId.toString(),
                "BUG", Severity.HIGH, titleRef, descriptionRef, List.of(), NO_HASH);
        DefectDraft draft = new DefectDraft(
                unhashed.scopeHash(), unhashed.reproductionReceiptHash(),
                unhashed.trackerProject(), unhashed.issueType(), unhashed.severity(),
                unhashed.titleArtifact(), unhashed.descriptionArtifact(),
                unhashed.attachmentArtifacts(), DefectJourneyHashing.defectDraftHash(unhashed));
        DefectCreateRequest request = request(
                scope, draft, sha("approval:" + seed), requestedAt,
                UUID.nameUUIDFromBytes(("request:" + seed).getBytes(StandardCharsets.UTF_8)),
                "j3-local-" + seed);
        return new Fixture(projectId, boardId, workspaceId, sessionId, title, description, request);
    }

    private static DefectCreateRequest request(
            DataScope scope,
            DefectDraft draft,
            String approvalHash,
            Instant requestedAt,
            UUID requestId,
            String idempotencyKey
    ) {
        DefectCreateRequest unhashed = new DefectCreateRequest(
                requestId, idempotencyKey, scope, draft, approvalHash,
                requestedAt, NO_HASH);
        return new DefectCreateRequest(
                unhashed.requestId(), unhashed.idempotencyKey(), unhashed.scope(),
                unhashed.draft(), unhashed.approvalHash(), unhashed.requestedAt(),
                DefectJourneyHashing.defectCreateRequestHash(unhashed));
    }

    private static void seedScope(Fixture fixture) throws SQLException {
        try (Connection connection = connection();
             PreparedStatement board = connection.prepareStatement("""
                     INSERT INTO agent_runtime_task_boards(
                         id,tenant_id,project_id,workspace_id,session_id,name
                     ) VALUES (?,?,?,?,?,?)
                     """);
             PreparedStatement workspace = connection.prepareStatement("""
                     INSERT INTO agent_task_workspaces(
                         id,task_board_id,status,repo_root,worktree_path,base_ref,
                         branch_name,runtime_mode_id,runtime_mode_fingerprint,
                         runtime_profile_status,runtime_profile_json
                     ) VALUES (?,?,'READY','/repo','/repo/j3','HEAD','agent/j3',
                               'AGENT_DEFAULT','profile-v1','FROZEN','{}')
                     """)) {
            board.setObject(1, fixture.boardId());
            board.setString(2, fixture.request().scope().tenantId());
            board.setObject(3, fixture.projectId());
            board.setString(4, fixture.workspaceId().toString());
            board.setObject(5, fixture.sessionId());
            board.setString(6, "J3 " + fixture.workspaceId());
            assertThat(board.executeUpdate()).isOne();
            workspace.setObject(1, fixture.workspaceId());
            workspace.setObject(2, fixture.boardId());
            assertThat(workspace.executeUpdate()).isOne();
        }
    }

    private static void callFunction(
            Fixture fixture,
            String tenantId,
            String scopeHash,
            String issueType,
            Instant requestedAt
    ) throws SQLException {
        try (Connection connection = connection();
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT * FROM create_local_j3_platform_defect(
                         ?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?
                     )
                     """)) {
            int index = 1;
            statement.setObject(index++, UUID.randomUUID());
            statement.setString(index++, "direct-" + UUID.randomUUID());
            statement.setString(index++, sha("request:" + UUID.randomUUID()));
            statement.setObject(index++, UUID.randomUUID());
            statement.setString(index++, tenantId);
            statement.setObject(index++, fixture.projectId());
            statement.setObject(index++, fixture.workspaceId());
            statement.setString(index++, scopeHash);
            statement.setString(index++, fixture.projectId().toString());
            statement.setString(index++, fixture.request().draft().draftHash());
            statement.setString(index++, fixture.request().approvalHash());
            statement.setString(index++, fixture.request().draft().reproductionReceiptHash());
            statement.setString(index++, issueType);
            statement.setString(index++, fixture.request().draft().severity().name());
            statement.setString(index++, fixture.title());
            statement.setString(index++, fixture.description());
            statement.setTimestamp(index, Timestamp.from(requestedAt));
            statement.executeQuery();
        }
    }

    private static void replayFunction(
            Fixture fixture,
            DefectHandle handle,
            Instant requestedAt
    ) throws SQLException {
        try (Connection connection = connection();
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT * FROM create_local_j3_platform_defect(
                         ?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?
                     )
                     """)) {
            int index = 1;
            statement.setObject(index++, fixture.request().requestId());
            statement.setString(index++, fixture.request().idempotencyKey());
            statement.setString(index++, fixture.request().requestHash());
            statement.setObject(index++, UUID.fromString(handle.externalDefectId()));
            statement.setString(index++, fixture.request().scope().tenantId());
            statement.setObject(index++, fixture.projectId());
            statement.setObject(index++, fixture.workspaceId());
            statement.setString(index++, fixture.request().scope().scopeHash());
            statement.setString(index++, fixture.projectId().toString());
            statement.setString(index++, fixture.request().draft().draftHash());
            statement.setString(index++, fixture.request().approvalHash());
            statement.setString(index++, fixture.request().draft().reproductionReceiptHash());
            statement.setString(index++, fixture.request().draft().issueType());
            statement.setString(index++, fixture.request().draft().severity().name());
            statement.setString(index++, fixture.title());
            statement.setString(index++, fixture.description());
            statement.setTimestamp(index, Timestamp.from(requestedAt));
            statement.executeQuery();
        }
    }

    private static void assertDirectBindingWritesAreRejected(
            Fixture fixture,
            DefectHandle handle
    ) throws Exception {
        UUID spoofedRequestId = UUID.randomUUID();
        try (Connection connection = connection(); Statement context = connection.createStatement();
             PreparedStatement insert = connection.prepareStatement("""
                     INSERT INTO agent_workspace_j3_local_defect_bindings(
                         request_id,idempotency_key,request_hash,issue_id,tenant_id,
                         project_id,workspace_id,scope_hash,tracker_project,
                         defect_draft_hash,approval_hash,reproduction_receipt_hash,
                         issue_type,severity,title_hash,description_hash,
                         record_json,record_digest,requested_at,created_at
                     ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                     """)) {
            context.execute("SELECT set_config('app.j3_local_defect_binding_insert_id','"
                    + spoofedRequestId + "',false)");
            int index = 1;
            insert.setObject(index++, spoofedRequestId);
            insert.setString(index++, "spoofed-binding");
            insert.setString(index++, sha("spoofed-request"));
            insert.setObject(index++, UUID.fromString(handle.externalDefectId()));
            insert.setString(index++, fixture.request().scope().tenantId());
            insert.setObject(index++, fixture.projectId());
            insert.setObject(index++, fixture.workspaceId());
            insert.setString(index++, fixture.request().scope().scopeHash());
            insert.setString(index++, fixture.projectId().toString());
            insert.setString(index++, fixture.request().draft().draftHash());
            insert.setString(index++, fixture.request().approvalHash());
            insert.setString(index++, fixture.request().draft().reproductionReceiptHash());
            insert.setString(index++, "BUG");
            insert.setString(index++, "HIGH");
            insert.setString(index++, sha(fixture.title()));
            insert.setString(index++, sha(fixture.description()));
            insert.setString(index++, "{}");
            insert.setString(index++, sha("{}"));
            insert.setTimestamp(index++, Timestamp.from(fixture.request().requestedAt()));
            insert.setTimestamp(index, Timestamp.from(fixture.request().requestedAt()));
            assertSqlState(insert::executeUpdate, "42501");
        }

        assertSqlState(() -> execute("""
                UPDATE agent_workspace_j3_local_defect_bindings
                SET severity='LOW'
                WHERE issue_id='%s'
                """.formatted(handle.externalDefectId())), "23514");
        assertSqlState(() -> execute("""
                DELETE FROM agent_workspace_j3_local_defect_bindings
                WHERE issue_id='%s'
                """.formatted(handle.externalDefectId())), "23514");
        assertSqlState(() -> execute(
                "TRUNCATE agent_workspace_j3_local_defect_bindings"), "23514");
    }

    private static void assertPublicFunctionExecutionWasRevoked() throws SQLException {
        try (Connection connection = connection(); PreparedStatement statement =
                     connection.prepareStatement("""
                         SELECT count(*)
                         FROM information_schema.routine_privileges
                         WHERE routine_schema='public'
                           AND routine_name IN (
                               'create_local_j3_platform_defect',
                               'guard_local_j3_defect_binding_insert'
                           )
                           AND grantee='PUBLIC'
                           AND privilege_type='EXECUTE'
                         """); ResultSet result = statement.executeQuery()) {
            assertThat(result.next()).isTrue();
            assertThat(result.getLong(1)).isZero();
        }
    }

    private static void assertIssueContent(Fixture fixture, DefectHandle handle)
            throws SQLException {
        try (Connection connection = connection(); PreparedStatement statement =
                     connection.prepareStatement("""
                         SELECT project_id,title,description,type,status
                         FROM issues WHERE id=?
                         """)) {
            statement.setObject(1, UUID.fromString(handle.externalDefectId()));
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                assertThat(result.getObject("project_id", UUID.class))
                        .isEqualTo(fixture.projectId());
                assertThat(result.getString("title")).isEqualTo(fixture.title());
                assertThat(result.getString("description")).isEqualTo(fixture.description());
                assertThat(result.getString("type")).isEqualTo("BUG");
                assertThat(result.getString("status")).isEqualTo("OPEN");
            }
        }
    }

    private static long count(String table, UUID scopeId) throws SQLException {
        String column = "issues".equals(table) ? "project_id" : "workspace_id";
        try (Connection connection = connection(); PreparedStatement statement =
                     connection.prepareStatement(
                             "SELECT count(*) FROM " + table + " WHERE " + column + "=?")) {
            statement.setObject(1, scopeId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getLong(1);
            }
        }
    }

    private static <T> List<T> concurrently(int count, SqlSupplier<T> supplier)
            throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(count);
        CountDownLatch ready = new CountDownLatch(count);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int index = 0; index < count; index++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return supplier.get();
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<T> result = new ArrayList<>();
            for (Future<T> future : futures) {
                result.add(future.get(20, TimeUnit.SECONDS));
            }
            return List.copyOf(result);
        } finally {
            executor.shutdownNow();
        }
    }

    private static DatabaseClient databaseClient() {
        ConnectionFactoryOptions options = ConnectionFactoryOptions.builder()
                .option(ConnectionFactoryOptions.DRIVER, "postgresql")
                .option(ConnectionFactoryOptions.HOST, postgres.getHost())
                .option(ConnectionFactoryOptions.PORT,
                        postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT))
                .option(ConnectionFactoryOptions.DATABASE, postgres.getDatabaseName())
                .option(ConnectionFactoryOptions.USER, postgres.getUsername())
                .option(ConnectionFactoryOptions.PASSWORD, postgres.getPassword())
                .build();
        return DatabaseClient.create(ConnectionFactories.get(options));
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = connection()) {
            execute(connection, sql);
        }
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static void apply(Connection connection, String migration)
            throws IOException, SQLException {
        try (var stream = PlatformIssueDefectTrackerPostgresTest.class
                .getResourceAsStream("/db/migration/" + migration)) {
            if (stream == null) {
                throw new IOException("Migration not found: " + migration);
            }
            execute(connection, new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private static void assertSqlState(SqlAction action, String expected) {
        assertThatThrownBy(action::run)
                .isInstanceOf(SQLException.class)
                .satisfies(error -> assertThat(((SQLException) error).getSQLState())
                        .isEqualTo(expected));
    }

    private static String sha(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private record Fixture(
            UUID projectId,
            UUID boardId,
            UUID workspaceId,
            UUID sessionId,
            String title,
            String description,
            DefectCreateRequest request
    ) {
    }

    @FunctionalInterface
    private interface SqlSupplier<T> {
        T get() throws Exception;
    }

    @FunctionalInterface
    private interface SqlAction {
        void run() throws Exception;
    }
}
