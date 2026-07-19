CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE IF NOT EXISTS agent_workspace_security_journey_states
(
    journey_id                   UUID                     NOT NULL,
    sequence                     BIGINT                   NOT NULL,
    tenant_id                    VARCHAR(160)             NOT NULL,
    project_id                   VARCHAR(160)             NOT NULL,
    workspace_id                 UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    scope_hash                   CHAR(64)                 NOT NULL,
    stage                        VARCHAR(48)              NOT NULL,
    previous_snapshot_hash       CHAR(64)                 NOT NULL,
    source_bundle_hash           CHAR(64)                 NOT NULL,
    rule_model_hash              CHAR(64)                 NOT NULL,
    plan_status                  VARCHAR(32)              NOT NULL,
    plan_hash                    CHAR(64)                 NOT NULL,
    generated_test_bundle_hash   CHAR(64),
    environment_class            VARCHAR(32)              NOT NULL,
    environment_hash             CHAR(64)                 NOT NULL,
    dangerous_scenario_count     INTEGER                  NOT NULL,
    dangerous_approval_hash      CHAR(64),
    execution_receipt_hash       CHAR(64),
    assessment_hash              CHAR(64),
    assessment_status            VARCHAR(32),
    idempotency_key              VARCHAR(160)             NOT NULL,
    command_hash                 CHAR(64)                 NOT NULL,
    snapshot_hash                CHAR(64)                 NOT NULL UNIQUE,
    document_hash                CHAR(64)                 NOT NULL,
    snapshot_json                TEXT                     NOT NULL,
    created_at                   TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at                  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (journey_id, sequence),
    CONSTRAINT uq_workspace_security_journey_idempotency UNIQUE (scope_hash, idempotency_key),
    CONSTRAINT chk_workspace_security_journey_sequence CHECK (sequence > 0),
    CONSTRAINT chk_workspace_security_journey_stage CHECK (stage IN (
        'PLANNED', 'DANGEROUS_ACTIONS_APPROVED',
        'DANGEROUS_ACTIONS_REJECTED', 'EXECUTED'
    )),
    CONSTRAINT chk_workspace_security_plan_status
        CHECK (plan_status IN ('READY', 'NOT_EVALUATED')),
    CONSTRAINT chk_workspace_security_environment
        CHECK (environment_class IN ('SANDBOX', 'NON_PRODUCTION', 'PRODUCTION')),
    CONSTRAINT chk_workspace_security_assessment
        CHECK (assessment_status IS NULL OR assessment_status IN ('PASSED', 'FAILED', 'NOT_EVALUATED')),
    CONSTRAINT chk_workspace_security_danger_count CHECK (dangerous_scenario_count >= 0),
    CONSTRAINT chk_workspace_security_hashes CHECK (
        scope_hash ~ '^[0-9a-f]{64}$'
        AND previous_snapshot_hash ~ '^[0-9a-f]{64}$'
        AND source_bundle_hash ~ '^[0-9a-f]{64}$'
        AND rule_model_hash ~ '^[0-9a-f]{64}$'
        AND plan_hash ~ '^[0-9a-f]{64}$'
        AND (generated_test_bundle_hash IS NULL OR generated_test_bundle_hash ~ '^[0-9a-f]{64}$')
        AND environment_hash ~ '^[0-9a-f]{64}$'
        AND (dangerous_approval_hash IS NULL OR dangerous_approval_hash ~ '^[0-9a-f]{64}$')
        AND (execution_receipt_hash IS NULL OR execution_receipt_hash ~ '^[0-9a-f]{64}$')
        AND (assessment_hash IS NULL OR assessment_hash ~ '^[0-9a-f]{64}$')
        AND command_hash ~ '^[0-9a-f]{64}$'
        AND snapshot_hash ~ '^[0-9a-f]{64}$'
        AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_workspace_security_generated_shape CHECK (
        (plan_status = 'READY' AND generated_test_bundle_hash IS NOT NULL)
        OR (plan_status = 'NOT_EVALUATED' AND generated_test_bundle_hash IS NULL)
    ),
    CONSTRAINT chk_workspace_security_stage_shape CHECK (
        (stage = 'PLANNED'
            AND dangerous_approval_hash IS NULL
            AND execution_receipt_hash IS NULL
            AND assessment_hash IS NULL AND assessment_status IS NULL)
        OR
        (stage IN ('DANGEROUS_ACTIONS_APPROVED', 'DANGEROUS_ACTIONS_REJECTED')
            AND dangerous_scenario_count > 0
            AND dangerous_approval_hash IS NOT NULL
            AND execution_receipt_hash IS NULL
            AND assessment_hash IS NULL AND assessment_status IS NULL)
        OR
        (stage = 'EXECUTED'
            AND plan_status = 'READY'
            AND execution_receipt_hash IS NOT NULL
            AND assessment_hash IS NOT NULL AND assessment_status IS NOT NULL
            AND (dangerous_scenario_count = 0 OR dangerous_approval_hash IS NOT NULL))
    ),
    CONSTRAINT chk_workspace_security_dangerous_sandbox CHECK (
        dangerous_scenario_count = 0 OR environment_class = 'SANDBOX'
    ),
    CONSTRAINT chk_workspace_security_document_hash CHECK (
        document_hash = encode(digest(convert_to(snapshot_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_workspace_security_document_binding CHECK (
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
        AND snapshot_json::JSONB #>> '{sources,bundleHash}' = source_bundle_hash
        AND snapshot_json::JSONB #>> '{ruleModel,modelHash}' = rule_model_hash
        AND snapshot_json::JSONB #>> '{plan,status}' = plan_status
        AND snapshot_json::JSONB #>> '{plan,planHash}' = plan_hash
        AND (snapshot_json::JSONB #>> '{generatedTests,bundleHash}')
            IS NOT DISTINCT FROM generated_test_bundle_hash::TEXT
        AND snapshot_json::JSONB #>> '{environment,environmentClass}' = environment_class
        AND snapshot_json::JSONB #>> '{environment,environmentHash}' = environment_hash
        AND JSONB_ARRAY_LENGTH(snapshot_json::JSONB #> '{plan,dangerousScenarioIds}')
            = dangerous_scenario_count
        AND (snapshot_json::JSONB #>> '{approval,approvalHash}')
            IS NOT DISTINCT FROM dangerous_approval_hash::TEXT
        AND (snapshot_json::JSONB #>> '{executionReceipt,receiptHash}')
            IS NOT DISTINCT FROM execution_receipt_hash::TEXT
        AND (snapshot_json::JSONB #>> '{assessment,assessmentHash}')
            IS NOT DISTINCT FROM assessment_hash::TEXT
        AND (snapshot_json::JSONB #>> '{assessment,status}')
            IS NOT DISTINCT FROM assessment_status
    )
);

CREATE INDEX IF NOT EXISTS idx_workspace_security_journey_scope_time
    ON agent_workspace_security_journey_states(scope_hash, recorded_at DESC);
CREATE INDEX IF NOT EXISTS idx_workspace_security_journey_workspace_stage
    ON agent_workspace_security_journey_states(workspace_id, stage, recorded_at DESC);

CREATE OR REPLACE FUNCTION workspace_security_journey_transition_allowed(
    p_from VARCHAR,
    p_to VARCHAR,
    p_dangerous_count INTEGER
)
RETURNS BOOLEAN
LANGUAGE SQL
IMMUTABLE
AS $$
    SELECT CASE p_from
        WHEN 'PLANNED' THEN
            (p_dangerous_count > 0
                AND p_to IN ('DANGEROUS_ACTIONS_APPROVED', 'DANGEROUS_ACTIONS_REJECTED'))
            OR (p_dangerous_count = 0 AND p_to = 'EXECUTED')
        WHEN 'DANGEROUS_ACTIONS_APPROVED' THEN p_to = 'EXECUTED'
        ELSE FALSE
    END
$$;

CREATE OR REPLACE FUNCTION append_workspace_security_journey_state(
    p_journey_id UUID,
    p_sequence BIGINT,
    p_tenant_id VARCHAR,
    p_project_id VARCHAR,
    p_workspace_id UUID,
    p_scope_hash CHAR(64),
    p_stage VARCHAR,
    p_previous_hash CHAR(64),
    p_source_hash CHAR(64),
    p_model_hash CHAR(64),
    p_plan_status VARCHAR,
    p_plan_hash CHAR(64),
    p_generated_hash CHAR(64),
    p_environment_class VARCHAR,
    p_environment_hash CHAR(64),
    p_dangerous_count INTEGER,
    p_approval_hash CHAR(64),
    p_execution_hash CHAR(64),
    p_assessment_hash CHAR(64),
    p_assessment_status VARCHAR,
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
    existing agent_workspace_security_journey_states%ROWTYPE;
    current_state agent_workspace_security_journey_states%ROWTYPE;
BEGIN
    IF p_journey_id IS NULL OR p_sequence IS NULL OR p_workspace_id IS NULL
       OR p_document_json IS NULL
       OR NULLIF(BTRIM(p_tenant_id), '') IS NULL
       OR NULLIF(BTRIM(p_project_id), '') IS NULL
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL
       OR encode(digest(convert_to(p_document_json, 'UTF8'), 'sha256'), 'hex') <> p_document_hash THEN
        RAISE EXCEPTION 'Security journey command is incomplete or corrupt' USING ERRCODE = '22023';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(p_journey_id::TEXT, 368));

    SELECT item.* INTO existing
    FROM agent_workspace_security_journey_states item
    WHERE item.scope_hash = p_scope_hash
      AND item.idempotency_key = BTRIM(p_idempotency_key)
    FOR SHARE;
    IF existing.journey_id IS NOT NULL THEN
        IF existing.journey_id <> p_journey_id
           OR existing.sequence <> p_sequence
           OR existing.command_hash <> p_command_hash
           OR existing.snapshot_hash <> p_snapshot_hash
           OR existing.document_hash <> p_document_hash THEN
            RAISE EXCEPTION 'Security journey idempotency payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.snapshot_hash, existing.sequence, FALSE;
        RETURN;
    END IF;

    SELECT item.* INTO current_state
    FROM agent_workspace_security_journey_states item
    WHERE item.journey_id = p_journey_id
    ORDER BY item.sequence DESC
    LIMIT 1
    FOR SHARE;

    IF current_state.journey_id IS NULL THEN
        IF p_sequence <> 1 OR p_stage <> 'PLANNED'
           OR p_previous_hash <> repeat('0', 64) THEN
            RAISE EXCEPTION 'Security journey must start from PLANNED sequence 1'
                USING ERRCODE = '23514';
        END IF;
    ELSE
        IF p_sequence <> current_state.sequence + 1
           OR p_previous_hash <> current_state.snapshot_hash
           OR p_scope_hash <> current_state.scope_hash
           OR p_tenant_id <> current_state.tenant_id
           OR p_project_id <> current_state.project_id
           OR p_workspace_id <> current_state.workspace_id
           OR p_source_hash <> current_state.source_bundle_hash
           OR p_model_hash <> current_state.rule_model_hash
           OR p_plan_status <> current_state.plan_status
           OR p_plan_hash <> current_state.plan_hash
           OR p_generated_hash IS DISTINCT FROM current_state.generated_test_bundle_hash
           OR p_environment_class <> current_state.environment_class
           OR p_environment_hash <> current_state.environment_hash
           OR p_dangerous_count <> current_state.dangerous_scenario_count
           OR NOT workspace_security_journey_transition_allowed(
                current_state.stage, p_stage, current_state.dangerous_scenario_count) THEN
            RAISE EXCEPTION 'Security journey transition, scope or predecessor is invalid'
                USING ERRCODE = '23514';
        END IF;
        IF current_state.dangerous_approval_hash IS NOT NULL
           AND p_approval_hash IS DISTINCT FROM current_state.dangerous_approval_hash THEN
            RAISE EXCEPTION 'Dangerous action approval cannot be replaced' USING ERRCODE = '23514';
        END IF;
    END IF;

    INSERT INTO agent_workspace_security_journey_states(
        journey_id, sequence, tenant_id, project_id, workspace_id, scope_hash,
        stage, previous_snapshot_hash, source_bundle_hash, rule_model_hash,
        plan_status, plan_hash, generated_test_bundle_hash,
        environment_class, environment_hash, dangerous_scenario_count,
        dangerous_approval_hash, execution_receipt_hash, assessment_hash, assessment_status,
        idempotency_key, command_hash, snapshot_hash, document_hash, snapshot_json, created_at
    ) VALUES (
        p_journey_id, p_sequence, BTRIM(p_tenant_id), BTRIM(p_project_id), p_workspace_id, p_scope_hash,
        p_stage, p_previous_hash, p_source_hash, p_model_hash,
        p_plan_status, p_plan_hash, p_generated_hash,
        p_environment_class, p_environment_hash, p_dangerous_count,
        p_approval_hash, p_execution_hash, p_assessment_hash, p_assessment_status,
        BTRIM(p_idempotency_key), p_command_hash, p_snapshot_hash,
        p_document_hash, p_document_json, p_created_at
    );
    RETURN QUERY SELECT p_snapshot_hash, p_sequence, TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION reject_workspace_security_journey_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION '% is append-only', TG_TABLE_NAME USING ERRCODE = '23514';
END;
$$;

DROP TRIGGER IF EXISTS trg_workspace_security_journey_update
    ON agent_workspace_security_journey_states;
CREATE TRIGGER trg_workspace_security_journey_update
    BEFORE UPDATE ON agent_workspace_security_journey_states
    FOR EACH ROW EXECUTE FUNCTION reject_workspace_security_journey_mutation();

DROP TRIGGER IF EXISTS trg_workspace_security_journey_delete
    ON agent_workspace_security_journey_states;
CREATE TRIGGER trg_workspace_security_journey_delete
    BEFORE DELETE ON agent_workspace_security_journey_states
    FOR EACH ROW EXECUTE FUNCTION reject_workspace_security_journey_mutation();

COMMENT ON TABLE agent_workspace_security_journey_states IS
    'Неизменяемые снимки J5: проверенные OpenAPI/код, RBAC/ACL, сценарии, подтверждение, SAST и контрактные результаты.';
