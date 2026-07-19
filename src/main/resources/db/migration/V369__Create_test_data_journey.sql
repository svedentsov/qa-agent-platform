CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE IF NOT EXISTS agent_test_data_lifecycle_documents
(
    sequence_no              BIGSERIAL PRIMARY KEY,
    document_id              UUID                     NOT NULL UNIQUE,
    workspace_id             UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    task_board_id            UUID                     NOT NULL
        REFERENCES agent_runtime_task_boards(id) ON DELETE RESTRICT,
    task_id                  UUID                     NOT NULL
        REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    tenant_id                VARCHAR(120)             NOT NULL,
    project_id               UUID                     NOT NULL,
    session_id               UUID                     NOT NULL,
    plan_id                  UUID                     NOT NULL,
    parent_document_id       UUID
        REFERENCES agent_test_data_lifecycle_documents(document_id) ON DELETE RESTRICT,
    document_kind            VARCHAR(24)              NOT NULL,
    lifecycle_state          VARCHAR(32)              NOT NULL,
    strategy                 VARCHAR(24)              NOT NULL,
    source_class             VARCHAR(40)              NOT NULL,
    sensitivity              VARCHAR(40)              NOT NULL,
    approval_required        BOOLEAN                  NOT NULL,
    lifecycle_hash           CHAR(64)                 NOT NULL UNIQUE,
    previous_hash            CHAR(64)                 NOT NULL,
    evidence_receipt_hash    CHAR(64)                 NOT NULL,
    approval_receipt_hash    CHAR(64),
    retention_expires_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    privacy_status           VARCHAR(24)              NOT NULL,
    constraints_status       VARCHAR(24)              NOT NULL,
    quality_status           VARCHAR(24)              NOT NULL,
    cleanup_status           VARCHAR(24)              NOT NULL,
    idempotency_key          VARCHAR(200)             NOT NULL,
    document_hash            CHAR(64)                 NOT NULL UNIQUE,
    document_json            TEXT                     NOT NULL,
    created_at               TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_agent_test_data_document_replay
        UNIQUE (workspace_id, document_kind, idempotency_key),
    CONSTRAINT chk_agent_test_data_document_kind CHECK (
        document_kind IN ('PLAN', 'PROVISION', 'ISSUANCE', 'CLEANUP', 'DECISION')
    ),
    CONSTRAINT chk_agent_test_data_lifecycle_state CHECK (
        lifecycle_state IN (
            'PLANNED', 'APPROVAL_REQUIRED', 'AVAILABLE', 'ISSUED', 'CLEANED',
            'SUCCEEDED', 'BLOCKED', 'UNKNOWN'
        )
    ),
    CONSTRAINT chk_agent_test_data_strategy CHECK (
        strategy IN ('SYNTHETIC', 'MASKED', 'SUBSET')
    ),
    CONSTRAINT chk_agent_test_data_source_class CHECK (
        source_class IN ('NONE', 'GENERATED', 'NON_PRODUCTION_REAL', 'PRODUCTION_REAL', 'UNKNOWN')
    ),
    CONSTRAINT chk_agent_test_data_sensitivity CHECK (
        sensitivity IN (
            'PUBLIC', 'INTERNAL', 'CONFIDENTIAL', 'PERSONAL', 'SPECIAL_CATEGORY', 'SECRET', 'UNKNOWN'
        )
    ),
    CONSTRAINT chk_agent_test_data_check_statuses CHECK (
        privacy_status IN ('PASSED', 'FAILED', 'UNKNOWN', 'NOT_EVALUATED')
        AND constraints_status IN ('PASSED', 'FAILED', 'UNKNOWN', 'NOT_EVALUATED')
        AND quality_status IN ('PASSED', 'FAILED', 'UNKNOWN', 'NOT_EVALUATED')
        AND cleanup_status IN ('DELETED', 'PARTIAL', 'NOT_FOUND', 'FAILED', 'UNKNOWN', 'NOT_APPLICABLE')
    ),
    CONSTRAINT chk_agent_test_data_hashes CHECK (
        lifecycle_hash ~ '^[0-9a-f]{64}$'
        AND previous_hash ~ '^[0-9a-f]{64}$'
        AND evidence_receipt_hash ~ '^[0-9a-f]{64}$'
        AND (approval_receipt_hash IS NULL OR approval_receipt_hash ~ '^[0-9a-f]{64}$')
        AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_test_data_text CHECK (
        NULLIF(BTRIM(tenant_id), '') IS NOT NULL
        AND NULLIF(BTRIM(idempotency_key), '') IS NOT NULL
    ),
    CONSTRAINT chk_agent_test_data_document_hash CHECK (
        document_hash = encode(digest(convert_to(document_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_agent_test_data_document_binding CHECK (
        jsonb_typeof(document_json::JSONB) = 'object'
        AND document_json::JSONB #>> '{envelope,documentId}' = document_id::TEXT
        AND document_json::JSONB #>> '{envelope,planId}' = plan_id::TEXT
        AND COALESCE(document_json::JSONB #>> '{envelope,parentDocumentId}', '')
            = COALESCE(parent_document_id::TEXT, '')
        AND document_json::JSONB #>> '{envelope,scope,workspaceId}' = workspace_id::TEXT
        AND document_json::JSONB #>> '{envelope,scope,taskBoardId}' = task_board_id::TEXT
        AND document_json::JSONB #>> '{envelope,scope,taskId}' = task_id::TEXT
        AND document_json::JSONB #>> '{envelope,scope,tenantId}' = tenant_id
        AND document_json::JSONB #>> '{envelope,scope,projectId}' = project_id::TEXT
        AND document_json::JSONB #>> '{envelope,scope,sessionId}' = session_id::TEXT
        AND document_json::JSONB #>> '{envelope,kind}' = document_kind
        AND document_json::JSONB #>> '{envelope,state}' = lifecycle_state
        AND document_json::JSONB #>> '{envelope,strategy}' = strategy
        AND document_json::JSONB #>> '{envelope,sourceClass}' = source_class
        AND document_json::JSONB #>> '{envelope,sensitivity}' = sensitivity
        AND document_json::JSONB #>> '{envelope,approvalRequired}' = approval_required::TEXT
        AND document_json::JSONB #>> '{envelope,lifecycleHash}' = lifecycle_hash
        AND document_json::JSONB #>> '{envelope,previousHash}' = previous_hash
        AND document_json::JSONB #>> '{envelope,evidenceReceiptHash}' = evidence_receipt_hash
        AND COALESCE(document_json::JSONB #>> '{envelope,approvalReceiptHash}', '')
            = COALESCE(approval_receipt_hash, '')
        AND (document_json::JSONB #>> '{envelope,retentionExpiresAt}')::TIMESTAMP WITH TIME ZONE
            = retention_expires_at
        AND document_json::JSONB #>> '{envelope,privacyStatus}' = privacy_status
        AND document_json::JSONB #>> '{envelope,constraintsStatus}' = constraints_status
        AND document_json::JSONB #>> '{envelope,qualityStatus}' = quality_status
        AND document_json::JSONB #>> '{envelope,cleanupStatus}' = cleanup_status
        AND document_json::JSONB #>> '{envelope,idempotencyKey}' = idempotency_key
        AND (document_json::JSONB #>> '{envelope,createdAt}')::TIMESTAMP WITH TIME ZONE = created_at
    ),
    CONSTRAINT chk_agent_test_data_kind_state CHECK (
        (document_kind = 'PLAN'
            AND document_id = plan_id
            AND parent_document_id IS NULL
            AND previous_hash = repeat('0', 64)
            AND lifecycle_state IN ('PLANNED', 'APPROVAL_REQUIRED')
            AND approval_required = (lifecycle_state = 'APPROVAL_REQUIRED')
            AND approval_receipt_hash IS NULL
            AND privacy_status = 'NOT_EVALUATED'
            AND constraints_status = 'NOT_EVALUATED'
            AND quality_status = 'NOT_EVALUATED'
            AND cleanup_status = 'NOT_APPLICABLE'
            AND retention_expires_at > created_at)
        OR (document_kind = 'PROVISION'
            AND parent_document_id IS NOT NULL
            AND lifecycle_state = 'AVAILABLE'
            AND (NOT approval_required OR approval_receipt_hash IS NOT NULL)
            AND privacy_status = 'PASSED'
            AND constraints_status = 'PASSED'
            AND quality_status = 'PASSED'
            AND cleanup_status = 'NOT_APPLICABLE'
            AND retention_expires_at > created_at)
        OR (document_kind = 'ISSUANCE'
            AND parent_document_id IS NOT NULL
            AND lifecycle_state = 'ISSUED'
            AND (NOT approval_required OR approval_receipt_hash IS NOT NULL)
            AND privacy_status = 'PASSED'
            AND constraints_status = 'PASSED'
            AND quality_status = 'PASSED'
            AND cleanup_status = 'NOT_APPLICABLE'
            AND retention_expires_at > created_at)
        OR (document_kind = 'CLEANUP'
            AND parent_document_id IS NOT NULL
            AND lifecycle_state = 'CLEANED'
            AND approval_required = TRUE
            AND approval_receipt_hash IS NOT NULL
            AND privacy_status = 'PASSED'
            AND constraints_status = 'PASSED'
            AND quality_status = 'PASSED'
            AND cleanup_status = 'DELETED')
        OR (document_kind = 'DECISION'
            AND parent_document_id IS NOT NULL
            AND lifecycle_state IN ('SUCCEEDED', 'BLOCKED', 'UNKNOWN')
            AND (lifecycle_state <> 'SUCCEEDED' OR (
                privacy_status = 'PASSED'
                AND constraints_status = 'PASSED'
                AND quality_status = 'PASSED'
                AND cleanup_status = 'DELETED'
                AND approval_receipt_hash IS NOT NULL
            )))
    )
);

CREATE INDEX IF NOT EXISTS idx_agent_test_data_documents_plan_time
    ON agent_test_data_lifecycle_documents(plan_id, sequence_no DESC);

CREATE INDEX IF NOT EXISTS idx_agent_test_data_documents_retention
    ON agent_test_data_lifecycle_documents(retention_expires_at, sequence_no)
    WHERE document_kind IN ('PROVISION', 'ISSUANCE');

CREATE OR REPLACE FUNCTION reject_agent_test_data_document_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'agent_test_data_lifecycle_documents is append-only'
        USING ERRCODE = '23514';
END;
$$;

DROP TRIGGER IF EXISTS trg_agent_test_data_documents_append_only
    ON agent_test_data_lifecycle_documents;
CREATE TRIGGER trg_agent_test_data_documents_append_only
    BEFORE UPDATE OR DELETE ON agent_test_data_lifecycle_documents
    FOR EACH ROW EXECUTE FUNCTION reject_agent_test_data_document_mutation();

CREATE OR REPLACE FUNCTION validate_agent_test_data_document_insert()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    workspace_record agent_task_workspaces%ROWTYPE;
    board_record agent_runtime_task_boards%ROWTYPE;
    task_record agent_runtime_tasks%ROWTYPE;
    parent_record agent_test_data_lifecycle_documents%ROWTYPE;
BEGIN
    SELECT workspace.* INTO workspace_record
    FROM agent_task_workspaces workspace
    WHERE workspace.id = NEW.workspace_id;
    SELECT board.* INTO board_record
    FROM agent_runtime_task_boards board
    WHERE board.id = NEW.task_board_id;
    SELECT task.* INTO task_record
    FROM agent_runtime_tasks task
    WHERE task.id = NEW.task_id;
    IF workspace_record.id IS NULL OR board_record.id IS NULL OR task_record.id IS NULL
       OR workspace_record.task_board_id IS DISTINCT FROM NEW.task_board_id
       OR workspace_record.task_id IS DISTINCT FROM NEW.task_id
       OR task_record.board_id IS DISTINCT FROM NEW.task_board_id
       OR board_record.workspace_id IS DISTINCT FROM NEW.workspace_id::TEXT
       OR board_record.tenant_id IS DISTINCT FROM NEW.tenant_id
       OR board_record.project_id IS DISTINCT FROM NEW.project_id
       OR board_record.session_id IS DISTINCT FROM NEW.session_id THEN
        RAISE EXCEPTION 'Test data insert scope is absent or different' USING ERRCODE = '42501';
    END IF;

    IF NEW.document_kind = 'PLAN' THEN
        IF NEW.document_id <> NEW.plan_id OR NEW.parent_document_id IS NOT NULL
           OR NEW.previous_hash <> repeat('0', 64) THEN
            RAISE EXCEPTION 'Direct test data plan root is invalid' USING ERRCODE = '23514';
        END IF;
        RETURN NEW;
    END IF;

    SELECT item.* INTO parent_record
    FROM agent_test_data_lifecycle_documents item
    WHERE item.document_id = NEW.parent_document_id;
    IF parent_record.document_id IS NULL
       OR parent_record.workspace_id <> NEW.workspace_id
       OR parent_record.task_board_id <> NEW.task_board_id
       OR parent_record.task_id <> NEW.task_id
       OR parent_record.tenant_id <> NEW.tenant_id
       OR parent_record.project_id <> NEW.project_id
       OR parent_record.session_id <> NEW.session_id
       OR parent_record.plan_id <> NEW.plan_id
       OR parent_record.lifecycle_hash <> NEW.previous_hash
       OR parent_record.strategy <> NEW.strategy
       OR parent_record.source_class <> NEW.source_class
       OR parent_record.sensitivity <> NEW.sensitivity
       OR parent_record.retention_expires_at <> NEW.retention_expires_at THEN
        RAISE EXCEPTION 'Direct test data insert differs from its immutable parent'
            USING ERRCODE = '23514';
    END IF;
    IF (NEW.document_kind = 'PROVISION' AND parent_record.document_kind <> 'PLAN')
       OR (NEW.document_kind = 'ISSUANCE' AND parent_record.document_kind <> 'PROVISION')
       OR (NEW.document_kind = 'CLEANUP' AND parent_record.document_kind <> 'ISSUANCE')
       OR (NEW.document_kind = 'DECISION' AND parent_record.document_kind NOT IN (
            'PLAN', 'PROVISION', 'ISSUANCE', 'CLEANUP')) THEN
        RAISE EXCEPTION 'Direct test data lifecycle order is invalid' USING ERRCODE = '23514';
    END IF;
    IF NEW.document_kind IN ('PROVISION', 'ISSUANCE')
       AND NEW.approval_required <> parent_record.approval_required THEN
        RAISE EXCEPTION 'Direct test data insert changed the approval requirement'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.document_kind = 'DECISION' AND NEW.lifecycle_state = 'SUCCEEDED'
       AND (parent_record.document_kind <> 'CLEANUP'
            OR parent_record.cleanup_status <> 'DELETED'
            OR parent_record.approval_receipt_hash IS NULL) THEN
        RAISE EXCEPTION 'Direct successful test data decision requires verified cleanup parent'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_validate_agent_test_data_document_insert
    ON agent_test_data_lifecycle_documents;
CREATE TRIGGER trg_validate_agent_test_data_document_insert
    BEFORE INSERT ON agent_test_data_lifecycle_documents
    FOR EACH ROW EXECUTE FUNCTION validate_agent_test_data_document_insert();

CREATE OR REPLACE FUNCTION append_agent_test_data_document(
    p_document_id UUID,
    p_workspace_id UUID,
    p_task_board_id UUID,
    p_task_id UUID,
    p_tenant_id VARCHAR,
    p_project_id UUID,
    p_session_id UUID,
    p_plan_id UUID,
    p_parent_document_id UUID,
    p_document_kind VARCHAR,
    p_lifecycle_state VARCHAR,
    p_strategy VARCHAR,
    p_source_class VARCHAR,
    p_sensitivity VARCHAR,
    p_approval_required BOOLEAN,
    p_lifecycle_hash CHAR(64),
    p_previous_hash CHAR(64),
    p_evidence_receipt_hash CHAR(64),
    p_approval_receipt_hash CHAR(64),
    p_retention_expires_at TIMESTAMP WITH TIME ZONE,
    p_privacy_status VARCHAR,
    p_constraints_status VARCHAR,
    p_quality_status VARCHAR,
    p_cleanup_status VARCHAR,
    p_idempotency_key VARCHAR,
    p_document_hash CHAR(64),
    p_document_json TEXT,
    p_created_at TIMESTAMP WITH TIME ZONE
)
RETURNS TABLE(stored_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    existing agent_test_data_lifecycle_documents%ROWTYPE;
    parent agent_test_data_lifecycle_documents%ROWTYPE;
    workspace_record agent_task_workspaces%ROWTYPE;
    board_record agent_runtime_task_boards%ROWTYPE;
    task_record agent_runtime_tasks%ROWTYPE;
    parsed JSONB;
BEGIN
    IF p_document_id IS NULL OR p_workspace_id IS NULL OR p_task_board_id IS NULL OR p_task_id IS NULL
       OR p_project_id IS NULL OR p_session_id IS NULL OR p_plan_id IS NULL
       OR p_approval_required IS NULL OR p_retention_expires_at IS NULL OR p_created_at IS NULL
       OR NULLIF(BTRIM(p_tenant_id), '') IS NULL OR LENGTH(BTRIM(p_tenant_id)) > 120
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL OR LENGTH(BTRIM(p_idempotency_key)) > 200
       OR p_document_json IS NULL OR octet_length(convert_to(p_document_json, 'UTF8')) > 4194304
       OR p_lifecycle_hash !~ '^[0-9a-f]{64}$'
       OR p_previous_hash !~ '^[0-9a-f]{64}$'
       OR p_evidence_receipt_hash !~ '^[0-9a-f]{64}$'
       OR (p_approval_receipt_hash IS NOT NULL AND p_approval_receipt_hash !~ '^[0-9a-f]{64}$')
       OR p_document_hash !~ '^[0-9a-f]{64}$'
       OR encode(digest(convert_to(p_document_json, 'UTF8'), 'sha256'), 'hex') <> p_document_hash THEN
        RAISE EXCEPTION 'Test data document command is incomplete or corrupt' USING ERRCODE = '22023';
    END IF;

    BEGIN
        parsed := p_document_json::JSONB;
    EXCEPTION WHEN OTHERS THEN
        RAISE EXCEPTION 'Test data document is not valid JSON' USING ERRCODE = '22023';
    END;
    IF jsonb_typeof(parsed) IS DISTINCT FROM 'object'
       OR parsed #>> '{envelope,documentId}' IS DISTINCT FROM p_document_id::TEXT
       OR parsed #>> '{envelope,planId}' IS DISTINCT FROM p_plan_id::TEXT
       OR COALESCE(parsed #>> '{envelope,parentDocumentId}', '')
            IS DISTINCT FROM COALESCE(p_parent_document_id::TEXT, '')
       OR parsed #>> '{envelope,scope,workspaceId}' IS DISTINCT FROM p_workspace_id::TEXT
       OR parsed #>> '{envelope,scope,taskBoardId}' IS DISTINCT FROM p_task_board_id::TEXT
       OR parsed #>> '{envelope,scope,taskId}' IS DISTINCT FROM p_task_id::TEXT
       OR parsed #>> '{envelope,scope,tenantId}' IS DISTINCT FROM BTRIM(p_tenant_id)
       OR parsed #>> '{envelope,scope,projectId}' IS DISTINCT FROM p_project_id::TEXT
       OR parsed #>> '{envelope,scope,sessionId}' IS DISTINCT FROM p_session_id::TEXT
       OR parsed #>> '{envelope,kind}' IS DISTINCT FROM p_document_kind
       OR parsed #>> '{envelope,state}' IS DISTINCT FROM p_lifecycle_state
       OR parsed #>> '{envelope,strategy}' IS DISTINCT FROM p_strategy
       OR parsed #>> '{envelope,sourceClass}' IS DISTINCT FROM p_source_class
       OR parsed #>> '{envelope,sensitivity}' IS DISTINCT FROM p_sensitivity
       OR parsed #>> '{envelope,approvalRequired}' IS DISTINCT FROM p_approval_required::TEXT
       OR parsed #>> '{envelope,lifecycleHash}' IS DISTINCT FROM p_lifecycle_hash
       OR parsed #>> '{envelope,previousHash}' IS DISTINCT FROM p_previous_hash
       OR parsed #>> '{envelope,evidenceReceiptHash}' IS DISTINCT FROM p_evidence_receipt_hash
       OR COALESCE(parsed #>> '{envelope,approvalReceiptHash}', '')
            IS DISTINCT FROM COALESCE(p_approval_receipt_hash, '')
       OR (parsed #>> '{envelope,retentionExpiresAt}')::TIMESTAMP WITH TIME ZONE
            IS DISTINCT FROM p_retention_expires_at
       OR parsed #>> '{envelope,privacyStatus}' IS DISTINCT FROM p_privacy_status
       OR parsed #>> '{envelope,constraintsStatus}' IS DISTINCT FROM p_constraints_status
       OR parsed #>> '{envelope,qualityStatus}' IS DISTINCT FROM p_quality_status
       OR parsed #>> '{envelope,cleanupStatus}' IS DISTINCT FROM p_cleanup_status
       OR parsed #>> '{envelope,idempotencyKey}' IS DISTINCT FROM BTRIM(p_idempotency_key)
       OR (parsed #>> '{envelope,createdAt}')::TIMESTAMP WITH TIME ZONE IS DISTINCT FROM p_created_at THEN
        RAISE EXCEPTION 'Test data document fields differ from the signed envelope' USING ERRCODE = '23514';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_workspace_id::TEXT || ':' || p_document_kind || ':' || BTRIM(p_idempotency_key), 369));

    SELECT workspace.* INTO workspace_record
    FROM agent_task_workspaces workspace
    WHERE workspace.id = p_workspace_id
    FOR SHARE;
    SELECT board.* INTO board_record
    FROM agent_runtime_task_boards board
    WHERE board.id = p_task_board_id
    FOR SHARE;
    SELECT task.* INTO task_record
    FROM agent_runtime_tasks task
    WHERE task.id = p_task_id
    FOR SHARE;
    IF workspace_record.id IS NULL OR board_record.id IS NULL OR task_record.id IS NULL
       OR workspace_record.task_board_id IS DISTINCT FROM p_task_board_id
       OR workspace_record.task_id IS DISTINCT FROM p_task_id
       OR task_record.board_id IS DISTINCT FROM p_task_board_id
       OR board_record.workspace_id IS DISTINCT FROM p_workspace_id::TEXT
       OR board_record.tenant_id IS DISTINCT FROM BTRIM(p_tenant_id)
       OR board_record.project_id IS DISTINCT FROM p_project_id
       OR board_record.session_id IS DISTINCT FROM p_session_id THEN
        RAISE EXCEPTION 'Test data document scope is absent or different' USING ERRCODE = '42501';
    END IF;

    SELECT item.* INTO existing
    FROM agent_test_data_lifecycle_documents item
    WHERE item.workspace_id = p_workspace_id
      AND item.document_kind = p_document_kind
      AND item.idempotency_key = BTRIM(p_idempotency_key)
    FOR SHARE;
    IF existing.document_id IS NOT NULL THEN
        IF existing.document_id <> p_document_id
           OR existing.plan_id <> p_plan_id
           OR existing.lifecycle_hash <> p_lifecycle_hash
           OR existing.document_hash <> p_document_hash THEN
            RAISE EXCEPTION 'Test data idempotency payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.lifecycle_hash, FALSE;
        RETURN;
    END IF;

    SELECT item.* INTO existing
    FROM agent_test_data_lifecycle_documents item
    WHERE item.document_id = p_document_id
    FOR SHARE;
    IF existing.document_id IS NOT NULL THEN
        RAISE EXCEPTION 'Test data document id is already bound' USING ERRCODE = '23505';
    END IF;

    IF p_document_kind = 'PLAN' THEN
        IF p_document_id <> p_plan_id OR p_parent_document_id IS NOT NULL
           OR p_previous_hash <> repeat('0', 64) THEN
            RAISE EXCEPTION 'Test data plan root is invalid' USING ERRCODE = '23514';
        END IF;
    ELSE
        IF p_parent_document_id IS NULL THEN
            RAISE EXCEPTION 'Test data child document has no parent' USING ERRCODE = '23514';
        END IF;
        SELECT item.* INTO parent
        FROM agent_test_data_lifecycle_documents item
        WHERE item.document_id = p_parent_document_id
        FOR SHARE;
        IF parent.document_id IS NULL
           OR parent.workspace_id <> p_workspace_id
           OR parent.task_board_id <> p_task_board_id
           OR parent.task_id <> p_task_id
           OR parent.tenant_id <> BTRIM(p_tenant_id)
           OR parent.project_id <> p_project_id
           OR parent.session_id <> p_session_id
           OR parent.plan_id <> p_plan_id
           OR parent.lifecycle_hash <> p_previous_hash
           OR parent.strategy <> p_strategy
           OR parent.source_class <> p_source_class
           OR parent.sensitivity <> p_sensitivity
           OR parent.retention_expires_at <> p_retention_expires_at THEN
            RAISE EXCEPTION 'Test data child differs from its immutable parent' USING ERRCODE = '23514';
        END IF;
        IF (p_document_kind = 'PROVISION' AND parent.document_kind <> 'PLAN')
           OR (p_document_kind = 'ISSUANCE' AND parent.document_kind <> 'PROVISION')
           OR (p_document_kind = 'CLEANUP' AND parent.document_kind <> 'ISSUANCE')
           OR (p_document_kind = 'DECISION' AND parent.document_kind NOT IN (
                'PLAN', 'PROVISION', 'ISSUANCE', 'CLEANUP')) THEN
            RAISE EXCEPTION 'Test data lifecycle order is invalid' USING ERRCODE = '23514';
        END IF;
        IF p_document_kind IN ('PROVISION', 'ISSUANCE')
           AND p_approval_required <> parent.approval_required THEN
            RAISE EXCEPTION 'Test data approval requirement changed inside the lifecycle' USING ERRCODE = '23514';
        END IF;
        IF p_document_kind = 'DECISION' AND p_lifecycle_state = 'SUCCEEDED'
           AND (parent.document_kind <> 'CLEANUP'
                OR parent.cleanup_status <> 'DELETED'
                OR parent.approval_receipt_hash IS NULL) THEN
            RAISE EXCEPTION 'Successful test data decision requires verified cleanup parent'
                USING ERRCODE = '23514';
        END IF;
    END IF;

    INSERT INTO agent_test_data_lifecycle_documents(
        document_id, workspace_id, task_board_id, task_id, tenant_id, project_id, session_id,
        plan_id, parent_document_id, document_kind, lifecycle_state, strategy, source_class,
        sensitivity, approval_required, lifecycle_hash, previous_hash, evidence_receipt_hash,
        approval_receipt_hash, retention_expires_at, privacy_status, constraints_status,
        quality_status, cleanup_status, idempotency_key, document_hash, document_json, created_at
    ) VALUES (
        p_document_id, p_workspace_id, p_task_board_id, p_task_id, BTRIM(p_tenant_id),
        p_project_id, p_session_id, p_plan_id, p_parent_document_id, p_document_kind,
        p_lifecycle_state, p_strategy, p_source_class, p_sensitivity, p_approval_required,
        p_lifecycle_hash, p_previous_hash, p_evidence_receipt_hash, p_approval_receipt_hash,
        p_retention_expires_at, p_privacy_status, p_constraints_status, p_quality_status,
        p_cleanup_status, BTRIM(p_idempotency_key), p_document_hash, p_document_json, p_created_at
    );
    RETURN QUERY SELECT p_lifecycle_hash, TRUE;
END;
$$;

COMMENT ON TABLE agent_test_data_lifecycle_documents IS
    'Неизменяемая цепочка J6: план, получение, выдача, фактическая очистка и закрытое решение.';
