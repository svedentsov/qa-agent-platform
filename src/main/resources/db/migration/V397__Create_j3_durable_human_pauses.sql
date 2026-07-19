-- J3 has three server-owned human boundaries.  A browser can only choose a
-- completed platform run or accept/reject the exact server-generated draft.

CREATE TABLE agent_j3_protected_text_artifacts
(
    artifact_id  UUID PRIMARY KEY,
    workspace_id UUID                     NOT NULL REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    scope_hash   CHAR(64)                 NOT NULL,
    role         VARCHAR(24)              NOT NULL,
    media_type   VARCHAR(80)              NOT NULL,
    content_hash CHAR(64)                 NOT NULL,
    content_text TEXT                     NOT NULL,
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_j3_protected_text_role CHECK (role IN ('TITLE', 'DESCRIPTION')),
    CONSTRAINT chk_j3_protected_text_media CHECK (
        (role = 'TITLE' AND media_type = 'text/plain')
        OR (role = 'DESCRIPTION' AND media_type = 'text/markdown')),
    CONSTRAINT chk_j3_protected_text_hash CHECK (
        scope_hash ~ '^[0-9a-f]{64}$'
        AND content_hash ~ '^[0-9a-f]{64}$'
        AND content_hash = encode(digest(convert_to(content_text, 'UTF8'), 'sha256'), 'hex')),
    CONSTRAINT chk_j3_protected_text_size CHECK (
        octet_length(convert_to(content_text, 'UTF8')) BETWEEN 1 AND 1048576)
);

CREATE TABLE agent_j3_journey_pauses
(
    pause_id                UUID PRIMARY KEY,
    workspace_id            UUID                     NOT NULL REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    run_id                  UUID                     NOT NULL REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    step_id                 UUID                     NOT NULL REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    task_id                 UUID                     NOT NULL REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    request_id              UUID                     NOT NULL UNIQUE,
    approval_id             UUID                     NOT NULL UNIQUE,
    tenant_id               VARCHAR(120)             NOT NULL,
    project_id              UUID                     NOT NULL,
    session_id              UUID                     NOT NULL,
    phase                   VARCHAR(24)              NOT NULL,
    snapshot_hash           CHAR(64)                 NOT NULL,
    snapshot_json           TEXT                     NOT NULL,
    target_hash             CHAR(64)                 NOT NULL,
    target_json             TEXT                     NOT NULL,
    draft_hash              CHAR(64),
    draft_json              TEXT,
    title_artifact_id       UUID REFERENCES agent_j3_protected_text_artifacts(artifact_id) ON DELETE RESTRICT,
    description_artifact_id UUID REFERENCES agent_j3_protected_text_artifacts(artifact_id) ON DELETE RESTRICT,
    requested_by            VARCHAR(160)             NOT NULL,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_j3_pause_run_step_phase UNIQUE (run_id, step_id, phase),
    CONSTRAINT uq_j3_pause_decision_binding UNIQUE (pause_id, approval_id, target_hash),
    CONSTRAINT chk_j3_pause_phase CHECK (phase IN ('REPRODUCTION', 'DEFECT_DRAFT', 'RETEST')),
    CONSTRAINT chk_j3_pause_hashes CHECK (
        snapshot_hash ~ '^[0-9a-f]{64}$'
        AND target_hash ~ '^[0-9a-f]{64}$'
        AND target_hash = encode(digest(convert_to(target_json, 'UTF8'), 'sha256'), 'hex')
        AND snapshot_hash = snapshot_json::JSONB->>'snapshotHash'
        AND (draft_hash IS NULL OR draft_hash ~ '^[0-9a-f]{64}$')),
    CONSTRAINT chk_j3_pause_text CHECK (
        NULLIF(BTRIM(tenant_id), '') IS NOT NULL
        AND NULLIF(BTRIM(requested_by), '') IS NOT NULL
        AND LENGTH(BTRIM(tenant_id)) <= 120
        AND LENGTH(BTRIM(requested_by)) <= 160),
    CONSTRAINT chk_j3_pause_draft_shape CHECK (
        (phase = 'DEFECT_DRAFT' AND draft_hash IS NOT NULL AND draft_json IS NOT NULL
            AND title_artifact_id IS NOT NULL AND description_artifact_id IS NOT NULL
            AND draft_hash = draft_json::JSONB->>'draftHash')
        OR (phase <> 'DEFECT_DRAFT' AND draft_hash IS NULL AND draft_json IS NULL
            AND title_artifact_id IS NULL AND description_artifact_id IS NULL)),
    CONSTRAINT chk_j3_pause_json_size CHECK (
        octet_length(convert_to(snapshot_json, 'UTF8')) BETWEEN 1 AND 4194304
        AND octet_length(convert_to(target_json, 'UTF8')) BETWEEN 1 AND 1048576
        AND (draft_json IS NULL OR octet_length(convert_to(draft_json, 'UTF8')) BETWEEN 1 AND 1048576))
);

CREATE INDEX idx_j3_pause_scope
    ON agent_j3_journey_pauses(workspace_id, tenant_id, project_id, session_id, created_at DESC);

CREATE TABLE agent_j3_journey_pause_decisions
(
    decision_id             UUID PRIMARY KEY,
    pause_id                UUID                     NOT NULL UNIQUE REFERENCES agent_j3_journey_pauses(pause_id) ON DELETE RESTRICT,
    approval_id             UUID                     NOT NULL UNIQUE,
    target_hash             CHAR(64)                 NOT NULL,
    decision                VARCHAR(16)              NOT NULL,
    decided_by              VARCHAR(160)             NOT NULL,
    reason_hash             CHAR(64)                 NOT NULL,
    evidence_hash           CHAR(64)                 NOT NULL,
    selected_source_run_id  UUID REFERENCES test_runs(id) ON DELETE RESTRICT,
    selected_source_digest  CHAR(64),
    selected_run_json       TEXT,
    selected_run_json_hash  CHAR(64),
    idempotency_key         VARCHAR(160)             NOT NULL,
    decided_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    decision_hash           CHAR(64)                 NOT NULL UNIQUE,
    CONSTRAINT fk_j3_pause_decision_binding FOREIGN KEY (pause_id, approval_id, target_hash)
        REFERENCES agent_j3_journey_pauses(pause_id, approval_id, target_hash) ON DELETE RESTRICT,
    CONSTRAINT chk_j3_pause_decision_value CHECK (decision IN ('APPROVED', 'REJECTED')),
    CONSTRAINT chk_j3_pause_decision_text CHECK (
        NULLIF(BTRIM(decided_by), '') IS NOT NULL
        AND NULLIF(BTRIM(idempotency_key), '') IS NOT NULL
        AND LENGTH(BTRIM(decided_by)) <= 160
        AND LENGTH(BTRIM(idempotency_key)) <= 160),
    CONSTRAINT chk_j3_pause_decision_hashes CHECK (
        target_hash ~ '^[0-9a-f]{64}$'
        AND reason_hash ~ '^[0-9a-f]{64}$' AND evidence_hash ~ '^[0-9a-f]{64}$'
        AND decision_hash ~ '^[0-9a-f]{64}$'
        AND (selected_source_digest IS NULL OR selected_source_digest ~ '^[0-9a-f]{64}$')
        AND (selected_run_json_hash IS NULL OR selected_run_json_hash ~ '^[0-9a-f]{64}$')
        AND (selected_run_json IS NULL OR selected_run_json_hash =
            encode(digest(convert_to(selected_run_json, 'UTF8'), 'sha256'), 'hex'))),
    CONSTRAINT chk_j3_pause_decision_selection CHECK (
        (selected_source_run_id IS NULL AND selected_source_digest IS NULL
            AND selected_run_json IS NULL AND selected_run_json_hash IS NULL)
        OR (decision = 'APPROVED' AND selected_source_run_id IS NOT NULL
            AND selected_source_digest IS NOT NULL AND selected_run_json IS NOT NULL
            AND selected_run_json_hash IS NOT NULL))
);

CREATE TABLE agent_j3_selected_run_handles
(
    handle_id         UUID PRIMARY KEY,
    request_id        UUID                     NOT NULL UNIQUE,
    pause_id          UUID                     NOT NULL UNIQUE REFERENCES agent_j3_journey_pauses(pause_id) ON DELETE RESTRICT,
    decision_id       UUID                     NOT NULL UNIQUE REFERENCES agent_j3_journey_pause_decisions(decision_id) ON DELETE RESTRICT,
    phase             VARCHAR(24)              NOT NULL,
    source_run_id     UUID                     NOT NULL REFERENCES test_runs(id) ON DELETE RESTRICT,
    source_digest     CHAR(64)                 NOT NULL,
    binding_hash      CHAR(64)                 NOT NULL,
    binding_json      TEXT                     NOT NULL,
    binding_json_hash CHAR(64)                 NOT NULL,
    accepted_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_j3_selected_handle_phase CHECK (phase IN ('REPRODUCTION', 'RETEST')),
    CONSTRAINT chk_j3_selected_handle_hashes CHECK (
        source_digest ~ '^[0-9a-f]{64}$' AND binding_hash ~ '^[0-9a-f]{64}$'
        AND binding_json_hash ~ '^[0-9a-f]{64}$'
        AND binding_json_hash = encode(digest(convert_to(binding_json, 'UTF8'), 'sha256'), 'hex')
        AND binding_hash = binding_json::JSONB->>'bindingHash')
);

CREATE OR REPLACE FUNCTION j3_official_completed_run_digest(p_run_id UUID)
RETURNS CHAR(64)
LANGUAGE SQL
STABLE
AS $$
    SELECT encode(digest(convert_to(jsonb_build_object(
        'run', to_jsonb(run_row),
        'results', COALESCE((SELECT jsonb_agg(jsonb_build_object(
            'id', result.id,
            'testCaseId', result.test_case_id,
            'status', result.status,
            'actualResult', result.actual_result,
            'automatedLog', result.automated_log,
            'stackTrace', result.stack_trace,
            'durationSeconds', result.duration_seconds,
            'completedAt', result.completed_at,
            'executedAt', result.executed_at
        ) ORDER BY result.test_case_id, result.id)
        FROM test_run_results result WHERE result.test_run_id = run_row.id), '[]'::JSONB)
    )::TEXT, 'UTF8'), 'sha256'), 'hex')::CHAR(64)
    FROM test_runs run_row WHERE run_row.id = p_run_id
$$;

CREATE OR REPLACE FUNCTION j3_pause_decision_hash(
    p_decision_id UUID, p_pause_id UUID, p_approval_id UUID, p_target_hash VARCHAR,
    p_decision VARCHAR, p_decided_by VARCHAR, p_reason_hash VARCHAR, p_evidence_hash VARCHAR,
    p_selected_source_run_id UUID, p_selected_source_digest VARCHAR,
    p_selected_run_json TEXT, p_idempotency_key VARCHAR,
    p_decided_at TIMESTAMP WITH TIME ZONE
)
RETURNS CHAR(64)
LANGUAGE SQL
IMMUTABLE
AS $$
    SELECT encode(digest(convert_to(concat_ws('|',
        'j3-human-pause-decision-v1', p_decision_id::TEXT, p_pause_id::TEXT,
        p_approval_id::TEXT, lower(p_target_hash), upper(btrim(p_decision)),
        btrim(p_decided_by), lower(p_reason_hash), lower(p_evidence_hash),
        COALESCE(p_selected_source_run_id::TEXT, ''),
        COALESCE(lower(p_selected_source_digest), ''),
        COALESCE(encode(digest(convert_to(p_selected_run_json, 'UTF8'), 'sha256'), 'hex'), ''),
        btrim(p_idempotency_key),
        (extract(epoch from p_decided_at)::numeric(20,6))::TEXT
    ), 'UTF8'), 'sha256'), 'hex')::CHAR(64)
$$;

ALTER TABLE agent_j3_journey_pause_decisions
    ADD CONSTRAINT chk_j3_pause_decision_exact_hash CHECK (
        decision_hash = j3_pause_decision_hash(
            decision_id, pause_id, approval_id, target_hash,
            decision, decided_by, reason_hash, evidence_hash,
            selected_source_run_id, selected_source_digest, selected_run_json,
            idempotency_key, decided_at));

CREATE OR REPLACE FUNCTION register_j3_journey_pause(
    p_pause_id UUID, p_title_artifact_id UUID, p_description_artifact_id UUID,
    p_workspace_id UUID, p_run_id UUID, p_step_id UUID,
    p_request_id UUID, p_approval_id UUID,
    p_tenant_id VARCHAR, p_project_id UUID, p_session_id UUID, p_phase VARCHAR,
    p_snapshot_hash VARCHAR, p_snapshot_json TEXT,
    p_target_hash VARCHAR, p_target_json TEXT,
    p_draft_hash VARCHAR, p_draft_json TEXT,
    p_title_text TEXT, p_description_text TEXT
)
RETURNS TABLE(pause_id UUID)
LANGUAGE plpgsql
AS $$
DECLARE
    v_run agent_task_workspace_runs%ROWTYPE;
    v_step agent_task_workspace_run_steps%ROWTYPE;
    v_task agent_runtime_tasks%ROWTYPE;
    v_existing agent_j3_journey_pauses%ROWTYPE;
    v_snapshot JSONB;
    v_target JSONB;
    v_draft JSONB;
    v_phase VARCHAR := upper(btrim(p_phase));
    v_expected_stage VARCHAR;
    v_expected_capability VARCHAR;
    v_scope_hash CHAR(64);
    v_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
BEGIN
    IF p_pause_id IS NULL OR p_workspace_id IS NULL OR p_run_id IS NULL OR p_step_id IS NULL
       OR p_request_id IS NULL OR p_approval_id IS NULL OR p_project_id IS NULL OR p_session_id IS NULL
       OR v_phase NOT IN ('REPRODUCTION','DEFECT_DRAFT','RETEST')
       OR NULLIF(BTRIM(p_tenant_id),'') IS NULL OR LENGTH(BTRIM(p_tenant_id)) > 120
       OR p_snapshot_hash !~ '^[0-9a-f]{64}$' OR p_target_hash !~ '^[0-9a-f]{64}$'
       OR p_snapshot_json IS NULL OR p_target_json IS NULL
       OR octet_length(convert_to(p_snapshot_json,'UTF8')) > 4194304
       OR octet_length(convert_to(p_target_json,'UTF8')) > 1048576 THEN
        RAISE EXCEPTION 'J3 pause registration is incomplete' USING ERRCODE = '22023';
    END IF;
    BEGIN
        v_snapshot := p_snapshot_json::JSONB;
        v_target := p_target_json::JSONB;
        v_draft := CASE WHEN p_draft_json IS NULL THEN NULL ELSE p_draft_json::JSONB END;
    EXCEPTION WHEN OTHERS THEN
        RAISE EXCEPTION 'J3 pause payload is not valid JSON' USING ERRCODE = '22023';
    END;
    v_expected_stage := CASE v_phase WHEN 'REPRODUCTION' THEN 'ANALYZED'
        WHEN 'DEFECT_DRAFT' THEN 'REPRODUCED' ELSE 'DEFECT_CREATED' END;
    v_expected_capability := CASE WHEN v_phase = 'RETEST' THEN 'qa.retest.run' ELSE 'qa.defect.create' END;
    v_scope_hash := v_snapshot #>> '{scope,scopeHash}';
    IF jsonb_typeof(v_snapshot) <> 'object' OR jsonb_typeof(v_target) <> 'object'
       OR v_snapshot->>'stage' <> v_expected_stage
       OR v_snapshot->>'snapshotHash' <> lower(p_snapshot_hash)
       OR v_snapshot->>'journeyId' <> p_run_id::TEXT
       OR v_snapshot #>> '{scope,workspaceId}' <> p_workspace_id::TEXT
       OR v_snapshot #>> '{scope,tenantId}' <> BTRIM(p_tenant_id)
       OR v_snapshot #>> '{scope,projectId}' <> p_project_id::TEXT
       OR v_scope_hash !~ '^[0-9a-f]{64}$'
       OR v_target->>'schemaVersion' <> 'j3-human-pause-target-v1'
       OR v_target->>'workspaceId' <> p_workspace_id::TEXT
       OR v_target->>'runId' <> p_run_id::TEXT
       OR v_target->>'stepId' <> p_step_id::TEXT
       OR v_target->>'requestId' <> p_request_id::TEXT
       OR v_target->>'approvalId' <> p_approval_id::TEXT
       OR v_target->>'phase' <> v_phase
       OR v_target->>'scopeHash' <> v_scope_hash
       OR v_target->>'snapshotHash' <> lower(p_snapshot_hash)
       OR encode(digest(convert_to(p_target_json,'UTF8'),'sha256'),'hex') <> lower(p_target_hash) THEN
        RAISE EXCEPTION 'J3 pause target or snapshot was substituted' USING ERRCODE = '42501';
    END IF;

    IF v_phase = 'DEFECT_DRAFT' THEN
        IF p_title_artifact_id IS NULL OR p_description_artifact_id IS NULL
           OR p_draft_hash !~ '^[0-9a-f]{64}$' OR v_draft IS NULL
           OR NULLIF(p_title_text,'') IS NULL OR NULLIF(p_description_text,'') IS NULL
           OR v_draft->>'draftHash' <> lower(p_draft_hash)
           OR v_target->>'draftHash' <> lower(p_draft_hash)
           OR v_draft->>'scopeHash' <> v_scope_hash
           OR v_draft->>'trackerProject' <> p_project_id::TEXT
           OR v_draft->>'issueType' <> 'BUG'
           OR v_draft #>> '{titleArtifact,artifactId}' <> p_title_artifact_id::TEXT
           OR v_draft #>> '{descriptionArtifact,artifactId}' <> p_description_artifact_id::TEXT
           OR v_draft #>> '{titleArtifact,mediaType}' <> 'text/plain'
           OR v_draft #>> '{descriptionArtifact,mediaType}' <> 'text/markdown'
           OR v_draft #>> '{titleArtifact,contentHash}' <>
                encode(digest(convert_to(p_title_text,'UTF8'),'sha256'),'hex')
           OR v_draft #>> '{descriptionArtifact,contentHash}' <>
                encode(digest(convert_to(p_description_text,'UTF8'),'sha256'),'hex') THEN
            RAISE EXCEPTION 'J3 exact defect draft is invalid' USING ERRCODE = '42501';
        END IF;
    ELSIF p_draft_hash IS NOT NULL OR p_draft_json IS NOT NULL
       OR p_title_text IS NOT NULL OR p_description_text IS NOT NULL
       OR COALESCE(v_target->>'draftHash','') <> '' THEN
        RAISE EXCEPTION 'J3 run-selection pause cannot contain a defect draft' USING ERRCODE = '22023';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(p_run_id::TEXT || ':' || p_step_id::TEXT || ':' || v_phase,397));
    SELECT pause.* INTO v_existing FROM agent_j3_journey_pauses pause
    WHERE pause.run_id = p_run_id AND pause.step_id = p_step_id AND pause.phase = v_phase;
    IF FOUND THEN
        IF v_existing.pause_id <> p_pause_id OR v_existing.workspace_id <> p_workspace_id
           OR v_existing.request_id <> p_request_id OR v_existing.approval_id <> p_approval_id
           OR v_existing.tenant_id <> BTRIM(p_tenant_id) OR v_existing.project_id <> p_project_id
           OR v_existing.session_id <> p_session_id OR v_existing.snapshot_hash <> lower(p_snapshot_hash)
           OR v_existing.snapshot_json::JSONB <> v_snapshot OR v_existing.target_hash <> lower(p_target_hash)
           OR v_existing.target_json::JSONB <> v_target OR v_existing.draft_hash IS DISTINCT FROM lower(p_draft_hash)
           OR v_existing.draft_json::JSONB IS DISTINCT FROM v_draft THEN
            RAISE EXCEPTION 'J3 pause idempotency target differs' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT v_existing.pause_id;
        RETURN;
    END IF;

    SELECT run.* INTO v_run FROM agent_task_workspace_runs run WHERE run.id = p_run_id FOR SHARE;
    SELECT step.* INTO v_step FROM agent_task_workspace_run_steps step
        WHERE step.id = p_step_id AND step.run_id = p_run_id FOR SHARE;
    SELECT task.* INTO v_task FROM agent_runtime_tasks task WHERE task.id = v_step.queue_task_id FOR SHARE;
    IF v_run.id IS NULL OR v_step.id IS NULL OR v_task.id IS NULL
       OR v_run.workspace_id <> p_workspace_id OR v_run.route_journey <> 'J3_FAILURE_TRIAGE'
       OR v_run.tenant_id <> BTRIM(p_tenant_id) OR v_run.project_id <> p_project_id
       OR v_run.session_id <> p_session_id OR v_step.capability_id <> v_expected_capability
       OR v_task.board_id <> v_run.board_id OR v_task.status NOT IN ('CLAIMED','RUNNING') THEN
        RAISE EXCEPTION 'J3 exact active workspace step is unavailable' USING ERRCODE = '55000';
    END IF;

    IF v_phase = 'DEFECT_DRAFT' THEN
        INSERT INTO agent_j3_protected_text_artifacts(
            artifact_id,workspace_id,scope_hash,role,media_type,content_hash,content_text,created_at)
        VALUES
            (p_title_artifact_id,p_workspace_id,v_scope_hash,'TITLE','text/plain',
             v_draft #>> '{titleArtifact,contentHash}',p_title_text,v_now),
            (p_description_artifact_id,p_workspace_id,v_scope_hash,'DESCRIPTION','text/markdown',
             v_draft #>> '{descriptionArtifact,contentHash}',p_description_text,v_now);
    END IF;
    INSERT INTO agent_j3_journey_pauses(
        pause_id,workspace_id,run_id,step_id,task_id,request_id,approval_id,
        tenant_id,project_id,session_id,phase,snapshot_hash,snapshot_json,
        target_hash,target_json,draft_hash,draft_json,title_artifact_id,
        description_artifact_id,requested_by,created_at)
    VALUES (p_pause_id,p_workspace_id,p_run_id,p_step_id,v_step.queue_task_id,p_request_id,p_approval_id,
        BTRIM(p_tenant_id),p_project_id,p_session_id,v_phase,lower(p_snapshot_hash),p_snapshot_json,
        lower(p_target_hash),p_target_json,lower(p_draft_hash),p_draft_json,
        CASE WHEN v_phase='DEFECT_DRAFT' THEN p_title_artifact_id END,
        CASE WHEN v_phase='DEFECT_DRAFT' THEN p_description_artifact_id END,
        v_run.created_by,v_now);
    RETURN QUERY SELECT p_pause_id;
END;
$$;

CREATE OR REPLACE FUNCTION wait_j3_journey_pause(
    p_pause_id UUID, p_task_id UUID, p_worker_id VARCHAR, p_fencing_token BIGINT
)
RETURNS TABLE(task_status VARCHAR, decision_state VARCHAR)
LANGUAGE plpgsql
AS $$
DECLARE
    v_pause agent_j3_journey_pauses%ROWTYPE;
    v_decision agent_j3_journey_pause_decisions%ROWTYPE;
    v_task agent_runtime_tasks%ROWTYPE;
    v_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
BEGIN
    IF p_pause_id IS NULL OR p_task_id IS NULL OR NULLIF(BTRIM(p_worker_id),'') IS NULL
       OR p_fencing_token IS NULL OR p_fencing_token < 1 THEN
        RAISE EXCEPTION 'J3 pause wait coordinates are incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_pause_id::TEXT,397));
    SELECT pause.* INTO v_pause FROM agent_j3_journey_pauses pause WHERE pause.pause_id=p_pause_id;
    SELECT item.* INTO v_decision FROM agent_j3_journey_pause_decisions item WHERE item.pause_id=p_pause_id;
    SELECT task.* INTO v_task FROM agent_runtime_tasks task WHERE task.id=p_task_id FOR UPDATE;
    IF v_pause.pause_id IS NULL OR v_pause.task_id <> p_task_id OR v_task.id IS NULL THEN
        RAISE EXCEPTION 'J3 exact pause or task is absent' USING ERRCODE = '55001';
    END IF;
    IF v_decision.decision_id IS NOT NULL THEN
        IF v_task.status <> 'QUEUED' THEN
            RAISE EXCEPTION 'J3 decided pause did not requeue its task' USING ERRCODE = '55000';
        END IF;
        RETURN QUERY SELECT v_task.status,v_decision.decision;
        RETURN;
    END IF;
    IF v_task.status = 'WAITING_APPROVAL' THEN
        RETURN QUERY SELECT v_task.status,'PENDING'::VARCHAR;
        RETURN;
    END IF;
    IF v_task.status NOT IN ('CLAIMED','RUNNING') OR NOT EXISTS (
        SELECT 1 FROM agent_runtime_task_leases lease
        WHERE lease.task_id=p_task_id AND lease.worker_id=BTRIM(p_worker_id)
          AND lease.fencing_token=p_fencing_token AND lease.expires_at>v_now) THEN
        RAISE EXCEPTION 'J3 task has no exact active lease' USING ERRCODE = '55000';
    END IF;
    PERFORM set_config('app.j3_approval_transition_task',p_task_id::TEXT,TRUE);
    UPDATE agent_runtime_tasks SET status='WAITING_APPROVAL',
        blocked_reason='J3_' || v_pause.phase || '_PENDING',updated_at=v_now WHERE id=p_task_id;
    DELETE FROM agent_runtime_task_leases WHERE task_id=p_task_id;
    INSERT INTO agent_task_workspace_step_events(
        event_id,run_id,step_id,event_type,step_status,details_json,created_at)
    VALUES (gen_random_uuid(),v_pause.run_id,v_pause.step_id,'J3_' || v_pause.phase || '_WAIT_STARTED',
        'WAITING_APPROVAL',jsonb_build_object('pauseId',p_pause_id,'approvalId',v_pause.approval_id,
        'targetHash',v_pause.target_hash)::TEXT,v_now);
    RETURN QUERY SELECT 'WAITING_APPROVAL'::VARCHAR,'PENDING'::VARCHAR;
END;
$$;

CREATE OR REPLACE FUNCTION decide_j3_journey_pause(
    p_decision_id UUID, p_pause_id UUID, p_approval_id UUID, p_decision VARCHAR,
    p_decided_by VARCHAR, p_reason_hash VARCHAR, p_evidence_hash VARCHAR,
    p_selected_source_run_id UUID, p_selected_source_digest VARCHAR,
    p_selected_run_json TEXT, p_idempotency_key VARCHAR
)
RETURNS TABLE(decision_id UUID)
LANGUAGE plpgsql
AS $$
DECLARE
    v_pause agent_j3_journey_pauses%ROWTYPE;
    v_existing agent_j3_journey_pause_decisions%ROWTYPE;
    v_source test_runs%ROWTYPE;
    v_selected JSONB;
    v_task_status VARCHAR;
    v_decision VARCHAR := upper(btrim(p_decision));
    v_digest CHAR(64);
    v_json_hash CHAR(64);
    v_decision_hash CHAR(64);
    v_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
BEGIN
    IF p_decision_id IS NULL OR p_pause_id IS NULL OR p_approval_id IS NULL
       OR v_decision NOT IN ('APPROVED','REJECTED')
       OR NULLIF(BTRIM(p_decided_by),'') IS NULL OR LENGTH(BTRIM(p_decided_by))>160
       OR p_reason_hash !~ '^[0-9a-f]{64}$' OR p_evidence_hash !~ '^[0-9a-f]{64}$'
       OR NULLIF(BTRIM(p_idempotency_key),'') IS NULL OR LENGTH(BTRIM(p_idempotency_key))>160 THEN
        RAISE EXCEPTION 'J3 pause decision is incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_pause_id::TEXT,398));
    SELECT pause.* INTO v_pause FROM agent_j3_journey_pauses pause WHERE pause.pause_id=p_pause_id;
    SELECT item.* INTO v_existing FROM agent_j3_journey_pause_decisions item WHERE item.pause_id=p_pause_id;
    IF FOUND THEN
        IF v_existing.decision_id<>p_decision_id OR v_existing.decision<>v_decision
           OR v_existing.decided_by<>BTRIM(p_decided_by) OR v_existing.reason_hash<>lower(p_reason_hash)
           OR v_existing.evidence_hash<>lower(p_evidence_hash)
           OR v_existing.selected_source_run_id IS DISTINCT FROM p_selected_source_run_id
           OR v_existing.selected_source_digest IS DISTINCT FROM lower(p_selected_source_digest)
           OR v_existing.selected_run_json::JSONB IS DISTINCT FROM p_selected_run_json::JSONB
           OR v_existing.idempotency_key<>BTRIM(p_idempotency_key) THEN
            RAISE EXCEPTION 'J3 decision idempotency payload differs' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT v_existing.decision_id;
        RETURN;
    END IF;
    SELECT status INTO v_task_status FROM agent_runtime_tasks WHERE id=v_pause.task_id FOR UPDATE;
    IF v_pause.pause_id IS NULL OR v_pause.approval_id<>p_approval_id OR v_task_status<>'WAITING_APPROVAL' THEN
        RAISE EXCEPTION 'J3 decision requires the exact waiting pause' USING ERRCODE = '55000';
    END IF;
    IF v_pause.phase='DEFECT_DRAFT' AND BTRIM(p_decided_by)=v_pause.requested_by THEN
        RAISE EXCEPTION 'J3 defect draft requires another authenticated user' USING ERRCODE = '42501';
    END IF;

    IF v_decision='REJECTED' OR v_pause.phase='DEFECT_DRAFT' THEN
        IF p_selected_source_run_id IS NOT NULL OR p_selected_source_digest IS NOT NULL
           OR p_selected_run_json IS NOT NULL THEN
            RAISE EXCEPTION 'J3 decision phase cannot contain a selected run' USING ERRCODE = '22023';
        END IF;
        IF v_decision='APPROVED' AND p_evidence_hash<>v_pause.draft_hash THEN
            RAISE EXCEPTION 'J3 draft approval is not bound to the exact draft' USING ERRCODE = '42501';
        END IF;
    ELSE
        IF p_selected_source_run_id IS NULL OR p_selected_source_digest !~ '^[0-9a-f]{64}$'
           OR p_selected_run_json IS NULL THEN
            RAISE EXCEPTION 'J3 approved run selection is incomplete' USING ERRCODE = '22023';
        END IF;
        BEGIN v_selected:=p_selected_run_json::JSONB;
        EXCEPTION WHEN OTHERS THEN RAISE EXCEPTION 'J3 selected run JSON is invalid' USING ERRCODE='22023'; END;
        SELECT run.* INTO v_source FROM test_runs run WHERE run.id=p_selected_source_run_id FOR SHARE;
        v_digest:=j3_official_completed_run_digest(p_selected_source_run_id);
        IF v_source.id IS NULL OR v_source.project_id<>v_pause.project_id OR v_source.status<>'COMPLETED'
           OR v_source.actual_start_date IS NULL OR COALESCE(v_source.completed_at,v_source.actual_end_date) IS NULL
           OR COALESCE(v_source.completed_at,v_source.actual_end_date)<v_pause.created_at
           OR v_digest<>lower(p_selected_source_digest)
           OR v_selected->>'sourceDigest'<>lower(p_selected_source_digest)
           OR v_selected->>'sourceRunId'<>p_selected_source_run_id::TEXT
           OR v_selected #>> '{option,runRef}'<>'tms:' || p_selected_source_run_id::TEXT
           OR v_selected #>> '{authoritativeRun,resultDigest}'<>lower(p_selected_source_digest)
           OR lower(p_selected_source_digest)=(v_pause.snapshot_json::JSONB #>> '{originalRun,resultDigest}')
           OR EXISTS (SELECT 1 FROM test_run_results result WHERE result.test_run_id=v_source.id
                AND (result.status='NOT_RUN' OR (result.status='FAILED' AND
                    (NULLIF(BTRIM(COALESCE(result.actual_result,'')),'') IS NULL
                     OR NULLIF(BTRIM(COALESCE(result.stack_trace,'')),'') IS NULL))))
           OR COALESCE(v_source.total_cases,0)<>(SELECT COUNT(*) FROM test_run_results result WHERE result.test_run_id=v_source.id)
           OR EXISTS ((SELECT value FROM jsonb_array_elements_text(v_selected #> '{authoritativeRun,executedTestIds}') value)
                EXCEPT (SELECT (result.test_case_id)::TEXT FROM test_run_results result WHERE result.test_run_id=v_source.id))
           OR EXISTS ((SELECT (result.test_case_id)::TEXT FROM test_run_results result WHERE result.test_run_id=v_source.id)
                EXCEPT (SELECT value FROM jsonb_array_elements_text(v_selected #> '{authoritativeRun,executedTestIds}') value)) THEN
            RAISE EXCEPTION 'J3 selected completed run changed or is outside the pause' USING ERRCODE = '42501';
        END IF;
        IF v_pause.phase='REPRODUCTION' AND (COALESCE(v_source.failed_count,0)<1
             OR v_selected #>> '{authoritativeRun,outcome}'<>'FAILED'
             OR v_selected #>> '{authoritativeRun,binding,commitHash}'<>
                v_pause.snapshot_json::JSONB #>> '{originalRun,binding,commitHash}') THEN
            RAISE EXCEPTION 'J3 reproduction must be a later failed run of the original commit' USING ERRCODE='42501';
        END IF;
        IF v_pause.phase='RETEST' AND (COALESCE(v_source.failed_count,0)<>0
             OR v_selected #>> '{authoritativeRun,outcome}'<>'PASSED'
             OR v_selected #>> '{authoritativeRun,binding,commitHash}'=
                v_pause.snapshot_json::JSONB #>> '{originalRun,binding,commitHash}') THEN
            RAISE EXCEPTION 'J3 retest must pass on a different fix commit' USING ERRCODE='42501';
        END IF;
        IF EXISTS ((SELECT value FROM jsonb_array_elements_text(v_selected #> '{authoritativeRun,executedTestIds}') value)
             EXCEPT (SELECT value FROM jsonb_array_elements_text(v_pause.snapshot_json::JSONB #> '{analysis,recipe,targetTestIds}') value))
           OR EXISTS ((SELECT value FROM jsonb_array_elements_text(v_pause.snapshot_json::JSONB #> '{analysis,recipe,targetTestIds}') value)
             EXCEPT (SELECT value FROM jsonb_array_elements_text(v_selected #> '{authoritativeRun,executedTestIds}') value)) THEN
            RAISE EXCEPTION 'J3 selected run has another test set' USING ERRCODE='42501';
        END IF;
    END IF;

    v_json_hash:=CASE WHEN p_selected_run_json IS NULL THEN NULL ELSE
        encode(digest(convert_to(p_selected_run_json,'UTF8'),'sha256'),'hex') END;
    v_decision_hash:=j3_pause_decision_hash(p_decision_id,p_pause_id,p_approval_id,
        v_pause.target_hash,v_decision,BTRIM(p_decided_by),lower(p_reason_hash),lower(p_evidence_hash),
        p_selected_source_run_id,lower(p_selected_source_digest),p_selected_run_json,
        BTRIM(p_idempotency_key),v_now);
    INSERT INTO agent_j3_journey_pause_decisions(
        decision_id,pause_id,approval_id,target_hash,decision,decided_by,reason_hash,evidence_hash,
        selected_source_run_id,selected_source_digest,selected_run_json,selected_run_json_hash,
        idempotency_key,decided_at,decision_hash)
    VALUES (p_decision_id,p_pause_id,p_approval_id,v_pause.target_hash,v_decision,
        BTRIM(p_decided_by),lower(p_reason_hash),lower(p_evidence_hash),
        p_selected_source_run_id,lower(p_selected_source_digest),p_selected_run_json,v_json_hash,
        BTRIM(p_idempotency_key),v_now,v_decision_hash);
    PERFORM set_config('app.j3_approval_transition_task',v_pause.task_id::TEXT,TRUE);
    UPDATE agent_runtime_tasks SET status='QUEUED',blocked_reason=NULL,updated_at=v_now
        WHERE id=v_pause.task_id AND status='WAITING_APPROVAL';
    IF NOT FOUND THEN RAISE EXCEPTION 'J3 waiting task changed during decision' USING ERRCODE='55000'; END IF;
    DELETE FROM agent_runtime_task_leases WHERE task_id=v_pause.task_id;
    INSERT INTO agent_task_workspace_step_events(
        event_id,run_id,step_id,event_type,step_status,details_json,created_at)
    VALUES (gen_random_uuid(),v_pause.run_id,v_pause.step_id,'J3_' || v_pause.phase || '_' || v_decision,
        'QUEUED',jsonb_build_object('pauseId',p_pause_id,'approvalId',p_approval_id,
        'decisionId',p_decision_id,'decisionHash',v_decision_hash)::TEXT,v_now);
    RETURN QUERY SELECT p_decision_id;
END;
$$;

CREATE OR REPLACE FUNCTION create_j3_selected_run_handle(
    p_handle_id UUID, p_request_id UUID, p_phase VARCHAR,
    p_binding_hash VARCHAR, p_binding_json TEXT
)
RETURNS TABLE(handle_id UUID, request_id UUID, phase VARCHAR, source_run_id UUID,
              source_digest CHAR(64), binding_json TEXT, accepted_at TIMESTAMP WITH TIME ZONE)
LANGUAGE plpgsql
AS $$
DECLARE
    v_pause agent_j3_journey_pauses%ROWTYPE;
    v_decision agent_j3_journey_pause_decisions%ROWTYPE;
    v_existing agent_j3_selected_run_handles%ROWTYPE;
    v_binding JSONB;
    v_phase VARCHAR:=upper(btrim(p_phase));
    v_binding_json_hash CHAR(64);
BEGIN
    IF p_handle_id IS NULL OR p_request_id IS NULL OR v_phase NOT IN ('REPRODUCTION','RETEST')
       OR p_binding_hash !~ '^[0-9a-f]{64}$' OR p_binding_json IS NULL THEN
        RAISE EXCEPTION 'J3 selected handle command is incomplete' USING ERRCODE='22023';
    END IF;
    BEGIN v_binding:=p_binding_json::JSONB;
    EXCEPTION WHEN OTHERS THEN RAISE EXCEPTION 'J3 selected binding JSON is invalid' USING ERRCODE='22023'; END;
    v_binding_json_hash:=encode(digest(convert_to(p_binding_json,'UTF8'),'sha256'),'hex');
    PERFORM pg_advisory_xact_lock(hashtextextended(p_request_id::TEXT,399));
    SELECT item.* INTO v_existing FROM agent_j3_selected_run_handles item WHERE item.request_id=p_request_id;
    IF FOUND THEN
        IF v_existing.handle_id<>p_handle_id OR v_existing.phase<>v_phase
           OR v_existing.binding_hash<>lower(p_binding_hash)
           OR v_existing.binding_json::JSONB<>v_binding THEN
            RAISE EXCEPTION 'J3 selected handle idempotency payload differs' USING ERRCODE='23505';
        END IF;
        RETURN QUERY SELECT v_existing.handle_id,v_existing.request_id,v_existing.phase,
            v_existing.source_run_id,v_existing.source_digest,v_existing.binding_json,v_existing.accepted_at;
        RETURN;
    END IF;
    SELECT pause.* INTO v_pause FROM agent_j3_journey_pauses pause WHERE pause.request_id=p_request_id;
    SELECT item.* INTO v_decision FROM agent_j3_journey_pause_decisions item WHERE item.pause_id=v_pause.pause_id;
    IF v_pause.pause_id IS NULL OR v_pause.phase<>v_phase OR v_decision.decision<>'APPROVED'
       OR v_decision.selected_source_run_id IS NULL OR v_decision.selected_source_digest IS NULL
       OR v_binding->>'bindingHash'<>lower(p_binding_hash)
       OR v_binding->>'purpose'<>v_phase
       OR v_binding->>'scopeHash'<>(v_decision.selected_run_json::JSONB #>> '{authoritativeRun,binding,scopeHash}')
       OR v_binding->>'commitHash'<>(v_decision.selected_run_json::JSONB #>> '{authoritativeRun,binding,commitHash}')
       OR v_binding->>'selectedTestSetHash'<>(v_decision.selected_run_json::JSONB #>> '{authoritativeRun,binding,selectedTestSetHash}')
       OR v_binding->>'configurationHash'<>(v_decision.selected_run_json::JSONB #>> '{authoritativeRun,binding,configurationHash}') THEN
        RAISE EXCEPTION 'J3 selected handle is not bound to the approved completed run' USING ERRCODE='42501';
    END IF;
    INSERT INTO agent_j3_selected_run_handles(
        handle_id,request_id,pause_id,decision_id,phase,source_run_id,source_digest,
        binding_hash,binding_json,binding_json_hash,accepted_at)
    VALUES (p_handle_id,p_request_id,v_pause.pause_id,v_decision.decision_id,v_phase,
        v_decision.selected_source_run_id,v_decision.selected_source_digest,
        lower(p_binding_hash),p_binding_json,v_binding_json_hash,v_decision.decided_at);
    RETURN QUERY SELECT p_handle_id,p_request_id,v_phase,v_decision.selected_source_run_id,
        v_decision.selected_source_digest,p_binding_json,v_decision.decided_at;
END;
$$;

-- Preserve the J1 and J2 gates and add J3. V398/V400 must keep this setting too.
CREATE OR REPLACE FUNCTION guard_workspace_waiting_approval_task_transition()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    trusted_j1_task TEXT := current_setting('app.j1_approval_transition_task', TRUE);
    trusted_j2_task TEXT := current_setting('app.j2_approval_transition_task', TRUE);
    trusted_j3_task TEXT := current_setting('app.j3_approval_transition_task', TRUE);
    trusted BOOLEAN;
BEGIN
    IF NEW.status = OLD.status THEN RETURN NEW; END IF;
    trusted := trusted_j1_task IS NOT DISTINCT FROM NEW.id::TEXT
        OR trusted_j2_task IS NOT DISTINCT FROM NEW.id::TEXT
        OR trusted_j3_task IS NOT DISTINCT FROM NEW.id::TEXT;
    IF NEW.status='WAITING_APPROVAL' AND NOT trusted THEN
        RAISE EXCEPTION 'WAITING_APPROVAL can only be entered by an exact approval pause transition'
            USING ERRCODE='42501';
    END IF;
    IF OLD.status='WAITING_APPROVAL'
       AND NEW.status NOT IN ('WAITING_APPROVAL','BLOCKED','CANCELLED') AND NOT trusted THEN
        RAISE EXCEPTION 'WAITING_APPROVAL can only resume through an exact approval'
            USING ERRCODE='42501';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_j3_protected_text_append_only
    BEFORE UPDATE OR DELETE ON agent_j3_protected_text_artifacts
    FOR EACH ROW EXECUTE FUNCTION reject_agent_task_workspace_execution_mutation();
CREATE TRIGGER trg_j3_pause_append_only
    BEFORE UPDATE OR DELETE ON agent_j3_journey_pauses
    FOR EACH ROW EXECUTE FUNCTION reject_agent_task_workspace_execution_mutation();
CREATE TRIGGER trg_j3_pause_decision_append_only
    BEFORE UPDATE OR DELETE ON agent_j3_journey_pause_decisions
    FOR EACH ROW EXECUTE FUNCTION reject_agent_task_workspace_execution_mutation();
CREATE TRIGGER trg_j3_selected_handle_append_only
    BEFORE UPDATE OR DELETE ON agent_j3_selected_run_handles
    FOR EACH ROW EXECUTE FUNCTION reject_agent_task_workspace_execution_mutation();

REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON
    agent_j3_protected_text_artifacts, agent_j3_journey_pauses,
    agent_j3_journey_pause_decisions, agent_j3_selected_run_handles FROM PUBLIC;
REVOKE ALL ON FUNCTION register_j3_journey_pause(
    UUID,UUID,UUID,UUID,UUID,UUID,UUID,UUID,VARCHAR,UUID,UUID,VARCHAR,
    VARCHAR,TEXT,VARCHAR,TEXT,VARCHAR,TEXT,TEXT,TEXT) FROM PUBLIC;
REVOKE ALL ON FUNCTION wait_j3_journey_pause(UUID,UUID,VARCHAR,BIGINT) FROM PUBLIC;
REVOKE ALL ON FUNCTION decide_j3_journey_pause(
    UUID,UUID,UUID,VARCHAR,VARCHAR,VARCHAR,VARCHAR,UUID,VARCHAR,TEXT,VARCHAR) FROM PUBLIC;
REVOKE ALL ON FUNCTION create_j3_selected_run_handle(UUID,UUID,VARCHAR,VARCHAR,TEXT) FROM PUBLIC;

COMMENT ON TABLE agent_j3_journey_pauses IS
    'Immutable J3 pause bound to one exact workspace step, snapshot and human choice.';
COMMENT ON TABLE agent_j3_journey_pause_decisions IS
    'One authenticated human decision; selected runs are completed platform TMS records.';
