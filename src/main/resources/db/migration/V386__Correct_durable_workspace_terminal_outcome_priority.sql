-- Forward-only correction for the durable workspace terminal outcome priority.
-- A run is successful only when every terminal step succeeded. The function must
-- return the same status that it stores in the run event and completion outbox.

CREATE OR REPLACE FUNCTION complete_agent_task_workspace_step(
    p_receipt_digest VARCHAR,
    p_receipt_json TEXT
)
RETURNS TABLE(
    receipt_id UUID,
    accepted_new BOOLEAN,
    step_status VARCHAR,
    opened_task_ids JSONB,
    run_status VARCHAR,
    outbox_event_id UUID
)
LANGUAGE plpgsql
AS $$
DECLARE
    receipt JSONB;
    v_receipt_id UUID;
    v_workspace_id UUID;
    v_board_id UUID;
    v_run_id UUID;
    v_step_id UUID;
    v_task_id UUID;
    v_project_id UUID;
    v_session_id UUID;
    v_worker_id VARCHAR;
    v_fencing_token BIGINT;
    v_capability_id VARCHAR;
    v_capability_version VARCHAR;
    v_input_hash VARCHAR;
    v_output_hash VARCHAR;
    v_outcome VARCHAR;
    v_exit_code INTEGER;
    v_tenant_id VARCHAR;
    v_verifier_id VARCHAR;
    v_verification_evidence_hash VARCHAR;
    v_verified_at TIMESTAMP WITH TIME ZONE;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    existing_receipt agent_task_workspace_step_receipts%ROWTYPE;
    step_record agent_task_workspace_run_steps%ROWTYPE;
    run_record agent_task_workspace_runs%ROWTYPE;
    board_record agent_runtime_task_boards%ROWTYPE;
    task_record agent_runtime_tasks%ROWTYPE;
    lease_record agent_runtime_task_leases%ROWTYPE;
    child_record RECORD;
    inserted_rows INTEGER;
    v_opened_task_ids JSONB := '[]'::JSONB;
    v_run_status VARCHAR;
    v_outbox_event_id UUID;
    v_outbox_payload TEXT;
BEGIN
    IF p_receipt_json IS NULL OR octet_length(p_receipt_json) > 262144
       OR p_receipt_digest IS NULL OR p_receipt_digest !~ '^[0-9a-f]{64}$'
       OR encode(digest(convert_to(p_receipt_json, 'UTF8'), 'sha256'), 'hex') <> p_receipt_digest THEN
        RAISE EXCEPTION 'Workspace step receipt digest is invalid' USING ERRCODE = '22023';
    END IF;
    BEGIN
        receipt := p_receipt_json::JSONB;
    EXCEPTION WHEN OTHERS THEN
        RAISE EXCEPTION 'Workspace step receipt is not JSON' USING ERRCODE = '22023';
    END;
    IF jsonb_typeof(receipt) <> 'object'
       OR receipt->>'schemaVersion' <> '1.0'
       OR NOT (receipt ?& ARRAY[
            'schemaVersion', 'receiptId', 'workspaceId', 'boardId', 'runId', 'stepId', 'taskId',
            'tenantId', 'projectId', 'sessionId', 'workerId', 'fencingToken',
            'capabilityId', 'capabilityVersion', 'inputHash', 'outputHash', 'outcome', 'exitCode',
            'artifacts', 'verifierId', 'verificationEvidenceHash', 'verifiedAt'
       ])
       OR jsonb_typeof(receipt->'artifacts') <> 'array'
       OR jsonb_array_length(receipt->'artifacts') < 1
       OR jsonb_array_length(receipt->'artifacts') > 256
       OR EXISTS (
            SELECT 1 FROM jsonb_object_keys(receipt) AS field(name)
            WHERE field.name NOT IN (
                'schemaVersion', 'receiptId', 'workspaceId', 'boardId', 'runId', 'stepId', 'taskId',
                'tenantId', 'projectId', 'sessionId', 'workerId', 'fencingToken',
                'capabilityId', 'capabilityVersion', 'inputHash', 'outputHash', 'outcome', 'exitCode',
                'artifacts', 'verifierId', 'verificationEvidenceHash', 'verifiedAt'
            )
       ) THEN
        RAISE EXCEPTION 'Workspace step receipt has an unsupported shape' USING ERRCODE = '22023';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM jsonb_array_elements(receipt->'artifacts') artifact(value)
        WHERE jsonb_typeof(artifact.value) <> 'object'
           OR NOT (artifact.value ?& ARRAY[
                'artifactId', 'artifactType', 'contentHash', 'size', 'verificationId'
           ])
           OR (artifact.value->>'artifactId') !~
                '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
           OR (artifact.value->>'artifactType') !~ '^[A-Za-z0-9][A-Za-z0-9._:-]{0,159}$'
           OR (artifact.value->>'contentHash') !~ '^[0-9a-f]{64}$'
           OR CASE
                WHEN coalesce(artifact.value->>'size', '') ~ '^[0-9]{1,19}$'
                    THEN (artifact.value->>'size')::NUMERIC > 9223372036854775807
                ELSE TRUE
              END
           OR NULLIF(BTRIM(artifact.value->>'verificationId'), '') IS NULL
           OR LENGTH(BTRIM(artifact.value->>'verificationId')) > 160
           OR EXISTS (
                SELECT 1 FROM jsonb_object_keys(artifact.value) AS field(name)
                WHERE field.name NOT IN (
                    'artifactId', 'artifactType', 'contentHash', 'size', 'verificationId'
                )
           )
    ) THEN
        RAISE EXCEPTION 'Workspace receipt contains an unverifiable artifact reference'
            USING ERRCODE = '22023';
    END IF;

    IF jsonb_array_length(receipt->'artifacts') <>
       (SELECT COUNT(DISTINCT artifact.value->>'artifactId')
        FROM jsonb_array_elements(receipt->'artifacts') artifact(value)) THEN
        RAISE EXCEPTION 'Workspace receipt contains duplicate artifact references'
            USING ERRCODE = '22023';
    END IF;

    BEGIN
        v_receipt_id := (receipt->>'receiptId')::UUID;
        v_workspace_id := (receipt->>'workspaceId')::UUID;
        v_board_id := (receipt->>'boardId')::UUID;
        v_run_id := (receipt->>'runId')::UUID;
        v_step_id := (receipt->>'stepId')::UUID;
        v_task_id := (receipt->>'taskId')::UUID;
        v_project_id := (receipt->>'projectId')::UUID;
        v_session_id := (receipt->>'sessionId')::UUID;
        v_worker_id := BTRIM(receipt->>'workerId');
        v_fencing_token := (receipt->>'fencingToken')::BIGINT;
        v_capability_id := BTRIM(receipt->>'capabilityId');
        v_capability_version := BTRIM(receipt->>'capabilityVersion');
        v_input_hash := LOWER(receipt->>'inputHash');
        v_output_hash := LOWER(receipt->>'outputHash');
        v_outcome := UPPER(receipt->>'outcome');
        v_exit_code := (receipt->>'exitCode')::INTEGER;
        v_tenant_id := BTRIM(receipt->>'tenantId');
        v_verifier_id := BTRIM(receipt->>'verifierId');
        v_verification_evidence_hash := LOWER(receipt->>'verificationEvidenceHash');
        v_verified_at := (receipt->>'verifiedAt')::TIMESTAMP WITH TIME ZONE;
    EXCEPTION WHEN OTHERS THEN
        RAISE EXCEPTION 'Workspace step receipt contains an invalid typed value'
            USING ERRCODE = '22023';
    END;

    IF v_receipt_id IS NULL OR v_workspace_id IS NULL OR v_board_id IS NULL
       OR v_run_id IS NULL OR v_step_id IS NULL OR v_task_id IS NULL
       OR v_project_id IS NULL OR v_session_id IS NULL
       OR v_receipt_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR v_workspace_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR v_board_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR v_run_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR v_step_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR v_task_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR v_project_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR v_session_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR v_fencing_token IS NULL OR v_fencing_token < 0
       OR v_exit_code IS NULL OR v_verified_at IS NULL
       OR v_input_hash IS NULL OR v_input_hash !~ '^[0-9a-f]{64}$'
       OR v_output_hash IS NULL OR v_output_hash !~ '^[0-9a-f]{64}$'
       OR v_verification_evidence_hash IS NULL
       OR v_verification_evidence_hash !~ '^[0-9a-f]{64}$'
       OR v_outcome IS NULL
       OR v_outcome NOT IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT', 'SKIPPED')
       OR (v_outcome = 'SUCCEEDED' AND v_exit_code <> 0)
       OR NULLIF(v_worker_id, '') IS NULL
       OR LENGTH(v_worker_id) > 160
       OR NULLIF(v_capability_id, '') IS NULL
       OR LENGTH(v_capability_id) > 160
       OR NULLIF(v_capability_version, '') IS NULL
       OR LENGTH(v_capability_version) > 80
       OR NULLIF(v_tenant_id, '') IS NULL
       OR LENGTH(v_tenant_id) > 120
       OR NULLIF(v_verifier_id, '') IS NULL
       OR LENGTH(v_verifier_id) > 160
       OR v_verified_at > database_now + INTERVAL '30 seconds' THEN
        RAISE EXCEPTION 'Workspace step receipt failed typed validation'
            USING ERRCODE = '22023';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(v_run_id::TEXT, 359));

    SELECT * INTO step_record
    FROM agent_task_workspace_run_steps step
    WHERE step.id = v_step_id AND step.run_id = v_run_id;
    SELECT * INTO run_record
    FROM agent_task_workspace_runs run
    WHERE run.id = v_run_id AND run.workspace_id = v_workspace_id;
    SELECT * INTO board_record
    FROM agent_runtime_task_boards board
    WHERE board.id = v_board_id;

    IF step_record.id IS NULL OR run_record.id IS NULL OR board_record.id IS NULL
       OR run_record.board_id <> v_board_id
       OR step_record.queue_task_id <> v_task_id
       OR run_record.tenant_id <> v_tenant_id
       OR run_record.project_id <> v_project_id
       OR run_record.session_id <> v_session_id
       OR board_record.tenant_id IS DISTINCT FROM v_tenant_id
       OR board_record.project_id IS DISTINCT FROM v_project_id
       OR board_record.session_id IS DISTINCT FROM v_session_id
       OR NULLIF(BTRIM(board_record.workspace_id), '') IS NULL
       OR board_record.workspace_id <> v_workspace_id::TEXT
       OR step_record.capability_id <> v_capability_id
       OR step_record.capability_version <> v_capability_version
       OR step_record.input_hash <> v_input_hash THEN
        RAISE EXCEPTION 'Workspace receipt task, board, scope, run, step, or capability differs'
            USING ERRCODE = '42501';
    END IF;

    IF NOT EXISTS (
           SELECT 1
           FROM jsonb_array_elements(receipt->'artifacts') artifact(value)
           WHERE artifact.value->>'contentHash' = v_output_hash
       )
       OR EXISTS (
           SELECT 1
           FROM jsonb_array_elements(receipt->'artifacts') artifact(value)
           WHERE NOT EXISTS (
               SELECT 1
               FROM agent_task_workspace_execution_artifacts stored
               WHERE stored.artifact_id = (artifact.value->>'artifactId')::UUID
                 AND stored.workspace_id = v_workspace_id
                 AND stored.board_id = v_board_id
                 AND stored.run_id = v_run_id
                 AND stored.step_id = v_step_id
                 AND stored.task_id = v_task_id
                 AND stored.tenant_id = v_tenant_id
                 AND stored.project_id = v_project_id
                 AND stored.session_id = v_session_id
                 AND stored.artifact_type = artifact.value->>'artifactType'
                 AND stored.content_hash = artifact.value->>'contentHash'
                 AND stored.content_size = (artifact.value->>'size')::BIGINT
                 AND stored.content_size = octet_length(convert_to(stored.payload_json, 'UTF8'))
           )
       ) THEN
        RAISE EXCEPTION 'Workspace receipt artifact is absent or differs from the durable artifact store'
            USING ERRCODE = '42501';
    END IF;

    SELECT * INTO existing_receipt
    FROM agent_task_workspace_step_receipts stored
    WHERE stored.step_id = v_step_id;
    IF FOUND THEN
        IF existing_receipt.receipt_digest <> p_receipt_digest
           OR existing_receipt.receipt_id <> v_receipt_id THEN
            RAISE EXCEPTION 'Workspace step already has a different receipt'
                USING ERRCODE = '23505';
        END IF;
        SELECT terminal.run_status INTO v_run_status
        FROM agent_task_workspace_step_events terminal
        WHERE terminal.run_id = v_run_id AND terminal.step_id IS NULL
          AND terminal.run_status IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT', 'SKIPPED')
        ORDER BY terminal.sequence_no DESC LIMIT 1;
        SELECT outbox.event_id INTO v_outbox_event_id
        FROM agent_task_workspace_completion_outbox outbox WHERE outbox.run_id = v_run_id;
        RETURN QUERY SELECT v_receipt_id, FALSE, existing_receipt.outcome,
            '[]'::JSONB, v_run_status, v_outbox_event_id;
        RETURN;
    END IF;

    SELECT * INTO task_record
    FROM agent_runtime_tasks task
    WHERE task.id = v_task_id
    FOR UPDATE;
    SELECT * INTO lease_record
    FROM agent_runtime_task_leases lease
    WHERE lease.task_id = v_task_id
    FOR UPDATE;

    IF task_record.id IS NULL OR lease_record.task_id IS NULL
       OR task_record.board_id <> v_board_id
       OR task_record.assigned_agent IS DISTINCT FROM step_record.assigned_agent
       OR task_record.capability_profile IS DISTINCT FROM step_record.capability_profile
       OR task_record.status NOT IN ('CLAIMED', 'RUNNING')
       OR task_record.claim_version <> v_fencing_token
       OR lease_record.worker_id <> v_worker_id
       OR lease_record.fencing_token <> v_fencing_token
       OR lease_record.expires_at <= database_now
       OR task_record.input_payload::JSONB->>'schemaVersion' <> 'workspace-step-task-v1'
       OR task_record.input_payload::JSONB->>'workspaceId' <> v_workspace_id::TEXT
       OR task_record.input_payload::JSONB->>'runId' <> v_run_id::TEXT
       OR task_record.input_payload::JSONB->>'stepId' <> v_step_id::TEXT
       OR task_record.input_payload::JSONB->>'stepKey' <> step_record.step_key
       OR task_record.input_payload::JSONB->>'capabilityId' <> step_record.capability_id
       OR task_record.input_payload::JSONB->>'capabilityVersion' <> step_record.capability_version
       OR task_record.input_payload::JSONB->>'capabilityType' <> step_record.capability_type
       OR task_record.input_payload::JSONB->>'inputHash' <> step_record.input_hash
       OR task_record.input_payload::JSONB->'input' IS DISTINCT FROM step_record.input_payload_json::JSONB
       OR (SELECT COUNT(*) FROM jsonb_object_keys(task_record.input_payload::JSONB)) <> 10 THEN
        RAISE EXCEPTION 'Workspace worker lease is absent, expired, or fenced'
            USING ERRCODE = '55000';
    END IF;

    UPDATE agent_runtime_tasks
    SET status = v_outcome,
        result_payload = p_receipt_json,
        blocked_reason = CASE WHEN v_outcome = 'FAILED' THEN 'VERIFIED_WORKSPACE_STEP_FAILED' ELSE NULL END,
        updated_at = database_now
    WHERE id = v_task_id
      AND board_id = v_board_id
      AND status IN ('CLAIMED', 'RUNNING')
      AND claim_version = v_fencing_token;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Workspace task terminal transition lost fencing ownership'
            USING ERRCODE = '55000';
    END IF;

    DELETE FROM agent_runtime_task_leases
    WHERE task_id = v_task_id
      AND worker_id = v_worker_id
      AND fencing_token = v_fencing_token;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Workspace lease disappeared during terminal transition'
            USING ERRCODE = '55000';
    END IF;

    INSERT INTO agent_task_workspace_step_receipts(
        receipt_id, run_id, step_id, task_id, board_id, worker_id, fencing_token,
        capability_id, capability_version, input_hash, output_hash, outcome, exit_code,
        artifacts_json, verifier_id, verification_evidence_hash, verified_at,
        receipt_digest, receipt_json, created_at
    ) VALUES (
        v_receipt_id, v_run_id, v_step_id, v_task_id, v_board_id, v_worker_id, v_fencing_token,
        v_capability_id, v_capability_version, v_input_hash, v_output_hash, v_outcome, v_exit_code,
        (receipt->'artifacts')::TEXT, v_verifier_id, v_verification_evidence_hash, v_verified_at,
        p_receipt_digest, p_receipt_json, database_now
    );

    INSERT INTO agent_task_workspace_step_events(
        event_id, run_id, step_id, event_type, run_status, step_status,
        receipt_id, details_json, created_at
    ) VALUES (
        gen_random_uuid(), v_run_id, v_step_id, 'STEP_' || v_outcome, NULL, v_outcome,
        v_receipt_id,
        jsonb_build_object('taskId', v_task_id, 'receiptDigest', p_receipt_digest)::TEXT,
        database_now
    );

    IF v_outcome = 'SUCCEEDED' THEN
        FOR child_record IN
            SELECT child.*
            FROM agent_task_workspace_run_steps child
            WHERE child.run_id = v_run_id
              AND EXISTS (
                  SELECT 1 FROM agent_task_workspace_run_step_dependencies direct_dependency
                  WHERE direct_dependency.run_id = v_run_id
                    AND direct_dependency.step_id = child.id
                    AND direct_dependency.depends_on_step_id = v_step_id
              )
              AND NOT EXISTS (
                  SELECT 1
                  FROM agent_task_workspace_run_step_dependencies required_dependency
                  WHERE required_dependency.run_id = v_run_id
                    AND required_dependency.step_id = child.id
                    AND NOT EXISTS (
                        SELECT 1
                        FROM agent_task_workspace_step_events parent_terminal
                        WHERE parent_terminal.run_id = v_run_id
                          AND parent_terminal.step_id = required_dependency.depends_on_step_id
                          AND parent_terminal.step_status = 'SUCCEEDED'
                    )
              )
              AND NOT EXISTS (
                  SELECT 1 FROM agent_task_workspace_step_events terminal
                  WHERE terminal.step_id = child.id
                    AND terminal.step_status IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT', 'SKIPPED')
              )
            ORDER BY child.step_key
        LOOP
            INSERT INTO agent_runtime_tasks(
                id, board_id, parent_task_id, status, assigned_agent, capability_profile,
                input_payload, failure_count, claim_version, trace_id, created_at, updated_at
            ) VALUES (
                child_record.queue_task_id,
                v_board_id,
                (
                    SELECT parent.queue_task_id
                    FROM agent_task_workspace_run_step_dependencies dependency
                    JOIN agent_task_workspace_run_steps parent
                      ON parent.run_id = dependency.run_id
                     AND parent.id = dependency.depends_on_step_id
                    WHERE dependency.run_id = v_run_id AND dependency.step_id = child_record.id
                    ORDER BY parent.step_key LIMIT 1
                ),
                'QUEUED',
                child_record.assigned_agent,
                child_record.capability_profile,
                jsonb_build_object(
                    'schemaVersion', 'workspace-step-task-v1',
                    'workspaceId', v_workspace_id,
                    'runId', v_run_id,
                    'stepId', child_record.id,
                    'stepKey', child_record.step_key,
                    'capabilityId', child_record.capability_id,
                    'capabilityVersion', child_record.capability_version,
                    'capabilityType', child_record.capability_type,
                    'inputHash', child_record.input_hash,
                    'input', child_record.input_payload_json::JSONB
                )::TEXT,
                0,
                0,
                child_record.trace_id,
                database_now,
                database_now
            ) ON CONFLICT (id) DO NOTHING;
            GET DIAGNOSTICS inserted_rows = ROW_COUNT;
            IF inserted_rows = 1 THEN
                INSERT INTO agent_task_workspace_step_events(
                    event_id, run_id, step_id, event_type, run_status, step_status,
                    receipt_id, details_json, created_at
                ) VALUES (
                    gen_random_uuid(), v_run_id, child_record.id, 'STEP_QUEUED', NULL, 'QUEUED',
                    NULL, jsonb_build_object('queueTaskId', child_record.queue_task_id)::TEXT, database_now
                );
                v_opened_task_ids := v_opened_task_ids || jsonb_build_array(child_record.queue_task_id::TEXT);
            END IF;
        END LOOP;
    ELSE
        WITH RECURSIVE descendants(step_id) AS (
            SELECT dependency.step_id
            FROM agent_task_workspace_run_step_dependencies dependency
            WHERE dependency.run_id = v_run_id
              AND dependency.depends_on_step_id = v_step_id
            UNION
            SELECT dependency.step_id
            FROM descendants current
            JOIN agent_task_workspace_run_step_dependencies dependency
              ON dependency.run_id = v_run_id
             AND dependency.depends_on_step_id = current.step_id
        )
        INSERT INTO agent_task_workspace_step_events(
            event_id, run_id, step_id, event_type, run_status, step_status,
            receipt_id, details_json, created_at
        )
        SELECT gen_random_uuid(), v_run_id, descendant.step_id, 'STEP_SKIPPED', NULL, 'SKIPPED',
               NULL,
               jsonb_build_object('blockedByStepId', v_step_id, 'blockedByOutcome', v_outcome)::TEXT,
               database_now
        FROM descendants descendant
        WHERE NOT EXISTS (
            SELECT 1 FROM agent_task_workspace_step_events terminal
            WHERE terminal.step_id = descendant.step_id
              AND terminal.step_status IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT', 'SKIPPED')
        )
        ON CONFLICT DO NOTHING;
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM agent_task_workspace_run_steps pending_step
        WHERE pending_step.run_id = v_run_id
          AND NOT EXISTS (
              SELECT 1 FROM agent_task_workspace_step_events terminal
              WHERE terminal.step_id = pending_step.id
                AND terminal.step_status IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT', 'SKIPPED')
          )
    ) THEN
        SELECT CASE
            WHEN EXISTS (
                SELECT 1 FROM agent_task_workspace_step_events event
                WHERE event.run_id = v_run_id AND event.step_status = 'FAILED'
            ) THEN 'FAILED'
            WHEN EXISTS (
                SELECT 1 FROM agent_task_workspace_step_events event
                WHERE event.run_id = v_run_id AND event.step_status = 'TIMED_OUT'
            ) THEN 'TIMED_OUT'
            WHEN EXISTS (
                SELECT 1 FROM agent_task_workspace_step_events event
                WHERE event.run_id = v_run_id AND event.step_status = 'CANCELLED'
            ) THEN 'CANCELLED'
            WHEN EXISTS (
                SELECT 1 FROM agent_task_workspace_step_events event
                WHERE event.run_id = v_run_id AND event.step_status = 'SKIPPED'
            ) THEN 'SKIPPED'
            ELSE 'SUCCEEDED'
        END INTO v_run_status;

        INSERT INTO agent_task_workspace_step_events(
            event_id, run_id, step_id, event_type, run_status, step_status,
            receipt_id, details_json, created_at
        ) VALUES (
            gen_random_uuid(), v_run_id, NULL, 'RUN_' || v_run_status, v_run_status, NULL,
            NULL, jsonb_build_object('terminal', TRUE)::TEXT, database_now
        ) ON CONFLICT DO NOTHING;

        v_outbox_event_id := gen_random_uuid();
        v_outbox_payload := jsonb_build_object(
            'schemaVersion', 'workspace-completion-v1',
            'eventId', v_outbox_event_id,
            'runId', v_run_id,
            'workspaceId', v_workspace_id,
            'boardId', v_board_id,
            'status', v_run_status,
            'completedAt', database_now
        )::TEXT;
        INSERT INTO agent_task_workspace_completion_outbox(
            event_id, run_id, workspace_id, board_id, event_type,
            payload_hash, payload_json, available_at, created_at
        ) VALUES (
            v_outbox_event_id, v_run_id, v_workspace_id, v_board_id, 'WORKSPACE_RUN_COMPLETED',
            encode(digest(convert_to(v_outbox_payload, 'UTF8'), 'sha256'), 'hex'),
            v_outbox_payload, database_now, database_now
        ) ON CONFLICT (run_id) DO NOTHING;
        SELECT outbox.event_id INTO v_outbox_event_id
        FROM agent_task_workspace_completion_outbox outbox WHERE outbox.run_id = v_run_id;
    ELSE
        v_run_status := NULL;
        v_outbox_event_id := NULL;
    END IF;

    RETURN QUERY SELECT v_receipt_id, TRUE, v_outcome,
        v_opened_task_ids, v_run_status, v_outbox_event_id;
END;
$$;

