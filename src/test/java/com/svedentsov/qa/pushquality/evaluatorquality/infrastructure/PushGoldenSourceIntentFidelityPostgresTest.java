package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Isolated PostgreSQL contract test for V870. It seeds only IDs, statuses and
 * hashes; no source, oracle or model payload is created or written to files.
 */
@Tag("push-quality-postgres")
class PushGoldenSourceIntentFidelityPostgresTest {
    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>("postgres:16-alpine");
    private static final String EVALUATOR = "RULE";
    private static final String CONTENT_HASH = "a".repeat(64);
    private static final String EVIDENCE_A_HASH = "b".repeat(64);
    private static final String EVIDENCE_B_HASH = "c".repeat(64);

    @BeforeAll
    static void start() throws Exception {
        POSTGRES.start();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute(schema());
            try (InputStream input = new ClassPathResource(
                "db/migration/V870__Add_golden_source_intent_fidelity.sql"
            ).getInputStream()) {
                statement.execute(new String(input.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @BeforeEach
    void reset() throws Exception {
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("""
                TRUNCATE TABLE
                    push_quality_golden_source_intent_observations_v870,
                    push_quality_golden_dataset_readiness_assessments,
                    push_quality_golden_dataset_annotation_units,
                    push_quality_golden_dataset_participants,
                    project_memberships,
                    iam_users,
                    push_quality_golden_provenance_source_intents,
                    push_quality_golden_provenance_intent_maps,
                    push_quality_golden_provenance_source_datasets,
                    push_quality_golden_provenance_events,
                    push_quality_golden_dataset_source_items,
                    push_quality_golden_dataset_waves,
                    push_quality_golden_datasets,
                    push_quality_golden_programs
                """);
        }
    }

    @Test
    void permitsReadinessOnlyAfterTwoCurrentDistinctLocalHumanMatches() throws Exception {
        try (Connection connection = jdbc()) {
            Fixture fixture = seed(connection, false);
            insertObservation(connection, fixture, fixture.targetWave(), "REVIEWER_A", "MATCH");
            insertObservation(connection, fixture, fixture.targetWave(), "REVIEWER_B", "MATCH");

            assertThat(passes(connection, fixture, fixture.targetWave())).isTrue();
            insertReadiness(connection, fixture, fixture.targetWave());
            assertThat(readinessCount(connection)).isEqualTo(1);
        }
    }

    @Test
    void absenceBlocksReadiness() throws Exception {
        try (Connection connection = jdbc()) {
            Fixture fixture = seed(connection, false);
            assertBlocked(connection, fixture, fixture.targetWave());
        }
    }

    @Test
    void duplicateReviewerObservationBlocksReadiness() throws Exception {
        try (Connection connection = jdbc()) {
            Fixture fixture = seed(connection, false);
            insertObservation(connection, fixture, fixture.targetWave(), "REVIEWER_A", "MATCH");

            assertThatThrownBy(() -> insertObservation(
                connection,
                fixture,
                fixture.targetWave(),
                "REVIEWER_A",
                "MATCH"
            )).isInstanceOf(SQLException.class);

            assertBlocked(connection, fixture, fixture.targetWave());
        }
    }

    @Test
    void revokedReviewerBlocksReadinessEvenAfterTwoStoredMatches() throws Exception {
        try (Connection connection = jdbc()) {
            Fixture fixture = seed(connection, false);
            insertObservation(connection, fixture, fixture.targetWave(), "REVIEWER_A", "MATCH");
            insertObservation(connection, fixture, fixture.targetWave(), "REVIEWER_B", "MATCH");
            update(
                connection,
                "UPDATE project_memberships SET revoked_at = clock_timestamp() WHERE id = ?",
                fixture.reviewerAMembership()
            );

            assertBlocked(connection, fixture, fixture.targetWave());
        }
    }

    @Test
    void mismatchBlocksReadiness() throws Exception {
        try (Connection connection = jdbc()) {
            Fixture fixture = seed(connection, false);
            insertObservation(connection, fixture, fixture.targetWave(), "REVIEWER_A", "MATCH");
            insertObservation(connection, fixture, fixture.targetWave(), "REVIEWER_B", "MISMATCH");

            assertBlocked(connection, fixture, fixture.targetWave());
        }
    }

    @Test
    void observationsFromAnotherWaveCannotProveTheTargetWave() throws Exception {
        try (Connection connection = jdbc()) {
            Fixture fixture = seed(connection, true);
            insertObservation(connection, fixture, fixture.otherWave(), "REVIEWER_A", "MATCH");
            insertObservation(connection, fixture, fixture.otherWave(), "REVIEWER_B", "MATCH");

            assertThat(passes(connection, fixture, fixture.otherWave())).isTrue();
            assertBlocked(connection, fixture, fixture.targetWave());
        }
    }

    private static void assertBlocked(
        Connection connection,
        Fixture fixture,
        UUID waveId
    ) throws Exception {
        assertThat(passes(connection, fixture, waveId)).isFalse();
        assertThatThrownBy(() -> insertReadiness(connection, fixture, waveId))
            .isInstanceOf(SQLException.class)
            .hasMessageContaining("SOURCE_INTENT_FIDELITY_NOT_REACHED");
        assertThat(readinessCount(connection)).isZero();
    }

    private static Fixture seed(Connection connection, boolean includeOtherWave)
        throws Exception {
        Fixture fixture = Fixture.create(includeOtherWave);
        update(connection, """
            INSERT INTO push_quality_golden_programs(id, project_id)
            VALUES (?, ?)
            """, fixture.programId(), fixture.projectId());
        update(connection, """
            INSERT INTO push_quality_golden_datasets(
                id, program_id, project_id, evaluator_code, aggregate_revision
            ) VALUES (?, ?, ?, ?, ?)
            """, fixture.datasetId(), fixture.programId(), fixture.projectId(), EVALUATOR, 7L);
        insertWave(connection, fixture.targetWave(), fixture, 3L);
        insertAnnotationUnit(connection, fixture.targetWave(), fixture);
        if (fixture.otherWave() != null) {
            insertWave(connection, fixture.otherWave(), fixture, 5L);
            insertAnnotationUnit(connection, fixture.otherWave(), fixture);
        }
        update(connection, """
            INSERT INTO push_quality_golden_dataset_source_items(
                id, golden_dataset_id, project_id, evaluator_code, import_id,
                eligibility_status, content_sha256
            ) VALUES (?, ?, ?, ?, ?, 'ELIGIBLE', ?)
            """, fixture.sourceItemId(), fixture.datasetId(), fixture.projectId(),
            EVALUATOR, fixture.importId(), CONTENT_HASH);
        update(connection, """
            INSERT INTO push_quality_golden_provenance_events(
                id, project_id, program_id, golden_dataset_id, kind
            ) VALUES (?, ?, ?, ?, 'SOURCE_DATASET')
            """, fixture.datasetEventId(), fixture.projectId(), fixture.programId(), fixture.datasetId());
        update(connection, """
            INSERT INTO push_quality_golden_provenance_source_datasets(event_id, import_id)
            VALUES (?, ?)
            """, fixture.datasetEventId(), fixture.importId());
        update(connection, """
            INSERT INTO push_quality_golden_provenance_events(
                id, project_id, program_id, golden_dataset_id, kind
            ) VALUES (?, ?, ?, ?, 'SOURCE_INTENTS')
            """, fixture.intentEventId(), fixture.projectId(), fixture.programId(), fixture.datasetId());
        update(connection, """
            INSERT INTO push_quality_golden_provenance_intent_maps(event_id, dataset_event_id)
            VALUES (?, ?)
            """, fixture.intentEventId(), fixture.datasetEventId());
        update(connection, """
            INSERT INTO push_quality_golden_provenance_source_intents(
                event_id, ordinal, source_item_id, requested_intent
            ) VALUES (?, 1, ?, ?)
            """, fixture.intentEventId(), fixture.sourceItemId(), UUID.randomUUID().toString());
        insertReviewer(
            connection,
            fixture,
            fixture.reviewerAUser(),
            fixture.reviewerAMembership(),
            "REVIEWER_A"
        );
        insertReviewer(
            connection,
            fixture,
            fixture.reviewerBUser(),
            fixture.reviewerBMembership(),
            "REVIEWER_B"
        );
        return fixture;
    }

    private static void insertWave(
        Connection connection,
        UUID waveId,
        Fixture fixture,
        long revision
    ) throws Exception {
        update(connection, """
            INSERT INTO push_quality_golden_dataset_waves(
                id, golden_dataset_id, project_id, evaluator_code,
                source_purpose, aggregate_revision
            ) VALUES (?, ?, ?, ?, 'INDEPENDENT_SOURCE', ?)
            """, waveId, fixture.datasetId(), fixture.projectId(), EVALUATOR, revision);
    }

    private static void insertAnnotationUnit(
        Connection connection,
        UUID waveId,
        Fixture fixture
    ) throws Exception {
        update(connection, """
            INSERT INTO push_quality_golden_dataset_annotation_units(
                wave_id, golden_dataset_id, project_id, evaluator_code,
                source_item_id, execution_candidate_id
            ) VALUES (?, ?, ?, ?, ?, NULL)
            """, waveId, fixture.datasetId(), fixture.projectId(), EVALUATOR, fixture.sourceItemId());
    }

    private static void insertReviewer(
        Connection connection,
        Fixture fixture,
        UUID userId,
        UUID membershipId,
        String role
    ) throws Exception {
        update(connection, """
            INSERT INTO iam_users(
                id, account_type, identity_source, status, interactive_login_allowed
            ) VALUES (?, 'HUMAN', 'LOCAL', 'ACTIVE', TRUE)
            """, userId);
        update(connection, """
            INSERT INTO project_memberships(id, project_id, user_id, revoked_at)
            VALUES (?, ?, ?, NULL)
            """, membershipId, fixture.projectId(), userId);
        update(connection, """
            INSERT INTO push_quality_golden_dataset_participants(
                id, golden_dataset_id, project_id, evaluator_code, membership_id,
                participant_user_id, participant_role, principal_type, revoked_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, 'HUMAN', NULL)
            """, UUID.randomUUID(), fixture.datasetId(), fixture.projectId(), EVALUATOR,
            membershipId, userId, role);
    }

    private static void insertObservation(
        Connection connection,
        Fixture fixture,
        UUID waveId,
        String role,
        String verdict
    ) throws Exception {
        boolean reviewerA = "REVIEWER_A".equals(role);
        update(connection, """
            INSERT INTO push_quality_golden_source_intent_observations_v870(
                id, project_id, program_id, golden_dataset_id, evaluator_code,
                wave_id, source_item_id, intent_event_id, observer_user_id,
                observer_role, verdict, observed_content_sha256, evidence_hash,
                expected_dataset_revision, expected_wave_revision, finality, observed_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'FINAL', clock_timestamp())
            """, UUID.randomUUID(), fixture.projectId(), fixture.programId(), fixture.datasetId(),
            EVALUATOR, waveId, fixture.sourceItemId(), fixture.intentEventId(),
            reviewerA ? fixture.reviewerAUser() : fixture.reviewerBUser(), role, verdict,
            CONTENT_HASH, reviewerA ? EVIDENCE_A_HASH : EVIDENCE_B_HASH, 7L,
            fixture.waveRevision(waveId));
    }

    private static boolean passes(Connection connection, Fixture fixture, UUID waveId)
        throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("""
            SELECT public.push_quality_golden_source_intent_fidelity_passes_v870(
                ?, ?, ?, ?
            )
            """)) {
            statement.setObject(1, fixture.projectId());
            statement.setObject(2, fixture.programId());
            statement.setObject(3, fixture.datasetId());
            statement.setObject(4, waveId);
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                return rows.getBoolean(1);
            }
        }
    }

    private static void insertReadiness(
        Connection connection,
        Fixture fixture,
        UUID waveId
    ) throws Exception {
        update(connection, """
            INSERT INTO push_quality_golden_dataset_readiness_assessments(
                id, golden_dataset_id, project_id, evaluator_code, wave_id
            ) VALUES (?, ?, ?, ?, ?)
            """, UUID.randomUUID(), fixture.datasetId(), fixture.projectId(), EVALUATOR, waveId);
    }

    private static long readinessCount(Connection connection) throws Exception {
        try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(
            "SELECT count(*) FROM push_quality_golden_dataset_readiness_assessments"
        )) {
            assertThat(rows.next()).isTrue();
            return rows.getLong(1);
        }
    }

    private static void update(Connection connection, String sql, Object... values)
        throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < values.length; index++) {
                statement.setObject(index + 1, values[index]);
            }
            statement.executeUpdate();
        }
    }

    private static Connection jdbc() throws SQLException {
        return java.sql.DriverManager.getConnection(
            POSTGRES.getJdbcUrl(),
            POSTGRES.getUsername(),
            POSTGRES.getPassword()
        );
    }

    private static String schema() {
        return """
            CREATE TABLE push_quality_golden_programs (
                id UUID NOT NULL,
                project_id UUID NOT NULL,
                PRIMARY KEY (id),
                UNIQUE (id, project_id)
            );
            CREATE TABLE push_quality_golden_datasets (
                id UUID PRIMARY KEY,
                program_id UUID NOT NULL,
                project_id UUID NOT NULL,
                evaluator_code VARCHAR(120) NOT NULL,
                aggregate_revision BIGINT NOT NULL,
                UNIQUE (id, project_id, evaluator_code)
            );
            CREATE TABLE push_quality_golden_dataset_waves (
                id UUID PRIMARY KEY,
                golden_dataset_id UUID NOT NULL,
                project_id UUID NOT NULL,
                evaluator_code VARCHAR(120) NOT NULL,
                source_purpose VARCHAR(32) NOT NULL,
                aggregate_revision BIGINT NOT NULL,
                UNIQUE (id, golden_dataset_id, project_id, evaluator_code)
            );
            CREATE TABLE push_quality_golden_dataset_source_items (
                id UUID PRIMARY KEY,
                golden_dataset_id UUID NOT NULL,
                project_id UUID NOT NULL,
                evaluator_code VARCHAR(120) NOT NULL,
                import_id UUID NOT NULL,
                eligibility_status VARCHAR(24) NOT NULL,
                content_sha256 CHAR(64) NOT NULL,
                UNIQUE (id, golden_dataset_id, project_id, evaluator_code)
            );
            CREATE TABLE push_quality_golden_dataset_annotation_units (
                wave_id UUID NOT NULL,
                golden_dataset_id UUID NOT NULL,
                project_id UUID NOT NULL,
                evaluator_code VARCHAR(120) NOT NULL,
                source_item_id UUID NOT NULL,
                execution_candidate_id UUID
            );
            CREATE TABLE push_quality_golden_provenance_events (
                id UUID PRIMARY KEY,
                project_id UUID NOT NULL,
                program_id UUID NOT NULL,
                golden_dataset_id UUID NOT NULL,
                kind VARCHAR(32) NOT NULL
            );
            CREATE TABLE push_quality_golden_provenance_source_datasets (
                event_id UUID PRIMARY KEY,
                import_id UUID NOT NULL
            );
            CREATE TABLE push_quality_golden_provenance_intent_maps (
                event_id UUID PRIMARY KEY,
                dataset_event_id UUID NOT NULL
            );
            CREATE TABLE push_quality_golden_provenance_source_intents (
                event_id UUID NOT NULL,
                ordinal INTEGER NOT NULL,
                source_item_id UUID NOT NULL,
                requested_intent TEXT NOT NULL,
                PRIMARY KEY (event_id, ordinal)
            );
            CREATE TABLE iam_users (
                id UUID PRIMARY KEY,
                account_type VARCHAR(16) NOT NULL,
                identity_source VARCHAR(16) NOT NULL,
                status VARCHAR(16) NOT NULL,
                interactive_login_allowed BOOLEAN NOT NULL
            );
            CREATE TABLE project_memberships (
                id UUID PRIMARY KEY,
                project_id UUID NOT NULL,
                user_id UUID NOT NULL,
                revoked_at TIMESTAMPTZ
            );
            CREATE TABLE push_quality_golden_dataset_participants (
                id UUID PRIMARY KEY,
                golden_dataset_id UUID NOT NULL,
                project_id UUID NOT NULL,
                evaluator_code VARCHAR(120) NOT NULL,
                membership_id UUID NOT NULL,
                participant_user_id UUID NOT NULL,
                participant_role VARCHAR(24) NOT NULL,
                principal_type VARCHAR(16) NOT NULL,
                revoked_at TIMESTAMPTZ
            );
            CREATE TABLE push_quality_golden_dataset_readiness_assessments (
                id UUID PRIMARY KEY,
                golden_dataset_id UUID NOT NULL,
                project_id UUID NOT NULL,
                evaluator_code VARCHAR(120) NOT NULL,
                wave_id UUID NOT NULL
            );
            """;
    }

    private record Fixture(
        UUID projectId,
        UUID programId,
        UUID datasetId,
        UUID importId,
        UUID sourceItemId,
        UUID datasetEventId,
        UUID intentEventId,
        UUID targetWave,
        UUID otherWave,
        UUID reviewerAUser,
        UUID reviewerBUser,
        UUID reviewerAMembership,
        UUID reviewerBMembership
    ) {
        static Fixture create(boolean includeOtherWave) {
            return new Fixture(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                includeOtherWave ? UUID.randomUUID() : null,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID()
            );
        }

        long waveRevision(UUID waveId) {
            if (targetWave.equals(waveId)) {
                return 3L;
            }
            if (otherWave != null && otherWave.equals(waveId)) {
                return 5L;
            }
            throw new IllegalArgumentException("Unknown test wave");
        }
    }
}
