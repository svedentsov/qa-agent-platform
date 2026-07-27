CREATE TABLE IF NOT EXISTS agent_chat_issue_defect_journeys
(
    preview_id          UUID PRIMARY KEY,
    session_id          UUID NOT NULL REFERENCES chat_sessions(session_id) ON DELETE CASCADE,
    branch_id           UUID NOT NULL REFERENCES agent_chat_branches(branch_id) ON DELETE CASCADE,
    preview_turn_id     UUID NOT NULL,
    actor_id            UUID NOT NULL,
    project_id          UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    requirement_code    VARCHAR(160) NOT NULL,
    title               TEXT NOT NULL,
    description         TEXT NOT NULL,
    reproduction_steps  JSONB NOT NULL,
    expected_result     TEXT NOT NULL,
    actual_result       TEXT NOT NULL,
    preview_hash        CHAR(64) NOT NULL,
    status              VARCHAR(32) NOT NULL,
    expires_at          TIMESTAMPTZ NOT NULL,
    approval_turn_id    UUID,
    issue_id            UUID UNIQUE REFERENCES issues(id) ON DELETE RESTRICT,
    receipt_id          UUID UNIQUE,
    receipt_json        JSONB,
    receipt_digest      CHAR(64),
    created_at          TIMESTAMPTZ NOT NULL,
    approved_at         TIMESTAMPTZ,
    CONSTRAINT uq_chat_issue_defect_preview_turn
        UNIQUE (session_id, branch_id, preview_turn_id),
    CONSTRAINT chk_chat_issue_defect_status
        CHECK (status IN ('PENDING', 'CONSUMED', 'EXPIRED', 'CANCELLED')),
    CONSTRAINT chk_chat_issue_defect_preview_hash
        CHECK (preview_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_chat_issue_defect_steps
        CHECK (
            jsonb_typeof(reproduction_steps) = 'array'
            AND jsonb_array_length(reproduction_steps) BETWEEN 1 AND 20
        ),
    CONSTRAINT chk_chat_issue_defect_terminal_binding
        CHECK (
            (status = 'CONSUMED'
                AND approval_turn_id IS NOT NULL
                AND issue_id IS NOT NULL
                AND receipt_id IS NOT NULL
                AND receipt_json IS NOT NULL
                AND receipt_digest ~ '^[0-9a-f]{64}$'
                AND approved_at IS NOT NULL)
            OR
            (status <> 'CONSUMED'
                AND approval_turn_id IS NULL
                AND issue_id IS NULL
                AND receipt_id IS NULL
                AND receipt_json IS NULL
                AND receipt_digest IS NULL
                AND approved_at IS NULL)
        ),
    CONSTRAINT chk_chat_issue_defect_receipt_digest
        CHECK (
            receipt_json IS NULL
            OR receipt_digest = encode(
                digest(convert_to(receipt_json::TEXT, 'UTF8'), 'sha256'),
                'hex'
            )
        )
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_chat_issue_defect_one_pending
    ON agent_chat_issue_defect_journeys(session_id, branch_id, actor_id)
    WHERE status = 'PENDING';

CREATE INDEX IF NOT EXISTS idx_chat_issue_defect_session_created
    ON agent_chat_issue_defect_journeys(session_id, branch_id, created_at DESC);

CREATE OR REPLACE FUNCTION prepare_agent_chat_issue_defect_preview(
    p_preview_id UUID,
    p_session_id UUID,
    p_branch_id UUID,
    p_preview_turn_id UUID,
    p_actor_id UUID,
    p_project_id UUID,
    p_requirement_code VARCHAR,
    p_title TEXT,
    p_description TEXT,
    p_reproduction_steps JSONB,
    p_expected_result TEXT,
    p_actual_result TEXT,
    p_requested_at TIMESTAMPTZ,
    p_expires_at TIMESTAMPTZ
)
RETURNS TABLE(
    stored_preview_id UUID,
    stored_project_id UUID,
    stored_preview_hash CHAR(64),
    stored_status VARCHAR,
    stored_expires_at TIMESTAMPTZ,
    created_new BOOLEAN
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, pg_temp
AS $$
DECLARE
    existing agent_chat_issue_defect_journeys%ROWTYPE;
    v_preview_hash CHAR(64);
BEGIN
    IF p_preview_id IS NULL
       OR p_session_id IS NULL
       OR p_branch_id IS NULL
       OR p_preview_turn_id IS NULL
       OR p_actor_id IS NULL
       OR p_project_id IS NULL
       OR p_requested_at IS NULL
       OR p_expires_at IS NULL
       OR p_expires_at <= p_requested_at
       OR p_expires_at > p_requested_at + INTERVAL '1 day'
       OR p_requirement_code IS NULL
       OR btrim(p_requirement_code) = ''
       OR length(p_requirement_code) > 160
       OR p_title IS NULL
       OR btrim(p_title) = ''
       OR length(p_title) > 500
       OR p_description IS NULL
       OR btrim(p_description) = ''
       OR length(p_description) > 262144
       OR p_reproduction_steps IS NULL
       OR jsonb_typeof(p_reproduction_steps) <> 'array'
       OR jsonb_array_length(p_reproduction_steps) NOT BETWEEN 1 AND 20
       OR p_expected_result IS NULL
       OR btrim(p_expected_result) = ''
       OR p_actual_result IS NULL
       OR btrim(p_actual_result) = '' THEN
        RAISE EXCEPTION 'Invalid chat issue defect preview'
            USING ERRCODE = '23514';
    END IF;

    IF NOT EXISTS (
        SELECT 1
          FROM chat_sessions session
         WHERE session.session_id = p_session_id
    ) OR NOT EXISTS (
        SELECT 1
          FROM agent_chat_branches branch
         WHERE branch.branch_id = p_branch_id
           AND branch.session_id = p_session_id
           AND branch.active
    ) THEN
        RAISE EXCEPTION 'Chat issue defect conversation scope is invalid'
            USING ERRCODE = '42501';
    END IF;

    IF NOT EXISTS (
        SELECT 1
          FROM test_case_projects project
         WHERE project.id = p_project_id
           AND project.status = 'ACTIVE'
           AND project.created_by = p_actor_id::TEXT
    ) THEN
        RAISE EXCEPTION 'Chat issue defect project scope is invalid'
            USING ERRCODE = '42501';
    END IF;

    v_preview_hash := encode(digest(convert_to(
        jsonb_build_object(
            'schemaVersion', 'agent-chat-issue-defect-preview-v1',
            'sessionId', p_session_id,
            'branchId', p_branch_id,
            'previewTurnId', p_preview_turn_id,
            'actorId', p_actor_id,
            'projectId', p_project_id,
            'requirementCode', btrim(p_requirement_code),
            'title', p_title,
            'description', p_description,
            'reproductionSteps', p_reproduction_steps,
            'expectedResult', p_expected_result,
            'actualResult', p_actual_result
        )::TEXT,
        'UTF8'
    ), 'sha256'), 'hex');

    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_session_id::TEXT || ':' || p_branch_id::TEXT || ':' || p_actor_id::TEXT,
        463
    ));

    SELECT journey.*
      INTO existing
      FROM agent_chat_issue_defect_journeys journey
     WHERE journey.session_id = p_session_id
       AND journey.branch_id = p_branch_id
       AND journey.preview_turn_id = p_preview_turn_id
     FOR UPDATE;

    IF FOUND THEN
        IF existing.preview_id <> p_preview_id
           OR existing.actor_id <> p_actor_id
           OR existing.project_id <> p_project_id
           OR existing.requirement_code <> btrim(p_requirement_code)
           OR existing.title <> p_title
           OR existing.description <> p_description
           OR existing.reproduction_steps <> p_reproduction_steps
           OR existing.expected_result <> p_expected_result
           OR existing.actual_result <> p_actual_result
           OR existing.preview_hash <> v_preview_hash
           OR existing.expires_at <> p_expires_at THEN
            RAISE EXCEPTION 'Chat issue defect preview idempotency conflict'
                USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT
            existing.preview_id,
            existing.project_id,
            existing.preview_hash,
            existing.status,
            existing.expires_at,
            FALSE;
        RETURN;
    END IF;

    UPDATE agent_chat_issue_defect_journeys journey
       SET status = 'CANCELLED'
     WHERE journey.session_id = p_session_id
       AND journey.branch_id = p_branch_id
       AND journey.actor_id = p_actor_id
       AND journey.status = 'PENDING';

    INSERT INTO agent_chat_issue_defect_journeys(
        preview_id,
        session_id,
        branch_id,
        preview_turn_id,
        actor_id,
        project_id,
        requirement_code,
        title,
        description,
        reproduction_steps,
        expected_result,
        actual_result,
        preview_hash,
        status,
        expires_at,
        created_at
    ) VALUES (
        p_preview_id,
        p_session_id,
        p_branch_id,
        p_preview_turn_id,
        p_actor_id,
        p_project_id,
        btrim(p_requirement_code),
        p_title,
        p_description,
        p_reproduction_steps,
        p_expected_result,
        p_actual_result,
        v_preview_hash,
        'PENDING',
        p_expires_at,
        p_requested_at
    );

    RETURN QUERY SELECT
        p_preview_id,
        p_project_id,
        v_preview_hash,
        'PENDING'::VARCHAR,
        p_expires_at,
        TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION confirm_agent_chat_issue_defect_preview(
    p_session_id UUID,
    p_branch_id UUID,
    p_approval_turn_id UUID,
    p_actor_id UUID,
    p_requested_at TIMESTAMPTZ
)
RETURNS TABLE(
    outcome VARCHAR,
    stored_preview_id UUID,
    stored_project_id UUID,
    stored_issue_id UUID,
    stored_receipt_id UUID,
    stored_preview_hash CHAR(64),
    stored_receipt_digest CHAR(64),
    stored_requirement_code VARCHAR,
    stored_title TEXT,
    stored_actual_result TEXT,
    stored_expected_result TEXT,
    created_new BOOLEAN,
    stored_approved_at TIMESTAMPTZ
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, pg_temp
AS $$
DECLARE
    journey agent_chat_issue_defect_journeys%ROWTYPE;
    v_issue_id UUID;
    v_receipt_id UUID;
    v_approved_at TIMESTAMPTZ;
    v_receipt JSONB;
    v_receipt_digest CHAR(64);
BEGIN
    IF p_session_id IS NULL
       OR p_branch_id IS NULL
       OR p_approval_turn_id IS NULL
       OR p_actor_id IS NULL
       OR p_requested_at IS NULL THEN
        RAISE EXCEPTION 'Invalid chat issue defect approval'
            USING ERRCODE = '23514';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_session_id::TEXT || ':' || p_branch_id::TEXT || ':' || p_actor_id::TEXT,
        463
    ));

    SELECT item.*
      INTO journey
      FROM agent_chat_issue_defect_journeys item
     WHERE item.session_id = p_session_id
       AND item.branch_id = p_branch_id
       AND item.actor_id = p_actor_id
       AND item.status = 'CONSUMED'
       AND item.approval_turn_id = p_approval_turn_id
     ORDER BY item.approved_at DESC
     LIMIT 1
     FOR UPDATE;

    IF FOUND THEN
        RETURN QUERY SELECT
            'COMPLETED_REPLAY'::VARCHAR,
            journey.preview_id,
            journey.project_id,
            journey.issue_id,
            journey.receipt_id,
            journey.preview_hash,
            journey.receipt_digest,
            journey.requirement_code,
            journey.title,
            journey.actual_result,
            journey.expected_result,
            FALSE,
            journey.approved_at;
        RETURN;
    END IF;

    SELECT item.*
      INTO journey
      FROM agent_chat_issue_defect_journeys item
     WHERE item.session_id = p_session_id
       AND item.branch_id = p_branch_id
       AND item.actor_id = p_actor_id
       AND item.status = 'PENDING'
     ORDER BY item.created_at DESC
     LIMIT 1
     FOR UPDATE;

    IF NOT FOUND THEN
        RETURN QUERY SELECT
            'NOT_FOUND'::VARCHAR,
            NULL::UUID,
            NULL::UUID,
            NULL::UUID,
            NULL::UUID,
            NULL::CHAR(64),
            NULL::CHAR(64),
            NULL::VARCHAR,
            NULL::TEXT,
            NULL::TEXT,
            NULL::TEXT,
            FALSE,
            NULL::TIMESTAMPTZ;
        RETURN;
    END IF;

    IF journey.expires_at <= p_requested_at THEN
        UPDATE agent_chat_issue_defect_journeys item
           SET status = 'EXPIRED'
         WHERE item.preview_id = journey.preview_id;
        RETURN QUERY SELECT
            'EXPIRED'::VARCHAR,
            journey.preview_id,
            journey.project_id,
            NULL::UUID,
            NULL::UUID,
            journey.preview_hash,
            NULL::CHAR(64),
            journey.requirement_code,
            journey.title,
            journey.actual_result,
            journey.expected_result,
            FALSE,
            NULL::TIMESTAMPTZ;
        RETURN;
    END IF;

    IF NOT EXISTS (
        SELECT 1
          FROM test_case_projects project
         WHERE project.id = journey.project_id
           AND project.status = 'ACTIVE'
           AND project.created_by = p_actor_id::TEXT
    ) THEN
        RETURN QUERY SELECT
            'SCOPE_DENIED'::VARCHAR,
            journey.preview_id,
            journey.project_id,
            NULL::UUID,
            NULL::UUID,
            journey.preview_hash,
            NULL::CHAR(64),
            journey.requirement_code,
            journey.title,
            journey.actual_result,
            journey.expected_result,
            FALSE,
            NULL::TIMESTAMPTZ;
        RETURN;
    END IF;

    v_issue_id := gen_random_uuid();
    v_receipt_id := gen_random_uuid();
    v_approved_at := GREATEST(clock_timestamp(), p_requested_at);
    v_receipt := jsonb_build_object(
        'schemaVersion', 'agent-chat-issue-defect-receipt-v1',
        'receiptId', v_receipt_id,
        'previewId', journey.preview_id,
        'previewHash', journey.preview_hash,
        'sessionId', journey.session_id,
        'branchId', journey.branch_id,
        'previewTurnId', journey.preview_turn_id,
        'approvalTurnId', p_approval_turn_id,
        'actorId', p_actor_id,
        'projectId', journey.project_id,
        'requirementCode', journey.requirement_code,
        'issueId', v_issue_id,
        'titleHash', encode(digest(convert_to(journey.title, 'UTF8'), 'sha256'), 'hex'),
        'descriptionHash', encode(
            digest(convert_to(journey.description, 'UTF8'), 'sha256'),
            'hex'
        ),
        'approvedAt', v_approved_at
    );
    v_receipt_digest := encode(
        digest(convert_to(v_receipt::TEXT, 'UTF8'), 'sha256'),
        'hex'
    );

    INSERT INTO issues(
        id,
        project_id,
        title,
        description,
        type,
        status,
        priority,
        assignee_type,
        reporter_id,
        progress,
        created_by,
        created_at,
        updated_by,
        updated_at,
        subtype,
        component,
        severity,
        labels_json
    ) VALUES (
        v_issue_id,
        journey.project_id,
        journey.title,
        journey.description,
        'BUG',
        'OPEN',
        'MEDIUM',
        'UNASSIGNED',
        p_actor_id,
        0,
        p_actor_id::TEXT,
        v_approved_at,
        p_actor_id::TEXT,
        v_approved_at,
        'CHAT_CONFIRMED_DEFECT',
        'agent-chat',
        'MAJOR',
        '["agent-chat","confirmed-defect","approval-bound"]'
    );

    UPDATE agent_chat_issue_defect_journeys item
       SET status = 'CONSUMED',
           approval_turn_id = p_approval_turn_id,
           issue_id = v_issue_id,
           receipt_id = v_receipt_id,
           receipt_json = v_receipt,
           receipt_digest = v_receipt_digest,
           approved_at = v_approved_at
     WHERE item.preview_id = journey.preview_id;

    RETURN QUERY SELECT
        'CREATED'::VARCHAR,
        journey.preview_id,
        journey.project_id,
        v_issue_id,
        v_receipt_id,
        journey.preview_hash,
        v_receipt_digest,
        journey.requirement_code,
        journey.title,
        journey.actual_result,
        journey.expected_result,
        TRUE,
        v_approved_at;
END;
$$;

REVOKE ALL ON FUNCTION prepare_agent_chat_issue_defect_preview(
    UUID, UUID, UUID, UUID, UUID, UUID, VARCHAR, TEXT, TEXT, JSONB,
    TEXT, TEXT, TIMESTAMPTZ, TIMESTAMPTZ
) FROM PUBLIC;
REVOKE ALL ON FUNCTION confirm_agent_chat_issue_defect_preview(
    UUID, UUID, UUID, UUID, TIMESTAMPTZ
) FROM PUBLIC;

DO $chat_issue_defect_runtime_privileges$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE INSERT, UPDATE, DELETE, TRUNCATE
            ON TABLE agent_chat_issue_defect_journeys
            FROM qa_runtime;
        GRANT SELECT ON TABLE agent_chat_issue_defect_journeys TO qa_runtime;
        GRANT EXECUTE ON FUNCTION prepare_agent_chat_issue_defect_preview(
            UUID, UUID, UUID, UUID, UUID, UUID, VARCHAR, TEXT, TEXT, JSONB,
            TEXT, TEXT, TIMESTAMPTZ, TIMESTAMPTZ
        ) TO qa_runtime;
        GRANT EXECUTE ON FUNCTION confirm_agent_chat_issue_defect_preview(
            UUID, UUID, UUID, UUID, TIMESTAMPTZ
        ) TO qa_runtime;
    END IF;
END;
$chat_issue_defect_runtime_privileges$;

COMMENT ON TABLE agent_chat_issue_defect_journeys IS
    'Session- and actor-bound previews, approvals, Issues and immutable receipts for chat-confirmed defects.';
