package db.migration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionMaterial;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort.StoredPublication;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestDependencies;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** One-time data repair, not a runtime fallback. No inference, input changes or new run identities. */
public final class V847__Repair_unstarted_control_admission_identity extends BaseJavaMigration {
    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules()
        .enable(com.fasterxml.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

    @Override public Integer getChecksum() { return 847001; }

    @Override public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        if (connection.getAutoCommit()) throw failure("TRANSACTION_REQUIRED");
        try (var sql = connection.createStatement()) {
            sql.execute("SET LOCAL lock_timeout='5s'; SET LOCAL statement_timeout='60s'");
            // Exclude concurrent admission, provisioning or operational start while proving no execution occurred.
            sql.execute("LOCK TABLE push_quality_dataset_test_runs, push_quality_dataset_run_provisioning, "
                + "push_evaluation_runs, push_evaluation_jobs IN ACCESS EXCLUSIVE MODE");
            sql.execute("""
                CREATE TABLE push_quality_control_admission_repairs (
                    run_id UUID PRIMARY KEY REFERENCES push_quality_dataset_test_runs(id) ON DELETE RESTRICT,
                    project_id UUID NOT NULL,
                    reason_code TEXT NOT NULL CHECK(reason_code='COMPARISON_IDENTITY_USED_FOR_EXECUTION'),
                    before_plan JSONB NOT NULL,
                    after_plan JSONB NOT NULL,
                    before_revision BIGINT NOT NULL,
                    after_revision BIGINT NOT NULL CHECK(after_revision=before_revision+1),
                    request_fingerprint CHAR(64) NOT NULL,
                    repaired_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
                    CHECK (before_plan->>'launchPurpose'='INDEPENDENT_CONTROL'),
                    CHECK (before_plan-'admissionDependencies'=after_plan-'admissionDependencies'),
                    CHECK ((before_plan->'admissionDependencies')-ARRAY['materialFingerprint','fingerprint']
                        =(after_plan->'admissionDependencies')-ARRAY['materialFingerprint','fingerprint']),
                    CHECK (before_plan->'admissionDependencies'->>'materialFingerprint'
                        <>after_plan->'admissionDependencies'->>'materialFingerprint')
                );
                CREATE FUNCTION guard_push_control_admission_repair_v847() RETURNS TRIGGER
                LANGUAGE plpgsql AS $$ BEGIN
                    RAISE EXCEPTION 'Control admission repair evidence is immutable' USING ERRCODE='23514';
                END $$;
                CREATE TRIGGER trg_push_control_admission_repair_immutable
                    BEFORE UPDATE OR DELETE ON push_quality_control_admission_repairs
                    FOR EACH ROW EXECUTE FUNCTION guard_push_control_admission_repair_v847();
                CREATE TRIGGER trg_push_control_admission_repair_no_truncate
                    BEFORE TRUNCATE ON push_quality_control_admission_repairs
                    FOR EACH STATEMENT EXECUTE FUNCTION guard_push_control_admission_repair_v847();
                DO $$ BEGIN IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
                    REVOKE ALL ON push_quality_control_admission_repairs FROM qa_runtime;
                    GRANT SELECT ON push_quality_control_admission_repairs TO qa_runtime;
                END IF; END $$;
                """);
        }
        var repairs = new ArrayList<Repair>();
        try (var sql = connection.createStatement(); var rows = sql.executeQuery("""
                SELECT r.id,r.project_id,r.dataset_revision_id,r.profile_publication_id,r.profile_id,
                    r.profile_version,r.execution_plan_digest,r.run_plan::text,r.revision,r.request_fingerprint,
                    r.status,r.started_at,r.completed_at,r.completed_item_count,r.failed_item_count,
                    p.phase,p.start_command IS NULL AS no_start,p.source_hash,
                    o.status AS operational_status,o.started_at AS operational_started_at,
                    o.processed_rows,o.source_sha256,
                    NOT EXISTS(SELECT 1 FROM push_evaluation_jobs j WHERE j.run_id=p.operational_run_id) AS no_job,
                    v.evaluator_code,v.version_number,v.content_digest,v.prompt_digest,
                    pub.evaluator_bindings_json::text,pub.runtime_configuration_json::text,
                    pub.project_id AS publication_project,pub.profile_id AS publication_profile,
                    pub.profile_version AS publication_profile_version,pub.execution_plan_digest AS publication_plan
                FROM push_quality_dataset_test_runs r
                LEFT JOIN push_quality_dataset_run_provisioning p ON p.run_id=r.id AND p.project_id=r.project_id
                LEFT JOIN push_evaluation_runs o ON o.id=p.operational_run_id AND o.project_id=r.project_id
                LEFT JOIN push_evaluator_template_versions v
                    ON v.id=(r.run_plan->'publication'->'bindings'->0->>'evaluatorVersionId')::uuid
                LEFT JOIN push_evaluator_profile_publications pub ON pub.id=r.profile_publication_id
                WHERE r.status='PREPARING' AND r.run_plan->>'launchPurpose'='INDEPENDENT_CONTROL'
                ORDER BY r.id
                """)) {
            while (rows.next()) {
                try {
                    Repair repair = prepare(rows);
                    if (repair != null) repairs.add(repair);
                } catch (Exception invalid) {
                    // Do not put JSON, prompts, model settings or parser diagnostics in migration logs.
                    Throwable root = invalid;
                    for (int depth=0; root.getCause()!=null && root.getCause()!=root && depth<12; depth++) root=root.getCause();
                    String origin = root.getStackTrace().length==0 ? "UNAVAILABLE"
                        : root.getStackTrace()[0].getClassName()+":"+root.getStackTrace()[0].getLineNumber();
                    String reason = root instanceof SQLException && root.getMessage()!=null
                        && root.getMessage().matches("CONTROL_ADMISSION_V847_[A-Z_]+") ? root.getMessage() : "UNAVAILABLE";
                    throw failure("UNPROVEN_ADMISSION_" + rows.getObject("id", UUID.class)
                        + " type=" + root.getClass().getSimpleName() + " origin=" + origin + " reason=" + reason);
                }
            }
        }
        if (repairs.isEmpty()) return;
        try (var sql = connection.createStatement(); var rows = sql.executeQuery("""
                SELECT tgenabled FROM pg_trigger WHERE tgrelid='push_quality_dataset_test_runs'::regclass
                    AND tgname='trg_push_quality_dataset_test_runs_guard'
                """)) {
            if (!rows.next() || !"O".equals(rows.getString(1))) throw failure("IMMUTABILITY_GUARD_REQUIRED");
        }
        try (var sql = connection.createStatement()) {
            sql.execute("ALTER TABLE push_quality_dataset_test_runs DISABLE TRIGGER trg_push_quality_dataset_test_runs_guard");
        }
        // Failure rolls back the entire Flyway transaction, including this temporary guard change.
        for (Repair repair : repairs) {
            try (var update = connection.prepareStatement("""
                    WITH changed AS (
                        UPDATE push_quality_dataset_test_runs SET run_plan=?::jsonb,revision=revision+1,
                            updated_at=clock_timestamp()
                        WHERE id=? AND revision=? AND run_plan=?::jsonb AND status='PREPARING'
                        RETURNING id,project_id,run_plan,revision,request_fingerprint
                    ) INSERT INTO push_quality_control_admission_repairs
                        (run_id,project_id,reason_code,before_plan,after_plan,before_revision,after_revision,request_fingerprint)
                    SELECT id,project_id,'COMPARISON_IDENTITY_USED_FOR_EXECUTION',?::jsonb,run_plan,?,revision,request_fingerprint
                    FROM changed
                    """)) {
                update.setString(1, repair.after());
                update.setObject(2, repair.id());
                update.setLong(3, repair.revision());
                update.setString(4, repair.before());
                update.setString(5, repair.before());
                update.setLong(6, repair.revision());
                if (update.executeUpdate() != 1) throw failure("REPAIR_CONFLICT");
            }
        }
        try (var sql = connection.createStatement()) {
            sql.execute("ALTER TABLE push_quality_dataset_test_runs ENABLE TRIGGER trg_push_quality_dataset_test_runs_guard");
        }
    }

    private static Repair prepare(ResultSet row) throws Exception {
        String beforeJson = row.getString("run_plan");
        ObjectNode plan = (ObjectNode) MAPPER.readTree(beforeJson);
        Publication publication = MAPPER.treeToValue(plan.path("publication"), Publication.class);
        PushEvaluatorExecutionMaterial actual = PushEvaluatorExecutionMaterial.fromPublication(publication);
        PushEvaluatorTestDependencies before = MAPPER.treeToValue(plan.path("admissionDependencies"), PushEvaluatorTestDependencies.class);
        String actualFingerprint = PushEvaluatorTestDependencies.materialFingerprint(actual);
        if (before.materialFingerprint().equals(actualFingerprint)) {
            before.requireMaterial(actual);
            return null;
        }
        require(actual.bindings().size() == 1 && "push-dataset-test-run-plan-v1".equals(plan.path("schemaVersion").asText())
            && "push-dataset-provisioning-v1".equals(plan.path("provisioningVersion").asText())
            && "push-control-admission-dependencies-v1".equals(plan.path("admissionDependenciesVersion").asText()));
        require(row.getObject("started_at") == null && row.getObject("completed_at") == null
            && row.getInt("completed_item_count") == 0 && row.getInt("failed_item_count") == 0);
        require(row.getBoolean("no_start"), "START_COMMAND_PRESENT");
        require(row.getBoolean("no_job"), "EXECUTION_JOB_PRESENT");
        require("RESERVED".equals(row.getString("phase")) || "DRAFT_READY".equals(row.getString("phase")));
        String operational = row.getString("operational_status");
        require(operational == null && "RESERVED".equals(row.getString("phase"))
            || "UPLOADED".equals(operational) && row.getObject("operational_started_at") == null
                && row.getInt("processed_rows") == 0 && row.getString("source_hash").equals(row.getString("source_sha256")),
            "OPERATIONAL_EXECUTION_NOT_UNSTARTED");
        StoredPublication stored = MAPPER.treeToValue(plan.path("storedPublication"), StoredPublication.class);
        require(stored.publication().equals(publication)
            && stored.id().equals(row.getObject("profile_publication_id", UUID.class))
            && publication.projectId().equals(row.getObject("project_id", UUID.class))
            && publication.projectId().equals(row.getObject("publication_project", UUID.class))
            && publication.profileId().equals(row.getObject("profile_id", UUID.class))
            && publication.profileId().equals(row.getObject("publication_profile", UUID.class))
            && publication.profileVersion() == row.getLong("profile_version")
            && publication.profileVersion() == row.getLong("publication_profile_version")
            && publication.executionPlanDigest().equals(row.getString("execution_plan_digest"))
            && publication.executionPlanDigest().equals(row.getString("publication_plan"))
            && plan.path("publication").path("bindings").equals(MAPPER.readTree(row.getString("evaluator_bindings_json")))
            && plan.path("publication").path("runtimeConfiguration").equals(MAPPER.readTree(row.getString("runtime_configuration_json"))),
            "PUBLICATION_DRIFT");
        EvaluatorBinding binding = actual.bindings().getFirst();
        require(actual.promptLineage().equals(binding.executionConfiguration().mechanism() == ExecutionMechanism.LLM
            ? EvaluatorPromptLineage.materialized(actual.bindings(), binding.promptDigest())
            : EvaluatorPromptLineage.noSemanticMaterial(actual.bindings())));
        require(binding.evaluatorCode().equals(row.getString("evaluator_code"))
            && binding.evaluatorVersion() == row.getInt("version_number")
            && binding.promptDigest().equals(row.getString("prompt_digest"))
            && binding.promptVersion().equals("global-evaluator-version:" + binding.evaluatorVersionId() + ":" + binding.evaluatorVersion())
            && before.runtimeContracts().get("runtimeConfigurationDigest").equals(
                PushEvaluatorTestDependencies.runtimeConfigurationFingerprint(binding.executionConfiguration())));
        EvaluatorBinding canonical = new EvaluatorBinding(binding.evaluatorCode(), binding.familyCode(), binding.taskType(),
            binding.evaluatorVersionId(), binding.evaluatorVersion(), row.getString("content_digest"),
            binding.promptVersion(), binding.promptDigest(), binding.executionConfiguration());
        var bindings = List.of(canonical);
        var canonicalLineage = canonical.executionConfiguration().mechanism() == ExecutionMechanism.LLM
            ? EvaluatorPromptLineage.materialized(bindings, canonical.promptDigest())
            : EvaluatorPromptLineage.noSemanticMaterial(bindings);
        // This exact equality is the proof of the known bug, not permission to replace arbitrary drift.
        before.requireMaterial(new PushEvaluatorExecutionMaterial(PushEvaluatorExecutionMaterial.VERSION,
            actual.projectId(), bindings, canonicalLineage));
        var after = new PushEvaluatorTestDependencies(before.snapshotVersion(), before.projectId(), before.evaluatorVersionId(),
            actualFingerprint, before.mechanism(), before.inference(), before.transport(), before.capability(),
            before.references(), before.runtimeContracts(), null);
        after.requireMaterial(actual);
        ObjectNode repaired = plan.deepCopy();
        // Compare both sides after the same JSON read boundary (DecimalNode vs
        // DoubleNode is not drift). PostgreSQL also compares numeric JSON values.
        repaired.set("admissionDependencies", MAPPER.readTree(MAPPER.writeValueAsBytes(after)));
        require(((ObjectNode) plan.path("admissionDependencies")).deepCopy().remove(List.of("materialFingerprint", "fingerprint"))
            .equals(((ObjectNode) repaired.path("admissionDependencies")).deepCopy().remove(List.of("materialFingerprint", "fingerprint"))));
        return new Repair(row.getObject("id", UUID.class), row.getLong("revision"), beforeJson, repaired.toString());
    }

    private static void require(boolean proven) throws SQLException { if (!proven) throw failure("PROOF_REQUIRED"); }
    private static void require(boolean proven, String code) throws SQLException { if (!proven) throw failure(code); }
    private static SQLException failure(String code) { return new SQLException("CONTROL_ADMISSION_V847_" + code, "23514"); }
    private record Repair(UUID id, long revision, String before, String after) { }
}
