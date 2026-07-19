CREATE OR REPLACE FUNCTION workspace_readiness_try_jsonb(p_value TEXT)
RETURNS JSONB
LANGUAGE plpgsql
IMMUTABLE
AS $$
BEGIN
    IF p_value IS NULL THEN
        RETURN NULL;
    END IF;
    RETURN p_value::JSONB;
EXCEPTION WHEN OTHERS THEN
    RETURN NULL;
END;
$$;

CREATE OR REPLACE FUNCTION workspace_readiness_hash_text(p_value TEXT)
RETURNS CHAR(64)
LANGUAGE sql
IMMUTABLE
STRICT
AS $$
    SELECT encode(digest(convert_to(p_value, 'UTF8'), 'sha256'), 'hex')::CHAR(64)
$$;

CREATE OR REPLACE FUNCTION workspace_readiness_hash_json(p_value JSONB)
RETURNS CHAR(64)
LANGUAGE sql
IMMUTABLE
STRICT
AS $$
    SELECT workspace_readiness_hash_text(p_value::TEXT)
$$;

CREATE OR REPLACE FUNCTION workspace_readiness_part(p_value TEXT)
RETURNS TEXT
LANGUAGE sql
IMMUTABLE
AS $$
    SELECT char_length(COALESCE(p_value, ''))::TEXT || ':' || COALESCE(p_value, '') || ';'
$$;

CREATE OR REPLACE FUNCTION workspace_readiness_scm_hash(p_snapshot JSONB)
RETURNS CHAR(64)
LANGUAGE sql
IMMUTABLE
STRICT
AS $$
    SELECT workspace_readiness_hash_text(
        workspace_readiness_part(p_snapshot->>'workspaceId')
        || workspace_readiness_part(p_snapshot->>'repoRoot')
        || workspace_readiness_part(p_snapshot->>'worktreePath')
        || workspace_readiness_part(p_snapshot->>'baseCommit')
        || workspace_readiness_part(p_snapshot->>'headCommit')
        || workspace_readiness_part(p_snapshot->>'upstreamRef')
        || workspace_readiness_part(p_snapshot #>> '{upstreamConfigured,status}')
        || workspace_readiness_part(p_snapshot #>> '{upstreamConfigured,reasonCode}')
        || workspace_readiness_part(p_snapshot #>> '{upstreamConfigured,detail}')
        || workspace_readiness_part(p_snapshot #>> '{uncommittedChanges,status}')
        || workspace_readiness_part(p_snapshot #>> '{uncommittedChanges,reasonCode}')
        || workspace_readiness_part(p_snapshot #>> '{uncommittedChanges,detail}')
        || workspace_readiness_part(p_snapshot #>> '{unpushedCommits,status}')
        || workspace_readiness_part(p_snapshot #>> '{unpushedCommits,reasonCode}')
        || workspace_readiness_part(p_snapshot #>> '{unpushedCommits,detail}')
        || workspace_readiness_part(p_snapshot->>'diffHash')
        || workspace_readiness_part(p_snapshot->>'gitVersion')
        || workspace_readiness_part(p_snapshot->>'observedAt')
    )
$$;

CREATE TABLE IF NOT EXISTS agent_task_workspace_merge_readiness_decisions
(
    sequence_no                BIGSERIAL PRIMARY KEY,
    decision_id                UUID                     NOT NULL UNIQUE,
    workspace_id               UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    run_id                     UUID                     NOT NULL
        REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    scm_snapshot_id            UUID
        REFERENCES agent_task_workspace_scm_snapshots(snapshot_id) ON DELETE RESTRICT,
    schema_version             INTEGER                  NOT NULL,
    status                     VARCHAR(24)              NOT NULL,
    ready_for_manual_merge     BOOLEAN                  NOT NULL,
    automatic_merge_enabled    BOOLEAN                  NOT NULL DEFAULT FALSE,
    automatic_merge_policy     VARCHAR(80)              NOT NULL DEFAULT 'DISABLED_UNTIL_GA',
    reason_codes_csv           TEXT                     NOT NULL DEFAULT '',
    input_fingerprint          CHAR(64)                 NOT NULL,
    decision_hash              CHAR(64)                 NOT NULL UNIQUE,
    route_schema_version       INTEGER                  NOT NULL,
    route_definition_id        VARCHAR(160)             NOT NULL,
    route_definition_version   INTEGER                  NOT NULL,
    route_definition_hash      CHAR(64)                 NOT NULL,
    route_snapshot_hash        CHAR(64)                 NOT NULL,
    plan_hash                  CHAR(64)                 NOT NULL,
    runtime_mode_id            VARCHAR(80)              NOT NULL,
    runtime_mode_fingerprint   VARCHAR(120)             NOT NULL,
    runtime_profile_hash       CHAR(64)                 NOT NULL,
    scm_sequence_no            BIGINT,
    scm_snapshot_hash          CHAR(64),
    scm_head_commit            VARCHAR(64),
    scm_diff_hash              CHAR(64),
    scm_observed_at            TIMESTAMP WITH TIME ZONE,
    snapshot_json              JSONB                    NOT NULL,
    idempotency_key            VARCHAR(160)             NOT NULL,
    requested_by               VARCHAR(160)             NOT NULL,
    evaluated_at               TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at                 TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_workspace_readiness_input
        UNIQUE (workspace_id, run_id, input_fingerprint),
    CONSTRAINT chk_workspace_readiness_schema CHECK (schema_version = 1),
    CONSTRAINT chk_workspace_readiness_status CHECK (status IN ('READY', 'BLOCKED', 'UNKNOWN')),
    CONSTRAINT chk_workspace_readiness_manual_flag CHECK (
        ready_for_manual_merge = (status = 'READY')
    ),
    CONSTRAINT chk_workspace_readiness_auto_merge_disabled CHECK (
        automatic_merge_enabled = FALSE AND automatic_merge_policy = 'DISABLED_UNTIL_GA'
    ),
    CONSTRAINT chk_workspace_readiness_reasons CHECK (
        (status = 'READY' AND reason_codes_csv = '')
        OR (status <> 'READY' AND NULLIF(BTRIM(reason_codes_csv), '') IS NOT NULL)
    ),
    CONSTRAINT chk_workspace_readiness_hashes CHECK (
        input_fingerprint ~ '^[0-9a-f]{64}$'
        AND decision_hash ~ '^[0-9a-f]{64}$'
        AND route_definition_hash ~ '^[0-9a-f]{64}$'
        AND route_snapshot_hash ~ '^[0-9a-f]{64}$'
        AND plan_hash ~ '^[0-9a-f]{64}$'
        AND runtime_profile_hash ~ '^[0-9a-f]{64}$'
        AND (scm_snapshot_hash IS NULL OR scm_snapshot_hash ~ '^[0-9a-f]{64}$')
        AND (scm_diff_hash IS NULL OR scm_diff_hash ~ '^[0-9a-f]{64}$')
    ),
    CONSTRAINT chk_workspace_readiness_versions CHECK (
        route_schema_version > 0 AND route_definition_version > 0
    ),
    CONSTRAINT chk_workspace_readiness_scm_tuple CHECK (
        (scm_snapshot_id IS NULL AND scm_sequence_no IS NULL AND scm_snapshot_hash IS NULL
            AND scm_observed_at IS NULL)
        OR (scm_snapshot_id IS NOT NULL AND scm_sequence_no IS NOT NULL AND scm_sequence_no > 0
            AND scm_snapshot_hash IS NOT NULL AND scm_observed_at IS NOT NULL)
    ),
    CONSTRAINT chk_workspace_readiness_text CHECK (
        NULLIF(BTRIM(route_definition_id), '') IS NOT NULL
        AND NULLIF(BTRIM(runtime_mode_id), '') IS NOT NULL
        AND NULLIF(BTRIM(runtime_mode_fingerprint), '') IS NOT NULL
        AND NULLIF(BTRIM(idempotency_key), '') IS NOT NULL
        AND NULLIF(BTRIM(requested_by), '') IS NOT NULL
    ),
    CONSTRAINT chk_workspace_readiness_snapshot_hash CHECK (
        decision_hash = workspace_readiness_hash_json(snapshot_json)
    ),
    CONSTRAINT chk_workspace_readiness_snapshot_shape CHECK (
        jsonb_typeof(snapshot_json) = 'object'
        AND snapshot_json ?& ARRAY[
            'schemaVersion', 'decisionId', 'workspaceId', 'runId', 'inputFingerprint',
            'status', 'readyForManualMerge', 'automaticMergeEnabled', 'automaticMergePolicy',
            'reasonCodes', 'inputs', 'evaluatedAt', 'requestedBy'
        ]
        AND snapshot_json->>'decisionId' = decision_id::TEXT
        AND snapshot_json->>'workspaceId' = workspace_id::TEXT
        AND snapshot_json->>'runId' = run_id::TEXT
        AND snapshot_json->>'inputFingerprint' = input_fingerprint
        AND snapshot_json->>'status' = status
        AND snapshot_json->>'readyForManualMerge' = ready_for_manual_merge::TEXT
        AND snapshot_json->>'automaticMergeEnabled' = 'false'
        AND snapshot_json->>'automaticMergePolicy' = automatic_merge_policy
        AND jsonb_typeof(snapshot_json->'reasonCodes') = 'array'
        AND jsonb_typeof(snapshot_json->'inputs') = 'object'
    )
);

CREATE INDEX IF NOT EXISTS idx_workspace_merge_readiness_latest
    ON agent_task_workspace_merge_readiness_decisions(workspace_id, run_id, sequence_no DESC);

CREATE OR REPLACE FUNCTION reject_workspace_merge_readiness_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'agent_task_workspace_merge_readiness_decisions is append-only'
        USING ERRCODE = '23514';
END;
$$;

DROP TRIGGER IF EXISTS trg_workspace_merge_readiness_append_only
    ON agent_task_workspace_merge_readiness_decisions;
CREATE TRIGGER trg_workspace_merge_readiness_append_only
    BEFORE UPDATE OR DELETE ON agent_task_workspace_merge_readiness_decisions
    FOR EACH ROW EXECUTE FUNCTION reject_workspace_merge_readiness_mutation();

CREATE OR REPLACE FUNCTION workspace_readiness_try_timestamptz(p_value TEXT)
RETURNS TIMESTAMP WITH TIME ZONE
LANGUAGE plpgsql
IMMUTABLE
AS $$
BEGIN
    IF p_value IS NULL THEN
        RETURN NULL;
    END IF;
    RETURN p_value::TIMESTAMP WITH TIME ZONE;
EXCEPTION WHEN OTHERS THEN
    RETURN NULL;
END;
$$;

CREATE OR REPLACE FUNCTION assess_workspace_merge_readiness(
    p_decision_id UUID,
    p_workspace_id UUID,
    p_run_id UUID,
    p_idempotency_key VARCHAR,
    p_requested_by VARCHAR
)
RETURNS SETOF agent_task_workspace_merge_readiness_decisions
LANGUAGE plpgsql
AS $$
DECLARE
    run_record agent_task_workspace_runs%ROWTYPE;
    scm_record agent_task_workspace_scm_snapshots%ROWTYPE;
    existing agent_task_workspace_merge_readiness_decisions%ROWTYPE;
    route_snapshot JSONB;
    route_gate JSONB;
    plan_snapshot JSONB;
    runtime_profile JSONB;
    scm_snapshot JSONB;
    required_evidence JSONB := '[]'::JSONB;
    missing_required_evidence JSONB := '[]'::JSONB;
    steps_snapshot JSONB := '[]'::JSONB;
    artifacts_snapshot JSONB := '[]'::JSONB;
    checks_snapshot JSONB := '[]'::JSONB;
    findings_snapshot JSONB := '[]'::JSONB;
    defects_snapshot JSONB := '[]'::JSONB;
    retests_snapshot JSONB := '[]'::JSONB;
    input_snapshot JSONB;
    decision_snapshot JSONB;
    run_status VARCHAR;
    run_terminal_at TIMESTAMP WITH TIME ZONE;
    run_event_sequence BIGINT;
    evaluated_at_value TIMESTAMP WITH TIME ZONE;
    input_hash_value CHAR(64);
    decision_hash_value CHAR(64);
    decision_status VARCHAR;
    unknown_reasons TEXT[] := ARRAY[]::TEXT[];
    blocked_reasons TEXT[] := ARRAY[]::TEXT[];
    reason_codes TEXT[] := ARRAY[]::TEXT[];
    reason_codes_csv_value TEXT;
    all_steps_required BOOLEAN := FALSE;
    checks_required BOOLEAN := FALSE;
    execution_receipts_required BOOLEAN := FALSE;
    fail_closed BOOLEAN := FALSE;
    ui_required BOOLEAN := FALSE;
    route_source_valid BOOLEAN := TRUE;
    scm_source_valid BOOLEAN := FALSE;
    step_count INTEGER := 0;
    step_unknown_count INTEGER := 0;
    step_incomplete_count INTEGER := 0;
    step_failed_count INTEGER := 0;
    receipt_missing_count INTEGER := 0;
    receipt_invalid_count INTEGER := 0;
    required_evidence_missing_count INTEGER := 0;
    relevant_check_count INTEGER := 0;
    required_run_check_count INTEGER := 0;
    check_unknown_count INTEGER := 0;
    check_incomplete_count INTEGER := 0;
    check_invalid_count INTEGER := 0;
    finding_unknown_count INTEGER := 0;
    finding_incomplete_count INTEGER := 0;
    finding_without_defect_count INTEGER := 0;
    defect_unknown_count INTEGER := 0;
    defect_open_count INTEGER := 0;
    defect_invalid_count INTEGER := 0;
    retest_unknown_count INTEGER := 0;
    retest_incomplete_count INTEGER := 0;
    ui_visual_evidence_count INTEGER := 0;
    ui_audit_evidence_count INTEGER := 0;
BEGIN
    IF p_decision_id IS NULL OR p_workspace_id IS NULL OR p_run_id IS NULL
       OR p_decision_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR p_workspace_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR p_run_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL
       OR LENGTH(BTRIM(p_idempotency_key)) > 160
       OR NULLIF(BTRIM(p_requested_by), '') IS NULL
       OR LENGTH(BTRIM(p_requested_by)) > 160 THEN
        RAISE EXCEPTION 'Merge readiness command is incomplete' USING ERRCODE = '22023';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(p_workspace_id::TEXT, 365));

    SELECT run.* INTO run_record
    FROM agent_task_workspace_runs run
    WHERE run.id = p_run_id AND run.workspace_id = p_workspace_id
    FOR SHARE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Workspace execution run is absent or belongs to another workspace'
            USING ERRCODE = '55000';
    END IF;

    route_snapshot := workspace_readiness_try_jsonb(run_record.route_snapshot_json);
    plan_snapshot := workspace_readiness_try_jsonb(run_record.plan_json);
    runtime_profile := workspace_readiness_try_jsonb(run_record.runtime_profile_json);
    IF route_snapshot IS NULL OR plan_snapshot IS NULL OR runtime_profile IS NULL
       OR workspace_readiness_hash_text(run_record.route_snapshot_json) <> run_record.route_snapshot_hash
       OR workspace_readiness_hash_text(run_record.plan_json) <> run_record.plan_hash
       OR workspace_readiness_hash_text(run_record.runtime_profile_json) <> run_record.runtime_profile_hash
       OR route_snapshot->>'routeId' IS DISTINCT FROM run_record.route_id::TEXT
       OR route_snapshot->>'workspaceId' IS DISTINCT FROM p_workspace_id::TEXT
       OR route_snapshot->'definition'->>'integrity' IS DISTINCT FROM 'VERIFIED'
       OR route_snapshot->'definition'->>'journey' IS DISTINCT FROM run_record.route_journey
       OR route_snapshot->'definition'->>'schemaVersion' IS DISTINCT FROM run_record.route_schema_version::TEXT
       OR route_snapshot->'definition'->>'definitionId' IS DISTINCT FROM run_record.route_definition_id
       OR route_snapshot->'definition'->>'definitionVersion' IS DISTINCT FROM run_record.route_definition_version::TEXT
       OR route_snapshot->'definition'->>'definitionHash' IS DISTINCT FROM run_record.route_definition_hash
       OR runtime_profile->>'runtimeModeId' IS DISTINCT FROM run_record.runtime_mode_id
       OR runtime_profile->>'fingerprint' IS DISTINCT FROM run_record.runtime_mode_fingerprint THEN
        route_source_valid := FALSE;
        unknown_reasons := array_append(unknown_reasons, 'SOURCE_HASH_MISMATCH');
    END IF;

    route_gate := CASE
        WHEN jsonb_typeof(route_snapshot->'completionGate') = 'object'
            THEN route_snapshot->'completionGate'
        ELSE NULL
    END;
    IF route_gate IS NULL
       OR route_gate->'profileCompatible' IS DISTINCT FROM 'true'::JSONB
       OR jsonb_typeof(route_gate->'allStepsRequired') <> 'boolean'
       OR jsonb_typeof(route_gate->'requiresChecks') <> 'boolean'
       OR jsonb_typeof(route_gate->'executionReceiptRequired') <> 'boolean'
       OR jsonb_typeof(route_gate->'failClosed') <> 'boolean'
       OR jsonb_typeof(route_gate->'requiresCodexBrowserUiProof') <> 'boolean'
       OR jsonb_typeof(route_gate->'requiredEvidenceIds') <> 'array' THEN
        unknown_reasons := array_append(unknown_reasons, 'ROUTE_GATE_UNKNOWN');
    ELSE
        all_steps_required := (route_gate->>'allStepsRequired')::BOOLEAN;
        checks_required := (route_gate->>'requiresChecks')::BOOLEAN;
        execution_receipts_required := (route_gate->>'executionReceiptRequired')::BOOLEAN;
        fail_closed := (route_gate->>'failClosed')::BOOLEAN;
        IF EXISTS (
            SELECT 1
            FROM jsonb_array_elements(route_gate->'requiredEvidenceIds') item(value)
            WHERE jsonb_typeof(item.value) <> 'string'
               OR NULLIF(BTRIM(item.value #>> '{}'), '') IS NULL
               OR LENGTH(item.value #>> '{}') > 160
        ) OR (
            SELECT COUNT(*) FROM jsonb_array_elements_text(route_gate->'requiredEvidenceIds') item(value)
        ) <> (
            SELECT COUNT(DISTINCT item.value)
            FROM jsonb_array_elements_text(route_gate->'requiredEvidenceIds') item(value)
        ) THEN
            unknown_reasons := array_append(unknown_reasons, 'REQUIRED_EVIDENCE_UNKNOWN');
        ELSE
            SELECT COALESCE(jsonb_agg(to_jsonb(item.value) ORDER BY item.value), '[]'::JSONB)
            INTO required_evidence
            FROM jsonb_array_elements_text(route_gate->'requiredEvidenceIds') item(value);
        END IF;
    END IF;
    IF NOT all_steps_required OR NOT execution_receipts_required OR NOT fail_closed THEN
        unknown_reasons := array_append(unknown_reasons, 'STEP_REQUIREMENT_UNKNOWN');
    END IF;
    IF route_gate IS NULL OR jsonb_typeof(route_gate->'requiresChecks') <> 'boolean' THEN
        unknown_reasons := array_append(unknown_reasons, 'CHECK_REQUIREMENT_UNKNOWN');
    END IF;

    SELECT event.run_status, event.created_at, event.sequence_no
    INTO run_status, run_terminal_at, run_event_sequence
    FROM agent_task_workspace_step_events event
    WHERE event.run_id = p_run_id AND event.step_id IS NULL
    ORDER BY event.sequence_no DESC
    LIMIT 1;
    IF run_status IS NULL THEN
        unknown_reasons := array_append(unknown_reasons, 'RUN_STATUS_UNKNOWN');
    ELSIF run_status = 'RUNNING' THEN
        blocked_reasons := array_append(blocked_reasons, 'RUN_INCOMPLETE');
    ELSIF run_status <> 'SUCCEEDED' THEN
        blocked_reasons := array_append(blocked_reasons, 'RUN_FAILED');
    END IF;

    SELECT COUNT(*),
           COALESCE(jsonb_agg(
               jsonb_build_object(
                    'stepId', item.step_id,
                    'stepKey', item.step_key,
                    'queueTaskId', item.queue_task_id,
                    'capabilityId', item.capability_id,
                    'capabilityVersion', item.capability_version,
                    'capabilityType', item.capability_type,
                   'inputHash', item.step_input_hash,
                    'eventSequence', item.event_sequence,
                    'status', item.step_status,
                    'eventAt', item.event_at,
                    'eventReceiptId', item.event_receipt_id,
                    'receiptId', item.receipt_id,
                    'receiptRunId', item.receipt_run_id,
                    'receiptStepId', item.receipt_step_id,
                    'receiptTaskId', item.receipt_task_id,
                    'receiptBoardId', item.receipt_board_id,
                    'receiptFencingToken', item.receipt_fencing_token,
                    'receiptCapabilityId', item.receipt_capability_id,
                    'receiptCapabilityVersion', item.receipt_capability_version,
                    'receiptInputHash', item.receipt_input_hash,
                    'receiptDigest', item.receipt_digest,
                    'receiptOutcome', item.receipt_outcome,
                    'outputHash', item.output_hash,
                   'verifierId', item.verifier_id,
                    'verificationEvidenceHash', item.verification_evidence_hash,
                    'verifiedAt', item.verified_at,
                    'taskBoardId', item.task_board_id,
                    'taskStatus', item.task_status,
                    'taskClaimVersion', item.task_claim_version,
                    'artifacts', COALESCE(workspace_readiness_try_jsonb(item.artifacts_json), 'null'::JSONB)
               ) ORDER BY item.step_key
           ), '[]'::JSONB),
           COUNT(*) FILTER (WHERE item.step_status IS NULL),
           COUNT(*) FILTER (WHERE item.step_status IN ('BLOCKED', 'QUEUED', 'CLAIMED', 'RUNNING')),
           COUNT(*) FILTER (WHERE item.step_status IN ('FAILED', 'CANCELLED', 'TIMED_OUT', 'SKIPPED')),
           COUNT(*) FILTER (WHERE item.step_status = 'SUCCEEDED' AND item.receipt_id IS NULL),
           COUNT(*) FILTER (WHERE item.receipt_id IS NOT NULL AND (
               item.receipt_run_id IS DISTINCT FROM p_run_id
               OR item.receipt_step_id IS DISTINCT FROM item.step_id
               OR item.receipt_task_id IS DISTINCT FROM item.queue_task_id
               OR item.receipt_board_id IS DISTINCT FROM run_record.board_id
               OR item.event_receipt_id IS DISTINCT FROM item.receipt_id
               OR item.receipt_capability_id IS DISTINCT FROM item.capability_id
               OR item.receipt_capability_version IS DISTINCT FROM item.capability_version
               OR item.receipt_input_hash IS DISTINCT FROM item.step_input_hash
               OR item.receipt_outcome IS DISTINCT FROM item.step_status
               OR item.task_board_id IS DISTINCT FROM run_record.board_id
               OR item.task_status IS DISTINCT FROM 'SUCCEEDED'
               OR item.task_claim_version IS DISTINCT FROM item.receipt_fencing_token
               OR NULLIF(BTRIM(item.verifier_id), '') IS NULL
               OR item.verified_at IS NULL
               OR item.verified_at < run_record.started_at
               OR workspace_readiness_hash_text(item.receipt_json) IS DISTINCT FROM item.receipt_digest
               OR jsonb_typeof(workspace_readiness_try_jsonb(item.artifacts_json)) <> 'array'
               OR workspace_readiness_try_jsonb(item.receipt_json)->'artifacts'
                    IS DISTINCT FROM workspace_readiness_try_jsonb(item.artifacts_json)
           ))
    INTO step_count, steps_snapshot, step_unknown_count, step_incomplete_count,
         step_failed_count, receipt_missing_count, receipt_invalid_count
    FROM (
        SELECT step.id AS step_id,
               step.step_key,
               step.queue_task_id,
               step.capability_id,
               step.capability_version,
               step.capability_type,
               step.input_hash AS step_input_hash,
               latest.sequence_no AS event_sequence,
               latest.step_status,
               latest.created_at AS event_at,
               latest.receipt_id AS event_receipt_id,
               receipt.receipt_id,
               receipt.run_id AS receipt_run_id,
               receipt.step_id AS receipt_step_id,
               receipt.task_id AS receipt_task_id,
               receipt.board_id AS receipt_board_id,
               receipt.fencing_token AS receipt_fencing_token,
               receipt.capability_id AS receipt_capability_id,
               receipt.capability_version AS receipt_capability_version,
               receipt.input_hash AS receipt_input_hash,
               receipt.outcome AS receipt_outcome,
               receipt.output_hash,
               receipt.verifier_id,
               receipt.verification_evidence_hash,
               receipt.verified_at,
               receipt.receipt_digest,
               receipt.receipt_json,
               receipt.artifacts_json,
               task.board_id AS task_board_id,
               task.status AS task_status,
               task.claim_version AS task_claim_version
        FROM agent_task_workspace_run_steps step
        LEFT JOIN LATERAL (
            SELECT event.sequence_no, event.step_status, event.receipt_id, event.created_at
            FROM agent_task_workspace_step_events event
            WHERE event.run_id = step.run_id AND event.step_id = step.id
            ORDER BY event.sequence_no DESC LIMIT 1
        ) latest ON TRUE
        LEFT JOIN agent_task_workspace_step_receipts receipt ON receipt.step_id = step.id
        LEFT JOIN agent_runtime_tasks task ON task.id = step.queue_task_id
        WHERE step.run_id = p_run_id
    ) item;

    IF step_count = 0 THEN
        unknown_reasons := array_append(unknown_reasons, 'STEPS_MISSING');
    END IF;
    IF step_unknown_count > 0 THEN
        unknown_reasons := array_append(unknown_reasons, 'STEP_STATUS_UNKNOWN');
    END IF;
    IF step_incomplete_count > 0 THEN
        blocked_reasons := array_append(blocked_reasons, 'STEP_INCOMPLETE');
    END IF;
    IF step_failed_count > 0 THEN
        blocked_reasons := array_append(blocked_reasons, 'STEP_FAILED');
    END IF;
    IF receipt_missing_count > 0 THEN
        unknown_reasons := array_append(unknown_reasons, 'RECEIPT_MISSING');
    END IF;
    IF receipt_invalid_count > 0 THEN
        unknown_reasons := array_append(unknown_reasons, 'RECEIPT_INVALID');
    END IF;

    SELECT COALESCE(jsonb_agg(artifact.value ORDER BY source.step_key, artifact.ordinal), '[]'::JSONB)
    INTO artifacts_snapshot
    FROM (
        SELECT step.step_key, receipt.artifacts_json
        FROM agent_task_workspace_run_steps step
        JOIN agent_task_workspace_step_receipts receipt ON receipt.step_id = step.id
        WHERE step.run_id = p_run_id AND receipt.outcome = 'SUCCEEDED'
    ) source
    CROSS JOIN LATERAL jsonb_array_elements(
        COALESCE(workspace_readiness_try_jsonb(source.artifacts_json), '[]'::JSONB)
    ) WITH ORDINALITY artifact(value, ordinal);

    SELECT COALESCE(jsonb_agg(to_jsonb(required.value) ORDER BY required.value), '[]'::JSONB), COUNT(*)
    INTO missing_required_evidence, required_evidence_missing_count
    FROM jsonb_array_elements_text(required_evidence) required(value)
    WHERE NOT EXISTS (
        SELECT 1
        FROM jsonb_array_elements(artifacts_snapshot) artifact(value)
        WHERE artifact.value->>'artifactType' = required.value
           AND artifact.value->>'contentHash' ~ '^[0-9a-f]{64}$'
           AND NULLIF(BTRIM(artifact.value->>'verificationId'), '') IS NOT NULL
    );
    IF required_evidence_missing_count > 0 THEN
        unknown_reasons := array_append(unknown_reasons, 'REQUIRED_EVIDENCE_MISSING');
    END IF;

    ui_required := run_record.route_journey = 'J4_EXPLORATORY_UI'
        OR route_gate->'requiresCodexBrowserUiProof' = 'true'::JSONB
        OR EXISTS (
            SELECT 1 FROM jsonb_array_elements_text(required_evidence) required(value)
            WHERE LOWER(required.value) ~ '(ui|browser|screenshot|visual|har)'
        );
    SELECT COUNT(*) FILTER (WHERE LOWER(artifact.value->>'artifactType') ~ '(browser-artifacts|screenshot|visual|har)'),
           COUNT(*) FILTER (WHERE LOWER(artifact.value->>'artifactType') ~ '(ui-audit|accessibility|ux-audit)')
    INTO ui_visual_evidence_count, ui_audit_evidence_count
    FROM jsonb_array_elements(artifacts_snapshot) artifact(value);
    IF ui_required AND (ui_visual_evidence_count = 0 OR ui_audit_evidence_count = 0) THEN
        unknown_reasons := array_append(unknown_reasons, 'UI_EVIDENCE_MISSING');
    END IF;

    SELECT COUNT(*),
           COUNT(*) FILTER (WHERE item.status = 'UNKNOWN'
               OR item.evidence_integrity IN ('LEGACY_UNVERIFIED', 'INVALID')),
           COUNT(*) FILTER (WHERE item.status <> 'PASSED' AND item.status <> 'UNKNOWN'),
           COUNT(*) FILTER (WHERE item.status = 'PASSED' AND (
               item.evidence_origin <> 'EXECUTION_RECEIPT'
               OR item.evidence_integrity <> 'VERIFIED'
               OR item.evidence_receipt_id IS NULL
               OR item.receipt_integrity <> 'VERIFIED'
               OR item.receipt_result_status <> 'PASSED'
               OR item.receipt_run_id IS DISTINCT FROM item.run_id
               OR item.source_receipt_digest IS DISTINCT FROM item.execution_receipt_digest
               OR item.receipt_content_hash IS DISTINCT FROM item.execution_output_hash
               OR item.receipt_workspace_id IS DISTINCT FROM item.workspace_id
           )),
           COALESCE(jsonb_agg(jsonb_build_object(
               'checkId', item.id,
               'runId', item.run_id,
               'stepId', item.execution_step_id,
               'checkType', item.check_type,
               'status', item.status,
               'origin', item.evidence_origin,
                'integrity', item.evidence_integrity,
                'evidenceReceiptId', item.evidence_receipt_id,
                'version', item.version,
                'receiptExecutionReceiptId', item.evidence_execution_receipt_id,
                'receiptIntegrity', item.receipt_integrity,
                'receiptResultStatus', item.receipt_result_status,
                'receiptRunId', item.receipt_run_id,
                'receiptWorkspaceId', item.receipt_workspace_id,
                'evidenceContentHash', item.receipt_content_hash,
                'sourceReceiptDigest', item.source_receipt_digest,
                'executionReceiptDigest', item.execution_receipt_digest,
                'executionOutputHash', item.execution_output_hash
            ) ORDER BY item.id), '[]'::JSONB)
    INTO relevant_check_count, check_unknown_count, check_incomplete_count,
         check_invalid_count, checks_snapshot
    FROM (
        SELECT check_record.*,
               evidence.integrity AS receipt_integrity,
               evidence.result_status AS receipt_result_status,
                evidence.run_id AS receipt_run_id,
                evidence.workspace_id AS receipt_workspace_id,
                evidence.execution_receipt_id AS evidence_execution_receipt_id,
                evidence.content_hash AS receipt_content_hash,
               evidence.source_receipt_digest,
               execution.receipt_digest AS execution_receipt_digest,
               execution.output_hash AS execution_output_hash
        FROM agent_task_workspace_checks check_record
        LEFT JOIN agent_task_workspace_evidence_receipts evidence
            ON evidence.id = check_record.evidence_receipt_id
        LEFT JOIN agent_task_workspace_step_receipts execution
            ON execution.receipt_id = evidence.execution_receipt_id
        WHERE check_record.workspace_id = p_workspace_id
    ) item;
    SELECT COUNT(*) INTO required_run_check_count
    FROM agent_task_workspace_checks check_record
    WHERE check_record.workspace_id = p_workspace_id AND check_record.run_id = p_run_id;
    IF checks_required AND required_run_check_count = 0 THEN
        unknown_reasons := array_append(unknown_reasons, 'REQUIRED_CHECK_MISSING');
    END IF;
    IF check_unknown_count > 0 THEN
        unknown_reasons := array_append(unknown_reasons, 'CHECK_UNKNOWN');
    END IF;
    IF check_incomplete_count > 0 THEN
        blocked_reasons := array_append(blocked_reasons, 'CHECK_INCOMPLETE');
    END IF;
    IF check_invalid_count > 0 THEN
        unknown_reasons := array_append(unknown_reasons, 'CHECK_EVIDENCE_INVALID');
    END IF;

    SELECT COUNT(*) FILTER (WHERE finding.status = 'UNKNOWN'
               OR finding.evidence_integrity IN ('LEGACY_UNVERIFIED', 'INVALID')
               OR (finding.status = 'PASSED' AND (
                   finding.evidence_integrity <> 'VERIFIED'
                   OR finding.evidence_origin <> 'EXECUTION_RECEIPT'
                   OR finding.evidence_receipt_id IS NULL))),
           COUNT(*) FILTER (WHERE finding.status NOT IN ('UNKNOWN', 'PASSED', 'FAILED')),
           COUNT(*) FILTER (WHERE finding.status = 'PASSED' AND defect.id IS NULL),
           COALESCE(jsonb_agg(jsonb_build_object(
               'findingId', finding.id,
               'runId', finding.run_id,
               'status', finding.status,
               'origin', finding.evidence_origin,
               'integrity', finding.evidence_integrity,
               'evidenceReceiptId', finding.evidence_receipt_id,
               'version', finding.version,
               'defectId', defect.id
           ) ORDER BY finding.id) FILTER (WHERE finding.id IS NOT NULL), '[]'::JSONB)
    INTO finding_unknown_count, finding_incomplete_count,
         finding_without_defect_count, findings_snapshot
    FROM agent_task_workspace_findings finding
    LEFT JOIN agent_task_workspace_defects defect ON defect.source_finding_id = finding.id
    WHERE finding.workspace_id = p_workspace_id;
    IF finding_unknown_count > 0 THEN
        unknown_reasons := array_append(unknown_reasons, 'FINDING_UNKNOWN');
    END IF;
    IF finding_incomplete_count > 0 THEN
        blocked_reasons := array_append(blocked_reasons, 'FINDING_INCOMPLETE');
    END IF;
    IF finding_without_defect_count > 0 THEN
        blocked_reasons := array_append(blocked_reasons, 'CONFIRMED_FINDING_WITHOUT_DEFECT');
    END IF;

    SELECT COUNT(*) FILTER (WHERE defect.status IN ('UNKNOWN', 'RETEST_UNKNOWN')),
           COUNT(*) FILTER (WHERE defect.status NOT IN ('UNKNOWN', 'RETEST_UNKNOWN', 'CLOSED')),
           COUNT(*) FILTER (WHERE defect.status = 'CLOSED' AND (
               defect.evidence_integrity <> 'VERIFIED'
               OR defect.evidence_origin <> 'EXECUTION_RECEIPT'
               OR defect.original_evidence_receipt_id IS NULL
               OR defect.current_retest_run_id IS NULL
               OR current_retest.status <> 'PASSED'
               OR current_retest.evidence_receipt_id IS NULL
           )),
           COALESCE(jsonb_agg(jsonb_build_object(
               'defectId', defect.id,
               'sourceRunId', defect.source_run_id,
               'sourceFindingId', defect.source_finding_id,
               'status', defect.status,
               'origin', defect.evidence_origin,
               'integrity', defect.evidence_integrity,
               'originalEvidenceReceiptId', defect.original_evidence_receipt_id,
               'fixReference', defect.fix_reference,
               'currentRetestRunId', defect.current_retest_run_id,
               'currentRetestStatus', current_retest.status,
               'version', defect.version
           ) ORDER BY defect.id) FILTER (WHERE defect.id IS NOT NULL), '[]'::JSONB)
    INTO defect_unknown_count, defect_open_count, defect_invalid_count, defects_snapshot
    FROM agent_task_workspace_defects defect
    LEFT JOIN agent_task_workspace_retest_runs current_retest ON current_retest.id = defect.current_retest_run_id
    WHERE defect.workspace_id = p_workspace_id;
    IF defect_unknown_count > 0 THEN
        unknown_reasons := array_append(unknown_reasons, 'DEFECT_UNKNOWN');
    END IF;
    IF defect_open_count > 0 THEN
        blocked_reasons := array_append(blocked_reasons, 'DEFECT_OPEN');
    END IF;
    IF defect_invalid_count > 0 THEN
        unknown_reasons := array_append(unknown_reasons, 'DEFECT_EVIDENCE_INVALID');
    END IF;

    SELECT COUNT(*) FILTER (WHERE retest.status = 'UNKNOWN'
               OR (retest.status = 'PASSED' AND retest.evidence_receipt_id IS NULL)),
           COUNT(*) FILTER (WHERE retest.status IN ('READY', 'RUNNING', 'BLOCKED')),
           COALESCE(jsonb_agg(jsonb_build_object(
               'retestRunId', retest.id,
               'defectId', retest.defect_id,
               'sourceRunId', retest.source_run_id,
               'executionRunId', retest.execution_run_id,
               'status', retest.status,
               'executionReceiptId', retest.execution_receipt_id,
               'evidenceReceiptId', retest.evidence_receipt_id,
               'version', retest.version
           ) ORDER BY retest.id) FILTER (WHERE retest.id IS NOT NULL), '[]'::JSONB)
    INTO retest_unknown_count, retest_incomplete_count, retests_snapshot
    FROM agent_task_workspace_retest_runs retest
    WHERE retest.workspace_id = p_workspace_id;
    IF retest_unknown_count > 0 THEN
        unknown_reasons := array_append(unknown_reasons, 'RETEST_UNKNOWN');
    END IF;
    IF retest_incomplete_count > 0 THEN
        blocked_reasons := array_append(blocked_reasons, 'RETEST_INCOMPLETE');
    END IF;

    SELECT snapshot.* INTO scm_record
    FROM agent_task_workspace_scm_snapshots snapshot
    WHERE snapshot.workspace_id = p_workspace_id
    ORDER BY snapshot.observed_at DESC, snapshot.sequence_no DESC
    LIMIT 1
    FOR SHARE;
    IF NOT FOUND THEN
        unknown_reasons := array_append(unknown_reasons, 'SCM_SNAPSHOT_MISSING');
    ELSE
        scm_snapshot := scm_record.snapshot_json;
        scm_source_valid := jsonb_typeof(scm_snapshot) = 'object'
            AND workspace_readiness_scm_hash(scm_snapshot) = scm_record.snapshot_hash
            AND scm_snapshot->>'workspaceId' = p_workspace_id::TEXT
            AND COALESCE(scm_snapshot->>'repoRoot', '') = scm_record.repo_root
            AND COALESCE(scm_snapshot->>'worktreePath', '') = scm_record.worktree_path
            AND COALESCE(scm_snapshot->>'baseCommit', '') = COALESCE(scm_record.base_commit, '')
            AND COALESCE(scm_snapshot->>'headCommit', '') = COALESCE(scm_record.head_commit, '')
            AND COALESCE(scm_snapshot->>'upstreamRef', '') = COALESCE(scm_record.upstream_ref, '')
            AND scm_snapshot #>> '{upstreamConfigured,status}' = scm_record.upstream_status
            AND scm_snapshot #>> '{upstreamConfigured,reasonCode}' = scm_record.upstream_reason
            AND scm_snapshot #>> '{uncommittedChanges,status}' = scm_record.uncommitted_status
            AND scm_snapshot #>> '{uncommittedChanges,reasonCode}' = scm_record.uncommitted_reason
            AND scm_snapshot #>> '{unpushedCommits,status}' = scm_record.unpushed_status
            AND scm_snapshot #>> '{unpushedCommits,reasonCode}' = scm_record.unpushed_reason
            AND COALESCE(scm_snapshot->>'diffHash', '') = COALESCE(scm_record.diff_hash, '')
            AND COALESCE(scm_snapshot->>'gitVersion', '') = COALESCE(scm_record.git_version, '')
            AND workspace_readiness_try_timestamptz(scm_snapshot->>'observedAt') = scm_record.observed_at;
        IF NOT scm_source_valid THEN
            unknown_reasons := array_append(unknown_reasons, 'SCM_SNAPSHOT_HASH_INVALID');
        END IF;
        IF scm_record.upstream_status = 'UNKNOWN'
           OR scm_record.uncommitted_status = 'UNKNOWN'
           OR scm_record.unpushed_status = 'UNKNOWN' THEN
            unknown_reasons := array_append(unknown_reasons, 'SCM_FACT_UNKNOWN');
        END IF;
        IF run_terminal_at IS NULL OR scm_record.observed_at < run_terminal_at THEN
            unknown_reasons := array_append(unknown_reasons, 'SCM_SNAPSHOT_STALE');
        END IF;
        IF NULLIF(BTRIM(COALESCE(scm_record.head_commit, '')), '') IS NULL
           OR NULLIF(BTRIM(COALESCE(scm_record.diff_hash, '')), '') IS NULL
           OR NULLIF(BTRIM(COALESCE(scm_record.git_version, '')), '') IS NULL THEN
            unknown_reasons := array_append(unknown_reasons, 'SCM_CONTEXT_INCOMPLETE');
        END IF;
        IF scm_record.upstream_status = 'FALSE' THEN
            blocked_reasons := array_append(blocked_reasons, 'SCM_UPSTREAM_MISSING');
        END IF;
        IF scm_record.uncommitted_status = 'TRUE' THEN
            blocked_reasons := array_append(blocked_reasons, 'SCM_UNCOMMITTED_CHANGES');
        END IF;
        IF scm_record.unpushed_status = 'TRUE' THEN
            blocked_reasons := array_append(blocked_reasons, 'SCM_UNPUSHED_COMMITS');
        END IF;
    END IF;

    input_snapshot := jsonb_build_object(
        'schemaVersion', 1,
        'workspaceId', p_workspace_id,
        'run', jsonb_build_object(
            'runId', p_run_id,
            'boardId', run_record.board_id,
            'tenantId', run_record.tenant_id,
            'projectId', run_record.project_id,
            'sessionId', run_record.session_id,
            'createdBy', run_record.created_by,
            'startedAt', run_record.started_at,
            'status', run_status,
            'terminalEventSequence', run_event_sequence,
            'terminalAt', run_terminal_at,
            'routeJourney', run_record.route_journey,
            'routeSchemaVersion', run_record.route_schema_version,
            'routeDefinitionId', run_record.route_definition_id,
            'routeDefinitionVersion', run_record.route_definition_version,
            'routeDefinitionHash', run_record.route_definition_hash,
            'routeSnapshotHash', run_record.route_snapshot_hash,
            'planHash', run_record.plan_hash,
            'runtimeModeId', run_record.runtime_mode_id,
            'runtimeModeFingerprint', run_record.runtime_mode_fingerprint,
            'runtimeProfileHash', run_record.runtime_profile_hash,
            'sourceHashesValid', route_source_valid,
            'completionGate', COALESCE(route_gate, 'null'::JSONB)
        ),
        'steps', steps_snapshot,
        'requiredEvidenceIds', required_evidence,
        'artifacts', artifacts_snapshot,
        'missingRequiredEvidenceIds', missing_required_evidence,
        'checks', checks_snapshot,
        'findings', findings_snapshot,
        'defects', defects_snapshot,
        'retests', retests_snapshot,
        'ui', jsonb_build_object(
            'required', ui_required,
            'visualEvidenceCount', ui_visual_evidence_count,
            'auditEvidenceCount', ui_audit_evidence_count
        ),
        'validation', jsonb_build_object(
            'unknownReasonCodes', to_jsonb(ARRAY(
                SELECT DISTINCT reason FROM unnest(unknown_reasons) reason ORDER BY reason
            )),
            'blockedReasonCodes', to_jsonb(ARRAY(
                SELECT DISTINCT reason FROM unnest(blocked_reasons) reason ORDER BY reason
            ))
        ),
        'scm', CASE WHEN scm_record.snapshot_id IS NULL THEN 'null'::JSONB ELSE jsonb_build_object(
            'sequenceNo', scm_record.sequence_no,
            'snapshotId', scm_record.snapshot_id,
            'snapshotHash', scm_record.snapshot_hash,
            'hashValid', scm_source_valid,
            'baseCommit', scm_record.base_commit,
            'headCommit', scm_record.head_commit,
            'diffHash', scm_record.diff_hash,
            'upstreamStatus', scm_record.upstream_status,
            'uncommittedStatus', scm_record.uncommitted_status,
            'unpushedStatus', scm_record.unpushed_status,
            'gitVersion', scm_record.git_version,
            'observedAt', scm_record.observed_at
        ) END
    );
    input_hash_value := workspace_readiness_hash_json(input_snapshot);

    SELECT decision.* INTO existing
    FROM agent_task_workspace_merge_readiness_decisions decision
    WHERE decision.decision_id = p_decision_id;
    IF FOUND THEN
        IF existing.workspace_id <> p_workspace_id OR existing.run_id <> p_run_id
           OR existing.input_fingerprint <> input_hash_value THEN
            RAISE EXCEPTION 'Decision id is already bound to different source inputs' USING ERRCODE = '23505';
        END IF;
        RETURN NEXT existing;
        RETURN;
    END IF;

    SELECT decision.* INTO existing
    FROM agent_task_workspace_merge_readiness_decisions decision
    WHERE decision.workspace_id = p_workspace_id
      AND decision.run_id = p_run_id
      AND decision.input_fingerprint = input_hash_value;
    IF FOUND THEN
        RETURN NEXT existing;
        RETURN;
    END IF;

    SELECT COALESCE(array_agg(DISTINCT reason ORDER BY reason), ARRAY[]::TEXT[])
    INTO reason_codes
    FROM unnest(unknown_reasons || blocked_reasons) reason;
    IF cardinality(unknown_reasons) > 0 THEN
        decision_status := 'UNKNOWN';
    ELSIF cardinality(blocked_reasons) > 0 THEN
        decision_status := 'BLOCKED';
    ELSE
        decision_status := 'READY';
    END IF;
    reason_codes_csv_value := array_to_string(reason_codes, ',');
    evaluated_at_value := clock_timestamp();
    decision_snapshot := jsonb_build_object(
        'schemaVersion', 1,
        'decisionId', p_decision_id,
        'workspaceId', p_workspace_id,
        'runId', p_run_id,
        'inputFingerprint', input_hash_value,
        'status', decision_status,
        'readyForManualMerge', decision_status = 'READY',
        'automaticMergeEnabled', FALSE,
        'automaticMergePolicy', 'DISABLED_UNTIL_GA',
        'reasonCodes', to_jsonb(reason_codes),
        'inputs', input_snapshot,
        'evaluatedAt', evaluated_at_value,
        'requestedBy', BTRIM(p_requested_by)
    );
    decision_hash_value := workspace_readiness_hash_json(decision_snapshot);

    INSERT INTO agent_task_workspace_merge_readiness_decisions(
        decision_id, workspace_id, run_id, scm_snapshot_id, schema_version, status,
        ready_for_manual_merge, automatic_merge_enabled, automatic_merge_policy,
        reason_codes_csv, input_fingerprint, decision_hash,
        route_schema_version, route_definition_id, route_definition_version,
        route_definition_hash, route_snapshot_hash, plan_hash,
        runtime_mode_id, runtime_mode_fingerprint, runtime_profile_hash,
        scm_sequence_no, scm_snapshot_hash, scm_head_commit, scm_diff_hash, scm_observed_at,
        snapshot_json, idempotency_key, requested_by, evaluated_at
    ) VALUES (
        p_decision_id, p_workspace_id, p_run_id, scm_record.snapshot_id, 1, decision_status,
        decision_status = 'READY', FALSE, 'DISABLED_UNTIL_GA',
        reason_codes_csv_value, input_hash_value, decision_hash_value,
        run_record.route_schema_version, run_record.route_definition_id, run_record.route_definition_version,
        run_record.route_definition_hash, run_record.route_snapshot_hash, run_record.plan_hash,
        run_record.runtime_mode_id, run_record.runtime_mode_fingerprint, run_record.runtime_profile_hash,
        scm_record.sequence_no, scm_record.snapshot_hash, scm_record.head_commit,
        scm_record.diff_hash, scm_record.observed_at,
        decision_snapshot, BTRIM(p_idempotency_key), BTRIM(p_requested_by), evaluated_at_value
    ) RETURNING * INTO existing;
    RETURN NEXT existing;
END;
$$;

COMMENT ON TABLE agent_task_workspace_merge_readiness_decisions IS
    'Неизменяемые воспроизводимые решения о готовности только к ручному слиянию; автоматическое слияние запрещено.';
