-- PostgreSQL TEXT cannot contain NUL, therefore chr(0) fails before digest().
-- Repair only the ten affected V396/V398/V401 functions. Every value is framed
-- by its UTF-8 byte length, so separators inside user values cannot collide.

CREATE OR REPLACE FUNCTION agent_runtime_hash_frame_v1(
    p_domain TEXT,
    p_values TEXT[]
)
RETURNS TEXT
LANGUAGE plpgsql
IMMUTABLE
STRICT
SET search_path = public, pg_temp
AS $$
DECLARE
    item TEXT;
    framed TEXT;
BEGIN
    IF NULLIF(BTRIM(p_domain), '') IS NULL
       OR array_position(p_values, NULL) IS NOT NULL THEN
        RAISE EXCEPTION 'Hash frame contains a null value' USING ERRCODE = '22023';
    END IF;
    framed := octet_length(convert_to(p_domain, 'UTF8'))::TEXT
        || ':' || p_domain || ';';
    FOREACH item IN ARRAY p_values LOOP
        framed := framed || octet_length(convert_to(item, 'UTF8'))::TEXT
            || ':' || item || ';';
    END LOOP;
    RETURN framed;
END;
$$;

REVOKE ALL ON FUNCTION agent_runtime_hash_frame_v1(TEXT, TEXT[]) FROM PUBLIC;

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
        'j7-release-selection-v1', ARRAY[
            p_workspace_id::TEXT,
            BTRIM(p_release_id), BTRIM(p_release_version),
            BTRIM(p_candidate_id), BTRIM(p_environment),
            LOWER(BTRIM(p_source_revision)),
            to_char(p_as_of AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'),
            LOWER(p_candidate_artifact_hash), LOWER(p_evidence_artifact_hash),
            p_runs::TEXT
        ]), 'UTF8'), 'sha256'), 'hex')::CHAR(64)
$$;

CREATE OR REPLACE FUNCTION agent_release_review_request_hash(
    p_request_id UUID, p_review_id UUID, p_decision_id UUID, p_snapshot_id UUID,
    p_publication_step_id UUID, p_publication_task_id UUID,
    p_decision_hash VARCHAR, p_snapshot_hash VARCHAR, p_reviewed_outcome VARCHAR,
    p_requested_by VARCHAR, p_requested_at TIMESTAMP WITH TIME ZONE,
    p_expires_at TIMESTAMP WITH TIME ZONE
)
RETURNS CHAR(64)
LANGUAGE SQL IMMUTABLE STRICT
AS $$
    SELECT encode(digest(convert_to(agent_runtime_hash_frame_v1(
        'j7-review-request-v1', ARRAY[
            p_request_id::TEXT, p_review_id::TEXT, p_decision_id::TEXT,
            p_snapshot_id::TEXT, p_publication_step_id::TEXT,
            p_publication_task_id::TEXT, LOWER(p_decision_hash),
            LOWER(p_snapshot_hash), BTRIM(p_reviewed_outcome),
            BTRIM(p_requested_by),
            to_char(p_requested_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'),
            to_char(p_expires_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"')
        ]), 'UTF8'), 'sha256'), 'hex')::CHAR(64)
$$;

CREATE OR REPLACE FUNCTION agent_release_review_resume_hash(
    p_resume_id UUID, p_request_id UUID, p_authority_decision_id UUID,
    p_publication_task_id UUID, p_publication_step_id UUID,
    p_disposition VARCHAR, p_server_receipt_hash VARCHAR,
    p_resumed_at TIMESTAMP WITH TIME ZONE
)
RETURNS CHAR(64)
LANGUAGE SQL IMMUTABLE STRICT
AS $$
    SELECT encode(digest(convert_to(agent_runtime_hash_frame_v1(
        'j7-review-resume-v1', ARRAY[
            p_resume_id::TEXT, p_request_id::TEXT,
            p_authority_decision_id::TEXT, p_publication_task_id::TEXT,
            p_publication_step_id::TEXT, BTRIM(p_disposition),
            LOWER(p_server_receipt_hash),
            (extract(epoch from p_resumed_at)::numeric(20,6))::TEXT
        ]), 'UTF8'), 'sha256'), 'hex')::CHAR(64)
$$;

CREATE OR REPLACE FUNCTION decide_agent_release_gate_review(
    p_authority_decision_id UUID, p_request_id UUID, p_disposition VARCHAR,
    p_reviewer_subject VARCHAR, p_authority_role VARCHAR, p_reason_hash VARCHAR,
    p_idempotency_key VARCHAR
)
RETURNS SETOF agent_release_gate_review_authority_decisions
LANGUAGE plpgsql
AS $$
DECLARE
    request_record agent_release_gate_review_requests%ROWTYPE;
    existing agent_release_gate_review_authority_decisions%ROWTYPE;
    task_record agent_runtime_tasks%ROWTYPE;
    reviewed_at TIMESTAMP WITH TIME ZONE := clock_timestamp();
    receipt_id VARCHAR;
    receipt_hash CHAR(64);
    resume_id UUID;
    resume_hash CHAR(64);
BEGIN
    IF p_authority_decision_id IS NULL OR p_request_id IS NULL
       OR p_disposition NOT IN ('ACKNOWLEDGED', 'REJECTED')
       OR p_authority_role <> 'QA_LEAD'
       OR NULLIF(BTRIM(p_reviewer_subject), '') IS NULL
       OR p_reason_hash !~ '^[0-9a-f]{64}$'
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL THEN
        RAISE EXCEPTION 'J7 review authority decision is incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_request_id::TEXT, 398));
    SELECT * INTO request_record FROM agent_release_gate_review_requests
      WHERE request_id = p_request_id;
    SELECT * INTO task_record FROM agent_runtime_tasks
      WHERE id = request_record.publication_task_id FOR UPDATE;
    SELECT * INTO existing FROM agent_release_gate_review_authority_decisions
      WHERE request_id = p_request_id OR authority_decision_id = p_authority_decision_id;
    IF FOUND THEN
        IF existing.authority_decision_id <> p_authority_decision_id
           OR existing.request_id <> p_request_id
           OR existing.disposition <> p_disposition
           OR existing.reviewer_subject <> BTRIM(p_reviewer_subject)
           OR existing.reason_hash <> LOWER(p_reason_hash)
           OR existing.idempotency_key <> BTRIM(p_idempotency_key) THEN
            RAISE EXCEPTION 'J7 review decision replay has different content' USING ERRCODE = '23505';
        END IF;
        RETURN NEXT existing;
        RETURN;
    END IF;
    IF request_record.request_id IS NULL OR task_record.id IS NULL
       OR task_record.status NOT IN ('QUEUED', 'CLAIMED', 'RUNNING', 'WAITING_APPROVAL')
       OR request_record.expires_at <= reviewed_at
       OR LOWER(request_record.requested_by) = LOWER(BTRIM(p_reviewer_subject)) THEN
        RAISE EXCEPTION 'J7 review requires another unexpired QA lead' USING ERRCODE = '42501';
    END IF;
    receipt_id := 'j7-review-authority:' || p_authority_decision_id::TEXT;
    receipt_hash := encode(digest(convert_to(agent_runtime_hash_frame_v1(
        'j7-review-authority-receipt-v1', ARRAY[
            p_authority_decision_id::TEXT, p_request_id::TEXT,
            request_record.review_id::TEXT, request_record.decision_hash,
            request_record.snapshot_hash, p_disposition,
            BTRIM(p_reviewer_subject), p_authority_role,
            to_char(reviewed_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'),
            LOWER(p_reason_hash)
        ]), 'UTF8'), 'sha256'), 'hex');
    INSERT INTO agent_release_gate_review_authority_decisions(
        authority_decision_id, request_id, review_id, disposition,
        reviewer_subject, authority_role, reviewed_at, reason_hash,
        idempotency_key, server_receipt_id, server_receipt_hash
    ) VALUES (
        p_authority_decision_id, p_request_id, request_record.review_id,
        p_disposition, BTRIM(p_reviewer_subject), p_authority_role,
        reviewed_at, LOWER(p_reason_hash), BTRIM(p_idempotency_key),
        receipt_id, receipt_hash
    ) RETURNING * INTO existing;

    IF task_record.status = 'WAITING_APPROVAL' THEN
        resume_id := gen_random_uuid();
        resume_hash := agent_release_review_resume_hash(
            resume_id, p_request_id, p_authority_decision_id,
            request_record.publication_task_id, request_record.publication_step_id,
            p_disposition, receipt_hash, reviewed_at);
        INSERT INTO agent_release_gate_review_resume_events(
            resume_id, request_id, authority_decision_id,
            publication_task_id, publication_step_id, disposition,
            server_receipt_hash, resumed_at, resume_hash
        ) VALUES (
            resume_id, p_request_id, p_authority_decision_id,
            request_record.publication_task_id, request_record.publication_step_id,
            p_disposition, receipt_hash, reviewed_at, resume_hash
        );
        PERFORM set_config(
            'app.j7_approval_transition_task', request_record.publication_task_id::TEXT, TRUE);
        UPDATE agent_runtime_tasks
        SET status = 'QUEUED', blocked_reason = NULL, updated_at = reviewed_at
        WHERE id = request_record.publication_task_id AND status = 'WAITING_APPROVAL';
        IF NOT FOUND THEN
            RAISE EXCEPTION 'J7 publication task lost its waiting state' USING ERRCODE = '55000';
        END IF;
        DELETE FROM agent_runtime_task_leases
        WHERE task_id = request_record.publication_task_id;
        INSERT INTO agent_task_workspace_step_events(
            event_id, run_id, step_id, event_type, step_status, details_json, created_at
        ) VALUES (
            gen_random_uuid(), request_record.release_run_id,
            request_record.publication_step_id, 'J7_RELEASE_REVIEW_RESOLVED', 'QUEUED',
            jsonb_build_object(
                'requestId', p_request_id,
                'authorityDecisionId', p_authority_decision_id,
                'disposition', p_disposition,
                'resumeHash', resume_hash)::TEXT,
            reviewed_at
        );
    END IF;
    RETURN NEXT existing;
END;
$$;

CREATE OR REPLACE FUNCTION publish_agent_release_gate_locally(
    p_publication_id UUID, p_decision_id UUID, p_review_id UUID,
    p_destination VARCHAR, p_publication_key VARCHAR, p_request_hash VARCHAR
)
RETURNS SETOF agent_release_gate_publications
LANGUAGE plpgsql
AS $$
DECLARE
    decision_record agent_release_gate_decisions%ROWTYPE;
    review_record agent_release_gate_reviews%ROWTYPE;
    existing agent_release_gate_publications%ROWTYPE;
    receipt JSONB;
    published_at TIMESTAMP WITH TIME ZONE := clock_timestamp();
    calculated_request_hash CHAR(64);
    calculated_receipt_hash CHAR(64);
BEGIN
    IF p_publication_id IS NULL OR p_decision_id IS NULL OR p_review_id IS NULL
       OR NULLIF(BTRIM(p_destination), '') IS NULL
       OR NULLIF(BTRIM(p_publication_key), '') IS NULL
       OR p_request_hash !~ '^[0-9a-f]{64}$' THEN
        RAISE EXCEPTION 'J7 local publication coordinates are incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_decision_id::TEXT, 399));
    SELECT * INTO decision_record FROM agent_release_gate_decisions
      WHERE decision_id = p_decision_id;
    SELECT * INTO review_record FROM agent_release_gate_reviews
      WHERE review_id = p_review_id;
    calculated_request_hash := encode(digest(convert_to(agent_runtime_hash_frame_v1(
        'j7-local-release-publication-v1', ARRAY[
            p_publication_id::TEXT, p_decision_id::TEXT, p_review_id::TEXT,
            LOWER(decision_record.snapshot_hash), LOWER(decision_record.decision_hash),
            LOWER(review_record.review_hash), decision_record.outcome,
            (decision_record.outcome = 'GO')::TEXT,
            BTRIM(p_destination), BTRIM(p_publication_key)
        ]), 'UTF8'), 'sha256'), 'hex');
    IF decision_record.decision_id IS NULL OR review_record.review_id IS NULL
       OR review_record.decision_id <> decision_record.decision_id
       OR review_record.decision_hash <> decision_record.decision_hash
       OR review_record.snapshot_hash <> decision_record.snapshot_hash
       OR review_record.reviewed_outcome <> decision_record.outcome
       OR review_record.disposition <> 'ACKNOWLEDGED'
       OR calculated_request_hash <> LOWER(p_request_hash) THEN
        RAISE EXCEPTION 'J7 status publication requires an exact acknowledged QA lead review'
            USING ERRCODE = '42501';
    END IF;
    SELECT * INTO existing FROM agent_release_gate_publications
      WHERE decision_id = p_decision_id OR publication_id = p_publication_id;
    IF FOUND THEN
        IF existing.publication_id <> p_publication_id
           OR existing.review_id <> p_review_id
           OR existing.outcome <> decision_record.outcome
           OR existing.release_authorized <> (decision_record.outcome = 'GO')
           OR existing.destination <> BTRIM(p_destination)
           OR existing.publication_key <> BTRIM(p_publication_key)
           OR existing.request_hash <> calculated_request_hash THEN
            RAISE EXCEPTION 'J7 publication replay has different content' USING ERRCODE = '23505';
        END IF;
        RETURN NEXT existing;
        RETURN;
    END IF;
    receipt := jsonb_build_object(
        'schemaVersion', 'j7-local-release-publication-receipt-v1',
        'publicationId', p_publication_id,
        'decisionId', p_decision_id,
        'reviewId', p_review_id,
        'workspaceId', decision_record.workspace_id,
        'snapshotHash', decision_record.snapshot_hash,
        'decisionHash', decision_record.decision_hash,
        'reviewHash', review_record.review_hash,
        'outcome', decision_record.outcome,
        'releaseAuthorized', decision_record.outcome = 'GO',
        'destination', BTRIM(p_destination),
        'publicationKey', BTRIM(p_publication_key),
        'requestHash', calculated_request_hash,
        'publishedAt', published_at
    );
    calculated_receipt_hash := encode(digest(
        convert_to(receipt::TEXT, 'UTF8'), 'sha256'), 'hex');
    INSERT INTO agent_release_gate_publications(
        publication_id, decision_id, review_id, workspace_id,
        snapshot_hash, decision_hash, review_hash, outcome, release_authorized, destination,
        publication_key, request_hash, receipt_hash, receipt_json, published_at
    ) VALUES (
        p_publication_id, p_decision_id, p_review_id, decision_record.workspace_id,
        decision_record.snapshot_hash, decision_record.decision_hash,
        review_record.review_hash, decision_record.outcome,
        decision_record.outcome = 'GO', BTRIM(p_destination), BTRIM(p_publication_key),
        calculated_request_hash, calculated_receipt_hash, receipt::TEXT, published_at
    ) RETURNING * INTO existing;
    RETURN NEXT existing;
END;
$$;

CREATE OR REPLACE FUNCTION agent_exploratory_review_pause_hash(
    p_pause_id UUID, p_review_id UUID, p_package_id UUID,
    p_journey_id UUID, p_browser_run_id UUID, p_workspace_id UUID,
    p_workspace_run_id UUID, p_assistant_run_id UUID, p_review_step_id UUID,
    p_review_task_id UUID, p_package_hash VARCHAR, p_run_hash VARCHAR,
    p_requested_by VARCHAR, p_idempotency_key VARCHAR,
    p_requested_at TIMESTAMP WITH TIME ZONE
)
RETURNS CHAR(64)
LANGUAGE SQL IMMUTABLE STRICT
AS $$
    SELECT encode(digest(convert_to(agent_runtime_hash_frame_v1(
        'j4-finding-review-pause-v1', ARRAY[
            p_pause_id::TEXT, p_review_id::TEXT, p_package_id::TEXT,
            p_journey_id::TEXT, p_browser_run_id::TEXT, p_workspace_id::TEXT,
            p_workspace_run_id::TEXT, p_assistant_run_id::TEXT,
            p_review_step_id::TEXT, p_review_task_id::TEXT,
            LOWER(p_package_hash), LOWER(p_run_hash),
            BTRIM(p_requested_by), BTRIM(p_idempotency_key),
            to_char(p_requested_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"')
        ]), 'UTF8'), 'sha256'), 'hex')::CHAR(64)
$$;

CREATE OR REPLACE FUNCTION agent_exploratory_finding_review_decision_hash(
    p_decision_id UUID, p_pause_id UUID, p_package_id UUID, p_finding_id UUID,
    p_verdict VARCHAR, p_reproduced_by_human BOOLEAN, p_reviewer_subject VARCHAR,
    p_note_hash VARCHAR, p_idempotency_key VARCHAR,
    p_decided_at TIMESTAMP WITH TIME ZONE
)
RETURNS CHAR(64)
LANGUAGE SQL IMMUTABLE STRICT
AS $$
    SELECT encode(digest(convert_to(agent_runtime_hash_frame_v1(
        'j4-finding-review-decision-v1', ARRAY[
            p_decision_id::TEXT, p_pause_id::TEXT, p_package_id::TEXT,
            p_finding_id::TEXT, UPPER(BTRIM(p_verdict)),
            p_reproduced_by_human::TEXT, BTRIM(p_reviewer_subject),
            LOWER(p_note_hash), BTRIM(p_idempotency_key),
            to_char(p_decided_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"')
        ]), 'UTF8'), 'sha256'), 'hex')::CHAR(64)
$$;

CREATE OR REPLACE FUNCTION agent_exploratory_finding_review_receipt_hash(p_pause_id UUID)
RETURNS CHAR(64)
LANGUAGE SQL
STABLE
STRICT
AS $$
    SELECT encode(digest(convert_to(agent_runtime_hash_frame_v1(
        'j4-finding-review-receipt-v1', ARRAY[
            pause.pause_hash,
            COALESCE(string_agg(agent_runtime_hash_frame_v1(
                'j4-finding-review-entry-v1', ARRAY[
                    decision.finding_id::TEXT, decision.verdict,
                    decision.reproduced_by_human::TEXT, decision.reviewer_subject,
                    decision.note_hash, decision.decision_hash
                ]), '' ORDER BY decision.finding_id::TEXT)
                FILTER (WHERE decision.decision_id IS NOT NULL), '')
        ]), 'UTF8'), 'sha256'), 'hex')::CHAR(64)
    FROM agent_exploratory_review_pauses pause
    LEFT JOIN agent_exploratory_finding_review_decisions decision
      ON decision.pause_id = pause.pause_id
    WHERE pause.pause_id = p_pause_id
    GROUP BY pause.pause_hash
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
    SELECT encode(digest(convert_to(agent_runtime_hash_frame_v1(
        'j5-dangerous-approval-decision-v1', ARRAY[
            p_decision_id::TEXT, p_pause_id::TEXT, p_approval_id::TEXT,
            LOWER(p_target_hash), UPPER(BTRIM(p_decision)), BTRIM(p_decided_by),
            LOWER(p_reason_hash), BTRIM(p_idempotency_key),
            to_char(p_decided_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"')
        ]), 'UTF8'), 'sha256'), 'hex')::CHAR(64)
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
    exact_resume_hash := encode(digest(convert_to(agent_runtime_hash_frame_v1(
        'j5-dangerous-approval-resume-v1', ARRAY[
            exact_resume_id::TEXT, p_pause_id::TEXT, p_approval_id::TEXT,
            p_decision_id::TEXT, pause_record.approval_task_id::TEXT,
            to_char(database_now AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"')
        ]), 'UTF8'), 'sha256'), 'hex')::CHAR(64);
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

COMMENT ON FUNCTION agent_runtime_hash_frame_v1(TEXT, TEXT[]) IS
    'Однозначное length-prefix кодирование полей для хешей без запрещённого NUL.';
