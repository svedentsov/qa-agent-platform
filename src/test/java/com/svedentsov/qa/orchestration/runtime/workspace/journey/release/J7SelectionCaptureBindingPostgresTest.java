package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.J7OperationalPostgresFixture.CANDIDATE_ID;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.JourneySource;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@Testcontainers(disabledWithoutDocker = true)
class J7SelectionCaptureBindingPostgresTest {

    private static final DockerImageName PGVECTOR_IMAGE = DockerImageName
        .parse("pgvector/pgvector:pg16")
        .asCompatibleSubstituteFor("postgres");

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(PGVECTOR_IMAGE)
        .withDatabaseName("qa_agent_platform")
        .withUsername("qa")
        .withPassword("qa");

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void bindsExactCaptureRejectsMixedAndLegacySelectionsAndPreservesReplay() throws Exception {
        migrate();
        J7OperationalPostgresFixture fixture =
            new J7OperationalPostgresFixture(postgres, mapper);
        Instant startedAt = Instant.now().minus(Duration.ofHours(3))
            .truncatedTo(ChronoUnit.SECONDS);

        J7OperationalPostgresFixture.Scope scope;
        J7OperationalPostgresFixture.ReleaseRun releaseRun;
        J7OperationalPostgresFixture.CapturedSelectionContext captured;
        Map<JourneySource, UUID> sourceRuns;
        Map<JourneySource, UUID> otherSourceRuns;
        try (Connection connection = fixture.connection()) {
            scope = fixture.seedWorkspace(connection, "j7-v407-requester");
            sourceRuns = fixture.seedCompleteSourceRuns(connection, scope, startedAt);
            otherSourceRuns = fixture.seedCompleteSourceRuns(
                connection, scope, startedAt.plusSeconds(1_000));
            releaseRun = fixture.seedReleaseRun(
                connection, scope, startedAt.plusSeconds(2_000), "j7-v407-requester");
            captured = fixture.captureSelectionContext(
                connection, scope, sourceRuns, "j7-v407-requester", "j7-v407-capture");
            fixture.captureSelectionContext(
                connection, scope, otherSourceRuns,
                "j7-v407-requester", "j7-v407-other-capture");
        }

        ReleaseEvidenceSelectionRegistry registry = new ReleaseEvidenceSelectionRegistry(
            fixture.databaseClient(), mapper);
        ReleaseEvidenceSelectionRegistry.RegistrationCommand command = fixture.registration(
            scope, releaseRun, captured, sourceRuns, CANDIDATE_ID);
        ReleaseEvidenceSelectionRegistry.RegisteredSelection first =
            registry.register(command).block();
        assertThat(first).isNotNull();
        assertThat(first.createdNew()).isTrue();

        try (Connection connection = fixture.connection()) {
            assertThat(fixture.count(connection, """
                SELECT COUNT(*)
                FROM agent_release_evidence_selection_capture_bindings
                WHERE selection_id = ? AND capture_id = ?
                """, first.selectionId(), captured.captureId())).isEqualTo(1);
            assertThat(fixture.count(connection, """
                SELECT COUNT(*)
                FROM agent_release_evidence_selection_capture_runs linked
                JOIN agent_j7_release_context_source_runs captured_run
                  ON captured_run.capture_id = linked.capture_id
                 AND captured_run.journey_source = linked.journey_source
                 AND captured_run.source_run_id = linked.source_run_id
                 AND captured_run.run_receipt_set_hash = linked.run_receipt_set_hash
                WHERE linked.selection_id = ?
                  AND linked.capture_id = ?
                  AND linked.run_receipt_set_hash =
                      agent_j7_source_run_receipt_set_hash(linked.source_run_id)
                """, first.selectionId(), captured.captureId())).isEqualTo(6);
        }

        ReleaseEvidenceSelectionRegistry.RegisteredSelection replay = registry.register(
            fixture.registration(scope, releaseRun, captured, sourceRuns, CANDIDATE_ID)).block();
        assertThat(replay).isNotNull();
        assertThat(replay.selectionId()).isEqualTo(first.selectionId());
        assertThat(replay.createdNew()).isFalse();

        Throwable mixed = catchThrowable(() -> registry.register(fixture.registration(
            scope, releaseRun, captured, otherSourceRuns, CANDIDATE_ID)).block());
        assertThat(mixed).isNotNull();
        try (Connection connection = fixture.connection()) {
            assertThat(fixture.count(connection,
                "SELECT COUNT(*) FROM agent_release_evidence_selection_capture_bindings"))
                .isEqualTo(1);
            assertMutationRejected(connection, """
                UPDATE agent_release_evidence_selection_capture_bindings
                SET bound_at = bound_at WHERE selection_id = ?
                """, first.selectionId());
            assertMutationRejected(connection, """
                DELETE FROM agent_release_evidence_selection_capture_runs
                WHERE selection_id = ?
                """, first.selectionId());
        }

        assertLegacyUnboundReplayIsRejected(fixture, registry, startedAt.plusSeconds(4_000));
    }

    private void assertLegacyUnboundReplayIsRejected(
        J7OperationalPostgresFixture fixture,
        ReleaseEvidenceSelectionRegistry registry,
        Instant startedAt
    ) throws Exception {
        J7OperationalPostgresFixture.Scope scope;
        J7OperationalPostgresFixture.ReleaseRun releaseRun;
        J7OperationalPostgresFixture.CapturedSelectionContext captured;
        Map<JourneySource, UUID> runs;
        try (Connection connection = fixture.connection()) {
            scope = fixture.seedWorkspace(connection, "j7-v407-legacy");
            runs = fixture.seedCompleteSourceRuns(connection, scope, startedAt);
            releaseRun = fixture.seedReleaseRun(
                connection, scope, startedAt.plusSeconds(1_000), "j7-v407-legacy");
            captured = fixture.captureSelectionContext(
                connection, scope, runs, "j7-v407-legacy", "j7-v407-legacy-capture");
        }
        ReleaseEvidenceSelectionRegistry.RegistrationCommand command = fixture.registration(
            scope, releaseRun, captured, runs, CANDIDATE_ID);

        try (Connection connection = fixture.connection()) {
            execute(connection, """
                ALTER TABLE agent_release_evidence_selections
                DISABLE TRIGGER trg_agent_release_selection_capture_complete
                """);
            try {
                callUnboundV396(connection, command);
            } finally {
                execute(connection, """
                    ALTER TABLE agent_release_evidence_selections
                    ENABLE TRIGGER trg_agent_release_selection_capture_complete
                    """);
            }
            assertThat(fixture.count(connection, """
                SELECT COUNT(*)
                FROM agent_release_evidence_selection_capture_bindings
                WHERE selection_id = ?
                """, command.selectionId())).isZero();
        }

        ReleaseContracts.ReleaseScope releaseScope = new ReleaseContracts.ReleaseScope(
            scope.tenantId(), scope.projectId(), scope.workspaceId(), scope.boardId(),
            scope.rootTaskId(), J7OperationalPostgresFixture.RELEASE_ID,
            J7OperationalPostgresFixture.RELEASE_VERSION, CANDIDATE_ID,
            J7OperationalPostgresFixture.ENVIRONMENT, captured.sourceRevision());
        ReleaseContracts.EvidenceReadResult legacyRead = registry.read(
            JourneySource.J1_REQUIREMENTS,
            new ReleaseContracts.EvidenceQuery(
                releaseScope, captured.asOf(), ReleaseGatePolicy.POLICY_VERSION,
                "a".repeat(64)))
            .block();
        assertThat(legacyRead).isNotNull();
        assertThat(legacyRead.status()).isNotEqualTo(ReleaseContracts.ReadStatus.PRESENT);

        Throwable rejected = catchThrowable(() -> registry.register(command).block());
        assertThat(rejected).isNotNull();
        try (Connection connection = fixture.connection()) {
            assertThat(fixture.count(connection, """
                SELECT COUNT(*)
                FROM agent_release_evidence_selection_capture_bindings
                WHERE selection_id = ?
                """, command.selectionId())).isZero();
        }
    }

    private void callUnboundV396(
        Connection connection,
        ReleaseEvidenceSelectionRegistry.RegistrationCommand value
    ) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT *
                FROM register_agent_release_evidence_selection_v396_unbound(
                    ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)
                """)) {
            int index = 1;
            statement.setObject(index++, value.selectionId());
            statement.setObject(index++, value.workspaceId());
            statement.setObject(index++, value.releaseRunId());
            statement.setObject(index++, value.releaseStepId());
            statement.setString(index++, value.tenantId());
            statement.setObject(index++, value.projectId());
            statement.setObject(index++, value.sessionId());
            statement.setString(index++, value.releaseId());
            statement.setString(index++, value.releaseVersion());
            statement.setString(index++, value.candidateId());
            statement.setString(index++, value.environment());
            statement.setString(index++, value.sourceRevision());
            statement.setTimestamp(index++, java.sql.Timestamp.from(value.asOf()));
            statement.setObject(index++, value.candidateArtifactId());
            statement.setString(index++, value.candidateArtifactHash());
            statement.setObject(index++, value.evidenceArtifactId());
            statement.setString(index++, value.evidenceArtifactHash());
            statement.setString(index, mapper.writeValueAsString(value.sourceRunIds()));
            try (var result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
            }
        }
    }

    private void assertMutationRejected(
        Connection connection,
        String sql,
        Object value
    ) {
        Throwable error = catchThrowable(() -> {
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setObject(1, value);
                statement.executeUpdate();
            }
        });
        assertThat(error).isInstanceOf(SQLException.class);
        assertThat(((SQLException) error).getSQLState()).isEqualTo("23514");
    }

    private void execute(Connection connection, String sql) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.execute();
        }
    }

    private void migrate() {
        Flyway.configure()
            .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
            .locations("classpath:db/migration")
            .baselineOnMigrate(true)
            .load()
            .migrate();
    }
}
