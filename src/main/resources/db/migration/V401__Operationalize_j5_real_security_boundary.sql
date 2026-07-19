-- J5 real execution boundary: immutable launch manifests, an independent-user
-- dangerous-action approval pause and the final combined WAITING_APPROVAL guard.

CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE IF NOT EXISTS agent_workspace_j5_security_launch_manifests
(
    manifest_id                    UUID PRIMARY KEY,
    workspace_id                   UUID NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    workspace_run_id               UUID NOT NULL
        REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    step_id                        UUID NOT NULL UNIQUE
        REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    parent_artifact_id             UUID NOT NULL UNIQUE
        REFERENCES agent_task_workspace_execution_artifacts(artifact_id) ON DELETE RESTRICT,
    parent_artifact_hash           CHAR(64) NOT NULL,
    parent_artifact_set_hash       CHAR(64) NOT NULL,
    journey_id                     UUID NOT NULL,
    snapshot_hash                  CHAR(64) NOT NULL UNIQUE,
    binding_hash                   CHAR(64) NOT NULL UNIQUE,
    environment_hash               CHAR(64) NOT NULL,
    scenario_set_hash              CHAR(64) NOT NULL,
    runner_origin_hash              CHAR(64) NOT NULL,
    runner_provider                 VARCHAR(80) NOT NULL,
    runner_project                  VARCHAR(160) NOT NULL,
    runner_environment_profile_id  VARCHAR(160) NOT NULL,
    fixture_profile_id             VARCHAR(160) NOT NULL,
    source_profile_id              VARCHAR(160) NOT NULL,
    manifest_json                  TEXT NOT NULL,
    manifest_hash                  CHAR(64) NOT NULL UNIQUE,
    created_at                     TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at                    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_workspace_j5_launch_hashes CHECK (
        parent_artifact_hash ~ '^[0-9a-f]{64}$'
        AND parent_artifact_set_hash ~ '^[0-9a-f]{64}$'
        AND snapshot_hash ~ '^[0-9a-f]{64}$'
        AND binding_hash ~ '^[0-9a-f]{64}$'
        AND environment_hash ~ '^[0-9a-f]{64}$'
        AND scenario_set_hash ~ '^[0-9a-f]{64}$'
        AND runner_origin_hash ~ '^[0-9a-f]{64}$'
        AND manifest_hash ~ '^[0-9a-f]{64}$'
        AND manifest_hash = encode(digest(convert_to(manifest_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_workspace_j5_launch_profiles CHECK (
        runner_environment_profile_id ~ '^[A-Za-z0-9][A-Za-z0-9._:-]{0,159}$'
        AND runner_provider ~ '^[A-Za-z0-9][A-Za-z0-9._:-]{0,79}$'
        AND runner_project ~ '^[A-Za-z0-9][A-Za-z0-9._:-]{0,159}$'
        AND fixture_profile_id ~ '^[A-Za-z0-9][A-Za-z0-9._:-]{0,159}$'
        AND source_profile_id ~ '^[A-Za-z0-9][A-Za-z0-9._:-]{0,159}$'
    ),
    CONSTRAINT chk_workspace_j5_launch_json CHECK (
        jsonb_typeof(manifest_json::JSONB) = 'object'
        AND manifest_json::JSONB ->> 'schemaVersion' = 'j5-security-launch-manifest-v1'
        AND manifest_json::JSONB ->> 'manifestId' = manifest_id::TEXT
        AND manifest_json::JSONB ->> 'workspaceId' = workspace_id::TEXT
        AND manifest_json::JSONB ->> 'workspaceRunId' = workspace_run_id::TEXT
        AND manifest_json::JSONB ->> 'stepId' = step_id::TEXT
        AND manifest_json::JSONB ->> 'parentArtifactId' = parent_artifact_id::TEXT
        AND manifest_json::JSONB ->> 'parentArtifactHash' = parent_artifact_hash
        AND manifest_json::JSONB ->> 'parentArtifactSetHash' = parent_artifact_set_hash
        AND manifest_json::JSONB #>> '{snapshot,journeyId}' = journey_id::TEXT
        AND manifest_json::JSONB #>> '{snapshot,snapshotHash}' = snapshot_hash
        AND manifest_json::JSONB #>> '{binding,bindingHash}' = binding_hash
        AND manifest_json::JSONB #>> '{binding,environmentHash}' = environment_hash
        AND manifest_json::JSONB #>> '{binding,scenarioSetHash}' = scenario_set_hash
        AND manifest_json::JSONB ->> 'runnerOriginHash' = runner_origin_hash
        AND manifest_json::JSONB ->> 'runnerProvider' = runner_provider
        AND manifest_json::JSONB ->> 'runnerProject' = runner_project
        AND manifest_json::JSONB ->> 'runnerEnvironmentProfileId'
            = runner_environment_profile_id
        AND manifest_json::JSONB ->> 'fixtureProfileId' = fixture_profile_id
        AND manifest_json::JSONB ->> 'sourceProfileId' = source_profile_id
        AND (manifest_json::JSONB ->> 'createdAt')::TIMESTAMP WITH TIME ZONE = created_at
    )
);

CREATE INDEX IF NOT EXISTS idx_workspace_j5_launch_run
    ON agent_workspace_j5_security_launch_manifests(workspace_run_id, recorded_at DESC);

CREATE OR REPLACE FUNCTION reject_workspace_j5_security_boundary_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = public, pg_temp
AS $$
BEGIN
    RAISE EXCEPTION 'J5 security boundary evidence is append-only' USING ERRCODE = '42501';
END;
$$;

DROP TRIGGER IF EXISTS trg_workspace_j5_launch_append_only
    ON agent_workspace_j5_security_launch_manifests;
CREATE TRIGGER trg_workspace_j5_launch_append_only
    BEFORE UPDATE OR DELETE ON agent_workspace_j5_security_launch_manifests
    FOR EACH ROW EXECUTE FUNCTION reject_workspace_j5_security_boundary_mutation();

CREATE OR REPLACE FUNCTION register_workspace_j5_security_launch_manifest(
    p_manifest_id UUID, p_workspace_id UUID, p_run_id UUID, p_step_id UUID,
    p_parent_artifact_id UUID, p_parent_artifact_hash VARCHAR,
    p_parent_artifact_set_hash VARCHAR, p_journey_id UUID,
    p_snapshot_hash VARCHAR, p_binding_hash VARCHAR, p_environment_hash VARCHAR,
    p_scenario_set_hash VARCHAR, p_runner_origin_hash VARCHAR,
    p_runner_provider VARCHAR, p_runner_project VARCHAR,
    p_runner_environment_profile_id VARCHAR,
    p_fixture_profile_id VARCHAR, p_source_profile_id VARCHAR,
    p_manifest_json TEXT, p_manifest_hash VARCHAR,
    p_created_at TIMESTAMP WITH TIME ZONE
)
RETURNS TABLE(manifest_json TEXT, manifest_hash CHAR(64))
LANGUAGE plpgsql
SET search_path = public, pg_temp
AS $$
DECLARE
    existing agent_workspace_j5_security_launch_manifests%ROWTYPE;
    run_record agent_task_workspace_runs%ROWTYPE;
    step_record agent_task_workspace_run_steps%ROWTYPE;
    artifact_record agent_task_workspace_execution_artifacts%ROWTYPE;
    snapshot_record agent_workspace_security_journey_states%ROWTYPE;
    expected_scenario_ids JSONB;
BEGIN
    IF p_manifest_id IS NULL OR p_workspace_id IS NULL OR p_run_id IS NULL
       OR p_step_id IS NULL OR p_parent_artifact_id IS NULL OR p_journey_id IS NULL
       OR p_created_at IS NULL OR p_manifest_json IS NULL
       OR p_parent_artifact_hash !~ '^[0-9a-f]{64}$'
       OR p_parent_artifact_set_hash !~ '^[0-9a-f]{64}$'
       OR p_snapshot_hash !~ '^[0-9a-f]{64}$'
       OR p_binding_hash !~ '^[0-9a-f]{64}$'
       OR p_environment_hash !~ '^[0-9a-f]{64}$'
       OR p_scenario_set_hash !~ '^[0-9a-f]{64}$'
       OR p_runner_origin_hash !~ '^[0-9a-f]{64}$'
       OR p_manifest_hash !~ '^[0-9a-f]{64}$' THEN
        RAISE EXCEPTION 'J5 launch manifest is incomplete' USING ERRCODE = '22023';
    END IF;
    IF encode(digest(convert_to(p_manifest_json, 'UTF8'), 'sha256'), 'hex')
        <> lower(p_manifest_hash) THEN
        RAISE EXCEPTION 'J5 launch manifest digest is invalid' USING ERRCODE = '23514';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_binding_hash, 401));
    SELECT * INTO existing FROM agent_workspace_j5_security_launch_manifests item
    WHERE item.manifest_id = p_manifest_id OR item.step_id = p_step_id
       OR item.snapshot_hash = lower(p_snapshot_hash)
       OR item.binding_hash = lower(p_binding_hash)
       OR item.manifest_hash = lower(p_manifest_hash)
    LIMIT 1;
    IF existing.manifest_id IS NOT NULL THEN
        IF existing.manifest_id <> p_manifest_id OR existing.workspace_id <> p_workspace_id
           OR existing.workspace_run_id <> p_run_id OR existing.step_id <> p_step_id
           OR existing.parent_artifact_id <> p_parent_artifact_id
           OR existing.parent_artifact_hash <> lower(p_parent_artifact_hash)
           OR existing.parent_artifact_set_hash <> lower(p_parent_artifact_set_hash)
           OR existing.journey_id <> p_journey_id
           OR existing.snapshot_hash <> lower(p_snapshot_hash)
           OR existing.binding_hash <> lower(p_binding_hash)
           OR existing.environment_hash <> lower(p_environment_hash)
           OR existing.scenario_set_hash <> lower(p_scenario_set_hash)
           OR existing.runner_origin_hash <> lower(p_runner_origin_hash)
           OR existing.runner_provider <> BTRIM(p_runner_provider)
           OR existing.runner_project <> BTRIM(p_runner_project)
           OR existing.runner_environment_profile_id <> BTRIM(p_runner_environment_profile_id)
           OR existing.fixture_profile_id <> BTRIM(p_fixture_profile_id)
           OR existing.source_profile_id <> BTRIM(p_source_profile_id)
           OR existing.manifest_json <> p_manifest_json
           OR existing.manifest_hash <> lower(p_manifest_hash)
           OR existing.created_at <> p_created_at THEN
            RAISE EXCEPTION 'J5 launch manifest replay has different content'
                USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.manifest_json, existing.manifest_hash;
        RETURN;
    END IF;
    SELECT * INTO run_record FROM agent_task_workspace_runs item
    WHERE item.id = p_run_id AND item.workspace_id = p_workspace_id FOR SHARE;
    SELECT * INTO step_record FROM agent_task_workspace_run_steps item
    WHERE item.id = p_step_id AND item.run_id = p_run_id FOR SHARE;
    SELECT * INTO artifact_record FROM agent_task_workspace_execution_artifacts item
    WHERE item.artifact_id = p_parent_artifact_id FOR SHARE;
    SELECT * INTO snapshot_record FROM agent_workspace_security_journey_states item
    WHERE item.journey_id = p_journey_id AND item.snapshot_hash = lower(p_snapshot_hash)
    FOR SHARE;
    SELECT COALESCE(jsonb_agg(scenario ->> 'scenarioId' ORDER BY scenario ->> 'scenarioId'), '[]')
      INTO expected_scenario_ids
    FROM jsonb_array_elements(snapshot_record.snapshot_json::JSONB #> '{plan,scenarios}') scenario;
    IF run_record.id IS NULL OR step_record.id IS NULL OR artifact_record.artifact_id IS NULL
       OR snapshot_record.journey_id IS NULL
       OR run_record.route_journey <> 'J5_SECURITY_REVIEW'
       OR step_record.step_key <> 'sandbox-verification'
       OR step_record.capability_id <> 'qa.security.sandbox-run'
       OR step_record.queue_task_id IS NULL
       OR artifact_record.workspace_id <> p_workspace_id
       OR artifact_record.run_id <> p_run_id
       OR NOT EXISTS (
            SELECT 1 FROM agent_task_workspace_run_step_dependencies dependency
            WHERE dependency.run_id = p_run_id
              AND dependency.step_id = p_step_id
              AND dependency.depends_on_step_id = artifact_record.step_id)
       OR artifact_record.artifact_type <> 'j5.security-test-model'
       OR artifact_record.content_hash <> lower(p_parent_artifact_hash)
       OR snapshot_record.workspace_id <> p_workspace_id
       OR snapshot_record.scope_hash <> p_manifest_json::JSONB #>> '{binding,scopeHash}'
       OR snapshot_record.source_bundle_hash
            <> p_manifest_json::JSONB #>> '{binding,sourceBundleHash}'
       OR snapshot_record.plan_hash <> p_manifest_json::JSONB #>> '{binding,planHash}'
       OR snapshot_record.generated_test_bundle_hash
            <> p_manifest_json::JSONB #>> '{binding,generatedTestBundleHash}'
       OR snapshot_record.environment_hash <> lower(p_environment_hash)
       OR (COALESCE(snapshot_record.dangerous_approval_hash, repeat('0', 64))
            <> p_manifest_json::JSONB #>> '{binding,approvalHash}')
       OR expected_scenario_ids <> p_manifest_json::JSONB -> 'orderedScenarioIds'
       OR snapshot_record.snapshot_json::JSONB <> p_manifest_json::JSONB -> 'snapshot'
       OR p_manifest_json::JSONB #>> '{binding,bindingHash}' <> lower(p_binding_hash)
       OR p_manifest_json::JSONB #>> '{binding,environmentHash}' <> lower(p_environment_hash)
       OR p_manifest_json::JSONB #>> '{binding,scenarioSetHash}' <> lower(p_scenario_set_hash)
       OR p_manifest_json::JSONB ->> 'runnerOriginHash' <> lower(p_runner_origin_hash)
       OR p_manifest_json::JSONB ->> 'runnerProvider' <> BTRIM(p_runner_provider)
       OR p_manifest_json::JSONB ->> 'runnerProject' <> BTRIM(p_runner_project) THEN
        RAISE EXCEPTION 'J5 launch manifest is not bound to exact persisted evidence'
            USING ERRCODE = '23514';
    END IF;
    INSERT INTO agent_workspace_j5_security_launch_manifests(
        manifest_id, workspace_id, workspace_run_id, step_id, parent_artifact_id,
        parent_artifact_hash, parent_artifact_set_hash, journey_id, snapshot_hash,
        binding_hash, environment_hash, scenario_set_hash,
        runner_origin_hash, runner_provider, runner_project,
        runner_environment_profile_id, fixture_profile_id, source_profile_id,
        manifest_json, manifest_hash, created_at
    ) VALUES (
        p_manifest_id, p_workspace_id, p_run_id, p_step_id, p_parent_artifact_id,
        lower(p_parent_artifact_hash), lower(p_parent_artifact_set_hash), p_journey_id,
        lower(p_snapshot_hash), lower(p_binding_hash), lower(p_environment_hash),
        lower(p_scenario_set_hash), lower(p_runner_origin_hash),
        BTRIM(p_runner_provider), BTRIM(p_runner_project),
        BTRIM(p_runner_environment_profile_id),
        BTRIM(p_fixture_profile_id), BTRIM(p_source_profile_id), p_manifest_json,
        lower(p_manifest_hash), p_created_at
    );
    RETURN QUERY SELECT p_manifest_json, lower(p_manifest_hash)::CHAR(64);
END;
$$;

CREATE TABLE IF NOT EXISTS agent_workspace_j5_dangerous_approval_pauses
(
    pause_id                       UUID PRIMARY KEY,
    approval_id                    UUID NOT NULL UNIQUE,
    workspace_id                   UUID NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    workspace_run_id               UUID NOT NULL UNIQUE
        REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    assistant_run_id               UUID NOT NULL UNIQUE
        REFERENCES agent_qa_assistant_run_bindings(assistant_run_id) ON DELETE RESTRICT,
    approval_step_id               UUID NOT NULL UNIQUE
        REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    approval_task_id               UUID NOT NULL UNIQUE
        REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    journey_id                     UUID NOT NULL,
    snapshot_hash                  CHAR(64) NOT NULL UNIQUE,
    scope_hash                     CHAR(64) NOT NULL,
    plan_hash                      CHAR(64) NOT NULL,
    environment_hash               CHAR(64) NOT NULL,
    dangerous_scenario_set_hash    CHAR(64) NOT NULL,
    target_hash                    CHAR(64) NOT NULL UNIQUE,
    requested_by                   VARCHAR(160) NOT NULL,
    idempotency_key                VARCHAR(200) NOT NULL UNIQUE,
    requested_at                   TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at                     TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at                    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_workspace_j5_approval_hashes CHECK (
        snapshot_hash ~ '^[0-9a-f]{64}$' AND scope_hash ~ '^[0-9a-f]{64}$'
        AND plan_hash ~ '^[0-9a-f]{64}$' AND environment_hash ~ '^[0-9a-f]{64}$'
        AND dangerous_scenario_set_hash ~ '^[0-9a-f]{64}$'
        AND target_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_workspace_j5_approval_time CHECK (expires_at > requested_at),
    CONSTRAINT chk_workspace_j5_approval_text CHECK (
        NULLIF(BTRIM(requested_by), '') IS NOT NULL AND LENGTH(BTRIM(requested_by)) <= 160
        AND NULLIF(BTRIM(idempotency_key), '') IS NOT NULL
        AND LENGTH(BTRIM(idempotency_key)) <= 200
    )
);

CREATE TABLE IF NOT EXISTS agent_workspace_j5_dangerous_approval_decisions
(
    decision_id       UUID PRIMARY KEY,
    pause_id          UUID NOT NULL UNIQUE
        REFERENCES agent_workspace_j5_dangerous_approval_pauses(pause_id) ON DELETE RESTRICT,
    approval_id       UUID NOT NULL UNIQUE,
    target_hash       CHAR(64) NOT NULL,
    decision          VARCHAR(16) NOT NULL,
    decided_by        VARCHAR(160) NOT NULL,
    reason_hash       CHAR(64) NOT NULL,
    idempotency_key   VARCHAR(200) NOT NULL UNIQUE,
    decided_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    decision_hash     CHAR(64) NOT NULL UNIQUE,
    recorded_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_workspace_j5_decision_value CHECK (decision IN ('APPROVED', 'REJECTED')),
    CONSTRAINT chk_workspace_j5_decision_hashes CHECK (
        target_hash ~ '^[0-9a-f]{64}$' AND reason_hash ~ '^[0-9a-f]{64}$'
        AND decision_hash ~ '^[0-9a-f]{64}$'
    )
);

CREATE TABLE IF NOT EXISTS agent_workspace_j5_dangerous_approval_resume_events
(
    resume_id      UUID PRIMARY KEY,
    pause_id       UUID NOT NULL UNIQUE
        REFERENCES agent_workspace_j5_dangerous_approval_pauses(pause_id) ON DELETE RESTRICT,
    approval_id    UUID NOT NULL UNIQUE,
    decision_id    UUID NOT NULL UNIQUE
        REFERENCES agent_workspace_j5_dangerous_approval_decisions(decision_id) ON DELETE RESTRICT,
    task_id        UUID NOT NULL UNIQUE REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    resumed_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    resume_hash    CHAR(64) NOT NULL UNIQUE,
    recorded_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_workspace_j5_resume_hash CHECK (resume_hash ~ '^[0-9a-f]{64}$')
);

DROP TRIGGER IF EXISTS trg_workspace_j5_approval_pause_append_only
    ON agent_workspace_j5_dangerous_approval_pauses;
CREATE TRIGGER trg_workspace_j5_approval_pause_append_only
    BEFORE UPDATE OR DELETE ON agent_workspace_j5_dangerous_approval_pauses
    FOR EACH ROW EXECUTE FUNCTION reject_workspace_j5_security_boundary_mutation();
DROP TRIGGER IF EXISTS trg_workspace_j5_approval_decision_append_only
    ON agent_workspace_j5_dangerous_approval_decisions;
CREATE TRIGGER trg_workspace_j5_approval_decision_append_only
    BEFORE UPDATE OR DELETE ON agent_workspace_j5_dangerous_approval_decisions
    FOR EACH ROW EXECUTE FUNCTION reject_workspace_j5_security_boundary_mutation();
DROP TRIGGER IF EXISTS trg_workspace_j5_approval_resume_append_only
    ON agent_workspace_j5_dangerous_approval_resume_events;
CREATE TRIGGER trg_workspace_j5_approval_resume_append_only
    BEFORE UPDATE OR DELETE ON agent_workspace_j5_dangerous_approval_resume_events
    FOR EACH ROW EXECUTE FUNCTION reject_workspace_j5_security_boundary_mutation();

CREATE OR REPLACE FUNCTION workspace_j5_dangerous_approval_target_hash(
    p_workspace_id UUID, p_run_id UUID, p_step_id UUID, p_journey_id UUID,
    p_snapshot_hash VARCHAR, p_scope_hash VARCHAR, p_plan_hash VARCHAR,
    p_environment_hash VARCHAR, p_dangerous_scenario_set_hash VARCHAR
)
RETURNS CHAR(64)
LANGUAGE SQL
IMMUTABLE
STRICT
SET search_path = public, pg_temp
AS $$
    SELECT encode(digest(convert_to(
        'j5-dangerous-approval-target-v1' || chr(10)
        || p_workspace_id || chr(10) || p_run_id || chr(10) || p_step_id || chr(10)
        || p_journey_id || chr(10) || lower(p_snapshot_hash) || chr(10)
        || lower(p_scope_hash) || chr(10) || lower(p_plan_hash) || chr(10)
        || lower(p_environment_hash) || chr(10)
        || lower(p_dangerous_scenario_set_hash), 'UTF8'), 'sha256'), 'hex')::CHAR(64)
$$;

CREATE OR REPLACE FUNCTION workspace_j5_dangerous_approval_decision_hash(
    p_decision_id UUID, p_pause_id UUID, p_approval_id UUID, p_target_hash VARCHAR,
    p_decision VARCHAR, p_decided_by VARCHAR, p_reason_hash VARCHAR,
    p_idempotency_key VARCHAR, p_decided_at TIMESTAMP WITH TIME ZONE
)
RETURNS CHAR(64)
LANGUAGE SQL
IMMUTABLE
STRICT
SET search_path = public, pg_temp
AS $$
    SELECT encode(digest(convert_to(
        'j5-dangerous-approval-decision-v1' || chr(10)
        || p_decision_id || chr(0) || p_pause_id || chr(0) || p_approval_id || chr(0)
        || lower(p_target_hash) || chr(0) || upper(BTRIM(p_decision)) || chr(0)
        || BTRIM(p_decided_by) || chr(0) || lower(p_reason_hash) || chr(0)
        || BTRIM(p_idempotency_key) || chr(0) || p_decided_at,
        'UTF8'), 'sha256'), 'hex')::CHAR(64)
$$;

CREATE OR REPLACE FUNCTION register_workspace_j5_dangerous_approval(
    p_pause_id UUID, p_approval_id UUID, p_workspace_id UUID, p_run_id UUID,
    p_step_id UUID, p_journey_id UUID, p_snapshot_hash VARCHAR,
    p_scope_hash VARCHAR, p_plan_hash VARCHAR, p_environment_hash VARCHAR,
    p_dangerous_scenario_set_hash VARCHAR, p_idempotency_key VARCHAR
)
RETURNS TABLE(
    pause_id UUID, approval_id UUID, assistant_run_id UUID, approval_task_id UUID,
    target_hash CHAR(64), requested_by VARCHAR, requested_at TIMESTAMP WITH TIME ZONE,
    expires_at TIMESTAMP WITH TIME ZONE, created_new BOOLEAN
)
LANGUAGE plpgsql
SET search_path = public, pg_temp
AS $$
DECLARE
    existing agent_workspace_j5_dangerous_approval_pauses%ROWTYPE;
    run_record agent_task_workspace_runs%ROWTYPE;
    step_record agent_task_workspace_run_steps%ROWTYPE;
    binding_record agent_qa_assistant_run_bindings%ROWTYPE;
    snapshot_record agent_workspace_security_journey_states%ROWTYPE;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    expiry TIMESTAMP WITH TIME ZONE := database_now + INTERVAL '24 hours';
    exact_target CHAR(64);
    exact_key TEXT;
BEGIN
    IF p_pause_id IS NULL OR p_approval_id IS NULL OR p_workspace_id IS NULL
       OR p_run_id IS NULL OR p_step_id IS NULL OR p_journey_id IS NULL
       OR p_snapshot_hash !~ '^[0-9a-f]{64}$' OR p_scope_hash !~ '^[0-9a-f]{64}$'
       OR p_plan_hash !~ '^[0-9a-f]{64}$' OR p_environment_hash !~ '^[0-9a-f]{64}$'
       OR p_dangerous_scenario_set_hash !~ '^[0-9a-f]{64}$'
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL THEN
        RAISE EXCEPTION 'J5 dangerous approval registration is incomplete'
            USING ERRCODE = '22023';
    END IF;
    exact_target := workspace_j5_dangerous_approval_target_hash(
        p_workspace_id, p_run_id, p_step_id, p_journey_id, p_snapshot_hash,
        p_scope_hash, p_plan_hash, p_environment_hash, p_dangerous_scenario_set_hash);
    exact_key := 'j5-dangerous:' || p_run_id || ':' || p_step_id || ':'
        || substring(lower(p_dangerous_scenario_set_hash), 1, 16);
    IF BTRIM(p_idempotency_key) <> exact_key THEN
        RAISE EXCEPTION 'J5 dangerous approval idempotency key is not exact'
            USING ERRCODE = '23514';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_pause_id::TEXT, 402));
    SELECT * INTO existing FROM agent_workspace_j5_dangerous_approval_pauses item
    WHERE item.pause_id = p_pause_id OR item.approval_id = p_approval_id
       OR item.workspace_run_id = p_run_id OR item.approval_step_id = p_step_id
       OR item.snapshot_hash = lower(p_snapshot_hash)
       OR item.idempotency_key = BTRIM(p_idempotency_key)
    LIMIT 1;
    IF existing.pause_id IS NOT NULL THEN
        IF existing.pause_id <> p_pause_id OR existing.approval_id <> p_approval_id
           OR existing.workspace_id <> p_workspace_id OR existing.workspace_run_id <> p_run_id
           OR existing.approval_step_id <> p_step_id OR existing.journey_id <> p_journey_id
           OR existing.snapshot_hash <> lower(p_snapshot_hash)
           OR existing.scope_hash <> lower(p_scope_hash)
           OR existing.plan_hash <> lower(p_plan_hash)
           OR existing.environment_hash <> lower(p_environment_hash)
           OR existing.dangerous_scenario_set_hash <> lower(p_dangerous_scenario_set_hash)
           OR existing.target_hash <> exact_target
           OR existing.idempotency_key <> BTRIM(p_idempotency_key) THEN
            RAISE EXCEPTION 'J5 dangerous approval replay has different target'
                USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.pause_id, existing.approval_id,
            existing.assistant_run_id, existing.approval_task_id, existing.target_hash,
            existing.requested_by, existing.requested_at, existing.expires_at, FALSE;
        RETURN;
    END IF;
    SELECT * INTO run_record FROM agent_task_workspace_runs item
    WHERE item.id = p_run_id AND item.workspace_id = p_workspace_id FOR SHARE;
    SELECT * INTO step_record FROM agent_task_workspace_run_steps item
    WHERE item.id = p_step_id AND item.run_id = p_run_id FOR SHARE;
    SELECT * INTO binding_record FROM agent_qa_assistant_run_bindings item
    WHERE item.workspace_run_id = p_run_id FOR SHARE;
    SELECT * INTO snapshot_record FROM agent_workspace_security_journey_states item
    WHERE item.journey_id = p_journey_id AND item.sequence = 1
      AND item.snapshot_hash = lower(p_snapshot_hash) FOR SHARE;
    IF run_record.id IS NULL OR step_record.id IS NULL
       OR binding_record.assistant_run_id IS NULL OR snapshot_record.journey_id IS NULL
       OR run_record.route_journey <> 'J5_SECURITY_REVIEW'
       OR binding_record.intent <> 'J5_API_ACCESS_SECURITY'
       OR binding_record.workspace_id <> p_workspace_id
       OR step_record.step_key <> 'sandbox-verification'
       OR step_record.capability_id <> 'qa.security.sandbox-run'
       OR step_record.queue_task_id IS NULL
       OR snapshot_record.workspace_id <> p_workspace_id
       OR snapshot_record.stage <> 'PLANNED'
       OR snapshot_record.plan_status <> 'READY'
       OR snapshot_record.dangerous_scenario_count < 1
       OR snapshot_record.scope_hash <> lower(p_scope_hash)
       OR snapshot_record.plan_hash <> lower(p_plan_hash)
       OR snapshot_record.environment_hash <> lower(p_environment_hash)
       OR snapshot_record.snapshot_json::JSONB #>> '{plan,dangerousScenarioSetHash}'
            <> lower(p_dangerous_scenario_set_hash)
       OR NULLIF(BTRIM(run_record.created_by), '') IS NULL THEN
        RAISE EXCEPTION 'J5 dangerous approval target is not exact persisted J5 evidence'
            USING ERRCODE = '23514';
    END IF;
    INSERT INTO agent_workspace_j5_dangerous_approval_pauses(
        pause_id, approval_id, workspace_id, workspace_run_id, assistant_run_id,
        approval_step_id, approval_task_id, journey_id, snapshot_hash, scope_hash,
        plan_hash, environment_hash, dangerous_scenario_set_hash, target_hash,
        requested_by, idempotency_key, requested_at, expires_at
    ) VALUES (
        p_pause_id, p_approval_id, p_workspace_id, p_run_id,
        binding_record.assistant_run_id, p_step_id, step_record.queue_task_id,
        p_journey_id, lower(p_snapshot_hash), lower(p_scope_hash), lower(p_plan_hash),
        lower(p_environment_hash), lower(p_dangerous_scenario_set_hash), exact_target,
        BTRIM(run_record.created_by), BTRIM(p_idempotency_key), database_now, expiry
    );
    RETURN QUERY SELECT p_pause_id, p_approval_id, binding_record.assistant_run_id,
        step_record.queue_task_id, exact_target, BTRIM(run_record.created_by)::VARCHAR,
        database_now, expiry, TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION wait_workspace_j5_dangerous_approval(
    p_pause_id UUID, p_task_id UUID, p_worker_id VARCHAR, p_fencing_token BIGINT
)
RETURNS TABLE(task_status VARCHAR, approval_state VARCHAR, target_hash CHAR(64))
LANGUAGE plpgsql
SET search_path = public, pg_temp
AS $$
DECLARE
    pause_record agent_workspace_j5_dangerous_approval_pauses%ROWTYPE;
    task_record agent_runtime_tasks%ROWTYPE;
    decision_record agent_workspace_j5_dangerous_approval_decisions%ROWTYPE;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    state VARCHAR;
BEGIN
    IF p_pause_id IS NULL OR p_task_id IS NULL OR NULLIF(BTRIM(p_worker_id), '') IS NULL
       OR p_fencing_token IS NULL OR p_fencing_token < 1 THEN
        RAISE EXCEPTION 'J5 dangerous approval wait coordinates are incomplete'
            USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_pause_id::TEXT, 403));
    SELECT * INTO pause_record FROM agent_workspace_j5_dangerous_approval_pauses item
    WHERE item.pause_id = p_pause_id;
    SELECT * INTO task_record FROM agent_runtime_tasks item WHERE item.id = p_task_id FOR UPDATE;
    SELECT * INTO decision_record FROM agent_workspace_j5_dangerous_approval_decisions item
    WHERE item.pause_id = p_pause_id;
    IF pause_record.pause_id IS NULL OR task_record.id IS NULL
       OR pause_record.approval_task_id <> p_task_id THEN
        RAISE EXCEPTION 'J5 exact dangerous approval pause is absent' USING ERRCODE = '55001';
    END IF;
    state := CASE WHEN decision_record.decision = 'APPROVED'
                           AND pause_record.expires_at > database_now THEN 'APPROVED'
                  WHEN decision_record.decision = 'REJECTED' THEN 'REJECTED'
                  WHEN pause_record.expires_at <= database_now THEN 'EXPIRED'
                  ELSE 'PENDING' END;
    IF task_record.status = 'WAITING_APPROVAL'
       OR (state IN ('APPROVED', 'REJECTED') AND task_record.status = 'QUEUED') THEN
        RETURN QUERY SELECT task_record.status, state, pause_record.target_hash;
        RETURN;
    END IF;
    IF state IN ('APPROVED', 'REJECTED') THEN
        RAISE EXCEPTION 'J5 decided approval lost its exact requeued task' USING ERRCODE = '55000';
    END IF;
    IF task_record.status NOT IN ('CLAIMED', 'RUNNING')
       OR NOT EXISTS (SELECT 1 FROM agent_runtime_task_leases lease
          WHERE lease.task_id = p_task_id AND lease.worker_id = BTRIM(p_worker_id)
            AND lease.fencing_token = p_fencing_token AND lease.expires_at > database_now) THEN
        RAISE EXCEPTION 'J5 approval task has no active exact lease' USING ERRCODE = '55000';
    END IF;
    PERFORM set_config('app.j5_approval_transition_task', p_task_id::TEXT, TRUE);
    UPDATE agent_runtime_tasks SET status = 'WAITING_APPROVAL',
        blocked_reason = CASE WHEN state = 'EXPIRED'
            THEN 'J5_DANGEROUS_ACTION_APPROVAL_EXPIRED'
            ELSE 'J5_DANGEROUS_ACTION_APPROVAL_PENDING' END,
        updated_at = database_now WHERE id = p_task_id;
    DELETE FROM agent_runtime_task_leases WHERE task_id = p_task_id;
    INSERT INTO agent_task_workspace_step_events(
        event_id, run_id, step_id, event_type, step_status, details_json, created_at
    ) VALUES (
        gen_random_uuid(), pause_record.workspace_run_id, pause_record.approval_step_id,
        'J5_DANGEROUS_APPROVAL_WAIT_STARTED', 'WAITING_APPROVAL',
        jsonb_build_object('pauseId', p_pause_id, 'approvalId', pause_record.approval_id,
            'targetHash', pause_record.target_hash, 'approvalState', state)::TEXT,
        database_now
    );
    RETURN QUERY SELECT 'WAITING_APPROVAL'::VARCHAR, state, pause_record.target_hash;
END;
$$;

CREATE OR REPLACE FUNCTION decide_workspace_j5_dangerous_approval(
    p_decision_id UUID, p_pause_id UUID, p_approval_id UUID, p_decision VARCHAR,
    p_decided_by VARCHAR, p_reason_hash VARCHAR, p_idempotency_key VARCHAR
)
RETURNS TABLE(decision_id UUID)
LANGUAGE plpgsql
SET search_path = public, pg_temp
AS $$
DECLARE
    pause_record agent_workspace_j5_dangerous_approval_pauses%ROWTYPE;
    existing agent_workspace_j5_dangerous_approval_decisions%ROWTYPE;
    current_status VARCHAR;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    exact_decision VARCHAR := upper(BTRIM(p_decision));
    exact_hash CHAR(64);
    exact_resume_id UUID;
    exact_resume_hash CHAR(64);
BEGIN
    IF p_decision_id IS NULL OR p_pause_id IS NULL OR p_approval_id IS NULL
       OR exact_decision NOT IN ('APPROVED', 'REJECTED')
       OR NULLIF(BTRIM(p_decided_by), '') IS NULL OR LENGTH(BTRIM(p_decided_by)) > 160
       OR p_reason_hash !~ '^[0-9a-f]{64}$'
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL
       OR LENGTH(BTRIM(p_idempotency_key)) > 200 THEN
        RAISE EXCEPTION 'J5 dangerous approval decision is incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_pause_id::TEXT, 404));
    SELECT * INTO pause_record FROM agent_workspace_j5_dangerous_approval_pauses item
    WHERE item.pause_id = p_pause_id;
    SELECT * INTO existing FROM agent_workspace_j5_dangerous_approval_decisions item
    WHERE item.decision_id = p_decision_id OR item.pause_id = p_pause_id
       OR item.approval_id = p_approval_id OR item.idempotency_key = BTRIM(p_idempotency_key)
    LIMIT 1;
    IF existing.decision_id IS NOT NULL THEN
        IF existing.decision_id <> p_decision_id OR existing.pause_id <> p_pause_id
           OR existing.approval_id <> p_approval_id OR existing.decision <> exact_decision
           OR existing.decided_by <> BTRIM(p_decided_by)
           OR existing.reason_hash <> lower(p_reason_hash)
           OR existing.idempotency_key <> BTRIM(p_idempotency_key) THEN
            RAISE EXCEPTION 'J5 dangerous approval decision replay differs'
                USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.decision_id;
        RETURN;
    END IF;
    SELECT status INTO current_status FROM agent_runtime_tasks
    WHERE id = pause_record.approval_task_id FOR UPDATE;
    IF pause_record.pause_id IS NULL OR pause_record.approval_id <> p_approval_id
       OR current_status <> 'WAITING_APPROVAL'
       OR pause_record.expires_at <= database_now
       OR pause_record.requested_by = BTRIM(p_decided_by) THEN
        RAISE EXCEPTION 'J5 decision requires another user and an active exact wait'
            USING ERRCODE = '42501';
    END IF;
    exact_hash := workspace_j5_dangerous_approval_decision_hash(
        p_decision_id, p_pause_id, p_approval_id, pause_record.target_hash,
        exact_decision, p_decided_by, p_reason_hash, p_idempotency_key, database_now);
    INSERT INTO agent_workspace_j5_dangerous_approval_decisions(
        decision_id, pause_id, approval_id, target_hash, decision, decided_by,
        reason_hash, idempotency_key, decided_at, decision_hash
    ) VALUES (
        p_decision_id, p_pause_id, p_approval_id, pause_record.target_hash,
        exact_decision, BTRIM(p_decided_by), lower(p_reason_hash),
        BTRIM(p_idempotency_key), database_now, exact_hash
    );
    exact_resume_id := gen_random_uuid();
    exact_resume_hash := encode(digest(convert_to(
        'j5-dangerous-approval-resume-v1' || chr(10) || exact_resume_id || chr(0)
        || p_pause_id || chr(0) || p_approval_id || chr(0) || p_decision_id || chr(0)
        || pause_record.approval_task_id || chr(0) || database_now,
        'UTF8'), 'sha256'), 'hex')::CHAR(64);
    INSERT INTO agent_workspace_j5_dangerous_approval_resume_events(
        resume_id, pause_id, approval_id, decision_id, task_id, resumed_at, resume_hash
    ) VALUES (
        exact_resume_id, p_pause_id, p_approval_id, p_decision_id,
        pause_record.approval_task_id, database_now, exact_resume_hash
    );
    PERFORM set_config('app.j5_approval_transition_task',
        pause_record.approval_task_id::TEXT, TRUE);
    UPDATE agent_runtime_tasks SET status = 'QUEUED', blocked_reason = NULL,
        updated_at = database_now
    WHERE id = pause_record.approval_task_id AND status = 'WAITING_APPROVAL';
    IF NOT FOUND THEN
        RAISE EXCEPTION 'J5 approval lost its waiting task' USING ERRCODE = '55000';
    END IF;
    INSERT INTO agent_task_workspace_step_events(
        event_id, run_id, step_id, event_type, step_status, details_json, created_at
    ) VALUES (
        gen_random_uuid(), pause_record.workspace_run_id, pause_record.approval_step_id,
        'J5_DANGEROUS_APPROVAL_DECIDED_REQUEUED', 'QUEUED',
        jsonb_build_object('pauseId', p_pause_id, 'approvalId', p_approval_id,
            'decision', exact_decision, 'targetHash', pause_record.target_hash,
            'decisionHash', exact_hash)::TEXT, database_now
    );
    RETURN QUERY SELECT p_decision_id;
END;
$$;

-- Preserve every earlier trusted journey branch and add the exact J5 transition.
CREATE OR REPLACE FUNCTION guard_workspace_waiting_approval_task_transition()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = public, pg_temp
AS $$
DECLARE
    trusted_j1_task TEXT := current_setting('app.j1_approval_transition_task', TRUE);
    trusted_j2_task TEXT := current_setting('app.j2_approval_transition_task', TRUE);
    trusted_j3_task TEXT := current_setting('app.j3_approval_transition_task', TRUE);
    trusted_j4_task TEXT := current_setting('app.j4_approval_transition_task', TRUE);
    trusted_j5_task TEXT := current_setting('app.j5_approval_transition_task', TRUE);
    trusted_j7_task TEXT := current_setting('app.j7_approval_transition_task', TRUE);
    trusted BOOLEAN;
BEGIN
    IF NEW.status = OLD.status THEN RETURN NEW; END IF;
    trusted := trusted_j1_task IS NOT DISTINCT FROM NEW.id::TEXT
        OR trusted_j2_task IS NOT DISTINCT FROM NEW.id::TEXT
        OR trusted_j3_task IS NOT DISTINCT FROM NEW.id::TEXT
        OR trusted_j4_task IS NOT DISTINCT FROM NEW.id::TEXT
        OR trusted_j5_task IS NOT DISTINCT FROM NEW.id::TEXT
        OR trusted_j7_task IS NOT DISTINCT FROM NEW.id::TEXT;
    IF NEW.status = 'WAITING_APPROVAL' AND NOT trusted THEN
        RAISE EXCEPTION
            'WAITING_APPROVAL can only be entered by an exact approval pause transition'
            USING ERRCODE = '42501';
    END IF;
    IF OLD.status = 'WAITING_APPROVAL'
       AND NEW.status NOT IN ('WAITING_APPROVAL', 'BLOCKED', 'CANCELLED')
       AND NOT trusted THEN
        RAISE EXCEPTION 'WAITING_APPROVAL can only resume through an exact approval'
            USING ERRCODE = '42501';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_agent_runtime_task_workspace_waiting_approval
    ON agent_runtime_tasks;
CREATE TRIGGER trg_agent_runtime_task_workspace_waiting_approval
    BEFORE UPDATE OF status ON agent_runtime_tasks
    FOR EACH ROW EXECUTE FUNCTION guard_workspace_waiting_approval_task_transition();

REVOKE ALL ON FUNCTION register_workspace_j5_security_launch_manifest(
    UUID, UUID, UUID, UUID, UUID, VARCHAR, VARCHAR, UUID, VARCHAR, VARCHAR,
    VARCHAR, VARCHAR, VARCHAR, VARCHAR, VARCHAR, VARCHAR, VARCHAR, VARCHAR,
    TEXT, VARCHAR,
    TIMESTAMP WITH TIME ZONE) FROM PUBLIC;
REVOKE ALL ON FUNCTION register_workspace_j5_dangerous_approval(
    UUID, UUID, UUID, UUID, UUID, UUID, VARCHAR, VARCHAR, VARCHAR, VARCHAR,
    VARCHAR, VARCHAR) FROM PUBLIC;
REVOKE ALL ON FUNCTION wait_workspace_j5_dangerous_approval(
    UUID, UUID, VARCHAR, BIGINT) FROM PUBLIC;
REVOKE ALL ON FUNCTION decide_workspace_j5_dangerous_approval(
    UUID, UUID, UUID, VARCHAR, VARCHAR, VARCHAR, VARCHAR) FROM PUBLIC;

COMMENT ON TABLE agent_workspace_j5_security_launch_manifests IS
    'Immutable secret-free manifests binding exact J5 workspace evidence to a server runner profile.';
COMMENT ON TABLE agent_workspace_j5_dangerous_approval_pauses IS
    'Exact independent-user approval pauses for dangerous J5 scenario sets.';
