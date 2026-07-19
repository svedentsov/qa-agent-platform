CREATE TABLE IF NOT EXISTS agent_workspace_defect_journey_states
(
    journey_id                    UUID                     NOT NULL,
    sequence                      BIGINT                   NOT NULL,
    tenant_id                     VARCHAR(160)             NOT NULL,
    project_id                    VARCHAR(160)             NOT NULL,
    workspace_id                  UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    scope_hash                    CHAR(64)                 NOT NULL,
    stage                         VARCHAR(40)              NOT NULL,
    previous_snapshot_hash        CHAR(64)                 NOT NULL,
    original_run_receipt_hash     CHAR(64)                 NOT NULL,
    analysis_hash                 CHAR(64)                 NOT NULL,
    reproduction_receipt_hash     CHAR(64),
    defect_draft_hash             CHAR(64),
    defect_approval_hash          CHAR(64),
    defect_receipt_hash           CHAR(64),
    retest_receipt_hash           CHAR(64),
    idempotency_key               VARCHAR(160)             NOT NULL,
    command_hash                  CHAR(64)                 NOT NULL,
    snapshot_hash                 CHAR(64)                 NOT NULL UNIQUE,
    document_hash                 CHAR(64)                 NOT NULL,
    snapshot_json                 TEXT                     NOT NULL,
    created_at                    TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at                   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (journey_id, sequence),
    CONSTRAINT uq_workspace_defect_journey_idempotency UNIQUE (scope_hash, idempotency_key),
    CONSTRAINT chk_workspace_defect_journey_sequence CHECK (sequence > 0),
    CONSTRAINT chk_workspace_defect_journey_stage CHECK (stage IN (
        'ANALYZED', 'REPRODUCTION_FAILED', 'REPRODUCED',
        'DEFECT_APPROVED', 'DEFECT_REJECTED', 'DEFECT_CREATED',
        'RETEST_FAILED', 'RETEST_PASSED'
    )),
    CONSTRAINT chk_workspace_defect_journey_hashes CHECK (
        scope_hash ~ '^[0-9a-f]{64}$'
        AND previous_snapshot_hash ~ '^[0-9a-f]{64}$'
        AND original_run_receipt_hash ~ '^[0-9a-f]{64}$'
        AND analysis_hash ~ '^[0-9a-f]{64}$'
        AND (reproduction_receipt_hash IS NULL OR reproduction_receipt_hash ~ '^[0-9a-f]{64}$')
        AND (defect_draft_hash IS NULL OR defect_draft_hash ~ '^[0-9a-f]{64}$')
        AND (defect_approval_hash IS NULL OR defect_approval_hash ~ '^[0-9a-f]{64}$')
        AND (defect_receipt_hash IS NULL OR defect_receipt_hash ~ '^[0-9a-f]{64}$')
        AND (retest_receipt_hash IS NULL OR retest_receipt_hash ~ '^[0-9a-f]{64}$')
        AND command_hash ~ '^[0-9a-f]{64}$'
        AND snapshot_hash ~ '^[0-9a-f]{64}$'
        AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_workspace_defect_journey_artifact_shape CHECK (
        (stage = 'ANALYZED'
            AND reproduction_receipt_hash IS NULL AND defect_draft_hash IS NULL
            AND defect_approval_hash IS NULL AND defect_receipt_hash IS NULL
            AND retest_receipt_hash IS NULL)
        OR
        (stage IN ('REPRODUCTION_FAILED', 'REPRODUCED')
            AND reproduction_receipt_hash IS NOT NULL AND defect_draft_hash IS NULL
            AND defect_approval_hash IS NULL AND defect_receipt_hash IS NULL
            AND retest_receipt_hash IS NULL)
        OR
        (stage IN ('DEFECT_APPROVED', 'DEFECT_REJECTED')
            AND reproduction_receipt_hash IS NOT NULL AND defect_draft_hash IS NOT NULL
            AND defect_approval_hash IS NOT NULL AND defect_receipt_hash IS NULL
            AND retest_receipt_hash IS NULL)
        OR
        (stage = 'DEFECT_CREATED'
            AND reproduction_receipt_hash IS NOT NULL AND defect_draft_hash IS NOT NULL
            AND defect_approval_hash IS NOT NULL AND defect_receipt_hash IS NOT NULL
            AND retest_receipt_hash IS NULL)
        OR
        (stage IN ('RETEST_FAILED', 'RETEST_PASSED')
            AND reproduction_receipt_hash IS NOT NULL AND defect_draft_hash IS NOT NULL
            AND defect_approval_hash IS NOT NULL AND defect_receipt_hash IS NOT NULL
            AND retest_receipt_hash IS NOT NULL)
    ),
    CONSTRAINT chk_workspace_defect_journey_document_hash CHECK (
        document_hash = encode(digest(convert_to(snapshot_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_workspace_defect_journey_document_binding CHECK (
        snapshot_json::JSONB ->> 'journeyId' = journey_id::TEXT
        AND snapshot_json::JSONB ->> 'sequence' = sequence::TEXT
        AND snapshot_json::JSONB ->> 'stage' = stage
        AND snapshot_json::JSONB ->> 'previousSnapshotHash' = previous_snapshot_hash
        AND snapshot_json::JSONB ->> 'snapshotHash' = snapshot_hash
        AND snapshot_json::JSONB ->> 'lastIdempotencyKey' = idempotency_key
        AND snapshot_json::JSONB ->> 'lastCommandHash' = command_hash
        AND snapshot_json::JSONB #>> '{scope,tenantId}' = tenant_id
        AND snapshot_json::JSONB #>> '{scope,projectId}' = project_id
        AND snapshot_json::JSONB #>> '{scope,workspaceId}' = workspace_id::TEXT
        AND snapshot_json::JSONB #>> '{originalRun,receiptHash}' = original_run_receipt_hash
        AND snapshot_json::JSONB #>> '{analysis,analysisHash}' = analysis_hash
        AND (snapshot_json::JSONB #>> '{reproduction,receiptHash}')
            IS NOT DISTINCT FROM reproduction_receipt_hash::TEXT
        AND (snapshot_json::JSONB #>> '{defectDraft,draftHash}')
            IS NOT DISTINCT FROM defect_draft_hash::TEXT
        AND (snapshot_json::JSONB #>> '{approval,approvalHash}')
            IS NOT DISTINCT FROM defect_approval_hash::TEXT
        AND (snapshot_json::JSONB #>> '{defectReceipt,receiptHash}')
            IS NOT DISTINCT FROM defect_receipt_hash::TEXT
        AND (snapshot_json::JSONB #>> '{retestReceipt,receiptHash}')
            IS NOT DISTINCT FROM retest_receipt_hash::TEXT
    )
);

CREATE INDEX IF NOT EXISTS idx_workspace_defect_journey_scope_time
    ON agent_workspace_defect_journey_states(scope_hash, recorded_at DESC);
CREATE INDEX IF NOT EXISTS idx_workspace_defect_journey_workspace_stage
    ON agent_workspace_defect_journey_states(workspace_id, stage, recorded_at DESC);

CREATE OR REPLACE FUNCTION workspace_defect_journey_transition_allowed(
    p_from VARCHAR,
    p_to VARCHAR
)
RETURNS BOOLEAN
LANGUAGE SQL
IMMUTABLE
AS $$
    SELECT CASE p_from
        WHEN 'ANALYZED' THEN p_to IN ('REPRODUCTION_FAILED', 'REPRODUCED')
        WHEN 'REPRODUCTION_FAILED' THEN p_to IN ('REPRODUCTION_FAILED', 'REPRODUCED')
        WHEN 'REPRODUCED' THEN p_to IN ('DEFECT_APPROVED', 'DEFECT_REJECTED')
        WHEN 'DEFECT_APPROVED' THEN p_to = 'DEFECT_CREATED'
        WHEN 'DEFECT_CREATED' THEN p_to IN ('RETEST_FAILED', 'RETEST_PASSED')
        WHEN 'RETEST_FAILED' THEN p_to IN ('RETEST_FAILED', 'RETEST_PASSED')
        ELSE FALSE
    END
$$;

CREATE OR REPLACE FUNCTION append_workspace_defect_journey_state(
    p_journey_id UUID,
    p_sequence BIGINT,
    p_tenant_id VARCHAR,
    p_project_id VARCHAR,
    p_workspace_id UUID,
    p_scope_hash CHAR(64),
    p_stage VARCHAR,
    p_previous_hash CHAR(64),
    p_original_run_hash CHAR(64),
    p_analysis_hash CHAR(64),
    p_reproduction_hash CHAR(64),
    p_draft_hash CHAR(64),
    p_approval_hash CHAR(64),
    p_defect_hash CHAR(64),
    p_retest_hash CHAR(64),
    p_idempotency_key VARCHAR,
    p_command_hash CHAR(64),
    p_snapshot_hash CHAR(64),
    p_document_hash CHAR(64),
    p_document_json TEXT,
    p_created_at TIMESTAMP WITH TIME ZONE
)
RETURNS TABLE(stored_hash CHAR(64), stored_sequence BIGINT, created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    existing agent_workspace_defect_journey_states%ROWTYPE;
    current_state agent_workspace_defect_journey_states%ROWTYPE;
BEGIN
    IF p_journey_id IS NULL OR p_sequence IS NULL OR p_workspace_id IS NULL
       OR p_document_json IS NULL
       OR NULLIF(BTRIM(p_tenant_id), '') IS NULL
       OR NULLIF(BTRIM(p_project_id), '') IS NULL
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL
       OR encode(digest(convert_to(p_document_json, 'UTF8'), 'sha256'), 'hex') <> p_document_hash THEN
        RAISE EXCEPTION 'Defect journey command is incomplete or corrupt' USING ERRCODE = '22023';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(p_journey_id::TEXT, 366));

    SELECT item.* INTO existing
    FROM agent_workspace_defect_journey_states item
    WHERE item.scope_hash = p_scope_hash
      AND item.idempotency_key = BTRIM(p_idempotency_key)
    FOR SHARE;
    IF existing.journey_id IS NOT NULL THEN
        IF existing.journey_id <> p_journey_id
           OR existing.sequence <> p_sequence
           OR existing.command_hash <> p_command_hash
           OR existing.snapshot_hash <> p_snapshot_hash
           OR existing.document_hash <> p_document_hash THEN
            RAISE EXCEPTION 'Defect journey idempotency payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.snapshot_hash, existing.sequence, FALSE;
        RETURN;
    END IF;

    SELECT item.* INTO current_state
    FROM agent_workspace_defect_journey_states item
    WHERE item.journey_id = p_journey_id
    ORDER BY item.sequence DESC
    LIMIT 1
    FOR SHARE;

    IF current_state.journey_id IS NULL THEN
        IF p_sequence <> 1 OR p_stage <> 'ANALYZED'
           OR p_previous_hash <> repeat('0', 64) THEN
            RAISE EXCEPTION 'Defect journey must start from ANALYZED sequence 1'
                USING ERRCODE = '23514';
        END IF;
    ELSE
        IF p_sequence <> current_state.sequence + 1
           OR p_previous_hash <> current_state.snapshot_hash
           OR p_scope_hash <> current_state.scope_hash
           OR p_tenant_id <> current_state.tenant_id
           OR p_project_id <> current_state.project_id
           OR p_workspace_id <> current_state.workspace_id
           OR p_original_run_hash <> current_state.original_run_receipt_hash
           OR p_analysis_hash <> current_state.analysis_hash
           OR NOT workspace_defect_journey_transition_allowed(current_state.stage, p_stage) THEN
            RAISE EXCEPTION 'Defect journey transition, scope or predecessor is invalid'
                USING ERRCODE = '23514';
        END IF;
        IF current_state.stage NOT IN ('ANALYZED', 'REPRODUCTION_FAILED')
           AND p_reproduction_hash IS DISTINCT FROM current_state.reproduction_receipt_hash THEN
            RAISE EXCEPTION 'Verified reproduction cannot be replaced' USING ERRCODE = '23514';
        END IF;
        IF current_state.defect_draft_hash IS NOT NULL
           AND p_draft_hash IS DISTINCT FROM current_state.defect_draft_hash THEN
            RAISE EXCEPTION 'Approved defect draft cannot be replaced' USING ERRCODE = '23514';
        END IF;
        IF current_state.defect_approval_hash IS NOT NULL
           AND p_approval_hash IS DISTINCT FROM current_state.defect_approval_hash THEN
            RAISE EXCEPTION 'Defect approval cannot be replaced' USING ERRCODE = '23514';
        END IF;
        IF current_state.defect_receipt_hash IS NOT NULL
           AND p_defect_hash IS DISTINCT FROM current_state.defect_receipt_hash THEN
            RAISE EXCEPTION 'Defect receipt cannot be replaced' USING ERRCODE = '23514';
        END IF;
        IF current_state.stage <> 'RETEST_FAILED'
           AND current_state.retest_receipt_hash IS NOT NULL
           AND p_retest_hash IS DISTINCT FROM current_state.retest_receipt_hash THEN
            RAISE EXCEPTION 'Successful retest receipt cannot be replaced' USING ERRCODE = '23514';
        END IF;
    END IF;

    INSERT INTO agent_workspace_defect_journey_states(
        journey_id, sequence, tenant_id, project_id, workspace_id, scope_hash,
        stage, previous_snapshot_hash, original_run_receipt_hash, analysis_hash,
        reproduction_receipt_hash, defect_draft_hash, defect_approval_hash,
        defect_receipt_hash, retest_receipt_hash, idempotency_key, command_hash,
        snapshot_hash, document_hash, snapshot_json, created_at
    ) VALUES (
        p_journey_id, p_sequence, BTRIM(p_tenant_id), BTRIM(p_project_id), p_workspace_id, p_scope_hash,
        p_stage, p_previous_hash, p_original_run_hash, p_analysis_hash,
        p_reproduction_hash, p_draft_hash, p_approval_hash,
        p_defect_hash, p_retest_hash, BTRIM(p_idempotency_key), p_command_hash,
        p_snapshot_hash, p_document_hash, p_document_json, p_created_at
    );
    RETURN QUERY SELECT p_snapshot_hash, p_sequence, TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION reject_workspace_defect_journey_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION '% is append-only', TG_TABLE_NAME USING ERRCODE = '23514';
END;
$$;

DROP TRIGGER IF EXISTS trg_workspace_defect_journey_update
    ON agent_workspace_defect_journey_states;
CREATE TRIGGER trg_workspace_defect_journey_update
    BEFORE UPDATE ON agent_workspace_defect_journey_states
    FOR EACH ROW EXECUTE FUNCTION reject_workspace_defect_journey_mutation();

DROP TRIGGER IF EXISTS trg_workspace_defect_journey_delete
    ON agent_workspace_defect_journey_states;
CREATE TRIGGER trg_workspace_defect_journey_delete
    BEFORE DELETE ON agent_workspace_defect_journey_states
    FOR EACH ROW EXECUTE FUNCTION reject_workspace_defect_journey_mutation();

COMMENT ON TABLE agent_workspace_defect_journey_states IS
    'Неизменяемые снимки J3: официальный прогон, кластеры, причина, воспроизведение, одобрение, дефект и отдельный ретест.';
