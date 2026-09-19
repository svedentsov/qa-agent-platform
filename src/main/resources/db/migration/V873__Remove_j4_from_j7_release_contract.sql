-- J7 forward contract after removal of legacy J4 exploratory execution.
-- Historical J4 rows remain readable as database state. The NOT VALID
-- checks deliberately validate only new rows and future updates.

ALTER TABLE agent_release_evidence_selection_runs
    DROP CONSTRAINT IF EXISTS chk_agent_release_selection_source;
ALTER TABLE agent_release_evidence_selection_runs
    ADD CONSTRAINT chk_agent_release_selection_source_v873 CHECK (
        (journey_source = 'J1_REQUIREMENTS' AND route_journey = 'J1_REQUIREMENTS_TO_TESTS')
        OR (journey_source = 'J2_REGRESSION' AND route_journey = 'J2_IMPACT_REGRESSION')
        OR (journey_source = 'J3_DEFECT_RETEST' AND route_journey = 'J3_FAILURE_TRIAGE')
        OR (journey_source = 'J5_SECURITY' AND route_journey = 'J5_SECURITY_REVIEW')
        OR (journey_source = 'J6_TEST_DATA' AND route_journey = 'J6_TEST_DATA')
    ) NOT VALID;

ALTER TABLE agent_j7_release_context_captures
    DROP CONSTRAINT IF EXISTS chk_agent_j7_release_context_source_runs;
ALTER TABLE agent_j7_release_context_captures
    ADD CONSTRAINT chk_agent_j7_release_context_source_runs_v873 CHECK (
        jsonb_typeof(source_runs_json) = 'object'
        AND source_runs_json ?& ARRAY[
            'J1_REQUIREMENTS','J2_REGRESSION','J3_DEFECT_RETEST',
            'J5_SECURITY','J6_TEST_DATA'
        ]::TEXT[]
        AND source_runs_json - ARRAY[
            'J1_REQUIREMENTS','J2_REGRESSION','J3_DEFECT_RETEST',
            'J5_SECURITY','J6_TEST_DATA'
        ]::TEXT[] = '{}'::JSONB
    ) NOT VALID;

ALTER TABLE agent_j7_release_context_source_runs
    DROP CONSTRAINT IF EXISTS chk_agent_j7_release_context_source_route;
ALTER TABLE agent_j7_release_context_source_runs
    ADD CONSTRAINT chk_agent_j7_release_context_source_route_v873 CHECK (
        (journey_source = 'J1_REQUIREMENTS' AND route_journey = 'J1_REQUIREMENTS_TO_TESTS')
        OR (journey_source = 'J2_REGRESSION' AND route_journey = 'J2_IMPACT_REGRESSION')
        OR (journey_source = 'J3_DEFECT_RETEST' AND route_journey = 'J3_FAILURE_TRIAGE')
        OR (journey_source = 'J5_SECURITY' AND route_journey = 'J5_SECURITY_REVIEW')
        OR (journey_source = 'J6_TEST_DATA' AND route_journey = 'J6_TEST_DATA')
    ) NOT VALID;

ALTER TABLE agent_release_evidence_selection_capture_runs
    ADD CONSTRAINT chk_agent_release_selection_capture_source_v873 CHECK (
        journey_source IN (
            'J1_REQUIREMENTS', 'J2_REGRESSION', 'J3_DEFECT_RETEST',
            'J5_SECURITY', 'J6_TEST_DATA'
        )
    ) NOT VALID;

CREATE OR REPLACE FUNCTION agent_j7_expected_source_route(p_source VARCHAR)
RETURNS VARCHAR
LANGUAGE SQL
IMMUTABLE
AS $$
    SELECT CASE p_source
        WHEN 'J1_REQUIREMENTS' THEN 'J1_REQUIREMENTS_TO_TESTS'
        WHEN 'J2_REGRESSION' THEN 'J2_IMPACT_REGRESSION'
        WHEN 'J3_DEFECT_RETEST' THEN 'J3_FAILURE_TRIAGE'
        WHEN 'J5_SECURITY' THEN 'J5_SECURITY_REVIEW'
        WHEN 'J6_TEST_DATA' THEN 'J6_TEST_DATA'
        ELSE NULL
    END
$$;

CREATE OR REPLACE FUNCTION agent_j7_required_source_artifacts(p_source VARCHAR)
RETURNS TEXT[]
LANGUAGE SQL
IMMUTABLE
AS $$
    SELECT CASE p_source
        WHEN 'J1_REQUIREMENTS' THEN ARRAY['j1.coverage-matrix','j1.tms-publish-receipt']::TEXT[]
        WHEN 'J2_REGRESSION' THEN ARRAY['j2.regression-plan','j2.ci-run-receipt']::TEXT[]
        WHEN 'J3_DEFECT_RETEST' THEN ARRAY['j3.root-cause','j3.retest-receipt']::TEXT[]
        WHEN 'J5_SECURITY' THEN ARRAY['j5.security-findings','j5.security-sandbox-receipt']::TEXT[]
        WHEN 'J6_TEST_DATA' THEN ARRAY['j6.lifecycle-decision','j6.cleanup-receipt']::TEXT[]
        ELSE NULL
    END
$$;

CREATE OR REPLACE FUNCTION agent_release_selection_hash(
    p_workspace_id UUID, p_release_id VARCHAR, p_release_version VARCHAR,
    p_candidate_id VARCHAR, p_environment VARCHAR, p_source_revision VARCHAR,
    p_as_of TIMESTAMP WITH TIME ZONE, p_candidate_artifact_hash VARCHAR,
    p_evidence_artifact_hash VARCHAR, p_runs JSONB
)
RETURNS CHAR(64)
LANGUAGE SQL
IMMUTABLE
STRICT
AS $$
    SELECT encode(digest(convert_to(agent_runtime_hash_frame_v1(
        'j7-release-selection-v2', ARRAY[
            p_workspace_id::TEXT,
            BTRIM(p_release_id), BTRIM(p_release_version),
            BTRIM(p_candidate_id), BTRIM(p_environment),
            LOWER(BTRIM(p_source_revision)),
            to_char(p_as_of AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'),
            LOWER(p_candidate_artifact_hash), LOWER(p_evidence_artifact_hash),
            p_runs::TEXT
        ]), 'UTF8'), 'sha256'), 'hex')::CHAR(64)
$$;

-- Explicit five-source definitions follow; their bodies preserve the pre-V873
-- scope, receipt, hash, idempotency and provenance checks without regex rewriting.

CREATE OR REPLACE FUNCTION register_agent_release_evidence_selection_v396_unbound(
    p_selection_id UUID, p_workspace_id UUID, p_release_run_id UUID,
    p_release_step_id UUID, p_tenant_id VARCHAR, p_project_id UUID,
    p_session_id UUID, p_release_id VARCHAR, p_release_version VARCHAR,
    p_candidate_id VARCHAR, p_environment VARCHAR, p_source_revision VARCHAR,
    p_as_of TIMESTAMP WITH TIME ZONE, p_candidate_artifact_id UUID,
    p_candidate_artifact_hash VARCHAR, p_evidence_artifact_id UUID,
    p_evidence_artifact_hash VARCHAR, p_runs JSONB
)
RETURNS TABLE(
    stored_selection_id UUID, stored_task_board_id UUID, stored_task_id UUID,
    stored_selection_hash CHAR(64), created_new BOOLEAN
)
LANGUAGE plpgsql
AS $$
DECLARE
    run_record agent_task_workspace_runs%ROWTYPE;
    step_record agent_task_workspace_run_steps%ROWTYPE;
    workspace_record agent_task_workspaces%ROWTYPE;
    source_pair RECORD;
    source_run agent_task_workspace_runs%ROWTYPE;
    existing agent_release_evidence_selections%ROWTYPE;
    expected_route VARCHAR;
    receipt_set_hash CHAR(64);
    calculated_hash CHAR(64);
    inserted BOOLEAN := FALSE;
BEGIN
    IF p_selection_id IS NULL OR p_workspace_id IS NULL OR p_release_run_id IS NULL
       OR p_release_step_id IS NULL OR p_project_id IS NULL OR p_session_id IS NULL
       OR p_candidate_artifact_id IS NULL OR p_evidence_artifact_id IS NULL
       OR NULLIF(BTRIM(p_tenant_id), '') IS NULL
       OR NULLIF(BTRIM(p_release_id), '') IS NULL
       OR NULLIF(BTRIM(p_release_version), '') IS NULL
       OR NULLIF(BTRIM(p_candidate_id), '') IS NULL
       OR NULLIF(BTRIM(p_environment), '') IS NULL
       OR LOWER(BTRIM(p_source_revision)) !~ '^(?:[0-9a-f]{40}|[0-9a-f]{64})$'
       OR p_candidate_artifact_hash !~ '^[0-9a-f]{64}$'
       OR p_evidence_artifact_hash !~ '^[0-9a-f]{64}$'
       OR p_runs IS NULL OR jsonb_typeof(p_runs) <> 'object'
       OR (SELECT array_agg(key ORDER BY key) FROM jsonb_each(p_runs))
          <> ARRAY['J1_REQUIREMENTS','J2_REGRESSION','J3_DEFECT_RETEST',
                   'J5_SECURITY','J6_TEST_DATA']::TEXT[]
       OR EXISTS (SELECT 1 FROM jsonb_each_text(p_runs) WHERE value !~
           '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$') THEN
        RAISE EXCEPTION 'J7 release evidence selection is incomplete' USING ERRCODE = '22023';
    END IF;

    calculated_hash := agent_release_selection_hash(
        p_workspace_id, p_release_id, p_release_version, p_candidate_id,
        p_environment, p_source_revision, p_as_of, p_candidate_artifact_hash,
        p_evidence_artifact_hash, p_runs);
    PERFORM pg_advisory_xact_lock(hashtextextended(calculated_hash, 396));
    SELECT * INTO run_record FROM agent_task_workspace_runs WHERE id = p_release_run_id;
    SELECT * INTO step_record FROM agent_task_workspace_run_steps
      WHERE id = p_release_step_id AND run_id = p_release_run_id;
    SELECT * INTO workspace_record FROM agent_task_workspaces WHERE id = p_workspace_id;
    IF run_record.id IS NULL OR step_record.id IS NULL OR workspace_record.id IS NULL
       OR run_record.workspace_id <> p_workspace_id
       OR run_record.route_journey <> 'J7_RELEASE_GATE'
       OR run_record.tenant_id <> BTRIM(p_tenant_id)
       OR run_record.project_id <> p_project_id OR run_record.session_id <> p_session_id
       OR step_record.step_key <> 'release-scope'
       OR step_record.capability_id <> 'qa.release.evidence'
       OR workspace_record.task_board_id IS NULL OR workspace_record.task_id IS NULL
       OR workspace_record.task_board_id <> run_record.board_id
       OR NOT EXISTS (
            SELECT 1 FROM agent_task_workspace_execution_artifacts artifact
            WHERE artifact.artifact_id = p_candidate_artifact_id
              AND artifact.workspace_id = p_workspace_id
              AND artifact.tenant_id = BTRIM(p_tenant_id)
              AND artifact.project_id = p_project_id
              AND artifact.session_id = p_session_id
              AND artifact.content_hash = LOWER(p_candidate_artifact_hash))
       OR NOT EXISTS (
            SELECT 1 FROM agent_task_workspace_execution_artifacts artifact
            WHERE artifact.artifact_id = p_evidence_artifact_id
              AND artifact.workspace_id = p_workspace_id
              AND artifact.tenant_id = BTRIM(p_tenant_id)
              AND artifact.project_id = p_project_id
              AND artifact.session_id = p_session_id
              AND artifact.content_hash = LOWER(p_evidence_artifact_hash))
       OR NOT EXISTS (
            SELECT 1 FROM agent_runtime_tasks task
            WHERE task.id = step_record.queue_task_id
              AND task.status IN ('CLAIMED', 'RUNNING'))
       OR p_as_of > clock_timestamp() + INTERVAL '1 minute' THEN
        RAISE EXCEPTION 'J7 exact release scope task is unavailable' USING ERRCODE = '55001';
    END IF;

    SELECT * INTO existing FROM agent_release_evidence_selections
      WHERE selection_id = p_selection_id OR selection_hash = calculated_hash;
    IF FOUND THEN
        IF existing.workspace_id <> p_workspace_id
           OR existing.tenant_id <> BTRIM(p_tenant_id)
           OR existing.project_id <> p_project_id OR existing.session_id <> p_session_id
           OR existing.release_id <> BTRIM(p_release_id)
           OR existing.release_version <> BTRIM(p_release_version)
           OR existing.candidate_id <> BTRIM(p_candidate_id)
           OR existing.environment <> BTRIM(p_environment)
           OR existing.source_revision <> LOWER(BTRIM(p_source_revision))
           OR existing.as_of <> p_as_of
           OR existing.candidate_artifact_id <> p_candidate_artifact_id
           OR existing.candidate_artifact_hash <> LOWER(p_candidate_artifact_hash)
           OR existing.evidence_artifact_id <> p_evidence_artifact_id
           OR existing.evidence_artifact_hash <> LOWER(p_evidence_artifact_hash) THEN
            RAISE EXCEPTION 'J7 selection replay has different content' USING ERRCODE = '23505';
        END IF;
        IF EXISTS (
            SELECT 1 FROM jsonb_each_text(p_runs) item
            LEFT JOIN agent_release_evidence_selection_runs bound
              ON bound.selection_id = existing.selection_id
             AND bound.journey_source = item.key
            WHERE bound.source_run_id IS NULL OR bound.source_run_id <> item.value::UUID
        ) THEN
            RAISE EXCEPTION 'J7 selection replay changed a source run' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.selection_id, existing.task_board_id,
            existing.task_id, existing.selection_hash, FALSE;
        RETURN;
    END IF;

    FOR source_pair IN SELECT key, value FROM jsonb_each_text(p_runs) ORDER BY key LOOP
        expected_route := CASE source_pair.key
            WHEN 'J1_REQUIREMENTS' THEN 'J1_REQUIREMENTS_TO_TESTS'
            WHEN 'J2_REGRESSION' THEN 'J2_IMPACT_REGRESSION'
            WHEN 'J3_DEFECT_RETEST' THEN 'J3_FAILURE_TRIAGE'

            WHEN 'J5_SECURITY' THEN 'J5_SECURITY_REVIEW'
            WHEN 'J6_TEST_DATA' THEN 'J6_TEST_DATA'
        END;
        SELECT * INTO source_run FROM agent_task_workspace_runs WHERE id = source_pair.value::UUID;
        IF source_run.id IS NULL OR source_run.workspace_id <> p_workspace_id
           OR source_run.tenant_id <> BTRIM(p_tenant_id)
           OR source_run.project_id <> p_project_id OR source_run.session_id <> p_session_id
           OR source_run.route_journey <> expected_route OR source_run.started_at > p_as_of
           OR NOT EXISTS (
                SELECT 1 FROM agent_task_workspace_step_events terminal
                WHERE terminal.run_id = source_run.id AND terminal.step_id IS NULL
                  AND terminal.run_status = 'SUCCEEDED')
           OR EXISTS (
                SELECT 1 FROM agent_task_workspace_run_steps source_step
                LEFT JOIN agent_task_workspace_step_receipts receipt
                  ON receipt.step_id = source_step.id
                WHERE source_step.run_id = source_run.id
                  AND (receipt.receipt_id IS NULL OR receipt.outcome <> 'SUCCEEDED'
                       OR receipt.exit_code <> 0
                       OR receipt.receipt_digest <> encode(
                            digest(convert_to(receipt.receipt_json, 'UTF8'), 'sha256'), 'hex')
                       OR receipt.receipt_json::JSONB ->> 'runId' <> source_run.id::TEXT
                       OR receipt.receipt_json::JSONB ->> 'stepId' <> source_step.id::TEXT)) THEN
            RAISE EXCEPTION 'J7 selected source run is not a complete verified success: %',
                source_pair.key USING ERRCODE = '55001';
        END IF;
    END LOOP;

    INSERT INTO agent_release_evidence_selections(
        selection_id, workspace_id, registered_run_id, registered_step_id,
        task_board_id, task_id, tenant_id, project_id, session_id,
        release_id, release_version, candidate_id, environment, source_revision,
        as_of, candidate_artifact_id, candidate_artifact_hash,
        evidence_artifact_id, evidence_artifact_hash, selection_hash
    ) VALUES (
        p_selection_id, p_workspace_id, p_release_run_id, p_release_step_id,
        workspace_record.task_board_id, workspace_record.task_id,
        BTRIM(p_tenant_id), p_project_id, p_session_id,
        BTRIM(p_release_id), BTRIM(p_release_version), BTRIM(p_candidate_id),
        BTRIM(p_environment), LOWER(BTRIM(p_source_revision)), p_as_of,
        p_candidate_artifact_id, LOWER(p_candidate_artifact_hash),
        p_evidence_artifact_id, LOWER(p_evidence_artifact_hash), calculated_hash
    );

    FOR source_pair IN SELECT key, value FROM jsonb_each_text(p_runs) ORDER BY key LOOP
        expected_route := CASE source_pair.key
            WHEN 'J1_REQUIREMENTS' THEN 'J1_REQUIREMENTS_TO_TESTS'
            WHEN 'J2_REGRESSION' THEN 'J2_IMPACT_REGRESSION'
            WHEN 'J3_DEFECT_RETEST' THEN 'J3_FAILURE_TRIAGE'

            WHEN 'J5_SECURITY' THEN 'J5_SECURITY_REVIEW'
            WHEN 'J6_TEST_DATA' THEN 'J6_TEST_DATA'
        END;
        SELECT encode(digest(convert_to(string_agg(
            receipt.receipt_digest, '' ORDER BY step.step_key), 'UTF8'), 'sha256'), 'hex')
          INTO receipt_set_hash
          FROM agent_task_workspace_run_steps step
          JOIN agent_task_workspace_step_receipts receipt ON receipt.step_id = step.id
          WHERE step.run_id = source_pair.value::UUID;
        INSERT INTO agent_release_evidence_selection_runs(
            selection_id, journey_source, source_run_id, route_journey,
            source_revision, run_receipt_set_hash
        ) VALUES (
            p_selection_id, source_pair.key, source_pair.value::UUID, expected_route,
            LOWER(BTRIM(p_source_revision)), receipt_set_hash
        );
    END LOOP;
    inserted := TRUE;
    RETURN QUERY SELECT p_selection_id, workspace_record.task_board_id,
        workspace_record.task_id, calculated_hash, inserted;
END;
$$;

CREATE OR REPLACE FUNCTION create_agent_j7_release_context_capture(
    p_capture_id UUID,
    p_run_id UUID,
    p_candidate_step_id UUID,
    p_candidate_task_id UUID,
    p_candidate_artifact_id UUID,
    p_candidate_receipt_id UUID,
    p_candidate_evidence_id UUID,
    p_quality_step_id UUID,
    p_quality_task_id UUID,
    p_quality_artifact_id UUID,
    p_quality_receipt_id UUID,
    p_quality_evidence_id UUID,
    p_workspace_id UUID,
    p_tenant_id VARCHAR,
    p_project_id UUID,
    p_session_id UUID,
    p_release_id VARCHAR,
    p_release_version VARCHAR,
    p_candidate_id VARCHAR,
    p_environment VARCHAR,
    p_source_runs JSONB,
    p_requested_by VARCHAR,
    p_idempotency_key VARCHAR
)
RETURNS TABLE(capture_id UUID)
LANGUAGE plpgsql
AS $$
DECLARE
    workspace_record agent_task_workspaces%ROWTYPE;
    board_record agent_runtime_task_boards%ROWTYPE;
    existing agent_j7_release_context_captures%ROWTYPE;
    source_pair RECORD;
    terminal_record agent_task_workspace_step_events%ROWTYPE;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    source_revision VARCHAR;
    source_receipt_hash CHAR(64);
    source_receipt_set_hash CHAR(64);
    source_runs_array JSONB;
    candidate_payload TEXT;
    quality_payload TEXT;
    candidate_hash CHAR(64);
    quality_hash CHAR(64);
    candidate_size BIGINT;
    quality_size BIGINT;
    input_json TEXT;
    input_hash CHAR(64);
    request_hash CHAR(64);
    route_json TEXT;
    route_hash CHAR(64);
    profile_json TEXT;
    profile_hash CHAR(64);
    plan_json TEXT;
    plan_hash CHAR(64);
    definition_hash CHAR(64);
    candidate_artifacts TEXT;
    quality_artifacts TEXT;
    candidate_receipt_json TEXT;
    quality_receipt_json TEXT;
    candidate_receipt_digest CHAR(64);
    quality_receipt_digest CHAR(64);
    change_set_artifact_id UUID;
    change_set_evidence_id UUID;
    change_set_content_hash CHAR(64);
BEGIN
    IF p_capture_id IS NULL OR p_run_id IS NULL
       OR p_candidate_step_id IS NULL OR p_candidate_task_id IS NULL
       OR p_candidate_artifact_id IS NULL OR p_candidate_receipt_id IS NULL
       OR p_candidate_evidence_id IS NULL OR p_quality_step_id IS NULL
       OR p_quality_task_id IS NULL OR p_quality_artifact_id IS NULL
       OR p_quality_receipt_id IS NULL OR p_quality_evidence_id IS NULL
       OR p_workspace_id IS NULL OR p_project_id IS NULL OR p_session_id IS NULL
       OR NULLIF(BTRIM(p_tenant_id), '') IS NULL OR LENGTH(BTRIM(p_tenant_id)) > 120
       OR BTRIM(p_release_id) !~ '^[A-Za-z0-9][A-Za-z0-9._:/-]{0,159}$'
       OR BTRIM(p_release_version) !~ '^[A-Za-z0-9][A-Za-z0-9._:/-]{0,119}$'
       OR BTRIM(p_candidate_id) !~ '^[A-Za-z0-9][A-Za-z0-9._:/-]{0,159}$'
       OR BTRIM(p_environment) !~ '^[A-Za-z0-9][A-Za-z0-9._:/-]{0,79}$'
       OR NULLIF(BTRIM(p_requested_by), '') IS NULL OR LENGTH(BTRIM(p_requested_by)) > 160
       OR BTRIM(p_idempotency_key) !~ '^[A-Za-z0-9][A-Za-z0-9._:-]{0,159}$'
       OR p_source_runs IS NULL OR jsonb_typeof(p_source_runs) <> 'object'
       OR (SELECT array_agg(key ORDER BY key) FROM jsonb_each(p_source_runs))
          <> ARRAY['J1_REQUIREMENTS','J2_REGRESSION','J3_DEFECT_RETEST',
                   'J5_SECURITY','J6_TEST_DATA']::TEXT[]
       OR EXISTS (
            SELECT 1 FROM jsonb_each_text(p_source_runs)
            WHERE value !~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$')
       OR (SELECT COUNT(DISTINCT value) FROM jsonb_each_text(p_source_runs)) <> 5 THEN
        RAISE EXCEPTION 'J7 release context command is incomplete' USING ERRCODE = '22023';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_workspace_id::TEXT || ':' || BTRIM(p_idempotency_key), 402));
    SELECT capture.* INTO existing
    FROM agent_j7_release_context_captures capture
    WHERE capture.workspace_id = p_workspace_id
      AND capture.idempotency_key = BTRIM(p_idempotency_key);
    IF FOUND THEN
        IF existing.tenant_id <> BTRIM(p_tenant_id)
           OR existing.project_id <> p_project_id OR existing.session_id <> p_session_id
           OR existing.release_id <> BTRIM(p_release_id)
           OR existing.release_version <> BTRIM(p_release_version)
           OR existing.candidate_id <> BTRIM(p_candidate_id)
           OR existing.environment <> BTRIM(p_environment)
           OR existing.source_runs_json IS DISTINCT FROM p_source_runs
           OR existing.requested_by <> BTRIM(p_requested_by) THEN
            RAISE EXCEPTION 'J7 release context idempotency key is bound to different input'
                USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.capture_id;
        RETURN;
    END IF;

    SELECT workspace.* INTO workspace_record
    FROM agent_task_workspaces workspace WHERE workspace.id = p_workspace_id FOR SHARE;
    SELECT board.* INTO board_record
    FROM agent_runtime_task_boards board WHERE board.id = workspace_record.task_board_id FOR SHARE;
    IF workspace_record.id IS NULL OR board_record.id IS NULL
       OR workspace_record.status <> 'READY'
       OR board_record.tenant_id IS DISTINCT FROM BTRIM(p_tenant_id)
       OR board_record.project_id IS DISTINCT FROM p_project_id
       OR board_record.session_id IS DISTINCT FROM p_session_id
       OR board_record.workspace_id IS DISTINCT FROM p_workspace_id::TEXT THEN
        RAISE EXCEPTION 'J7 release context workspace scope is unavailable'
            USING ERRCODE = '42501';
    END IF;

    FOR source_pair IN SELECT key, value FROM jsonb_each_text(p_source_runs) ORDER BY key LOOP
        IF NOT agent_j7_source_run_is_eligible(
            source_pair.value::UUID, source_pair.key, p_workspace_id,
            p_tenant_id, p_project_id, p_session_id, database_now) THEN
            RAISE EXCEPTION 'J7 source run is not an exact verified success: %',
                source_pair.key USING ERRCODE = '55001';
        END IF;
    END LOOP;

    source_revision := agent_j7_verified_j2_source_revision(
        (p_source_runs ->> 'J2_REGRESSION')::UUID, p_workspace_id,
        p_tenant_id, p_project_id, p_session_id, database_now);
    IF source_revision IS NULL THEN
        RAISE EXCEPTION 'J7 source revision is not proven by the selected J2 change set'
            USING ERRCODE = '55001';
    END IF;

    SELECT (reference ->> 'artifactId')::UUID, (reference ->> 'evidenceId')::UUID,
           reference ->> 'contentHash'
      INTO change_set_artifact_id, change_set_evidence_id, change_set_content_hash
    FROM agent_task_workspace_run_steps step,
         LATERAL jsonb_array_elements(
             agent_j7_safe_jsonb(step.input_payload_json)
             #> '{workspaceJourneyAuthority,contextReferences}') reference
    WHERE step.run_id = (p_source_runs ->> 'J2_REGRESSION')::UUID
      AND step.step_key = 'resolve-diff' AND reference ->> 'kind' = 'CHANGE_SET';

    SELECT encode(digest(convert_to(string_agg(
        length(run_pair.key)::TEXT || ':' || run_pair.key || ';'
        || length(agent_j7_source_run_receipt_set_hash(run_pair.value::UUID))::TEXT || ':'
        || agent_j7_source_run_receipt_set_hash(run_pair.value::UUID) || ';',
        '' ORDER BY run_pair.key), 'UTF8'), 'sha256'), 'hex')
      INTO source_receipt_set_hash
    FROM jsonb_each_text(p_source_runs) run_pair;
    source_runs_array := jsonb_build_array(
        jsonb_build_object('source', 'J1_REQUIREMENTS', 'runId', p_source_runs ->> 'J1_REQUIREMENTS'),
        jsonb_build_object('source', 'J2_REGRESSION', 'runId', p_source_runs ->> 'J2_REGRESSION'),
        jsonb_build_object('source', 'J3_DEFECT_RETEST', 'runId', p_source_runs ->> 'J3_DEFECT_RETEST'),

        jsonb_build_object('source', 'J5_SECURITY', 'runId', p_source_runs ->> 'J5_SECURITY'),
        jsonb_build_object('source', 'J6_TEST_DATA', 'runId', p_source_runs ->> 'J6_TEST_DATA'));
    candidate_payload := jsonb_build_object(
        'schemaVersion', 'qa-context-release-candidate-v1',
        'releaseId', BTRIM(p_release_id), 'releaseVersion', BTRIM(p_release_version),
        'candidateId', BTRIM(p_candidate_id), 'environment', BTRIM(p_environment),
        'sourceRevision', source_revision, 'asOf', database_now)::TEXT;
    quality_payload := jsonb_build_object(
        'schemaVersion', 'qa-context-quality-evidence-v1',
        'sourceRuns', source_runs_array)::TEXT;
    candidate_hash := encode(digest(convert_to(candidate_payload, 'UTF8'), 'sha256'), 'hex');
    quality_hash := encode(digest(convert_to(quality_payload, 'UTF8'), 'sha256'), 'hex');
    candidate_size := octet_length(convert_to(candidate_payload, 'UTF8'));
    quality_size := octet_length(convert_to(quality_payload, 'UTF8'));
    input_json := jsonb_build_object(
        'captureId', p_capture_id, 'candidateHash', candidate_hash,
        'qualityHash', quality_hash, 'sourceReceiptSetHash', source_receipt_set_hash,
        'changeSetArtifactId', change_set_artifact_id,
        'scope', jsonb_build_object('tenantId', BTRIM(p_tenant_id),
            'projectId', p_project_id, 'sessionId', p_session_id,
            'workspaceId', p_workspace_id))::TEXT;
    input_hash := encode(digest(convert_to(input_json, 'UTF8'), 'sha256'), 'hex');
    request_hash := encode(digest(convert_to(concat_ws('|',
        'j7-release-context-request-v1', p_workspace_id::TEXT,
        BTRIM(p_release_id), BTRIM(p_release_version), BTRIM(p_candidate_id),
        BTRIM(p_environment), source_revision, p_source_runs::TEXT,
        source_receipt_set_hash, change_set_content_hash,
        BTRIM(p_requested_by), BTRIM(p_idempotency_key)), 'UTF8'), 'sha256'), 'hex');
    route_json := jsonb_build_object(
        'schemaVersion', 'j7-release-context-route-v1', 'captureId', p_capture_id,
        'workspaceId', p_workspace_id, 'kind', 'CONTEXT_CAPTURE')::TEXT;
    route_hash := encode(digest(convert_to(route_json, 'UTF8'), 'sha256'), 'hex');
    profile_json := jsonb_build_object(
        'schemaVersion', 'j7-release-context-profile-v1',
        'runtimeModeId', 'DETERMINISTIC',
        'allowedCapabilityId', 'qa.context.release.capture')::TEXT;
    profile_hash := encode(digest(convert_to(profile_json, 'UTF8'), 'sha256'), 'hex');
    plan_json := jsonb_build_object(
        'schemaVersion', 'j7-release-context-plan-v1', 'captureId', p_capture_id,
        'candidateStepId', p_candidate_step_id, 'qualityStepId', p_quality_step_id,
        'inputHash', input_hash)::TEXT;
    plan_hash := encode(digest(convert_to(plan_json, 'UTF8'), 'sha256'), 'hex');
    definition_hash := encode(digest(convert_to(
        'qa.context.release.capture@1', 'UTF8'), 'sha256'), 'hex');

    candidate_artifacts := jsonb_build_array(jsonb_build_object(
        'artifactId', p_candidate_artifact_id,
        'artifactType', 'qa.context.release-candidate',
        'contentHash', candidate_hash, 'size', candidate_size,
        'verificationId', 'postgres-j7-release-candidate-v1'))::TEXT;
    quality_artifacts := jsonb_build_array(jsonb_build_object(
        'artifactId', p_quality_artifact_id,
        'artifactType', 'qa.context.quality-evidence',
        'contentHash', quality_hash, 'size', quality_size,
        'verificationId', 'postgres-j7-quality-evidence-v1'))::TEXT;
    candidate_receipt_json := jsonb_build_object(
        'schemaVersion', '1.0', 'receiptId', p_candidate_receipt_id,
        'workspaceId', p_workspace_id, 'boardId', board_record.id, 'runId', p_run_id,
        'stepId', p_candidate_step_id, 'taskId', p_candidate_task_id,
        'tenantId', BTRIM(p_tenant_id), 'projectId', p_project_id, 'sessionId', p_session_id,
        'workerId', 'postgres-j7-context', 'fencingToken', 1,
        'capabilityId', 'qa.context.release-candidate.capture', 'capabilityVersion', '1',
        'inputHash', input_hash, 'outputHash', candidate_hash,
        'outcome', 'SUCCEEDED', 'exitCode', 0, 'artifacts', candidate_artifacts::JSONB,
        'verifierId', 'postgres-j7-context-verifier-v1',
        'verificationEvidenceHash', candidate_hash, 'verifiedAt', database_now)::TEXT;
    quality_receipt_json := jsonb_build_object(
        'schemaVersion', '1.0', 'receiptId', p_quality_receipt_id,
        'workspaceId', p_workspace_id, 'boardId', board_record.id, 'runId', p_run_id,
        'stepId', p_quality_step_id, 'taskId', p_quality_task_id,
        'tenantId', BTRIM(p_tenant_id), 'projectId', p_project_id, 'sessionId', p_session_id,
        'workerId', 'postgres-j7-context', 'fencingToken', 1,
        'capabilityId', 'qa.context.quality-evidence.capture', 'capabilityVersion', '1',
        'inputHash', input_hash, 'outputHash', quality_hash,
        'outcome', 'SUCCEEDED', 'exitCode', 0, 'artifacts', quality_artifacts::JSONB,
        'verifierId', 'postgres-j7-context-verifier-v1',
        'verificationEvidenceHash', quality_hash, 'verifiedAt', database_now)::TEXT;
    candidate_receipt_digest := encode(digest(
        convert_to(candidate_receipt_json, 'UTF8'), 'sha256'), 'hex');
    quality_receipt_digest := encode(digest(
        convert_to(quality_receipt_json, 'UTF8'), 'sha256'), 'hex');

    INSERT INTO agent_task_workspace_runs(
        id, workspace_id, board_id, route_id, route_journey, route_schema_version,
        route_definition_id, route_definition_version, route_definition_hash,
        route_snapshot_hash, route_snapshot_json, runtime_mode_id,
        runtime_mode_fingerprint, runtime_profile_hash, runtime_profile_json,
        idempotency_key, plan_hash, plan_json, tenant_id, project_id, session_id,
        created_by, deadline_at, started_at, execution_kind
    ) VALUES (
        p_run_id, p_workspace_id, board_record.id, p_capture_id, 'CONTEXT_CAPTURE', 1,
        'qa.context.release.capture', 1, definition_hash, route_hash, route_json,
        'DETERMINISTIC', 'j7-release-context-v1', profile_hash, profile_json,
        'j7-release-context:' || request_hash, plan_hash, plan_json,
        BTRIM(p_tenant_id), p_project_id, p_session_id, BTRIM(p_requested_by),
        NULL, database_now, 'CONTEXT_CAPTURE');

    INSERT INTO agent_task_workspace_run_steps(
        id, run_id, step_key, queue_task_id, capability_id, capability_version,
        capability_type, assigned_agent, capability_profile, input_payload_json,
        input_hash, trace_id, created_at
    ) VALUES
        (p_candidate_step_id, p_run_id, 'J7_RELEASE_CANDIDATE_CONTEXT', p_candidate_task_id,
         'qa.context.release-candidate.capture', '1', 'TOOL_AGENT',
         'postgres-j7-context', 'TASK_WORKER', input_json, input_hash,
         'j7-context:' || p_capture_id::TEXT || ':candidate', database_now),
        (p_quality_step_id, p_run_id, 'J7_QUALITY_EVIDENCE_CONTEXT', p_quality_task_id,
         'qa.context.quality-evidence.capture', '1', 'TOOL_AGENT',
         'postgres-j7-context', 'TASK_WORKER', input_json, input_hash,
         'j7-context:' || p_capture_id::TEXT || ':quality', database_now);

    INSERT INTO agent_runtime_tasks(
        id, board_id, parent_task_id, status, assigned_agent, capability_profile,
        input_payload, failure_count, claim_version, trace_id, created_at, updated_at
    ) VALUES
        (p_candidate_task_id, board_record.id, NULL, 'SUCCEEDED', 'postgres-j7-context',
         'TASK_WORKER', input_json, 0, 1,
         'j7-context:' || p_capture_id::TEXT || ':candidate', database_now, database_now),
        (p_quality_task_id, board_record.id, NULL, 'SUCCEEDED', 'postgres-j7-context',
         'TASK_WORKER', input_json, 0, 1,
         'j7-context:' || p_capture_id::TEXT || ':quality', database_now, database_now);

    INSERT INTO agent_task_workspace_execution_artifacts(
        artifact_id, workspace_id, board_id, run_id, step_id, task_id,
        tenant_id, project_id, session_id, artifact_type, content_hash,
        content_size, payload_json, created_at
    ) VALUES
        (p_candidate_artifact_id, p_workspace_id, board_record.id, p_run_id,
         p_candidate_step_id, p_candidate_task_id, BTRIM(p_tenant_id), p_project_id,
         p_session_id, 'qa.context.release-candidate', candidate_hash,
         candidate_size, candidate_payload, database_now),
        (p_quality_artifact_id, p_workspace_id, board_record.id, p_run_id,
         p_quality_step_id, p_quality_task_id, BTRIM(p_tenant_id), p_project_id,
         p_session_id, 'qa.context.quality-evidence', quality_hash,
         quality_size, quality_payload, database_now);

    INSERT INTO agent_task_workspace_step_receipts(
        receipt_id, run_id, step_id, task_id, board_id, worker_id, fencing_token,
        capability_id, capability_version, input_hash, output_hash, outcome,
        exit_code, artifacts_json, verifier_id, verification_evidence_hash,
        verified_at, receipt_digest, receipt_json, created_at
    ) VALUES
        (p_candidate_receipt_id, p_run_id, p_candidate_step_id, p_candidate_task_id,
         board_record.id, 'postgres-j7-context', 1,
         'qa.context.release-candidate.capture', '1', input_hash, candidate_hash,
         'SUCCEEDED', 0, candidate_artifacts, 'postgres-j7-context-verifier-v1',
         candidate_hash, database_now, candidate_receipt_digest,
         candidate_receipt_json, database_now),
        (p_quality_receipt_id, p_run_id, p_quality_step_id, p_quality_task_id,
         board_record.id, 'postgres-j7-context', 1,
         'qa.context.quality-evidence.capture', '1', input_hash, quality_hash,
         'SUCCEEDED', 0, quality_artifacts, 'postgres-j7-context-verifier-v1',
         quality_hash, database_now, quality_receipt_digest,
         quality_receipt_json, database_now);

    INSERT INTO agent_task_workspace_evidence_receipts(
        id, workspace_id, run_id, step_id, task_id, worker_id, fencing_token,
        execution_receipt_id, evidence_kind, origin, integrity, result_status,
        content_hash, source_receipt_digest, observed_at, verified_at,
        idempotency_key, created_at
    ) VALUES
        (p_candidate_evidence_id, p_workspace_id, p_run_id, p_candidate_step_id,
         p_candidate_task_id, 'postgres-j7-context', 1, p_candidate_receipt_id,
         'CONTEXT', 'EXECUTION_RECEIPT', 'VERIFIED', 'PASSED', candidate_hash,
         candidate_receipt_digest, database_now, database_now,
         'j7-candidate-evidence:' || p_capture_id::TEXT, database_now),
        (p_quality_evidence_id, p_workspace_id, p_run_id, p_quality_step_id,
         p_quality_task_id, 'postgres-j7-context', 1, p_quality_receipt_id,
         'CONTEXT', 'EXECUTION_RECEIPT', 'VERIFIED', 'PASSED', quality_hash,
         quality_receipt_digest, database_now, database_now,
         'j7-quality-evidence:' || p_capture_id::TEXT, database_now);

    INSERT INTO agent_j7_release_context_captures(
        capture_id, workspace_id, board_id, run_id,
        candidate_step_id, candidate_task_id, candidate_artifact_id,
        candidate_receipt_id, candidate_evidence_id,
        quality_step_id, quality_task_id, quality_artifact_id,
        quality_receipt_id, quality_evidence_id,
        tenant_id, project_id, session_id, release_id, release_version,
        candidate_id, environment, source_revision, as_of,
        change_set_artifact_id, change_set_evidence_id, change_set_content_hash,
        source_runs_json, source_receipt_set_hash, requested_by,
        idempotency_key, request_hash, created_at, completed_at
    ) VALUES (
        p_capture_id, p_workspace_id, board_record.id, p_run_id,
        p_candidate_step_id, p_candidate_task_id, p_candidate_artifact_id,
        p_candidate_receipt_id, p_candidate_evidence_id,
        p_quality_step_id, p_quality_task_id, p_quality_artifact_id,
        p_quality_receipt_id, p_quality_evidence_id,
        BTRIM(p_tenant_id), p_project_id, p_session_id,
        BTRIM(p_release_id), BTRIM(p_release_version), BTRIM(p_candidate_id),
        BTRIM(p_environment), source_revision, database_now,
        change_set_artifact_id, change_set_evidence_id, change_set_content_hash,
        p_source_runs, source_receipt_set_hash, BTRIM(p_requested_by),
        BTRIM(p_idempotency_key), request_hash, database_now, database_now);

    FOR source_pair IN SELECT key, value FROM jsonb_each_text(p_source_runs) ORDER BY key LOOP
        source_receipt_hash := agent_j7_source_run_receipt_set_hash(source_pair.value::UUID);
        SELECT terminal.* INTO terminal_record
        FROM agent_task_workspace_step_events terminal
        WHERE terminal.run_id = source_pair.value::UUID
          AND terminal.step_id IS NULL AND terminal.run_status = 'SUCCEEDED';
        INSERT INTO agent_j7_release_context_source_runs(
            capture_id, journey_source, source_run_id, route_journey,
            terminal_event_id, run_receipt_set_hash, completed_at, bound_at
        ) VALUES (
            p_capture_id, source_pair.key, source_pair.value::UUID,
            agent_j7_expected_source_route(source_pair.key), terminal_record.event_id,
            source_receipt_hash, terminal_record.created_at, database_now);
    END LOOP;

    INSERT INTO agent_task_workspace_step_events(
        event_id, run_id, step_id, event_type, run_status, step_status,
        receipt_id, details_json, created_at
    ) VALUES
        (gen_random_uuid(), p_run_id, NULL, 'J7_CONTEXT_CAPTURE_STARTED',
         'RUNNING', NULL, NULL, jsonb_build_object('captureId', p_capture_id)::TEXT, database_now),
        (gen_random_uuid(), p_run_id, p_candidate_step_id, 'J7_RELEASE_CANDIDATE_CONTEXT_SUCCEEDED',
         NULL, 'SUCCEEDED', p_candidate_receipt_id,
         jsonb_build_object('captureId', p_capture_id)::TEXT, database_now),
        (gen_random_uuid(), p_run_id, p_quality_step_id, 'J7_QUALITY_EVIDENCE_CONTEXT_SUCCEEDED',
         NULL, 'SUCCEEDED', p_quality_receipt_id,
         jsonb_build_object('captureId', p_capture_id)::TEXT, database_now),
        (gen_random_uuid(), p_run_id, NULL, 'J7_CONTEXT_CAPTURE_COMPLETED',
         'SUCCEEDED', NULL, NULL, jsonb_build_object('captureId', p_capture_id)::TEXT, database_now);

    RETURN QUERY SELECT p_capture_id;
END;
$$;

CREATE OR REPLACE FUNCTION register_agent_release_evidence_selection(
    p_selection_id UUID, p_workspace_id UUID, p_release_run_id UUID,
    p_release_step_id UUID, p_tenant_id VARCHAR, p_project_id UUID,
    p_session_id UUID, p_release_id VARCHAR, p_release_version VARCHAR,
    p_candidate_id VARCHAR, p_environment VARCHAR, p_source_revision VARCHAR,
    p_as_of TIMESTAMP WITH TIME ZONE, p_candidate_artifact_id UUID,
    p_candidate_artifact_hash VARCHAR, p_evidence_artifact_id UUID,
    p_evidence_artifact_hash VARCHAR, p_runs JSONB
)
RETURNS TABLE(
    stored_selection_id UUID, stored_task_board_id UUID, stored_task_id UUID,
    stored_selection_hash CHAR(64), created_new BOOLEAN
)
LANGUAGE plpgsql
SET search_path = public, pg_temp
AS $$
DECLARE
    exact_capture agent_j7_release_context_captures%ROWTYPE;
    registered RECORD;
    existing_binding agent_release_evidence_selection_capture_bindings%ROWTYPE;
    calculated_binding_hash CHAR(64);
    inserted_run_count INTEGER;
BEGIN
    IF p_runs IS NULL OR jsonb_typeof(p_runs) <> 'object' THEN
        RAISE EXCEPTION 'J7 selection requires the exact V402 capture'
            USING ERRCODE = '22023';
    END IF;

    IF (SELECT array_agg(key ORDER BY key) FROM jsonb_object_keys(p_runs) key)
          <> ARRAY['J1_REQUIREMENTS','J2_REGRESSION','J3_DEFECT_RETEST',
                   'J5_SECURITY','J6_TEST_DATA']::TEXT[]
       OR EXISTS (
           SELECT 1
           FROM jsonb_each(p_runs) requested
           WHERE jsonb_typeof(requested.value) <> 'string'
              OR NOT (requested.value #>> '{}') ~
                 '^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-5][0-9a-fA-F]{3}-[89aAbB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$'
       )
       OR (SELECT COUNT(DISTINCT requested.value #>> '{}')
           FROM jsonb_each(p_runs) requested) <> 5 THEN
        RAISE EXCEPTION 'J7 selection source runs must be five distinct UUIDs with exact journey keys'
            USING ERRCODE = '22023';
    END IF;

    SELECT capture.* INTO exact_capture
    FROM agent_j7_release_context_captures capture
    JOIN agent_task_workspace_execution_artifacts candidate
      ON candidate.artifact_id = capture.candidate_artifact_id
     AND candidate.workspace_id = capture.workspace_id
     AND candidate.run_id = capture.run_id
     AND candidate.step_id = capture.candidate_step_id
     AND candidate.task_id = capture.candidate_task_id
     AND candidate.tenant_id = capture.tenant_id
     AND candidate.project_id = capture.project_id
     AND candidate.session_id = capture.session_id
     AND candidate.artifact_type = 'qa.context.release-candidate'
    JOIN agent_task_workspace_step_receipts candidate_receipt
      ON candidate_receipt.receipt_id = capture.candidate_receipt_id
     AND candidate_receipt.run_id = capture.run_id
     AND candidate_receipt.step_id = capture.candidate_step_id
     AND candidate_receipt.task_id = capture.candidate_task_id
     AND candidate_receipt.outcome = 'SUCCEEDED'
     AND candidate_receipt.exit_code = 0
     AND candidate_receipt.output_hash = candidate.content_hash
     AND candidate_receipt.receipt_digest = encode(digest(
          convert_to(candidate_receipt.receipt_json, 'UTF8'), 'sha256'), 'hex')
    JOIN agent_task_workspace_evidence_receipts candidate_evidence
      ON candidate_evidence.id = capture.candidate_evidence_id
     AND candidate_evidence.execution_receipt_id = candidate_receipt.receipt_id
     AND candidate_evidence.workspace_id = capture.workspace_id
     AND candidate_evidence.run_id = capture.run_id
     AND candidate_evidence.step_id = capture.candidate_step_id
     AND candidate_evidence.task_id = capture.candidate_task_id
     AND candidate_evidence.evidence_kind = 'CONTEXT'
     AND candidate_evidence.origin = 'EXECUTION_RECEIPT'
     AND candidate_evidence.integrity = 'VERIFIED'
     AND candidate_evidence.result_status = 'PASSED'
     AND candidate_evidence.content_hash = candidate.content_hash
     AND candidate_evidence.source_receipt_digest = candidate_receipt.receipt_digest
    JOIN agent_task_workspace_execution_artifacts quality
      ON quality.artifact_id = capture.quality_artifact_id
     AND quality.workspace_id = capture.workspace_id
     AND quality.run_id = capture.run_id
     AND quality.step_id = capture.quality_step_id
     AND quality.task_id = capture.quality_task_id
     AND quality.tenant_id = capture.tenant_id
     AND quality.project_id = capture.project_id
     AND quality.session_id = capture.session_id
     AND quality.artifact_type = 'qa.context.quality-evidence'
    JOIN agent_task_workspace_step_receipts quality_receipt
      ON quality_receipt.receipt_id = capture.quality_receipt_id
     AND quality_receipt.run_id = capture.run_id
     AND quality_receipt.step_id = capture.quality_step_id
     AND quality_receipt.task_id = capture.quality_task_id
     AND quality_receipt.outcome = 'SUCCEEDED'
     AND quality_receipt.exit_code = 0
     AND quality_receipt.output_hash = quality.content_hash
     AND quality_receipt.receipt_digest = encode(digest(
          convert_to(quality_receipt.receipt_json, 'UTF8'), 'sha256'), 'hex')
    JOIN agent_task_workspace_evidence_receipts quality_evidence
      ON quality_evidence.id = capture.quality_evidence_id
     AND quality_evidence.execution_receipt_id = quality_receipt.receipt_id
     AND quality_evidence.workspace_id = capture.workspace_id
     AND quality_evidence.run_id = capture.run_id
     AND quality_evidence.step_id = capture.quality_step_id
     AND quality_evidence.task_id = capture.quality_task_id
     AND quality_evidence.evidence_kind = 'CONTEXT'
     AND quality_evidence.origin = 'EXECUTION_RECEIPT'
     AND quality_evidence.integrity = 'VERIFIED'
     AND quality_evidence.result_status = 'PASSED'
     AND quality_evidence.content_hash = quality.content_hash
     AND quality_evidence.source_receipt_digest = quality_receipt.receipt_digest
    WHERE capture.workspace_id = p_workspace_id
      AND capture.tenant_id = BTRIM(p_tenant_id)
      AND capture.project_id = p_project_id
      AND capture.session_id = p_session_id
      AND capture.release_id = BTRIM(p_release_id)
      AND capture.release_version = BTRIM(p_release_version)
      AND capture.candidate_id = BTRIM(p_candidate_id)
      AND capture.environment = BTRIM(p_environment)
      AND capture.source_revision = LOWER(BTRIM(p_source_revision))
      AND capture.as_of = p_as_of
      AND capture.candidate_artifact_id = p_candidate_artifact_id
      AND capture.quality_artifact_id = p_evidence_artifact_id
      AND candidate.content_hash = LOWER(p_candidate_artifact_hash)
      AND quality.content_hash = LOWER(p_evidence_artifact_hash)
      AND candidate.content_hash = encode(digest(
          convert_to(candidate.payload_json, 'UTF8'), 'sha256'), 'hex')
      AND quality.content_hash = encode(digest(
          convert_to(quality.payload_json, 'UTF8'), 'sha256'), 'hex')
      AND candidate.payload_json::JSONB ->> 'schemaVersion'
          = 'qa-context-release-candidate-v1'
      AND candidate.payload_json::JSONB ->> 'releaseId' = capture.release_id
      AND candidate.payload_json::JSONB ->> 'releaseVersion' = capture.release_version
      AND candidate.payload_json::JSONB ->> 'candidateId' = capture.candidate_id
      AND candidate.payload_json::JSONB ->> 'environment' = capture.environment
      AND candidate.payload_json::JSONB ->> 'sourceRevision' = capture.source_revision
      AND (candidate.payload_json::JSONB ->> 'asOf')::TIMESTAMP WITH TIME ZONE = capture.as_of
      AND quality.payload_json::JSONB ->> 'schemaVersion'
          = 'qa-context-quality-evidence-v1'
      AND jsonb_typeof(quality.payload_json::JSONB -> 'sourceRuns') = 'array'
      AND jsonb_array_length(quality.payload_json::JSONB -> 'sourceRuns') = 5
      AND capture.source_runs_json = p_runs
      AND capture.source_revision = agent_j7_verified_j2_source_revision(
          (capture.source_runs_json ->> 'J2_REGRESSION')::UUID,
          capture.workspace_id, capture.tenant_id, capture.project_id,
          capture.session_id, capture.as_of)
      AND (SELECT COUNT(*)
           FROM agent_j7_release_context_source_runs captured
           WHERE captured.capture_id = capture.capture_id) = 5
      AND NOT EXISTS (
          SELECT 1
          FROM jsonb_each_text(p_runs) requested
          LEFT JOIN agent_j7_release_context_source_runs captured
            ON captured.capture_id = capture.capture_id
           AND captured.journey_source = requested.key
           AND captured.source_run_id = requested.value::UUID
          WHERE captured.source_run_id IS NULL
             OR captured.route_journey <> agent_j7_expected_source_route(requested.key)
             OR captured.run_receipt_set_hash <>
                agent_j7_source_run_receipt_set_hash(captured.source_run_id)
             OR NOT agent_j7_source_run_is_eligible(
                captured.source_run_id, captured.journey_source,
                capture.workspace_id, capture.tenant_id, capture.project_id,
                capture.session_id, capture.as_of)
      )
      AND NOT EXISTS (
          SELECT 1
          FROM jsonb_each_text(p_runs) requested
          WHERE NOT EXISTS (
              SELECT 1
              FROM jsonb_array_elements(
                  quality.payload_json::JSONB -> 'sourceRuns') item
              WHERE item ->> 'source' = requested.key
                AND item ->> 'runId' = requested.value
          )
      );

    IF exact_capture.capture_id IS NULL THEN
        RAISE EXCEPTION 'J7 selection is not the exact verified V402 capture'
            USING ERRCODE = '55001';
    END IF;

    SELECT * INTO registered
    FROM register_agent_release_evidence_selection_v396_unbound(
        p_selection_id, p_workspace_id, p_release_run_id, p_release_step_id,
        p_tenant_id, p_project_id, p_session_id, p_release_id,
        p_release_version, p_candidate_id, p_environment, p_source_revision,
        p_as_of, p_candidate_artifact_id, p_candidate_artifact_hash,
        p_evidence_artifact_id, p_evidence_artifact_hash, p_runs
    );

    calculated_binding_hash := encode(digest(convert_to(
        agent_runtime_hash_frame_v1(
            'j7-selection-capture-binding-v1',
            ARRAY[
                registered.stored_selection_id::TEXT,
                exact_capture.capture_id::TEXT,
                BTRIM(registered.stored_selection_hash::TEXT),
                BTRIM(exact_capture.request_hash::TEXT),
                exact_capture.workspace_id::TEXT,
                exact_capture.source_revision,
                exact_capture.as_of::TEXT,
                exact_capture.candidate_artifact_id::TEXT,
                exact_capture.quality_artifact_id::TEXT,
                BTRIM(exact_capture.source_receipt_set_hash::TEXT)
            ]
        ), 'UTF8'), 'sha256'), 'hex');

    IF registered.created_new THEN
        INSERT INTO agent_release_evidence_selection_capture_bindings(
            selection_id, capture_id, workspace_id, candidate_artifact_id,
            quality_artifact_id, source_revision, as_of, selection_hash,
            capture_request_hash, binding_hash
        ) VALUES (
            registered.stored_selection_id, exact_capture.capture_id,
            exact_capture.workspace_id, exact_capture.candidate_artifact_id,
            exact_capture.quality_artifact_id, exact_capture.source_revision,
            exact_capture.as_of, registered.stored_selection_hash,
            exact_capture.request_hash, calculated_binding_hash
        );

        INSERT INTO agent_release_evidence_selection_capture_runs(
            selection_id, capture_id, journey_source, source_run_id,
            run_receipt_set_hash
        )
        SELECT registered.stored_selection_id, exact_capture.capture_id,
               captured.journey_source, captured.source_run_id,
               captured.run_receipt_set_hash
        FROM agent_j7_release_context_source_runs captured
        JOIN agent_release_evidence_selection_runs selected
          ON selected.selection_id = registered.stored_selection_id
         AND selected.journey_source = captured.journey_source
         AND selected.source_run_id = captured.source_run_id
        WHERE captured.capture_id = exact_capture.capture_id
        ORDER BY captured.journey_source;
        GET DIAGNOSTICS inserted_run_count = ROW_COUNT;
        IF inserted_run_count <> 5 THEN
            RAISE EXCEPTION 'J7 exact capture run binding is incomplete'
                USING ERRCODE = '55001';
        END IF;
    ELSE
        SELECT binding.* INTO existing_binding
        FROM agent_release_evidence_selection_capture_bindings binding
        WHERE binding.selection_id = registered.stored_selection_id
          AND binding.capture_id = exact_capture.capture_id
          AND binding.workspace_id = exact_capture.workspace_id
          AND binding.candidate_artifact_id = exact_capture.candidate_artifact_id
          AND binding.quality_artifact_id = exact_capture.quality_artifact_id
          AND binding.source_revision = exact_capture.source_revision
          AND binding.as_of = exact_capture.as_of
          AND binding.selection_hash = registered.stored_selection_hash
          AND binding.capture_request_hash = exact_capture.request_hash
          AND binding.binding_hash = calculated_binding_hash;
        IF existing_binding.selection_id IS NULL
           OR (SELECT COUNT(*)
               FROM agent_release_evidence_selection_capture_runs captured
               WHERE captured.selection_id = registered.stored_selection_id
                 AND captured.capture_id = exact_capture.capture_id) <> 5
           OR EXISTS (
               SELECT 1
               FROM agent_release_evidence_selection_capture_runs linked
               JOIN agent_j7_release_context_source_runs captured
                 ON captured.capture_id = linked.capture_id
                AND captured.journey_source = linked.journey_source
               WHERE linked.selection_id = registered.stored_selection_id
                 AND (linked.source_run_id <> captured.source_run_id
                      OR linked.run_receipt_set_hash <> captured.run_receipt_set_hash)
           ) THEN
            RAISE EXCEPTION 'J7 legacy or conflicting selection has no exact V402 binding'
                USING ERRCODE = '55001';
        END IF;
    END IF;

    RETURN QUERY SELECT
        registered.stored_selection_id,
        registered.stored_task_board_id,
        registered.stored_task_id,
        registered.stored_selection_hash,
        registered.created_new;
END;
$$;


CREATE OR REPLACE FUNCTION enforce_agent_release_selection_capture_completeness()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = public, pg_temp
AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM agent_release_evidence_selection_capture_bindings binding
        WHERE binding.selection_id = NEW.selection_id
    ) OR (SELECT COUNT(*)
          FROM agent_release_evidence_selection_capture_runs linked
          WHERE linked.selection_id = NEW.selection_id) <> 5 THEN
        RAISE EXCEPTION 'J7 selection cannot commit without one exact V402 capture and five runs'
            USING ERRCODE = '23514';
    END IF;
    RETURN NULL;
END;
$$;

COMMENT ON TABLE agent_j7_release_context_captures IS
    'Неизменяемый серверный пакет кандидата выпуска и пяти проверенных источников J1, J2, J3, J5 и J6; исторические J4-строки сохраняются.';

COMMENT ON TABLE agent_j7_release_context_source_runs IS
    'Связи пяти новых J7 источников; исторические J4-связи сохраняются без допуска новых записей.';
