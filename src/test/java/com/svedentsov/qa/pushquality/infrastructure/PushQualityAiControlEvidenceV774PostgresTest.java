package com.svedentsov.qa.pushquality.infrastructure;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Full migrated-schema upgrade/projection regression; the complete positive AI
 * publication is exercised by PostgresPushGoldenProgramRepositoryPostgresTest. */
@Tag("push-quality-postgres")
class PushQualityAiControlEvidenceV774PostgresTest {
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16@sha256:1d533553fefe4f12e5d80c7b80622ba0c382abb5758856f52983d8789179f0fb")
            .asCompatibleSubstituteFor("postgres"))
        .withDatabaseName("golden_control_evidence_v774").withUsername("qa").withPassword("qa");
    private static final List<String> FUNCTIONS = List.of(
        "validate_push_quality_golden_ai_control_v771", "push_quality_golden_record_ai_control_v771",
        "validate_push_quality_golden_control_isolation_v773", "require_push_quality_golden_ai_control_isolation_v773",
        "push_quality_golden_ai_control_release_eligible_v771");
    private static Map<String, FunctionState> beforeUpgrade;

    @BeforeAll
    static void migrateHistoricalSchemaThenApplyForwardCorrection() throws Exception {
        POSTGRES.start();
        try (var connection = POSTGRES.createConnection(""); var sql = connection.createStatement()) {
            sql.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        var historical = flyway("773");
        PushQualityMigrationTestSupport.migrateAllPending(historical);
        historical.validate();
        beforeUpgrade = functions();
        var corrected = flyway("774");
        assertThat(PushQualityMigrationTestSupport.migrateAllPending(corrected)).isOne();
        corrected.validate();
        PushQualityMigrationTestSupport.assertRepeatIsNoOp(corrected);
    }

    @AfterAll
    static void stop() { POSTGRES.stop(); }

    @Test
    void forwardUpgradePreservesOidsOwnersPrivilegesAndEveryOtherPredicate() throws Exception {
        var afterUpgrade = functions();
        assertThat(afterUpgrade).hasSize(5);
        for (String name : FUNCTIONS) {
            var original = beforeUpgrade.get(name);
            var actual = afterUpgrade.get(name);
            String expectedDefinition = original.definition()
                .replace("JOIN public.push_quality_dataset_revisions ",
                    "JOIN public.push_evaluator_quality_dataset_revision_evidence ")
                .replace("JOIN push_quality_dataset_revisions ",
                    "JOIN push_evaluator_quality_dataset_revision_evidence ");
            assertThat(expectedDefinition).isNotEqualTo(original.definition());
            assertThat(actual).as("Forward correction of %s", name).isEqualTo(new FunctionState(
                original.oid(), original.owner(), original.privileges(), original.configuration(), expectedDefinition));
        }
    }

    @Test
    void currentAttestationChangesOnlyEvidenceProjectionAndContaminationIsTerminal() throws Exception {
        UUID project = UUID.randomUUID(), dataset = UUID.randomUUID(), revision = UUID.randomUUID();
        try (var connection = POSTGRES.createConnection(""); var sql = connection.createStatement()) {
            sql.execute("INSERT INTO test_case_projects(id,name,status,created_by) VALUES ('" + project
                + "','V774 append-only evidence','ACTIVE','v774-test')");
            sql.execute("""
                INSERT INTO push_quality_datasets(id,project_id,name,purpose,created_by,created_at,updated_by,updated_at)
                VALUES ('%s','%s','V774 control revision','HELD_OUT','v774-test',now(),'v774-test',now())
                """.formatted(dataset, project));
            sql.execute("""
                INSERT INTO push_quality_dataset_revisions(id,project_id,dataset_id,revision_number,dataset_revision,
                    purpose,item_count,content_sha256,created_by,created_at)
                VALUES ('%s','%s','%s',1,1,'HELD_OUT',1,repeat('a',64),'v774-test',now())
                """.formatted(revision, project, dataset));
            assertThat(status(sql, revision, false)).isEqualTo("UNKNOWN");
            assertThat(status(sql, revision, true)).isEqualTo("UNKNOWN");
            attest(sql, project, revision, "CLEAN", "NULL", "b");
            assertThat(status(sql, revision, false)).isEqualTo("UNKNOWN");
            assertThat(status(sql, revision, true)).isEqualTo("CLEAN");
            assertThatThrownBy(() -> sql.execute("UPDATE push_quality_dataset_revisions SET contamination_status='CLEAN' WHERE id='"
                + revision + "'")).isInstanceOf(SQLException.class);
            attest(sql, project, revision, "CONTAMINATED", "'TEST_LEAKAGE'", "c");
            assertThat(status(sql, revision, false)).isEqualTo("UNKNOWN");
            assertThat(status(sql, revision, true)).isEqualTo("CONTAMINATED");
            assertThatThrownBy(() -> attest(sql, project, revision, "CLEAN", "NULL", "d"))
                .isInstanceOf(SQLException.class).hasMessageContaining("terminal or stale");
            assertThatThrownBy(() -> sql.execute("UPDATE push_evaluator_quality_revision_contamination_events "
                + "SET target_status='CLEAN',reason_code=NULL WHERE revision_id='" + revision + "'"))
                .isInstanceOf(SQLException.class).hasMessageContaining("append-only");
            assertThat(status(sql, revision, true)).isEqualTo("CONTAMINATED");
        }
    }

    private static void attest(Statement sql, UUID project, UUID revision, String status,
        String reason, String seed) throws SQLException {
        sql.execute("""
            INSERT INTO push_evaluator_quality_revision_contamination_events
                (id,project_id,revision_id,target_status,reason_code,rationale,actor_id,
                 request_hash,idempotency_key_hash,occurred_at)
            VALUES ('%s','%s','%s','%s',%s,'V774 regression attestation','v774-test',repeat('%s',64),repeat('%s',64),now())
            """.formatted(UUID.randomUUID(), project, revision, status, reason, seed, seed));
    }

    private static String status(Statement sql, UUID revision, boolean projected) throws SQLException {
        String relation = projected ? "push_evaluator_quality_dataset_revision_evidence" : "push_quality_dataset_revisions";
        try (var result = sql.executeQuery("SELECT contamination_status FROM " + relation + " WHERE id='" + revision + "'")) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private record FunctionState(long oid, long owner, String privileges, String configuration, String definition) { }

    private static Map<String, FunctionState> functions() throws Exception {
        Map<String, FunctionState> result = new LinkedHashMap<>();
        try (Connection connection = POSTGRES.createConnection(""); var query = connection.prepareStatement("""
            SELECT procedure.oid,procedure.proowner,procedure.proacl::TEXT,procedure.proconfig::TEXT,
                pg_get_functiondef(procedure.oid)
            FROM pg_proc procedure JOIN pg_namespace namespace ON namespace.oid=procedure.pronamespace
            WHERE namespace.nspname='public' AND procedure.proname=?
            """)) {
            for (String name : FUNCTIONS) {
                query.setString(1, name);
                try (var rows = query.executeQuery()) {
                    assertThat(rows.next()).as("Function %s exists", name).isTrue();
                    result.put(name, new FunctionState(rows.getLong(1), rows.getLong(2), rows.getString(3),
                        rows.getString(4), rows.getString(5)));
                    assertThat(rows.next()).isFalse();
                }
            }
        }
        return Map.copyOf(result);
    }

    private static Flyway flyway(String target) {
        return Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
            .locations("classpath:db/migration").outOfOrder(true).validateOnMigrate(false).target(target).load();
    }
}
