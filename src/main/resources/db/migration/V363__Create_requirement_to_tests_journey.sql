CREATE TABLE IF NOT EXISTS agent_requirement_journeys
(
    id                    UUID PRIMARY KEY,
    workspace_id          UUID                     NOT NULL REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    request_key           VARCHAR(160)             NOT NULL,
    tenant_id             VARCHAR(120)             NOT NULL,
    project_id            UUID                     NOT NULL,
    session_id            UUID                     NOT NULL,
    requirement_id        UUID                     NOT NULL,
    requirement_hash      CHAR(64)                 NOT NULL,
    requirement_json      TEXT                     NOT NULL,
    preparation_hash      CHAR(64)                 NOT NULL,
    preparation_json      TEXT                     NOT NULL,
    initial_state         VARCHAR(60)              NOT NULL,
    created_by            VARCHAR(160)             NOT NULL,
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_agent_requirement_journey_request UNIQUE (workspace_id, request_key),
    CONSTRAINT chk_agent_requirement_journey_hashes CHECK (
        requirement_hash ~ '^[0-9a-f]{64}$' AND preparation_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_requirement_journey_state CHECK (
        initial_state IN (
            'NEEDS_CLARIFICATION', 'DUPLICATE_REVIEW_REQUIRED',
            'QUALITY_BLOCKED', 'READY_FOR_APPROVAL'
        )
    )
);

CREATE TABLE IF NOT EXISTS agent_requirement_change_sets
(
    id                 UUID PRIMARY KEY,
    journey_id         UUID                     NOT NULL UNIQUE
        REFERENCES agent_requirement_journeys(id) ON DELETE RESTRICT,
    requirement_id     UUID                     NOT NULL,
    plan_id            UUID                     NOT NULL,
    change_set_hash    CHAR(64)                 NOT NULL,
    change_set_json    TEXT                     NOT NULL,
    created_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_agent_requirement_change_set_hash CHECK (change_set_hash ~ '^[0-9a-f]{64}$')
);

CREATE TABLE IF NOT EXISTS agent_requirement_journey_events
(
    sequence_no        BIGSERIAL PRIMARY KEY,
    event_id           UUID                     NOT NULL UNIQUE,
    journey_id         UUID                     NOT NULL
        REFERENCES agent_requirement_journeys(id) ON DELETE RESTRICT,
    state              VARCHAR(60)              NOT NULL,
    event_type         VARCHAR(80)              NOT NULL,
    change_set_id      UUID REFERENCES agent_requirement_change_sets(id) ON DELETE RESTRICT,
    approval_id        UUID,
    publication_id     UUID,
    receipt_id         UUID,
    details_json       TEXT                     NOT NULL DEFAULT '{}',
    created_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_agent_requirement_event_state CHECK (
        state IN (
            'NEEDS_CLARIFICATION', 'DUPLICATE_REVIEW_REQUIRED', 'QUALITY_BLOCKED',
            'READY_FOR_APPROVAL', 'APPROVED', 'PUBLISHING', 'PUBLISHED'
        )
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_agent_requirement_journey_published_event
    ON agent_requirement_journey_events(journey_id)
    WHERE state = 'PUBLISHED';
CREATE INDEX IF NOT EXISTS idx_agent_requirement_journey_events_order
    ON agent_requirement_journey_events(journey_id, sequence_no);

CREATE TABLE IF NOT EXISTS agent_requirement_publication_approvals
(
    approval_id                UUID PRIMARY KEY,
    workspace_id               UUID                     NOT NULL REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    journey_id                 UUID                     NOT NULL REFERENCES agent_requirement_journeys(id) ON DELETE RESTRICT,
    change_set_id              UUID                     NOT NULL UNIQUE REFERENCES agent_requirement_change_sets(id) ON DELETE RESTRICT,
    change_set_hash            CHAR(64)                 NOT NULL,
    tenant_id                  VARCHAR(120)             NOT NULL,
    project_id                 UUID                     NOT NULL,
    session_id                 UUID                     NOT NULL,
    authority_id               VARCHAR(160)             NOT NULL,
    approved_by                VARCHAR(160)             NOT NULL,
    approval_token_hash        CHAR(64)                 NOT NULL,
    approved_at                TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at                 TIMESTAMP WITH TIME ZONE NOT NULL,
    verifier_id                VARCHAR(160)             NOT NULL,
    verification_evidence_hash CHAR(64)                 NOT NULL,
    verified_at                TIMESTAMP WITH TIME ZONE NOT NULL,
    approval_hash              CHAR(64)                 NOT NULL,
    approval_json              TEXT                     NOT NULL,
    created_at                 TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_agent_requirement_approval_hashes CHECK (
        change_set_hash ~ '^[0-9a-f]{64}$'
        AND approval_token_hash ~ '^[0-9a-f]{64}$'
        AND verification_evidence_hash ~ '^[0-9a-f]{64}$'
        AND approval_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_requirement_approval_expiry CHECK (expires_at > approved_at)
);

CREATE TABLE IF NOT EXISTS agent_requirement_tms_publications
(
    publication_id      UUID PRIMARY KEY,
    workspace_id        UUID                     NOT NULL REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    journey_id          UUID                     NOT NULL REFERENCES agent_requirement_journeys(id) ON DELETE RESTRICT,
    change_set_id       UUID                     NOT NULL UNIQUE REFERENCES agent_requirement_change_sets(id) ON DELETE RESTRICT,
    approval_id         UUID                     NOT NULL REFERENCES agent_requirement_publication_approvals(approval_id) ON DELETE RESTRICT,
    idempotency_key     VARCHAR(160)             NOT NULL UNIQUE,
    request_hash        CHAR(64)                 NOT NULL,
    request_json        TEXT                     NOT NULL,
    tenant_id           VARCHAR(120)             NOT NULL,
    project_id          UUID                     NOT NULL,
    session_id          UUID                     NOT NULL,
    claim_owner         VARCHAR(160),
    claim_token         UUID,
    claim_until         TIMESTAMP WITH TIME ZONE,
    available_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    attempt_count       INTEGER                  NOT NULL DEFAULT 0,
    last_error          TEXT,
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_agent_requirement_publication_hash CHECK (request_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_agent_requirement_publication_claim CHECK (
        (claim_owner IS NULL AND claim_token IS NULL AND claim_until IS NULL)
        OR (claim_owner IS NOT NULL AND claim_token IS NOT NULL AND claim_until IS NOT NULL)
    ),
    CONSTRAINT chk_agent_requirement_publication_attempt CHECK (attempt_count >= 0)
);

CREATE INDEX IF NOT EXISTS idx_agent_requirement_tms_publication_recovery
    ON agent_requirement_tms_publications(available_at, created_at)
    WHERE claim_token IS NULL;

CREATE TABLE IF NOT EXISTS agent_requirement_tms_publication_receipts
(
    receipt_id          UUID PRIMARY KEY,
    publication_id      UUID                     NOT NULL UNIQUE
        REFERENCES agent_requirement_tms_publications(publication_id) ON DELETE RESTRICT,
    journey_id          UUID                     NOT NULL REFERENCES agent_requirement_journeys(id) ON DELETE RESTRICT,
    change_set_id       UUID                     NOT NULL REFERENCES agent_requirement_change_sets(id) ON DELETE RESTRICT,
    idempotency_key     VARCHAR(160)             NOT NULL,
    request_hash        CHAR(64)                 NOT NULL,
    server_id           VARCHAR(160)             NOT NULL,
    server_receipt_id   VARCHAR(200)             NOT NULL,
    published_cases_json TEXT                    NOT NULL,
    confirmed_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    confirmation_hash   CHAR(64)                 NOT NULL,
    confirmation_json   TEXT                     NOT NULL,
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_agent_requirement_tms_server_receipt UNIQUE (server_id, server_receipt_id),
    CONSTRAINT chk_agent_requirement_tms_receipt_hashes CHECK (
        request_hash ~ '^[0-9a-f]{64}$' AND confirmation_hash ~ '^[0-9a-f]{64}$'
    )
);

CREATE OR REPLACE FUNCTION reject_agent_requirement_journey_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION '% is append-only', TG_TABLE_NAME USING ERRCODE = '23514';
END;
$$;

DO $$
DECLARE
    table_name TEXT;
BEGIN
    FOREACH table_name IN ARRAY ARRAY[
        'agent_requirement_journeys',
        'agent_requirement_change_sets',
        'agent_requirement_journey_events',
        'agent_requirement_publication_approvals',
        'agent_requirement_tms_publication_receipts'
    ]
    LOOP
        EXECUTE FORMAT('DROP TRIGGER IF EXISTS trg_agent_requirement_append_update ON %I', table_name);
        EXECUTE FORMAT(
            'CREATE TRIGGER trg_agent_requirement_append_update BEFORE UPDATE ON %I '
            'FOR EACH ROW EXECUTE FUNCTION reject_agent_requirement_journey_mutation()', table_name);
        EXECUTE FORMAT('DROP TRIGGER IF EXISTS trg_agent_requirement_append_delete ON %I', table_name);
        EXECUTE FORMAT(
            'CREATE TRIGGER trg_agent_requirement_append_delete BEFORE DELETE ON %I '
            'FOR EACH ROW EXECUTE FUNCTION reject_agent_requirement_journey_mutation()', table_name);
    END LOOP;
END;
$$;

CREATE OR REPLACE FUNCTION guard_agent_requirement_publication_request()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'TMS publication request cannot be deleted' USING ERRCODE = '23514';
    END IF;
    IF OLD.publication_id <> NEW.publication_id
       OR OLD.workspace_id <> NEW.workspace_id
       OR OLD.journey_id <> NEW.journey_id
       OR OLD.change_set_id <> NEW.change_set_id
       OR OLD.approval_id <> NEW.approval_id
       OR OLD.idempotency_key <> NEW.idempotency_key
       OR OLD.request_hash <> NEW.request_hash
       OR OLD.request_json <> NEW.request_json
       OR OLD.tenant_id <> NEW.tenant_id
       OR OLD.project_id <> NEW.project_id
       OR OLD.session_id <> NEW.session_id
       OR OLD.created_at <> NEW.created_at THEN
        RAISE EXCEPTION 'TMS publication request payload is immutable' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_agent_requirement_publication_guard
    ON agent_requirement_tms_publications;
CREATE TRIGGER trg_agent_requirement_publication_guard
    BEFORE UPDATE OR DELETE ON agent_requirement_tms_publications
    FOR EACH ROW EXECUTE FUNCTION guard_agent_requirement_publication_request();

CREATE OR REPLACE FUNCTION prepare_agent_requirement_journey(
    p_journey_id UUID,
    p_workspace_id UUID,
    p_request_key VARCHAR,
    p_preparation_hash VARCHAR,
    p_preparation_json TEXT,
    p_tenant_id VARCHAR,
    p_project_id UUID,
    p_session_id UUID,
    p_created_by VARCHAR
)
RETURNS TABLE(
    journey_id UUID,
    journey_state VARCHAR,
    created_new BOOLEAN,
    change_set_id UUID,
    change_set_hash VARCHAR
)
LANGUAGE plpgsql
AS $$
DECLARE
    payload JSONB;
    requirement_document JSONB;
    risks_document JSONB;
    plan_document JSONB;
    change_document JSONB;
    candidates JSONB;
    duplicate_scan JSONB;
    quality_reviews JSONB;
    workspace_record agent_task_workspaces%ROWTYPE;
    board_record agent_runtime_task_boards%ROWTYPE;
    existing_record agent_requirement_journeys%ROWTYPE;
    existing_change agent_requirement_change_sets%ROWTYPE;
    v_state VARCHAR;
    v_requirement_id UUID;
    v_requirement_hash VARCHAR;
    v_requirement_json TEXT;
    v_change_set_id UUID;
    v_change_set_hash VARCHAR;
    v_change_set_json TEXT;
    v_plan_id UUID;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
BEGIN
    IF p_journey_id IS NULL OR p_workspace_id IS NULL
       OR p_project_id IS NULL OR p_session_id IS NULL
       OR p_journey_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR p_workspace_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR p_project_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR p_session_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR NULLIF(BTRIM(p_request_key), '') IS NULL OR LENGTH(BTRIM(p_request_key)) > 160
       OR NULLIF(BTRIM(p_tenant_id), '') IS NULL OR LENGTH(BTRIM(p_tenant_id)) > 120
       OR NULLIF(BTRIM(p_created_by), '') IS NULL OR LENGTH(BTRIM(p_created_by)) > 160
       OR p_preparation_hash IS NULL OR p_preparation_hash !~ '^[0-9a-f]{64}$'
       OR p_preparation_json IS NULL OR octet_length(p_preparation_json) > 1048576
       OR encode(digest(convert_to(p_preparation_json, 'UTF8'), 'sha256'), 'hex')
            <> p_preparation_hash THEN
        RAISE EXCEPTION 'J1 preparation command is incomplete or has an invalid digest'
            USING ERRCODE = '22023';
    END IF;

    PERFORM pg_advisory_xact_lock(
        hashtextextended(p_workspace_id::TEXT || ':' || BTRIM(p_request_key), 411));

    SELECT * INTO existing_record
    FROM agent_requirement_journeys journey
    WHERE journey.workspace_id = p_workspace_id
      AND journey.request_key = BTRIM(p_request_key);
    IF FOUND THEN
        IF existing_record.id <> p_journey_id
           OR existing_record.preparation_hash <> p_preparation_hash
           OR existing_record.tenant_id <> BTRIM(p_tenant_id)
           OR existing_record.project_id <> p_project_id
           OR existing_record.session_id <> p_session_id
           OR existing_record.created_by <> BTRIM(p_created_by) THEN
            RAISE EXCEPTION 'J1 preparation key is bound to different input'
                USING ERRCODE = '23505';
        END IF;
        SELECT * INTO existing_change
        FROM agent_requirement_change_sets item
        WHERE item.journey_id = existing_record.id;
        RETURN QUERY SELECT
            existing_record.id,
            existing_record.initial_state,
            FALSE,
            existing_change.id,
            existing_change.change_set_hash::VARCHAR;
        RETURN;
    END IF;

    SELECT * INTO workspace_record
    FROM agent_task_workspaces workspace
    WHERE workspace.id = p_workspace_id
    FOR SHARE;
    IF NOT FOUND OR workspace_record.task_board_id IS NULL
       OR workspace_record.status NOT IN ('READY', 'RUNNING') THEN
        RAISE EXCEPTION 'J1 workspace or its bound task board is unavailable'
            USING ERRCODE = '55000';
    END IF;

    SELECT * INTO board_record
    FROM agent_runtime_task_boards board
    WHERE board.id = workspace_record.task_board_id
    FOR SHARE;
    IF NOT FOUND
       OR board_record.tenant_id IS DISTINCT FROM BTRIM(p_tenant_id)
       OR board_record.project_id IS DISTINCT FROM p_project_id
       OR board_record.session_id IS DISTINCT FROM p_session_id
       OR board_record.workspace_id IS DISTINCT FROM p_workspace_id::TEXT THEN
        RAISE EXCEPTION 'J1 workspace task-board scope differs or is incomplete'
            USING ERRCODE = '42501';
    END IF;

    BEGIN
        payload := p_preparation_json::JSONB;
    EXCEPTION WHEN OTHERS THEN
        RAISE EXCEPTION 'J1 preparation payload is not JSON' USING ERRCODE = '22023';
    END;
    IF jsonb_typeof(payload) IS DISTINCT FROM 'object'
       OR payload->>'schemaVersion' IS DISTINCT FROM 'j1-requirement-v1'
       OR NOT (payload ?& ARRAY[
            'schemaVersion', 'journeyId', 'workspaceId', 'requestKey',
            'tenantId', 'projectId', 'sessionId', 'createdBy', 'state',
            'clarificationQuestions', 'blockers', 'requirementId', 'requirementHash',
            'requirementJson', 'risksJson', 'planJson', 'candidatesJson',
            'duplicateScanJson', 'qualityReviewsJson',
            'changeSetId', 'changeSetHash', 'changeSetJson'
       ])
       OR payload->>'journeyId' IS DISTINCT FROM p_journey_id::TEXT
       OR payload->>'workspaceId' IS DISTINCT FROM p_workspace_id::TEXT
       OR payload->>'requestKey' IS DISTINCT FROM BTRIM(p_request_key)
       OR payload->>'tenantId' IS DISTINCT FROM BTRIM(p_tenant_id)
       OR payload->>'projectId' IS DISTINCT FROM p_project_id::TEXT
       OR payload->>'sessionId' IS DISTINCT FROM p_session_id::TEXT
       OR payload->>'createdBy' IS DISTINCT FROM BTRIM(p_created_by)
       OR jsonb_typeof(payload->'clarificationQuestions') IS DISTINCT FROM 'array'
       OR jsonb_typeof(payload->'blockers') IS DISTINCT FROM 'array' THEN
        RAISE EXCEPTION 'J1 preparation payload has an unsupported shape or scope'
            USING ERRCODE = '22023';
    END IF;

    v_state := payload->>'state';
    IF v_state NOT IN (
        'NEEDS_CLARIFICATION', 'DUPLICATE_REVIEW_REQUIRED',
        'QUALITY_BLOCKED', 'READY_FOR_APPROVAL'
    ) THEN
        RAISE EXCEPTION 'J1 preparation state is unsupported' USING ERRCODE = '22023';
    END IF;

    BEGIN
        v_requirement_id := (payload->>'requirementId')::UUID;
        v_requirement_hash := LOWER(payload->>'requirementHash');
        v_requirement_json := payload->>'requirementJson';
        requirement_document := v_requirement_json::JSONB;
        risks_document := (payload->>'risksJson')::JSONB;
        plan_document := (payload->>'planJson')::JSONB;
        candidates := (payload->>'candidatesJson')::JSONB;
        duplicate_scan := (payload->>'duplicateScanJson')::JSONB;
        quality_reviews := (payload->>'qualityReviewsJson')::JSONB;
    EXCEPTION WHEN OTHERS THEN
        RAISE EXCEPTION 'J1 preparation contains an invalid typed document'
            USING ERRCODE = '22023';
    END;
    IF v_requirement_id IS NULL
       OR v_requirement_hash !~ '^[0-9a-f]{64}$'
       OR encode(digest(convert_to(v_requirement_json, 'UTF8'), 'sha256'), 'hex')
            <> v_requirement_hash
       OR jsonb_typeof(requirement_document) IS DISTINCT FROM 'object'
       OR requirement_document->>'requirementId' IS DISTINCT FROM v_requirement_id::TEXT
       OR jsonb_typeof(requirement_document->'acceptanceCriteria') IS DISTINCT FROM 'array'
       OR jsonb_typeof(requirement_document->'openQuestions') IS DISTINCT FROM 'array'
       OR jsonb_typeof(risks_document) IS DISTINCT FROM 'array'
       OR jsonb_typeof(plan_document) IS DISTINCT FROM 'object'
       OR plan_document->>'requirementId' IS DISTINCT FROM v_requirement_id::TEXT
       OR jsonb_typeof(plan_document->'coverageTargets') IS DISTINCT FROM 'array'
       OR jsonb_typeof(candidates) IS DISTINCT FROM 'array'
       OR jsonb_array_length(candidates) > 1000
       OR jsonb_typeof(duplicate_scan) IS DISTINCT FROM 'object'
       OR jsonb_typeof(duplicate_scan->'scannedCandidateIds') IS DISTINCT FROM 'array'
       OR jsonb_typeof(duplicate_scan->'findings') IS DISTINCT FROM 'array'
       OR jsonb_typeof(quality_reviews) IS DISTINCT FROM 'array' THEN
        RAISE EXCEPTION 'J1 requirement, duplicate scan, or quality review is invalid'
            USING ERRCODE = '22023';
    END IF;

    IF v_state = 'NEEDS_CLARIFICATION' THEN
        IF jsonb_array_length(payload->'clarificationQuestions') = 0
           OR NOT (
                jsonb_array_length(requirement_document->'acceptanceCriteria') = 0
                OR jsonb_array_length(requirement_document->'openQuestions') > 0
                OR EXISTS (
                    SELECT 1
                    FROM jsonb_array_elements(requirement_document->'acceptanceCriteria') criterion(value)
                    WHERE criterion.value->'verifiable' IS DISTINCT FROM 'true'::JSONB
                )
           ) THEN
            RAISE EXCEPTION 'NEEDS_CLARIFICATION requires explicit questions'
                USING ERRCODE = '22023';
        END IF;
    ELSIF jsonb_array_length(payload->'blockers') = 0 AND v_state <> 'READY_FOR_APPROVAL' THEN
        RAISE EXCEPTION 'Blocked J1 preparation requires explicit blockers'
            USING ERRCODE = '22023';
    END IF;

    IF v_state = 'READY_FOR_APPROVAL' THEN
        BEGIN
            v_change_set_id := (payload->>'changeSetId')::UUID;
            v_change_set_hash := LOWER(payload->>'changeSetHash');
            v_change_set_json := payload->>'changeSetJson';
            change_document := v_change_set_json::JSONB;
            v_plan_id := (change_document->>'planId')::UUID;
        EXCEPTION WHEN OTHERS THEN
            RAISE EXCEPTION 'J1 change set is not a valid typed document'
                USING ERRCODE = '22023';
        END;
        IF v_change_set_id IS NULL
           OR v_change_set_id = '00000000-0000-0000-0000-000000000000'::UUID
           OR v_change_set_hash !~ '^[0-9a-f]{64}$'
           OR encode(digest(convert_to(v_change_set_json, 'UTF8'), 'sha256'), 'hex')
                <> v_change_set_hash
           OR jsonb_typeof(change_document) IS DISTINCT FROM 'object'
           OR change_document->>'changeSetId' IS DISTINCT FROM v_change_set_id::TEXT
           OR change_document->>'requirementId' IS DISTINCT FROM v_requirement_id::TEXT
           OR jsonb_typeof(change_document->'operations') IS DISTINCT FROM 'array'
           OR jsonb_array_length(change_document->'operations') = 0 THEN
            RAISE EXCEPTION 'J1 ready change set has an invalid identity or digest'
                USING ERRCODE = '22023';
        END IF;

        IF jsonb_array_length(requirement_document->'acceptanceCriteria') = 0
           OR jsonb_array_length(requirement_document->'openQuestions') > 0
           OR EXISTS (
                SELECT 1
                FROM jsonb_array_elements(requirement_document->'acceptanceCriteria') criterion(value)
                WHERE criterion.value->'verifiable' IS DISTINCT FROM 'true'::JSONB
                   OR NOT EXISTS (
                        SELECT 1
                        FROM jsonb_array_elements(plan_document->'coverageTargets') target(value)
                        WHERE target.value->>'type' = 'ACCEPTANCE_CRITERION'
                          AND target.value->>'referenceId' = criterion.value->>'criterionId'
                   )
                   OR NOT EXISTS (
                        SELECT 1
                        FROM jsonb_array_elements(candidates) candidate(value)
                        WHERE candidate.value->'criterionIds' ? (criterion.value->>'criterionId')
                   )
           )
           OR EXISTS (
                SELECT 1
                FROM jsonb_array_elements(risks_document) risk(value)
                WHERE risk.value->>'level' IN ('HIGH', 'CRITICAL')
                  AND (
                    NOT EXISTS (
                        SELECT 1
                        FROM jsonb_array_elements(plan_document->'coverageTargets') target(value)
                        WHERE target.value->>'type' = 'RISK'
                          AND target.value->>'referenceId' = risk.value->>'riskId'
                    )
                    OR NOT EXISTS (
                        SELECT 1
                        FROM jsonb_array_elements(candidates) candidate(value)
                        WHERE candidate.value->'riskIds' ? (risk.value->>'riskId')
                    )
                  )
           ) THEN
            RAISE EXCEPTION 'J1 ready change set does not cover every criterion and high risk'
                USING ERRCODE = '22023';
        END IF;

        BEGIN
            IF jsonb_array_length(candidates) <>
               (SELECT COUNT(DISTINCT candidate.value->>'testCaseId')
                FROM jsonb_array_elements(candidates) candidate(value))
               OR jsonb_array_length(candidates) <>
                  jsonb_array_length(duplicate_scan->'scannedCandidateIds')
               OR EXISTS (
                    SELECT 1
                    FROM jsonb_array_elements(candidates) candidate(value)
                    WHERE NOT (duplicate_scan->'scannedCandidateIds' ? (candidate.value->>'testCaseId'))
               )
               OR EXISTS (
                    SELECT 1
                    FROM jsonb_array_elements(duplicate_scan->'findings') finding(value)
                    WHERE finding.value->>'decision' = 'NEEDS_REVIEW'
                       OR finding.value->>'decision' NOT IN (
                            'SKIP_AS_DUPLICATE', 'MERGE_WITH_EXISTING',
                            'KEEP_SEPARATE', 'NEEDS_REVIEW'
                       )
                       OR (
                            finding.value->>'kind' = 'EXACT'
                            AND (finding.value->>'similarityBasisPoints')::INTEGER < 9500
                       )
                       OR (
                            finding.value->>'decision' IN (
                                'SKIP_AS_DUPLICATE', 'MERGE_WITH_EXISTING'
                            )
                            AND (finding.value->>'similarityBasisPoints')::INTEGER < 7500
                       )
                       OR (
                            finding.value->>'decision' = 'KEEP_SEPARATE'
                            AND (
                                finding.value->>'kind' = 'EXACT'
                                OR (finding.value->>'similarityBasisPoints')::INTEGER >= 9000
                            )
                       )
               )
               OR (SELECT COUNT(DISTINCT finding.value->>'candidateCaseId')
                   FROM jsonb_array_elements(duplicate_scan->'findings') finding(value))
                  <> jsonb_array_length(duplicate_scan->'findings')
               OR (SELECT COUNT(DISTINCT review.value->>'candidateCaseId')
                   FROM jsonb_array_elements(quality_reviews) review(value))
                  <> jsonb_array_length(quality_reviews)
               OR jsonb_array_length(change_document->'operations') <>
                  jsonb_array_length(candidates)
               OR (SELECT COUNT(DISTINCT operation.value->>'candidateCaseId')
                   FROM jsonb_array_elements(change_document->'operations') operation(value))
                  <> jsonb_array_length(change_document->'operations')
               OR NOT EXISTS (
                    SELECT 1 FROM jsonb_array_elements(change_document->'operations') operation(value)
                    WHERE operation.value->>'action' IN ('CREATE', 'UPDATE')
               )
               OR EXISTS (
                    SELECT 1
                    FROM jsonb_array_elements(change_document->'operations') operation(value)
                    WHERE operation.value->>'action' NOT IN ('CREATE', 'UPDATE', 'SKIP_DUPLICATE')
                       OR (
                            operation.value->>'action' = 'CREATE'
                            AND coalesce(operation.value->>'targetTmsCaseId', '') <> ''
                       )
                       OR (
                            operation.value->>'action' IN ('UPDATE', 'SKIP_DUPLICATE')
                            AND NULLIF(BTRIM(operation.value->>'targetTmsCaseId'), '') IS NULL
                       )
                       OR NOT EXISTS (
                            SELECT 1 FROM jsonb_array_elements(candidates) candidate(value)
                            WHERE candidate.value->>'testCaseId' = operation.value->>'candidateCaseId'
                       )
                       OR (
                            operation.value->>'action' IN ('CREATE', 'UPDATE')
                            AND NOT EXISTS (
                                SELECT 1
                                FROM jsonb_array_elements(quality_reviews) review(value)
                                WHERE review.value->>'candidateCaseId' = operation.value->>'candidateCaseId'
                                  AND review.value->>'verdict' = 'PASSED'
                                  AND (review.value->>'clarity')::INTEGER >= 70
                                  AND (review.value->>'atomicity')::INTEGER >= 70
                                  AND (review.value->>'verifiability')::INTEGER >= 70
                                  AND (review.value->>'traceability')::INTEGER >= 70
                                  AND (review.value->>'dataCoverage')::INTEGER >= 70
                                  AND (
                                      (review.value->>'clarity')::INTEGER
                                      + (review.value->>'atomicity')::INTEGER
                                      + (review.value->>'verifiability')::INTEGER
                                      + (review.value->>'traceability')::INTEGER
                                      + (review.value->>'dataCoverage')::INTEGER
                                  ) / 5 >= 80
                            )
                       )
               ) THEN
                RAISE EXCEPTION 'J1 duplicate or quality gate did not pass'
                    USING ERRCODE = '22023';
            END IF;
        EXCEPTION
            WHEN SQLSTATE '22023' THEN RAISE;
            WHEN OTHERS THEN
                RAISE EXCEPTION 'J1 duplicate or quality evidence contains invalid typed values'
                    USING ERRCODE = '22023';
        END;
    ELSE
        IF coalesce(payload->>'changeSetId', '') <> ''
           OR coalesce(payload->>'changeSetHash', '') <> ''
           OR coalesce(payload->>'changeSetJson', '') <> '' THEN
            RAISE EXCEPTION 'Blocked J1 preparation cannot contain a publishable change set'
                USING ERRCODE = '22023';
        END IF;
    END IF;

    INSERT INTO agent_requirement_journeys(
        id, workspace_id, request_key, tenant_id, project_id, session_id,
        requirement_id, requirement_hash, requirement_json,
        preparation_hash, preparation_json, initial_state, created_by, created_at
    ) VALUES (
        p_journey_id, p_workspace_id, BTRIM(p_request_key), BTRIM(p_tenant_id),
        p_project_id, p_session_id, v_requirement_id, v_requirement_hash,
        v_requirement_json, p_preparation_hash, p_preparation_json,
        v_state, BTRIM(p_created_by), database_now
    );

    IF v_state = 'READY_FOR_APPROVAL' THEN
        INSERT INTO agent_requirement_change_sets(
            id, journey_id, requirement_id, plan_id, change_set_hash, change_set_json, created_at
        ) VALUES (
            v_change_set_id, p_journey_id, v_requirement_id, v_plan_id,
            v_change_set_hash, v_change_set_json, database_now
        );
    END IF;

    INSERT INTO agent_requirement_journey_events(
        event_id, journey_id, state, event_type, change_set_id, details_json, created_at
    ) VALUES (
        gen_random_uuid(), p_journey_id, v_state, 'J1_PREPARATION_RECORDED',
        v_change_set_id,
        jsonb_build_object(
            'preparationHash', p_preparation_hash,
            'requirementHash', v_requirement_hash,
            'clarificationQuestions', payload->'clarificationQuestions',
            'blockers', payload->'blockers'
        )::TEXT,
        database_now
    );

    RETURN QUERY SELECT
        p_journey_id, v_state, TRUE, v_change_set_id, v_change_set_hash;
END;
$$;

CREATE OR REPLACE FUNCTION approve_agent_requirement_change_set(
    p_approval_hash VARCHAR,
    p_approval_json TEXT
)
RETURNS TABLE(approval_id UUID, accepted_new BOOLEAN, journey_state VARCHAR)
LANGUAGE plpgsql
AS $$
DECLARE
    document JSONB;
    claim JSONB;
    scope JSONB;
    v_approval_id UUID;
    v_workspace_id UUID;
    v_journey_id UUID;
    v_change_set_id UUID;
    v_change_set_hash VARCHAR;
    v_tenant_id VARCHAR;
    v_project_id UUID;
    v_session_id UUID;
    v_authority_id VARCHAR;
    v_approved_by VARCHAR;
    v_token_hash VARCHAR;
    v_approved_at TIMESTAMP WITH TIME ZONE;
    v_expires_at TIMESTAMP WITH TIME ZONE;
    v_verifier_id VARCHAR;
    v_evidence_hash VARCHAR;
    v_verified_at TIMESTAMP WITH TIME ZONE;
    journey_record agent_requirement_journeys%ROWTYPE;
    change_record agent_requirement_change_sets%ROWTYPE;
    existing_record agent_requirement_publication_approvals%ROWTYPE;
    latest_state VARCHAR;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
BEGIN
    IF p_approval_hash IS NULL OR p_approval_hash !~ '^[0-9a-f]{64}$'
       OR p_approval_json IS NULL OR octet_length(p_approval_json) > 262144
       OR encode(digest(convert_to(p_approval_json, 'UTF8'), 'sha256'), 'hex')
            <> p_approval_hash THEN
        RAISE EXCEPTION 'J1 server approval digest is invalid' USING ERRCODE = '22023';
    END IF;
    BEGIN
        document := p_approval_json::JSONB;
        claim := document->'claim';
        scope := claim->'scope';
        v_approval_id := (claim->>'approvalId')::UUID;
        v_workspace_id := (claim->>'workspaceId')::UUID;
        v_journey_id := (claim->>'journeyId')::UUID;
        v_change_set_id := (claim->>'changeSetId')::UUID;
        v_change_set_hash := LOWER(claim->>'changeSetHash');
        v_tenant_id := BTRIM(scope->>'tenantId');
        v_project_id := (scope->>'projectId')::UUID;
        v_session_id := (scope->>'sessionId')::UUID;
        v_authority_id := BTRIM(claim->>'authorityId');
        v_approved_by := BTRIM(claim->>'approvedBy');
        v_token_hash := LOWER(claim->>'approvalTokenHash');
        v_approved_at := (claim->>'approvedAt')::TIMESTAMP WITH TIME ZONE;
        v_expires_at := (claim->>'expiresAt')::TIMESTAMP WITH TIME ZONE;
        v_verifier_id := BTRIM(document->>'verifierId');
        v_evidence_hash := LOWER(document->>'verificationEvidenceHash');
        v_verified_at := (document->>'verifiedAt')::TIMESTAMP WITH TIME ZONE;
    EXCEPTION WHEN OTHERS THEN
        RAISE EXCEPTION 'J1 server approval contains invalid typed values'
            USING ERRCODE = '22023';
    END;
    IF jsonb_typeof(document) IS DISTINCT FROM 'object'
       OR jsonb_typeof(claim) IS DISTINCT FROM 'object'
       OR jsonb_typeof(scope) IS DISTINCT FROM 'object'
       OR v_approval_id IS NULL OR v_workspace_id IS NULL OR v_journey_id IS NULL
       OR v_change_set_id IS NULL OR v_project_id IS NULL OR v_session_id IS NULL
       OR v_change_set_hash !~ '^[0-9a-f]{64}$'
       OR v_token_hash !~ '^[0-9a-f]{64}$'
       OR v_evidence_hash !~ '^[0-9a-f]{64}$'
       OR NULLIF(v_tenant_id, '') IS NULL OR LENGTH(v_tenant_id) > 120
       OR NULLIF(v_authority_id, '') IS NULL OR LENGTH(v_authority_id) > 160
       OR NULLIF(v_approved_by, '') IS NULL OR LENGTH(v_approved_by) > 160
       OR NULLIF(v_verifier_id, '') IS NULL OR LENGTH(v_verifier_id) > 160
       OR v_approved_at IS NULL OR v_expires_at IS NULL OR v_verified_at IS NULL THEN
        RAISE EXCEPTION 'J1 server approval has an unsupported shape'
            USING ERRCODE = '22023';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(v_change_set_id::TEXT, 411));

    SELECT * INTO existing_record
    FROM agent_requirement_publication_approvals approval
    WHERE approval.change_set_id = v_change_set_id;
    IF FOUND THEN
        IF existing_record.approval_id <> v_approval_id
           OR existing_record.approval_hash <> p_approval_hash THEN
            RAISE EXCEPTION 'J1 change set already has a different server approval'
                USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing_record.approval_id, FALSE, 'APPROVED'::VARCHAR;
        RETURN;
    END IF;

    IF v_approved_at > database_now + INTERVAL '30 seconds'
       OR v_verified_at > database_now + INTERVAL '30 seconds'
       OR v_expires_at <= database_now THEN
        RAISE EXCEPTION 'J1 server approval is invalid or expired'
            USING ERRCODE = 'P4111';
    END IF;

    SELECT * INTO journey_record
    FROM agent_requirement_journeys journey
    WHERE journey.id = v_journey_id;
    SELECT * INTO change_record
    FROM agent_requirement_change_sets change_set
    WHERE change_set.id = v_change_set_id AND change_set.journey_id = v_journey_id;
    SELECT event.state INTO latest_state
    FROM agent_requirement_journey_events event
    WHERE event.journey_id = v_journey_id
    ORDER BY event.sequence_no DESC LIMIT 1;
    IF journey_record.id IS NULL OR change_record.id IS NULL
       OR latest_state <> 'READY_FOR_APPROVAL'
       OR journey_record.workspace_id <> v_workspace_id
       OR journey_record.tenant_id <> v_tenant_id
       OR journey_record.project_id <> v_project_id
       OR journey_record.session_id <> v_session_id
       OR change_record.change_set_hash <> v_change_set_hash THEN
        RAISE EXCEPTION 'J1 change set is absent, changed, or not ready for approval'
            USING ERRCODE = '55001';
    END IF;

    INSERT INTO agent_requirement_publication_approvals(
        approval_id, workspace_id, journey_id, change_set_id, change_set_hash,
        tenant_id, project_id, session_id, authority_id, approved_by,
        approval_token_hash, approved_at, expires_at, verifier_id,
        verification_evidence_hash, verified_at, approval_hash, approval_json, created_at
    ) VALUES (
        v_approval_id, v_workspace_id, v_journey_id, v_change_set_id, v_change_set_hash,
        v_tenant_id, v_project_id, v_session_id, v_authority_id, v_approved_by,
        v_token_hash, v_approved_at, v_expires_at, v_verifier_id,
        v_evidence_hash, v_verified_at, p_approval_hash, p_approval_json, database_now
    );

    INSERT INTO agent_requirement_journey_events(
        event_id, journey_id, state, event_type, change_set_id, approval_id,
        details_json, created_at
    ) VALUES (
        gen_random_uuid(), v_journey_id, 'APPROVED', 'J1_SERVER_APPROVAL_VERIFIED',
        v_change_set_id, v_approval_id,
        jsonb_build_object(
            'authorityId', v_authority_id,
            'approvalHash', p_approval_hash,
            'expiresAt', v_expires_at
        )::TEXT,
        database_now
    );

    RETURN QUERY SELECT v_approval_id, TRUE, 'APPROVED'::VARCHAR;
END;
$$;

CREATE OR REPLACE FUNCTION claim_agent_requirement_tms_publication(
    p_publication_id UUID,
    p_workspace_id UUID,
    p_journey_id UUID,
    p_change_set_id UUID,
    p_idempotency_key VARCHAR,
    p_request_hash VARCHAR,
    p_request_json TEXT,
    p_tenant_id VARCHAR,
    p_project_id UUID,
    p_session_id UUID,
    p_claim_owner VARCHAR,
    p_lease_seconds INTEGER
)
RETURNS TABLE(
    publication_id UUID,
    claim_status VARCHAR,
    claim_token UUID,
    confirmation_json TEXT
)
LANGUAGE plpgsql
AS $$
DECLARE
    request_document JSONB;
    stored_change JSONB;
    stored_candidates JSONB;
    journey_record agent_requirement_journeys%ROWTYPE;
    change_record agent_requirement_change_sets%ROWTYPE;
    approval_record agent_requirement_publication_approvals%ROWTYPE;
    publication_record agent_requirement_tms_publications%ROWTYPE;
    receipt_record agent_requirement_tms_publication_receipts%ROWTYPE;
    latest_state VARCHAR;
    expected_key VARCHAR;
    next_token UUID;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
BEGIN
    IF p_publication_id IS NULL OR p_workspace_id IS NULL OR p_journey_id IS NULL
       OR p_change_set_id IS NULL OR p_project_id IS NULL OR p_session_id IS NULL
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL OR LENGTH(BTRIM(p_idempotency_key)) > 160
       OR NULLIF(BTRIM(p_tenant_id), '') IS NULL OR LENGTH(BTRIM(p_tenant_id)) > 120
       OR NULLIF(BTRIM(p_claim_owner), '') IS NULL OR LENGTH(BTRIM(p_claim_owner)) > 160
       OR p_request_hash IS NULL OR p_request_hash !~ '^[0-9a-f]{64}$'
       OR p_request_json IS NULL OR octet_length(p_request_json) > 1048576
       OR encode(digest(convert_to(p_request_json, 'UTF8'), 'sha256'), 'hex') <> p_request_hash
       OR p_lease_seconds IS NULL OR p_lease_seconds NOT BETWEEN 5 AND 3600 THEN
        RAISE EXCEPTION 'J1 TMS publication claim is incomplete or invalid'
            USING ERRCODE = '22023';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(BTRIM(p_idempotency_key), 411));

    SELECT * INTO journey_record
    FROM agent_requirement_journeys journey
    WHERE journey.id = p_journey_id;
    SELECT * INTO change_record
    FROM agent_requirement_change_sets change_set
    WHERE change_set.id = p_change_set_id AND change_set.journey_id = p_journey_id;
    SELECT * INTO approval_record
    FROM agent_requirement_publication_approvals approval
    WHERE approval.change_set_id = p_change_set_id;
    SELECT event.state INTO latest_state
    FROM agent_requirement_journey_events event
    WHERE event.journey_id = p_journey_id
    ORDER BY event.sequence_no DESC LIMIT 1;
    IF journey_record.id IS NULL OR change_record.id IS NULL OR approval_record.approval_id IS NULL
       OR journey_record.workspace_id <> p_workspace_id
       OR journey_record.tenant_id <> BTRIM(p_tenant_id)
       OR journey_record.project_id <> p_project_id
       OR journey_record.session_id <> p_session_id
       OR latest_state NOT IN ('APPROVED', 'PUBLISHING', 'PUBLISHED') THEN
        RAISE EXCEPTION 'J1 publication requires an unexpired exact server approval'
            USING ERRCODE = 'P4111';
    END IF;

    expected_key := 'j1-tms:' || p_workspace_id::TEXT || ':' || p_journey_id::TEXT || ':'
        || p_change_set_id::TEXT || ':' || substring(change_record.change_set_hash, 1, 16);
    IF BTRIM(p_idempotency_key) <> expected_key THEN
        RAISE EXCEPTION 'J1 publication idempotency key is not exact'
            USING ERRCODE = '22023';
    END IF;

    BEGIN
        request_document := p_request_json::JSONB;
        stored_change := change_record.change_set_json::JSONB;
        stored_candidates := (journey_record.preparation_json::JSONB->>'candidatesJson')::JSONB;
    EXCEPTION WHEN OTHERS THEN
        RAISE EXCEPTION 'J1 publication request or stored snapshot is invalid JSON'
            USING ERRCODE = '22023';
    END;
    IF jsonb_typeof(request_document) IS DISTINCT FROM 'object'
       OR request_document->>'schemaVersion' IS DISTINCT FROM 'j1-tms-publication-v1'
       OR request_document->>'publicationId' IS DISTINCT FROM p_publication_id::TEXT
       OR request_document->>'workspaceId' IS DISTINCT FROM p_workspace_id::TEXT
       OR request_document->>'journeyId' IS DISTINCT FROM p_journey_id::TEXT
       OR request_document->>'changeSetId' IS DISTINCT FROM p_change_set_id::TEXT
       OR request_document->>'changeSetHash' IS DISTINCT FROM change_record.change_set_hash
       OR request_document->>'changeSetJson' IS DISTINCT FROM change_record.change_set_json
       OR request_document->>'tenantId' IS DISTINCT FROM BTRIM(p_tenant_id)
       OR request_document->>'projectId' IS DISTINCT FROM p_project_id::TEXT
       OR request_document->>'sessionId' IS DISTINCT FROM p_session_id::TEXT
       OR request_document->>'idempotencyKey' IS DISTINCT FROM expected_key
       OR jsonb_typeof(request_document->'operations') IS DISTINCT FROM 'array'
       OR jsonb_typeof(request_document->'testCases') IS DISTINCT FROM 'array'
       OR jsonb_array_length(request_document->'operations') = 0
       OR jsonb_array_length(request_document->'operations') <>
          jsonb_array_length(request_document->'testCases') THEN
        RAISE EXCEPTION 'J1 publication request differs from the approved change set or scope'
            USING ERRCODE = '22023';
    END IF;

    IF (SELECT COUNT(*) FROM jsonb_array_elements(stored_change->'operations') operation(value)
        WHERE operation.value->>'action' IN ('CREATE', 'UPDATE')) <>
       jsonb_array_length(request_document->'operations')
       OR EXISTS (
            SELECT 1
            FROM jsonb_array_elements(request_document->'operations') operation(value)
            WHERE operation.value->>'action' NOT IN ('CREATE', 'UPDATE')
               OR NOT EXISTS (
                    SELECT 1 FROM jsonb_array_elements(stored_change->'operations') stored(value)
                    WHERE stored.value->>'candidateCaseId' = operation.value->>'candidateCaseId'
                      AND stored.value->>'action' = operation.value->>'action'
                      AND stored.value = operation.value
               )
       )
       OR EXISTS (
            SELECT 1
            FROM jsonb_array_elements(request_document->'testCases') test_case(value)
            WHERE NOT EXISTS (
                SELECT 1 FROM jsonb_array_elements(stored_candidates) stored(value)
                WHERE stored.value->>'testCaseId' = test_case.value->>'testCaseId'
                  AND stored.value = test_case.value
            )
              OR NOT EXISTS (
                SELECT 1 FROM jsonb_array_elements(request_document->'operations') operation(value)
                WHERE operation.value->>'candidateCaseId' = test_case.value->>'testCaseId'
            )
       ) THEN
        RAISE EXCEPTION 'J1 publication operations or test cases differ from the approved snapshot'
            USING ERRCODE = '22023';
    END IF;

    SELECT * INTO publication_record
    FROM agent_requirement_tms_publications publication
    WHERE publication.change_set_id = p_change_set_id
       OR publication.idempotency_key = expected_key
    FOR UPDATE;
    IF FOUND THEN
        IF publication_record.publication_id <> p_publication_id
           OR publication_record.workspace_id <> p_workspace_id
           OR publication_record.journey_id <> p_journey_id
           OR publication_record.change_set_id <> p_change_set_id
           OR publication_record.request_hash <> p_request_hash
           OR publication_record.request_json <> p_request_json
           OR publication_record.tenant_id <> BTRIM(p_tenant_id)
           OR publication_record.project_id <> p_project_id
           OR publication_record.session_id <> p_session_id THEN
            RAISE EXCEPTION 'J1 publication key is bound to different input'
                USING ERRCODE = '23505';
        END IF;

        SELECT * INTO receipt_record
        FROM agent_requirement_tms_publication_receipts receipt
        WHERE receipt.publication_id = publication_record.publication_id;
        IF FOUND THEN
            RETURN QUERY SELECT
                publication_record.publication_id, 'CONFIRMED'::VARCHAR, NULL::UUID,
                receipt_record.confirmation_json;
            RETURN;
        END IF;
        IF approval_record.expires_at <= database_now THEN
            RAISE EXCEPTION 'J1 publication server approval expired before confirmation'
                USING ERRCODE = 'P4111';
        END IF;
        IF publication_record.available_at > database_now
           OR (publication_record.claim_token IS NOT NULL
               AND publication_record.claim_until > database_now) THEN
            RETURN QUERY SELECT
                publication_record.publication_id, 'BUSY'::VARCHAR, NULL::UUID, NULL::TEXT;
            RETURN;
        END IF;
        next_token := gen_random_uuid();
        UPDATE agent_requirement_tms_publications publication
        SET claim_owner = BTRIM(p_claim_owner),
            claim_token = next_token,
            claim_until = database_now + make_interval(secs => p_lease_seconds),
            available_at = database_now,
            attempt_count = publication.attempt_count + 1,
            last_error = NULL
        WHERE publication.publication_id = publication_record.publication_id;
    ELSE
        IF approval_record.expires_at <= database_now THEN
            RAISE EXCEPTION 'J1 publication requires an unexpired server approval'
                USING ERRCODE = 'P4111';
        END IF;
        next_token := gen_random_uuid();
        INSERT INTO agent_requirement_tms_publications(
            publication_id, workspace_id, journey_id, change_set_id, approval_id,
            idempotency_key, request_hash, request_json,
            tenant_id, project_id, session_id,
            claim_owner, claim_token, claim_until, available_at,
            attempt_count, created_at
        ) VALUES (
            p_publication_id, p_workspace_id, p_journey_id, p_change_set_id,
            approval_record.approval_id, expected_key, p_request_hash, p_request_json,
            BTRIM(p_tenant_id), p_project_id, p_session_id,
            BTRIM(p_claim_owner), next_token,
            database_now + make_interval(secs => p_lease_seconds), database_now,
            1, database_now
        );
    END IF;

    INSERT INTO agent_requirement_journey_events(
        event_id, journey_id, state, event_type, change_set_id, approval_id,
        publication_id, details_json, created_at
    ) VALUES (
        gen_random_uuid(), p_journey_id, 'PUBLISHING', 'J1_TMS_PUBLICATION_CLAIMED',
        p_change_set_id, approval_record.approval_id, p_publication_id,
        jsonb_build_object(
            'idempotencyKey', expected_key,
            'requestHash', p_request_hash,
            'claimOwner', BTRIM(p_claim_owner)
        )::TEXT,
        database_now
    );

    RETURN QUERY SELECT p_publication_id, 'CLAIMED'::VARCHAR, next_token, NULL::TEXT;
END;
$$;

CREATE OR REPLACE FUNCTION confirm_agent_requirement_tms_publication(
    p_claim_token UUID,
    p_confirmation_hash VARCHAR,
    p_confirmation_json TEXT
)
RETURNS TABLE(receipt_id UUID, accepted_new BOOLEAN, confirmation_json TEXT)
LANGUAGE plpgsql
AS $$
DECLARE
    confirmation JSONB;
    published_cases JSONB;
    v_receipt_id UUID;
    v_publication_id UUID;
    v_workspace_id UUID;
    v_journey_id UUID;
    v_change_set_id UUID;
    v_idempotency_key VARCHAR;
    v_request_hash VARCHAR;
    v_server_id VARCHAR;
    v_server_receipt_id VARCHAR;
    v_confirmed_at TIMESTAMP WITH TIME ZONE;
    publication_record agent_requirement_tms_publications%ROWTYPE;
    existing_receipt agent_requirement_tms_publication_receipts%ROWTYPE;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
BEGIN
    IF p_claim_token IS NULL
       OR p_confirmation_hash IS NULL OR p_confirmation_hash !~ '^[0-9a-f]{64}$'
       OR p_confirmation_json IS NULL OR octet_length(p_confirmation_json) > 262144
       OR encode(digest(convert_to(p_confirmation_json, 'UTF8'), 'sha256'), 'hex')
            <> p_confirmation_hash THEN
        RAISE EXCEPTION 'J1 TMS server confirmation digest is invalid'
            USING ERRCODE = '22023';
    END IF;
    BEGIN
        confirmation := p_confirmation_json::JSONB;
        published_cases := confirmation->'publishedCases';
        v_receipt_id := (confirmation->>'receiptId')::UUID;
        v_publication_id := (confirmation->>'publicationId')::UUID;
        v_workspace_id := (confirmation->>'workspaceId')::UUID;
        v_journey_id := (confirmation->>'journeyId')::UUID;
        v_change_set_id := (confirmation->>'changeSetId')::UUID;
        v_idempotency_key := BTRIM(confirmation->>'idempotencyKey');
        v_request_hash := LOWER(confirmation->>'requestHash');
        v_server_id := BTRIM(confirmation->>'serverId');
        v_server_receipt_id := BTRIM(confirmation->>'serverReceiptId');
        v_confirmed_at := (confirmation->>'confirmedAt')::TIMESTAMP WITH TIME ZONE;
    EXCEPTION WHEN OTHERS THEN
        RAISE EXCEPTION 'J1 TMS server confirmation contains invalid typed values'
            USING ERRCODE = '22023';
    END;
    IF jsonb_typeof(confirmation) IS DISTINCT FROM 'object'
       OR jsonb_typeof(published_cases) IS DISTINCT FROM 'array'
       OR jsonb_array_length(published_cases) = 0
       OR v_receipt_id IS NULL OR v_publication_id IS NULL OR v_workspace_id IS NULL
       OR v_journey_id IS NULL OR v_change_set_id IS NULL
       OR NULLIF(v_idempotency_key, '') IS NULL OR LENGTH(v_idempotency_key) > 160
       OR v_request_hash !~ '^[0-9a-f]{64}$'
       OR NULLIF(v_server_id, '') IS NULL OR LENGTH(v_server_id) > 160
       OR NULLIF(v_server_receipt_id, '') IS NULL OR LENGTH(v_server_receipt_id) > 200
       OR v_confirmed_at IS NULL OR v_confirmed_at > database_now + INTERVAL '30 seconds'
       OR (SELECT COUNT(DISTINCT item.value->>'candidateCaseId')
           FROM jsonb_array_elements(published_cases) item(value))
          <> jsonb_array_length(published_cases)
       OR (SELECT COUNT(DISTINCT item.value->>'remoteCaseId')
           FROM jsonb_array_elements(published_cases) item(value))
          <> jsonb_array_length(published_cases)
       OR EXISTS (
            SELECT 1 FROM jsonb_array_elements(published_cases) item(value)
            WHERE item.value->>'candidateCaseId' !~
                    '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
               OR item.value->>'action' NOT IN ('CREATE', 'UPDATE')
               OR NULLIF(BTRIM(item.value->>'remoteCaseId'), '') IS NULL
               OR LENGTH(BTRIM(item.value->>'remoteCaseId')) > 200
               OR NULLIF(BTRIM(item.value->>'remoteRevision'), '') IS NULL
               OR LENGTH(BTRIM(item.value->>'remoteRevision')) > 160
       ) THEN
        RAISE EXCEPTION 'J1 TMS server confirmation has an unsupported shape'
            USING ERRCODE = '22023';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(v_publication_id::TEXT, 411));

    SELECT * INTO existing_receipt
    FROM agent_requirement_tms_publication_receipts receipt
    WHERE receipt.publication_id = v_publication_id;
    IF FOUND THEN
        IF existing_receipt.receipt_id <> v_receipt_id
           OR existing_receipt.confirmation_hash <> p_confirmation_hash THEN
            RAISE EXCEPTION 'J1 publication already has a different server receipt'
                USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT
            existing_receipt.receipt_id, FALSE, existing_receipt.confirmation_json;
        RETURN;
    END IF;

    SELECT * INTO publication_record
    FROM agent_requirement_tms_publications publication
    WHERE publication.publication_id = v_publication_id
    FOR UPDATE;
    IF NOT FOUND
       OR publication_record.workspace_id <> v_workspace_id
       OR publication_record.journey_id <> v_journey_id
       OR publication_record.change_set_id <> v_change_set_id
       OR publication_record.idempotency_key <> v_idempotency_key
       OR publication_record.request_hash <> v_request_hash
       OR publication_record.claim_token <> p_claim_token
       OR publication_record.claim_until <= database_now THEN
        RAISE EXCEPTION 'J1 TMS publication claim is absent, expired, or fenced'
            USING ERRCODE = '55000';
    END IF;

    IF jsonb_array_length(publication_record.request_json::JSONB->'operations') <>
       jsonb_array_length(published_cases)
       OR EXISTS (
            SELECT 1
            FROM jsonb_array_elements(published_cases) item(value)
            WHERE NOT EXISTS (
                SELECT 1
                FROM jsonb_array_elements(publication_record.request_json::JSONB->'operations') operation(value)
                WHERE operation.value->>'candidateCaseId' = item.value->>'candidateCaseId'
                  AND operation.value->>'action' = item.value->>'action'
            )
       ) THEN
        RAISE EXCEPTION 'J1 TMS server receipt does not confirm the exact requested case set'
            USING ERRCODE = 'P4112';
    END IF;

    INSERT INTO agent_requirement_tms_publication_receipts(
        receipt_id, publication_id, journey_id, change_set_id,
        idempotency_key, request_hash, server_id, server_receipt_id,
        published_cases_json, confirmed_at,
        confirmation_hash, confirmation_json, created_at
    ) VALUES (
        v_receipt_id, v_publication_id, v_journey_id, v_change_set_id,
        v_idempotency_key, v_request_hash, v_server_id, v_server_receipt_id,
        published_cases::TEXT, v_confirmed_at,
        p_confirmation_hash, p_confirmation_json, database_now
    );

    UPDATE agent_requirement_tms_publications publication
    SET claim_owner = NULL,
        claim_token = NULL,
        claim_until = NULL,
        available_at = database_now,
        last_error = NULL
    WHERE publication.publication_id = v_publication_id
      AND publication.claim_token = p_claim_token;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'J1 TMS publication lost claim while storing the receipt'
            USING ERRCODE = '55000';
    END IF;

    INSERT INTO agent_requirement_journey_events(
        event_id, journey_id, state, event_type, change_set_id,
        publication_id, receipt_id, details_json, created_at
    ) VALUES (
        gen_random_uuid(), v_journey_id, 'PUBLISHED', 'J1_TMS_SERVER_CONFIRMED',
        v_change_set_id, v_publication_id, v_receipt_id,
        jsonb_build_object(
            'idempotencyKey', v_idempotency_key,
            'requestHash', v_request_hash,
            'serverId', v_server_id,
            'serverReceiptId', v_server_receipt_id,
            'confirmationHash', p_confirmation_hash
        )::TEXT,
        database_now
    );

    RETURN QUERY SELECT v_receipt_id, TRUE, p_confirmation_json;
END;
$$;

CREATE OR REPLACE FUNCTION release_agent_requirement_tms_publication(
    p_publication_id UUID,
    p_claim_token UUID,
    p_claim_owner VARCHAR,
    p_error TEXT,
    p_retry_seconds INTEGER
)
RETURNS BOOLEAN
LANGUAGE plpgsql
AS $$
DECLARE
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
BEGIN
    IF p_publication_id IS NULL OR p_claim_token IS NULL
       OR NULLIF(BTRIM(p_claim_owner), '') IS NULL
       OR p_retry_seconds IS NULL OR p_retry_seconds NOT BETWEEN 1 AND 3600 THEN
        RAISE EXCEPTION 'J1 publication release is invalid' USING ERRCODE = '22023';
    END IF;
    UPDATE agent_requirement_tms_publications publication
    SET claim_owner = NULL,
        claim_token = NULL,
        claim_until = NULL,
        available_at = database_now + make_interval(secs => p_retry_seconds),
        last_error = LEFT(coalesce(NULLIF(BTRIM(p_error), ''), 'TMS publication failed'), 2000)
    WHERE publication.publication_id = p_publication_id
      AND publication.claim_token = p_claim_token
      AND publication.claim_owner = BTRIM(p_claim_owner)
      AND NOT EXISTS (
          SELECT 1 FROM agent_requirement_tms_publication_receipts receipt
          WHERE receipt.publication_id = publication.publication_id
      );
    RETURN FOUND;
END;
$$;

COMMENT ON TABLE agent_requirement_journeys IS
    'Immutable J1 requirement-to-tests preparation, including explicit NEEDS_CLARIFICATION.';
COMMENT ON TABLE agent_requirement_change_sets IS
    'Immutable duplicate-aware and quality-reviewed test-case change sets.';
COMMENT ON TABLE agent_requirement_publication_approvals IS
    'Trusted server approvals bound to one exact J1 change-set hash and scope.';
COMMENT ON TABLE agent_requirement_tms_publications IS
    'Recoverable TMS requests with one exact idempotency key and a fenced claim.';
COMMENT ON TABLE agent_requirement_tms_publication_receipts IS
    'Immutable real TMS server confirmations; absence of a row means publication is not proven.';
