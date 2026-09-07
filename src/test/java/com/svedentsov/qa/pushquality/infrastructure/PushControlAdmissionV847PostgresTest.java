package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.application.*;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort.StoredPublication;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileScorePolicy;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.TransportConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.*;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import db.migration.V847__Repair_unstarted_control_admission_identity;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.api.migration.Context;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.math.BigDecimal;
import java.sql.Connection;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.*;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
import static org.assertj.core.api.Assertions.*;

/** Isolated PostgreSQL migration proofs; generated metadata remains in memory/database, no payload files. */
@Tag("push-quality-postgres")
class PushControlAdmissionV847PostgresTest {
    private static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:16-alpine");
    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();
    private Connection connection;
    private record Seed(UUID id, UUID operational, UUID publication, ObjectNode plan, PushEvaluatorExecutionMaterial actual) { }

    @BeforeAll static void start() { PG.start(); }
    @AfterAll static void stop() { PG.stop(); }
    @BeforeEach void schema() throws Exception {
        connection = PG.createConnection("");
        try (var sql = connection.createStatement()) {
            String schema = "admission_" + UUID.randomUUID().toString().replace("-", "");
            sql.execute("CREATE SCHEMA " + schema + "; SET search_path TO " + schema + ",public");
            sql.execute("""
                CREATE TABLE push_quality_dataset_test_runs(id UUID PRIMARY KEY,project_id UUID,dataset_revision_id UUID,
                    profile_publication_id UUID,profile_id UUID,profile_version BIGINT,execution_plan_digest TEXT,
                    run_plan JSONB,revision BIGINT DEFAULT 1,request_fingerprint TEXT,status TEXT DEFAULT 'PREPARING',
                    started_at TIMESTAMPTZ,completed_at TIMESTAMPTZ,completed_item_count INT DEFAULT 0,
                    failed_item_count INT DEFAULT 0,updated_at TIMESTAMPTZ DEFAULT now());
                CREATE FUNCTION preserve_plan() RETURNS TRIGGER LANGUAGE plpgsql AS $$ BEGIN
                    IF NEW.run_plan IS DISTINCT FROM OLD.run_plan THEN RAISE EXCEPTION 'IMMUTABLE' USING ERRCODE='23514'; END IF;
                    RETURN NEW; END $$;
                CREATE TRIGGER trg_push_quality_dataset_test_runs_guard BEFORE UPDATE ON push_quality_dataset_test_runs
                    FOR EACH ROW EXECUTE FUNCTION preserve_plan();
                CREATE TABLE push_quality_dataset_run_provisioning(run_id UUID,project_id UUID,operational_run_id UUID,
                    phase TEXT DEFAULT 'DRAFT_READY',start_command JSONB,source_hash TEXT);
                CREATE TABLE push_evaluation_runs(id UUID,project_id UUID,status TEXT DEFAULT 'UPLOADED',
                    started_at TIMESTAMPTZ,processed_rows INT DEFAULT 0,source_sha256 TEXT);
                CREATE TABLE push_evaluation_jobs(id UUID,run_id UUID);
                CREATE TABLE push_evaluator_template_versions(id UUID,evaluator_code TEXT,version_number INT,
                    content_digest TEXT,prompt_digest TEXT);
                CREATE TABLE push_evaluator_profile_publications(id UUID,project_id UUID,profile_id UUID,profile_version BIGINT,
                    execution_plan_digest TEXT,evaluator_bindings_json JSONB,runtime_configuration_json JSONB);
                """);
        }
    }
    @AfterEach void close() throws Exception { connection.close(); }

    private Seed seed(boolean llm, boolean wrong) throws Exception {
        UUID project=UUID.randomUUID(),version=UUID.randomUUID(),profile=UUID.randomUUID(),publicationId=UUID.randomUUID();
        UUID run=UUID.randomUUID(),revision=UUID.randomUUID(),operational=UUID.randomUUID();
        var configuration=llm ? com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
            : com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_DETERMINISTIC;
        var actualBinding=new EvaluatorBinding("CHECK_IDENTITY","STYLE",CONFIGURABLE_EVALUATOR_EXECUTE,version,1,
            "b".repeat(64),"global-evaluator-version:"+version+":1","c".repeat(64),configuration);
        var actualBindings=List.of(actualBinding);
        var lineage=llm ? EvaluatorPromptLineage.materialized(actualBindings,"c".repeat(64))
            : EvaluatorPromptLineage.noSemanticMaterial(actualBindings);
        var runtime=new RuntimeConfiguration(RUNTIME_CONFIGURATION_VERSION,profile,
            com.svedentsov.qa.pushquality.domain.PushEvaluationProfileSchemaCatalog.CURRENT,"f".repeat(64),"ADVISORY",
            new ProfileScorePolicy(Map.of("CHECK_IDENTITY",1),75,75,"SHOW",null,null),lineage);
        var publication=new Publication(PUBLICATION_VERSION,project,profile,1,actualBindings,
            PushEvaluatorExecutionPlan.compileBindings(actualBindings).digest(),Instant.now(),runtime);
        var actual=PushEvaluatorExecutionMaterial.fromPublication(publication);
        var canonicalBinding=new EvaluatorBinding(actualBinding.evaluatorCode(),actualBinding.familyCode(),actualBinding.taskType(),
            version,1,"a".repeat(64),actualBinding.promptVersion(),actualBinding.promptDigest(),configuration);
        var canonicalBindings=List.of(canonicalBinding);
        var canonical=new PushEvaluatorExecutionMaterial(PushEvaluatorExecutionMaterial.VERSION,project,canonicalBindings,
            llm ? EvaluatorPromptLineage.materialized(canonicalBindings,"c".repeat(64))
                : EvaluatorPromptLineage.noSemanticMaterial(canonicalBindings));
        var dependencies=new PushEvaluatorTestDependencies(PushEvaluatorTestDependencies.VERSION,project,version,
            PushEvaluatorTestDependencies.materialFingerprint(wrong ? canonical : actual),configuration.mechanism(),
            llm ? PushSemanticResolvedInferenceManifest.resolve(CONFIGURABLE_EVALUATOR_EXECUTE,new ModelConfiguration(new BigDecimal("0.2"),8192)) : null,
            llm ? new TransportConfiguration("test-transport-v1",180000,10000,262144) : null,
            llm ? new PushEvaluatorTestDependencies.Capability("test-runtime-v1","f".repeat(64)) : null,
            List.of(),Map.of("runtimeConfigurationDigest",PushEvaluatorTestDependencies.runtimeConfigurationFingerprint(configuration)),null);
        ObjectNode plan=MAPPER.createObjectNode();
        plan.put("schemaVersion","push-dataset-test-run-plan-v1").put("provisioningVersion","push-dataset-provisioning-v1")
            .put("launchPurpose","INDEPENDENT_CONTROL").put("admissionDependenciesVersion","push-control-admission-dependencies-v1");
        plan.set("publication",MAPPER.valueToTree(publication));
        plan.set("storedPublication",MAPPER.valueToTree(new StoredPublication(publicationId,publication,"test",publication.publishedAt())));
        plan.set("admissionDependencies",MAPPER.valueToTree(dependencies));
        try(var sql=connection.prepareStatement("INSERT INTO push_quality_dataset_test_runs(id,project_id,dataset_revision_id,profile_publication_id,profile_id,profile_version,execution_plan_digest,run_plan,request_fingerprint) VALUES(?,?,?,?,?,1,?,?::jsonb,?)")) {
            sql.setObject(1,run);sql.setObject(2,project);sql.setObject(3,revision);sql.setObject(4,publicationId);sql.setObject(5,profile);
            sql.setString(6,publication.executionPlanDigest());sql.setString(7,plan.toString());sql.setString(8,"e".repeat(64));sql.executeUpdate();
        }
        try(var sql=connection.prepareStatement("INSERT INTO push_quality_dataset_run_provisioning(run_id,project_id,operational_run_id,source_hash) VALUES(?,?,?,?)")) {
            sql.setObject(1,run);sql.setObject(2,project);sql.setObject(3,operational);sql.setString(4,"d".repeat(64));sql.executeUpdate();
        }
        try(var sql=connection.prepareStatement("INSERT INTO push_evaluation_runs(id,project_id,source_sha256) VALUES(?,?,?)")) {
            sql.setObject(1,operational);sql.setObject(2,project);sql.setString(3,"d".repeat(64));sql.executeUpdate();
        }
        try(var sql=connection.prepareStatement("INSERT INTO push_evaluator_template_versions VALUES(?,'CHECK_IDENTITY',1,?,?)")) {
            sql.setObject(1,version);sql.setString(2,"a".repeat(64));sql.setString(3,"c".repeat(64));sql.executeUpdate();
        }
        try(var sql=connection.prepareStatement("INSERT INTO push_evaluator_profile_publications VALUES(?,?,?,1,?,?::jsonb,?::jsonb)")) {
            sql.setObject(1,publicationId);sql.setObject(2,project);sql.setObject(3,profile);sql.setString(4,publication.executionPlanDigest());
            sql.setString(5,plan.path("publication").path("bindings").toString());sql.setString(6,plan.path("publication").path("runtimeConfiguration").toString());sql.executeUpdate();
        }
        return new Seed(run,operational,publicationId,plan,actual);
    }

    private void migrate() throws Exception {
        connection.setAutoCommit(false);
        try {
            new V847__Repair_unstarted_control_admission_identity().migrate(new Context() {
                public Configuration getConfiguration() { return null; }
                public Connection getConnection() { return connection; }
            });
            connection.commit();
        } catch(Exception error) { connection.rollback(); throw error; }
        finally { connection.setAutoCommit(true); }
    }

    @ParameterizedTest @ValueSource(booleans={true,false})
    void repairsOnlyTheProvenIdentityAndPreservesFrozenDependenciesAndRunIds(boolean llm) throws Exception {
        Seed wrong=seed(llm,true),correct=seed(llm,false);
        migrate();
        try(var sql=connection.createStatement();var rows=sql.executeQuery("SELECT r.run_plan::text,r.revision,r.request_fingerprint,p.before_plan::text,p.after_plan::text FROM push_quality_dataset_test_runs r JOIN push_quality_control_admission_repairs p ON p.run_id=r.id")) {
            assertThat(rows.next()).isTrue();
            var repaired=MAPPER.readTree(rows.getString(1));
            var after=MAPPER.treeToValue(repaired.path("admissionDependencies"),PushEvaluatorTestDependencies.class);
            after.requireMaterial(wrong.actual());
            assertThat(repaired.equals(MAPPER.readTree(rows.getString(5)))).isTrue();
            assertThat(MAPPER.readTree(rows.getString(4)).equals(MAPPER.readTree(wrong.plan().toString()))).isTrue();
            assertThat(rows.getLong(2)).isEqualTo(2);assertThat(rows.getString(3)).isEqualTo("e".repeat(64));
            assertThat(rows.next()).isFalse();
        }
        try(var sql=connection.createStatement();var rows=sql.executeQuery("SELECT count(*),min(phase) FROM push_quality_dataset_run_provisioning")) {
            rows.next();assertThat(rows.getInt(1)).isEqualTo(2);assertThat(rows.getString(2)).isEqualTo("DRAFT_READY");
        }
        try(var sql=connection.createStatement();var rows=sql.executeQuery("SELECT revision FROM push_quality_dataset_test_runs WHERE id='"+correct.id()+"'")) {
            rows.next();assertThat(rows.getLong(1)).isEqualTo(1);
        }
        try(var sql=connection.createStatement()) {
            assertThatThrownBy(()->sql.executeUpdate("UPDATE push_quality_dataset_test_runs SET run_plan=run_plan-'publication' WHERE id='"+wrong.id()+"'"))
                .isInstanceOf(java.sql.SQLException.class);
            assertThatThrownBy(()->sql.executeUpdate("DELETE FROM push_quality_control_admission_repairs")).isInstanceOf(java.sql.SQLException.class);
            assertThatThrownBy(()->sql.execute("TRUNCATE push_quality_control_admission_repairs")).isInstanceOf(java.sql.SQLException.class);
        }
    }

    @ParameterizedTest @ValueSource(strings={"STARTED","START_COMMAND","JOB","FOREIGN_PUBLICATION","UNKNOWN_IDENTITY"})
    void unprovenRepairRollsBackTheWholeMigration(String damage) throws Exception {
        seed(true,true);
        Seed invalid=seed(true,true);
        try(var sql=connection.createStatement()) {
            switch(damage) {
                case "STARTED" -> sql.executeUpdate("UPDATE push_evaluation_runs SET status='RUNNING',started_at=now() WHERE id='"+invalid.operational()+"'");
                case "START_COMMAND" -> sql.executeUpdate("UPDATE push_quality_dataset_run_provisioning SET phase='START_READY',start_command='{}' WHERE run_id='"+invalid.id()+"'");
                case "JOB" -> sql.executeUpdate("INSERT INTO push_evaluation_jobs VALUES('"+UUID.randomUUID()+"','"+invalid.operational()+"')");
                case "FOREIGN_PUBLICATION" -> sql.executeUpdate("UPDATE push_evaluator_profile_publications SET evaluator_bindings_json='[]' WHERE id='"+invalid.publication()+"'");
                case "UNKNOWN_IDENTITY" -> sql.executeUpdate("UPDATE push_evaluator_template_versions SET content_digest=repeat('d',64)");
            }
        }
        String expected=switch(damage) {
            case "STARTED" -> "reason=CONTROL_ADMISSION_V847_OPERATIONAL_EXECUTION_NOT_UNSTARTED";
            case "START_COMMAND" -> "reason=CONTROL_ADMISSION_V847_START_COMMAND_PRESENT";
            case "JOB" -> "reason=CONTROL_ADMISSION_V847_EXECUTION_JOB_PRESENT";
            case "FOREIGN_PUBLICATION" -> "reason=CONTROL_ADMISSION_V847_PUBLICATION_DRIFT";
            default -> "type=IllegalArgumentException origin=com.svedentsov.qa.pushquality.application.PushEvaluatorTestDependencies";
        };
        assertThatThrownBy(this::migrate).isInstanceOf(java.sql.SQLException.class)
            .hasMessageContaining("CONTROL_ADMISSION_V847_UNPROVEN_ADMISSION_").hasMessageContaining(expected);
        try(var sql=connection.createStatement();var rows=sql.executeQuery("SELECT count(*),max(revision) FROM push_quality_dataset_test_runs")) {
            rows.next();assertThat(rows.getInt(1)).isEqualTo(2);assertThat(rows.getLong(2)).isEqualTo(1);
        }
        try(var sql=connection.createStatement();var rows=sql.executeQuery("SELECT to_regclass('push_quality_control_admission_repairs') IS NULL")) {
            rows.next();assertThat(rows.getBoolean(1)).isTrue();
        }
    }

    @Test void failureAfterAWriteRestoresBothOriginalPlansAndTheirImmutabilityGuard() throws Exception {
        Seed first=seed(true,true),second=seed(false,true);
        UUID last=first.id().toString().compareTo(second.id().toString())>0 ? first.id():second.id();
        try(var sql=connection.createStatement()) {
            sql.execute("CREATE FUNCTION reject_second_repair() RETURNS TRIGGER LANGUAGE plpgsql AS $$ BEGIN "
                + "IF NEW.id='"+last+"'::uuid AND NEW.revision=2 THEN RAISE EXCEPTION 'TEST_REPAIR_WRITE_FAILURE'; END IF; RETURN NEW; END $$;"
                + "CREATE TRIGGER test_reject_second_repair BEFORE UPDATE ON push_quality_dataset_test_runs FOR EACH ROW EXECUTE FUNCTION reject_second_repair()");
        }
        assertThatThrownBy(this::migrate).isInstanceOf(java.sql.SQLException.class).hasMessageContaining("TEST_REPAIR_WRITE_FAILURE");
        try(var sql=connection.createStatement();var rows=sql.executeQuery("SELECT max(revision),to_regclass('push_quality_control_admission_repairs') IS NULL FROM push_quality_dataset_test_runs")) {
            rows.next();assertThat(rows.getLong(1)).isEqualTo(1);assertThat(rows.getBoolean(2)).isTrue();
        }
        try(var sql=connection.createStatement();var rows=sql.executeQuery("SELECT tgenabled FROM pg_trigger WHERE tgrelid='push_quality_dataset_test_runs'::regclass AND tgname='trg_push_quality_dataset_test_runs_guard'")) {
            rows.next();assertThat(rows.getString(1)).isEqualTo("O");
        }
        try(var sql=connection.createStatement()) { sql.execute("DROP TRIGGER test_reject_second_repair ON push_quality_dataset_test_runs"); }
        migrate();
        try(var sql=connection.createStatement();var rows=sql.executeQuery("SELECT count(*) FROM push_quality_control_admission_repairs")) {
            rows.next();assertThat(rows.getInt(1)).isEqualTo(2);
        }
    }
}
