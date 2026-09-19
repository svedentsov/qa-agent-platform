package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.svedentsov.qa.pushquality.infrastructure.PushQualityMigrationTestSupport;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Isolated PostgreSQL contract for V871. The fixture writes only synthetic
 * identifiers, hashes, statuses and a PostgreSQL-resident opaque artifact.
 */
@Tag("push-quality-postgres")
class PostgresPushGoldenNativeSourcePreparationTest {
    private static final String EVALUATOR = "NATIVE_SOURCE_V871";
    private static final String ACTOR = "native-source-v871-test";
    private static final Instant SOURCE_CREATED_AT = Instant.parse("2026-09-19T09:00:00Z");
    private static final Instant METADATA_AT = SOURCE_CREATED_AT.plusSeconds(1);
    private static final byte[] SOURCE_ARTIFACT = new byte[] {0x71, 0x38};
    private static final String SOURCE_ARTIFACT_HASH = sha256(SOURCE_ARTIFACT);
    private static final String CONTENT_HASH = "a".repeat(64);
    private static final String NORMALIZED_HASH = "b".repeat(64);
    private static final String SEMANTIC_HASH = "c".repeat(64);
    private static final String TEMPLATE_HASH = "d".repeat(64);
    private static final String SOURCE_INTENT_HASH = "e".repeat(64);
    private static final String LINEAGE_HASH = "f".repeat(64);
    private static final String CANDIDATE_HASH = "1".repeat(64);
    private static final String CONFLICTING_CANDIDATE_HASH = "2".repeat(64);
    private static final String IMPORT_ARTIFACT_HASH = "3".repeat(64);
    private static final String REQUEST_HASH = "4".repeat(64);
    private static final String IDEMPOTENCY_HASH = "5".repeat(64);
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16")
            .asCompatibleSubstituteFor("postgres")
    )
        .withDatabaseName("push_golden_native_source_v871")
        .withUsername("qa")
        .withPassword("qa");

    @BeforeAll
    static void migrateThroughV871() throws Exception {
        POSTGRES.start();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        Flyway flyway = Flyway.configure()
            .dataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
            )
            .locations("classpath:db/migration")
            .target("871")
            .outOfOrder(true)
            .validateOnMigrate(false)
            .load();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);
        try (Connection connection = jdbc()) {
            assertThat(count(
                connection,
                """
                SELECT count(*)
                  FROM flyway_schema_history
                 WHERE version IN ('769', '813', '814', '815', '862', '869', '870', '871')
                   AND success
                """
            )).isEqualTo(8L);
        }
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void absenceOfPostgresSourceArtifactFailsClosedBeforePromotion() throws Exception {
        assertMandatoryGateFailsClosed(MissingGate.SOURCE_ARTIFACT);
    }

    @Test
    void absenceOfImportFailsClosedBeforePromotion() throws Exception {
        assertMandatoryGateFailsClosed(MissingGate.IMPORT);
    }

    @Test
    void absenceOfFrozenCutoffFailsClosedBeforePromotion() throws Exception {
        assertMandatoryGateFailsClosed(MissingGate.CUTOFF);
    }

    @Test
    void absenceOfImportLineageForOrdinalFailsClosedBeforePromotion() throws Exception {
        assertMandatoryGateFailsClosed(MissingGate.LINEAGE);
    }

    @Test
    void conflictingInsertAndImmutableUpdateCannotReplaceStagedSourceMetadata() throws Exception {
        try (Connection connection = jdbc()) {
            Fixture fixture = Fixture.create(2);
            seed(connection, fixture, true, true);
            insertSourceArtifact(connection, fixture, fixture.candidateId());
            insertCandidate(
                connection, fixture, fixture.candidateId(), 1, CANDIDATE_HASH
            );
            CandidateState original = candidateState(connection, fixture.candidateId());
            assertThat(original.status()).isEqualTo("STAGED");
            assertThat(original.revision()).isEqualTo(1L);

            UUID conflictingId = UUID.randomUUID();
            insertSourceArtifact(connection, fixture, conflictingId);
            assertUniqueViolation(() -> insertCandidate(
                connection, fixture, conflictingId, 2, CONFLICTING_CANDIDATE_HASH
            ));
            assertImmutableViolation(() -> updateCandidateContentHash(
                connection, fixture.candidateId(), CONFLICTING_CANDIDATE_HASH
            ));

            assertThat(candidateState(connection, fixture.candidateId())).isEqualTo(original);
            assertNotPromotedOrReady(connection, fixture, 1L);
        }
    }

    private static void assertMandatoryGateFailsClosed(MissingGate missingGate)
        throws Exception {
        try (Connection connection = jdbc()) {
            boolean cutoffPresent = missingGate != MissingGate.CUTOFF;
            boolean importPresent = missingGate != MissingGate.IMPORT;
            int importedRowCount = missingGate == MissingGate.LINEAGE ? 1 : 2;
            Fixture fixture = Fixture.create(importedRowCount);
            seed(connection, fixture, cutoffPresent, importPresent);
            if (missingGate != MissingGate.SOURCE_ARTIFACT) {
                insertSourceArtifact(connection, fixture, fixture.candidateId());
            }

            int candidateOrdinal = missingGate == MissingGate.LINEAGE ? 2 : 1;
            assertCheckViolation(() -> insertCandidate(
                connection, fixture, fixture.candidateId(), candidateOrdinal, CANDIDATE_HASH
            ));
            assertNotPromotedOrReady(connection, fixture, 0L);
        }
    }

    private static void seed(
        Connection connection,
        Fixture fixture,
        boolean cutoffPresent,
        boolean importPresent
    ) throws Exception {
        insertProject(connection, fixture);
        try (Statement statement = connection.createStatement()) {
            statement.execute("SET session_replication_role = replica");
            try {
                insertDataset(connection, fixture, cutoffPresent);
                if (importPresent) {
                    insertImport(connection, fixture);
                }
            } finally {
                statement.execute("SET session_replication_role = origin");
            }
        }
    }

    private static void insertProject(Connection connection, Fixture fixture) throws SQLException {
        update(connection, """
            INSERT INTO test_case_projects(id, name, status, created_by)
            VALUES (?, ?, 'ACTIVE', ?)
            """, fixture.projectId(), "V871 native source", ACTOR);
    }

    private static void insertDataset(
        Connection connection,
        Fixture fixture,
        boolean cutoffPresent
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
            WITH contract_values AS (
                SELECT jsonb_build_object(
                    'evaluatorCode', ?,
                    'anchorEvaluatorVersionId', ?::text,
                    'anchorEvaluatorVersion', 1
                ) AS oracle_contract,
                '{}'::jsonb AS compatibility_policy
            )
            INSERT INTO push_quality_golden_datasets(
                id, program_id, evaluator_plan_id, project_id, evaluator_code,
                anchor_evaluator_version_id, anchor_evaluator_version_number,
                oracle_contract_schema_version, oracle_contract, oracle_contract_hash,
                compatibility_policy_schema_version, compatibility_policy,
                compatibility_policy_hash, status, source_cutoff_at,
                required_target, maximum_target, request_fingerprint,
                idempotency_key_hash, created_by, created_at, updated_by, updated_at
            )
            SELECT ?, ?, ?, ?, ?, ?, 1,
                   'push-quality-golden-oracle-contract-v1', oracle_contract,
                   encode(digest(convert_to(oracle_contract::text, 'UTF8'), 'sha256'), 'hex'),
                   'push-quality-golden-compatibility-policy-v1', compatibility_policy,
                   encode(digest(convert_to(compatibility_policy::text, 'UTF8'), 'sha256'), 'hex'),
                   'INSUFFICIENT_EVIDENCE', ?,
                   120, 120, ?, ?, ?, ?, ?, ?
              FROM contract_values
            """)) {
            statement.setString(1, EVALUATOR);
            statement.setObject(2, fixture.anchorEvaluatorVersionId());
            statement.setObject(3, fixture.datasetId());
            statement.setObject(4, fixture.programId());
            statement.setObject(5, fixture.evaluatorPlanId());
            statement.setObject(6, fixture.projectId());
            statement.setString(7, EVALUATOR);
            statement.setObject(8, fixture.anchorEvaluatorVersionId());
            if (cutoffPresent) {
                statement.setTimestamp(9, Timestamp.from(fixture.cutoffAt()));
            } else {
                statement.setNull(9, Types.TIMESTAMP);
            }
            statement.setString(10, REQUEST_HASH);
            statement.setString(11, IDEMPOTENCY_HASH);
            statement.setString(12, ACTOR);
            statement.setTimestamp(13, Timestamp.from(METADATA_AT));
            statement.setString(14, ACTOR);
            statement.setTimestamp(15, Timestamp.from(METADATA_AT));
            statement.executeUpdate();
        }
    }

    private static void insertImport(Connection connection, Fixture fixture) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
            WITH manifest AS (
                SELECT jsonb_build_object('schemaVersion', 'native-source-v871') AS value
            )
            INSERT INTO push_quality_golden_dataset_imports(
                id, golden_dataset_id, project_id, evaluator_code,
                artifact_name, artifact_sha256, artifact_size_bytes, artifact_locator,
                source_created_at, row_count, import_manifest, import_manifest_hash,
                request_fingerprint, idempotency_key_hash, imported_by,
                imported_by_user_id, correlation_id, imported_at
            )
            SELECT ?, ?, ?, ?,
                   'native-source-v871', ?, 1,
                   concat('pushquality://projects/', ?::text,
                          '/golden-datasets/', ?::text,
                          '/imports/', ?::text),
                   ?, ?, value,
                   encode(digest(convert_to(value::text, 'UTF8'), 'sha256'), 'hex'),
                   ?, ?, ?, ?, ?, ?
              FROM manifest
            """)) {
            statement.setObject(1, fixture.importId());
            statement.setObject(2, fixture.datasetId());
            statement.setObject(3, fixture.projectId());
            statement.setString(4, EVALUATOR);
            statement.setString(5, IMPORT_ARTIFACT_HASH);
            statement.setObject(6, fixture.projectId());
            statement.setObject(7, fixture.datasetId());
            statement.setObject(8, fixture.importId());
            statement.setTimestamp(9, Timestamp.from(fixture.sourceCreatedAt()));
            statement.setInt(10, fixture.importedRowCount());
            statement.setString(11, REQUEST_HASH);
            statement.setString(12, IDEMPOTENCY_HASH);
            statement.setString(13, ACTOR);
            statement.setObject(14, fixture.importerId());
            statement.setObject(15, fixture.correlationId());
            statement.setTimestamp(16, Timestamp.from(METADATA_AT));
            statement.executeUpdate();
        }
    }

    private static void insertSourceArtifact(
        Connection connection,
        Fixture fixture,
        UUID candidateId
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
            INSERT INTO push_quality_dataset_artifacts(
                project_id, artifact_kind, scope_id, artifact_id, payload,
                content_sha256, content_length, reference_sha256
            ) VALUES (?, 'GOLDEN_DATASET_SOURCE', ?, ?, ?, ?, ?, ?)
            """)) {
            statement.setObject(1, fixture.projectId());
            statement.setObject(2, fixture.datasetId());
            statement.setObject(3, candidateId);
            statement.setBytes(4, SOURCE_ARTIFACT);
            statement.setString(5, SOURCE_ARTIFACT_HASH);
            statement.setLong(6, SOURCE_ARTIFACT.length);
            statement.setString(7, CONTENT_HASH);
            statement.executeUpdate();
        }
    }

    private static void insertCandidate(
        Connection connection,
        Fixture fixture,
        UUID candidateId,
        int ordinal,
        String candidateHash
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
            INSERT INTO push_quality_golden_native_source_candidates(
                id, golden_dataset_id, project_id, evaluator_code,
                import_id, ordinal, source_key, source_created_at,
                artifact_locator, artifact_size_bytes, artifact_sha256,
                content_sha256, normalized_sha256, semantic_fingerprint,
                template_family_fingerprint, slice_codes, source_intent_hash,
                lineage_hash, candidate_hash, created_by, created_at,
                updated_by, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,
                      ?::jsonb, ?, ?, ?, ?, ?, ?, ?)
            """)) {
            statement.setObject(1, candidateId);
            statement.setObject(2, fixture.datasetId());
            statement.setObject(3, fixture.projectId());
            statement.setString(4, EVALUATOR);
            statement.setObject(5, fixture.importId());
            statement.setInt(6, ordinal);
            statement.setString(7, "source-" + candidateId);
            statement.setTimestamp(8, Timestamp.from(fixture.sourceCreatedAt()));
            statement.setString(9, sourceLocator(fixture, candidateId));
            statement.setLong(10, SOURCE_ARTIFACT.length);
            statement.setString(11, SOURCE_ARTIFACT_HASH);
            statement.setString(12, CONTENT_HASH);
            statement.setString(13, NORMALIZED_HASH);
            statement.setString(14, SEMANTIC_HASH);
            statement.setString(15, TEMPLATE_HASH);
            statement.setString(16, "[\"V871\"]");
            statement.setString(17, SOURCE_INTENT_HASH);
            statement.setString(18, LINEAGE_HASH);
            statement.setString(19, candidateHash);
            statement.setString(20, ACTOR);
            statement.setTimestamp(21, Timestamp.from(METADATA_AT));
            statement.setString(22, ACTOR);
            statement.setTimestamp(23, Timestamp.from(METADATA_AT));
            statement.executeUpdate();
        }
    }

    private static void updateCandidateContentHash(
        Connection connection,
        UUID candidateId,
        String replacementHash
    ) throws SQLException {
        update(connection, """
            UPDATE push_quality_golden_native_source_candidates
               SET content_sha256 = ?, revision = 2,
                   updated_by = ?, updated_at = ?
             WHERE id = ?
            """, replacementHash, ACTOR, Timestamp.from(METADATA_AT.plusSeconds(1)), candidateId);
    }

    private static CandidateState candidateState(Connection connection, UUID candidateId)
        throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
            SELECT id, artifact_sha256, content_sha256, normalized_sha256,
                   semantic_fingerprint, template_family_fingerprint,
                   source_intent_hash, lineage_hash, candidate_hash, status, revision
              FROM push_quality_golden_native_source_candidates
             WHERE id = ?
            """)) {
            statement.setObject(1, candidateId);
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                return new CandidateState(
                    rows.getObject("id", UUID.class),
                    rows.getString("artifact_sha256"),
                    rows.getString("content_sha256"),
                    rows.getString("normalized_sha256"),
                    rows.getString("semantic_fingerprint"),
                    rows.getString("template_family_fingerprint"),
                    rows.getString("source_intent_hash"),
                    rows.getString("lineage_hash"),
                    rows.getString("candidate_hash"),
                    rows.getString("status"),
                    rows.getLong("revision")
                );
            }
        }
    }

    private static void assertNotPromotedOrReady(
        Connection connection,
        Fixture fixture,
        long expectedCandidateCount
    ) throws SQLException {
        assertThat(count(connection, """
            SELECT count(*)
              FROM push_quality_golden_native_source_candidates
             WHERE golden_dataset_id = ?
            """, fixture.datasetId())).isEqualTo(expectedCandidateCount);
        assertThat(count(connection, """
            SELECT count(*)
              FROM push_quality_golden_native_source_candidates
             WHERE golden_dataset_id = ? AND status = 'PROMOTED'
            """, fixture.datasetId())).isZero();
        assertThat(count(connection, """
            SELECT count(*)
              FROM push_quality_golden_dataset_source_items
             WHERE golden_dataset_id = ? AND eligibility_status = 'ELIGIBLE'
            """, fixture.datasetId())).isZero();
    }

    private static void assertCheckViolation(SqlAction action) {
        assertThatThrownBy(action::run)
            .isInstanceOf(SQLException.class)
            .satisfies(failure -> assertThat(((SQLException) failure).getSQLState())
                .isEqualTo("23514"));
    }

    private static void assertUniqueViolation(SqlAction action) {
        assertThatThrownBy(action::run)
            .isInstanceOf(SQLException.class)
            .satisfies(failure -> assertThat(((SQLException) failure).getSQLState())
                .isEqualTo("23505"));
    }

    private static void assertImmutableViolation(SqlAction action) {
        assertThatThrownBy(action::run)
            .isInstanceOf(SQLException.class)
            .hasMessageContaining("GOLDEN_NATIVE_SOURCE_CANDIDATE_IMMUTABLE")
            .satisfies(failure -> assertThat(((SQLException) failure).getSQLState())
                .isEqualTo("23514"));
    }

    private static long count(Connection connection, String sql, Object... values)
        throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < values.length; index++) {
                statement.setObject(index + 1, values[index]);
            }
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                return rows.getLong(1);
            }
        }
    }

    private static void update(Connection connection, String sql, Object... values)
        throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < values.length; index++) {
                statement.setObject(index + 1, values[index]);
            }
            statement.executeUpdate();
        }
    }

    private static Connection jdbc() throws SQLException {
        return java.sql.DriverManager.getConnection(
            POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
        );
    }

    private static String sourceLocator(Fixture fixture, UUID candidateId) {
        return "pushquality://projects/" + fixture.projectId()
            + "/golden-datasets/" + fixture.datasetId()
            + "/source/" + candidateId;
    }

    private static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(value)
            );
        } catch (Exception impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private enum MissingGate {
        SOURCE_ARTIFACT,
        IMPORT,
        CUTOFF,
        LINEAGE
    }

    @FunctionalInterface
    private interface SqlAction {
        void run() throws SQLException;
    }

    private record CandidateState(
        UUID id,
        String artifactHash,
        String contentHash,
        String normalizedHash,
        String semanticHash,
        String templateHash,
        String sourceIntentHash,
        String lineageHash,
        String candidateHash,
        String status,
        long revision
    ) {
    }

    private record Fixture(
        UUID projectId,
        UUID programId,
        UUID evaluatorPlanId,
        UUID datasetId,
        UUID anchorEvaluatorVersionId,
        UUID importId,
        UUID importerId,
        UUID correlationId,
        UUID candidateId,
        Instant cutoffAt,
        Instant sourceCreatedAt,
        int importedRowCount
    ) {
        static Fixture create(int importedRowCount) {
            return new Fixture(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                SOURCE_CREATED_AT.minusSeconds(60),
                SOURCE_CREATED_AT,
                importedRowCount
            );
        }
    }
}
