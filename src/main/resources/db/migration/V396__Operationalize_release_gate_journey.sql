-- J7 production contour: exact J1-J6 selection, durable QA-lead review and
-- an append-only local release publication receipt. No row in this migration
-- turns missing evidence into a successful quality signal.

CREATE TABLE IF NOT EXISTS agent_release_evidence_selections
(
    selection_id          UUID PRIMARY KEY,
    workspace_id          UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    registered_run_id     UUID                     NOT NULL
        REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    registered_step_id    UUID                     NOT NULL
        REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    task_board_id         UUID                     NOT NULL
        REFERENCES agent_runtime_task_boards(id) ON DELETE RESTRICT,
    task_id               UUID                     NOT NULL
        REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    tenant_id             VARCHAR(120)             NOT NULL,
    project_id            UUID                     NOT NULL,
    session_id            UUID                     NOT NULL,
    release_id            VARCHAR(160)             NOT NULL,
    release_version       VARCHAR(120)             NOT NULL,
    candidate_id          VARCHAR(160)             NOT NULL,
    environment           VARCHAR(80)              NOT NULL,
    source_revision       VARCHAR(64)              NOT NULL,
    as_of                 TIMESTAMP WITH TIME ZONE NOT NULL,
    candidate_artifact_id UUID                     NOT NULL,
    candidate_artifact_hash CHAR(64)               NOT NULL,
    evidence_artifact_id  UUID                     NOT NULL,
    evidence_artifact_hash CHAR(64)                NOT NULL,
    selection_hash        CHAR(64)                 NOT NULL UNIQUE,
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_agent_release_selection_candidate UNIQUE (
        workspace_id, release_id, release_version, candidate_id,
        environment, source_revision, as_of
    ),
    CONSTRAINT chk_agent_release_selection_hashes CHECK (
        source_revision ~ '^(?:[0-9a-f]{40}|[0-9a-f]{64})$'
        AND candidate_artifact_hash ~ '^[0-9a-f]{64}$'
        AND evidence_artifact_hash ~ '^[0-9a-f]{64}$'
        AND selection_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_release_selection_tokens CHECK (
        NULLIF(BTRIM(tenant_id), '') IS NOT NULL
        AND NULLIF(BTRIM(release_id), '') IS NOT NULL
        AND NULLIF(BTRIM(release_version), '') IS NOT NULL
        AND NULLIF(BTRIM(candidate_id), '') IS NOT NULL
        AND NULLIF(BTRIM(environment), '') IS NOT NULL
    )
);

CREATE TABLE IF NOT EXISTS agent_release_evidence_selection_runs
(
    selection_id       UUID                     NOT NULL
        REFERENCES agent_release_evidence_selections(selection_id) ON DELETE RESTRICT,
    journey_source     VARCHAR(40)              NOT NULL,
    source_run_id      UUID                     NOT NULL
        REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    route_journey      VARCHAR(80)              NOT NULL,
    source_revision    VARCHAR(64)              NOT NULL,
    run_receipt_set_hash CHAR(64)               NOT NULL,
    bound_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (selection_id, journey_source),
    UNIQUE (selection_id, source_run_id),
    CONSTRAINT chk_agent_release_selection_source CHECK (
        (journey_source = 'J1_REQUIREMENTS' AND route_journey = 'J1_REQUIREMENTS_TO_TESTS')
        OR (journey_source = 'J2_REGRESSION' AND route_journey = 'J2_IMPACT_REGRESSION')
        OR (journey_source = 'J3_DEFECT_RETEST' AND route_journey = 'J3_FAILURE_TRIAGE')
        OR (journey_source = 'J4_EXPLORATORY_UI' AND route_journey = 'J4_EXPLORATORY_UI')
        OR (journey_source = 'J5_SECURITY' AND route_journey = 'J5_SECURITY_REVIEW')
        OR (journey_source = 'J6_TEST_DATA' AND route_journey = 'J6_TEST_DATA')
    ),
    CONSTRAINT chk_agent_release_selection_run_hash CHECK (
        source_revision ~ '^(?:[0-9a-f]{40}|[0-9a-f]{64})$'
        AND run_receipt_set_hash ~ '^[0-9a-f]{64}$'
    )
);

CREATE INDEX IF NOT EXISTS idx_agent_release_selection_lookup
    ON agent_release_evidence_selections(
        workspace_id, release_id, candidate_id, source_revision, as_of DESC);

CREATE TABLE IF NOT EXISTS agent_release_gate_review_requests
(
    request_id          UUID PRIMARY KEY,
    review_id           UUID                     NOT NULL UNIQUE,
    decision_id         UUID                     NOT NULL UNIQUE
        REFERENCES agent_release_gate_decisions(decision_id) ON DELETE RESTRICT,
    snapshot_id         UUID                     NOT NULL
        REFERENCES agent_release_evidence_snapshots(snapshot_id) ON DELETE RESTRICT,
    workspace_id        UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    release_run_id      UUID                     NOT NULL
        REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    decision_step_id    UUID                     NOT NULL
        REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    publication_step_id UUID                     NOT NULL
        REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    publication_task_id UUID                     NOT NULL
        REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    decision_hash       CHAR(64)                 NOT NULL,
    snapshot_hash       CHAR(64)                 NOT NULL,
    reviewed_outcome    VARCHAR(32)              NOT NULL,
    requested_by        VARCHAR(160)             NOT NULL,
    requested_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    request_hash        CHAR(64)                 NOT NULL UNIQUE,
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_agent_release_review_request_hashes CHECK (
        decision_hash ~ '^[0-9a-f]{64}$'
        AND snapshot_hash ~ '^[0-9a-f]{64}$'
        AND request_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_release_review_request_outcome CHECK (
        reviewed_outcome IN ('GO', 'NO_GO', 'CONDITIONAL', 'NOT_EVALUATED')
    ),
    CONSTRAINT chk_agent_release_review_request_time CHECK (
        expires_at > requested_at AND expires_at <= requested_at + INTERVAL '24 hours'
    )
);

CREATE TABLE IF NOT EXISTS agent_release_gate_review_authority_decisions
(
    authority_decision_id UUID PRIMARY KEY,
    request_id             UUID                     NOT NULL UNIQUE
        REFERENCES agent_release_gate_review_requests(request_id) ON DELETE RESTRICT,
    review_id              UUID                     NOT NULL UNIQUE,
    disposition            VARCHAR(32)              NOT NULL,
    reviewer_subject       VARCHAR(160)             NOT NULL,
    authority_role         VARCHAR(32)              NOT NULL,
    reviewed_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    reason_hash            CHAR(64)                 NOT NULL,
    idempotency_key        VARCHAR(160)             NOT NULL,
    server_receipt_id      VARCHAR(200)             NOT NULL UNIQUE,
    server_receipt_hash    CHAR(64)                 NOT NULL UNIQUE,
    created_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_agent_release_review_authority_replay UNIQUE (
        request_id, idempotency_key),
    CONSTRAINT chk_agent_release_review_authority CHECK (
        disposition IN ('ACKNOWLEDGED', 'REJECTED')
        AND authority_role = 'QA_LEAD'
        AND reason_hash ~ '^[0-9a-f]{64}$'
        AND server_receipt_hash ~ '^[0-9a-f]{64}$'
    )
);

CREATE TABLE IF NOT EXISTS agent_release_gate_review_resume_events
(
    resume_id             UUID PRIMARY KEY,
    request_id            UUID                     NOT NULL UNIQUE
        REFERENCES agent_release_gate_review_requests(request_id) ON DELETE RESTRICT,
    authority_decision_id UUID                     NOT NULL UNIQUE
        REFERENCES agent_release_gate_review_authority_decisions(authority_decision_id) ON DELETE RESTRICT,
    publication_task_id   UUID                     NOT NULL
        REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    publication_step_id   UUID                     NOT NULL
        REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    disposition           VARCHAR(32)              NOT NULL,
    server_receipt_hash   CHAR(64)                 NOT NULL,
    resumed_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    resume_hash           CHAR(64)                 NOT NULL UNIQUE,
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_agent_release_review_resume CHECK (
        disposition IN ('ACKNOWLEDGED', 'REJECTED')
        AND server_receipt_hash ~ '^[0-9a-f]{64}$'
        AND resume_hash ~ '^[0-9a-f]{64}$'
    )
);

CREATE TABLE IF NOT EXISTS agent_release_gate_exception_authority_signatures
(
    signature_id         UUID PRIMARY KEY,
    exception_id         UUID                     NOT NULL,
    decision_id          UUID                     NOT NULL
        REFERENCES agent_release_gate_decisions(decision_id) ON DELETE RESTRICT,
    workspace_id         UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    payload_hash         CHAR(64)                 NOT NULL,
    authority_role       VARCHAR(32)              NOT NULL,
    signer_subject       VARCHAR(160)             NOT NULL,
    signed_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    server_receipt_id    VARCHAR(200)             NOT NULL UNIQUE,
    server_receipt_hash  CHAR(64)                 NOT NULL UNIQUE,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (exception_id, authority_role),
    CONSTRAINT chk_agent_release_exception_authority_signature CHECK (
        authority_role IN ('QA_LEAD', 'RISK_OWNER')
        AND payload_hash ~ '^[0-9a-f]{64}$'
        AND server_receipt_hash ~ '^[0-9a-f]{64}$'
    )
);

CREATE TABLE IF NOT EXISTS agent_release_gate_publications
(
    publication_id       UUID PRIMARY KEY,
    decision_id          UUID                     NOT NULL UNIQUE
        REFERENCES agent_release_gate_decisions(decision_id) ON DELETE RESTRICT,
    review_id            UUID                     NOT NULL UNIQUE
        REFERENCES agent_release_gate_reviews(review_id) ON DELETE RESTRICT,
    workspace_id         UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    snapshot_hash        CHAR(64)                 NOT NULL,
    decision_hash        CHAR(64)                 NOT NULL,
    review_hash          CHAR(64)                 NOT NULL,
    outcome              VARCHAR(32)              NOT NULL,
    release_authorized   BOOLEAN                  NOT NULL,
    destination          VARCHAR(160)             NOT NULL,
    publication_key      VARCHAR(220)             NOT NULL UNIQUE,
    request_hash         CHAR(64)                 NOT NULL UNIQUE,
    receipt_hash         CHAR(64)                 NOT NULL UNIQUE,
    receipt_json         TEXT                     NOT NULL,
    published_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_agent_release_publication_hashes CHECK (
        snapshot_hash ~ '^[0-9a-f]{64}$'
        AND decision_hash ~ '^[0-9a-f]{64}$'
        AND review_hash ~ '^[0-9a-f]{64}$'
        AND request_hash ~ '^[0-9a-f]{64}$'
        AND receipt_hash ~ '^[0-9a-f]{64}$'
        AND receipt_hash = encode(digest(convert_to(receipt_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_agent_release_publication_receipt CHECK (
        jsonb_typeof(receipt_json::JSONB) = 'object'
        AND receipt_json::JSONB ?& ARRAY[
                'decisionHash','decisionId','destination','outcome','publicationId',
                'publicationKey','publishedAt','releaseAuthorized','requestHash',
                'reviewHash','reviewId','schemaVersion','snapshotHash','workspaceId'
              ]::TEXT[]
        AND receipt_json::JSONB - ARRAY[
                'decisionHash','decisionId','destination','outcome','publicationId',
                'publicationKey','publishedAt','releaseAuthorized','requestHash',
                'reviewHash','reviewId','schemaVersion','snapshotHash','workspaceId'
              ]::TEXT[] = '{}'::JSONB
        AND receipt_json::JSONB ->> 'schemaVersion' = 'j7-local-release-publication-receipt-v1'
        AND receipt_json::JSONB ->> 'publicationId' = publication_id::TEXT
        AND receipt_json::JSONB ->> 'decisionId' = decision_id::TEXT
        AND receipt_json::JSONB ->> 'reviewId' = review_id::TEXT
        AND receipt_json::JSONB ->> 'workspaceId' = workspace_id::TEXT
        AND receipt_json::JSONB ->> 'snapshotHash' = snapshot_hash
        AND receipt_json::JSONB ->> 'decisionHash' = decision_hash
        AND receipt_json::JSONB ->> 'reviewHash' = review_hash
        AND receipt_json::JSONB ->> 'outcome' = outcome
        AND (receipt_json::JSONB ->> 'releaseAuthorized')::BOOLEAN = release_authorized
        AND receipt_json::JSONB ->> 'destination' = destination
        AND receipt_json::JSONB ->> 'publicationKey' = publication_key
        AND receipt_json::JSONB ->> 'requestHash' = request_hash
    ),
    CONSTRAINT chk_agent_release_publication_outcome CHECK (
        outcome IN ('GO', 'NO_GO', 'CONDITIONAL', 'NOT_EVALUATED')
        AND release_authorized = (outcome = 'GO')
    )
);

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
    SELECT encode(digest(convert_to(
        'j7-release-selection-v1' || chr(10)
        || p_workspace_id::TEXT || chr(0)
        || BTRIM(p_release_id) || chr(0) || BTRIM(p_release_version) || chr(0)
        || BTRIM(p_candidate_id) || chr(0) || BTRIM(p_environment) || chr(0)
        || LOWER(BTRIM(p_source_revision)) || chr(0)
        || to_char(p_as_of AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"') || chr(0)
        || LOWER(p_candidate_artifact_hash) || chr(0)
        || LOWER(p_evidence_artifact_hash) || chr(0)
        || (SELECT string_agg(key || '=' || value, chr(0) ORDER BY key)
            FROM jsonb_each_text(p_runs)), 'UTF8'), 'sha256'), 'hex')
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
                   'J4_EXPLORATORY_UI','J5_SECURITY','J6_TEST_DATA']::TEXT[]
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
            WHEN 'J4_EXPLORATORY_UI' THEN 'J4_EXPLORATORY_UI'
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
            WHEN 'J4_EXPLORATORY_UI' THEN 'J4_EXPLORATORY_UI'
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
    SELECT encode(digest(convert_to(
        'j7-review-request-v1' || chr(10) || p_request_id::TEXT || chr(0) || p_review_id::TEXT
        || chr(0) || p_decision_id::TEXT || chr(0) || p_snapshot_id::TEXT || chr(0)
        || p_publication_step_id::TEXT || chr(0) || p_publication_task_id::TEXT || chr(0)
        || LOWER(p_decision_hash) || chr(0) || LOWER(p_snapshot_hash) || chr(0)
        || BTRIM(p_reviewed_outcome) || chr(0) || BTRIM(p_requested_by) || chr(0)
        || p_requested_at || chr(0) || p_expires_at, 'UTF8'), 'sha256'), 'hex')
$$;

CREATE OR REPLACE FUNCTION register_agent_release_gate_review_request(
    p_request_id UUID, p_review_id UUID, p_decision_id UUID,
    p_release_run_id UUID, p_decision_step_id UUID
)
RETURNS SETOF agent_release_gate_review_requests
LANGUAGE plpgsql
AS $$
DECLARE
    decision_record agent_release_gate_decisions%ROWTYPE;
    snapshot_record agent_release_evidence_snapshots%ROWTYPE;
    run_record agent_task_workspace_runs%ROWTYPE;
    step_record agent_task_workspace_run_steps%ROWTYPE;
    publication_step agent_task_workspace_run_steps%ROWTYPE;
    existing agent_release_gate_review_requests%ROWTYPE;
    requested_at TIMESTAMP WITH TIME ZONE;
    expires_at TIMESTAMP WITH TIME ZONE;
    request_hash CHAR(64);
BEGIN
    IF p_request_id IS NULL OR p_review_id IS NULL OR p_decision_id IS NULL
       OR p_release_run_id IS NULL OR p_decision_step_id IS NULL THEN
        RAISE EXCEPTION 'J7 review request coordinates are incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_decision_id::TEXT, 397));
    SELECT * INTO decision_record FROM agent_release_gate_decisions
      WHERE decision_id = p_decision_id;
    SELECT * INTO snapshot_record FROM agent_release_evidence_snapshots
      WHERE snapshot_id = decision_record.snapshot_id;
    SELECT * INTO run_record FROM agent_task_workspace_runs WHERE id = p_release_run_id;
    SELECT * INTO step_record FROM agent_task_workspace_run_steps
      WHERE id = p_decision_step_id AND run_id = p_release_run_id;
    SELECT * INTO publication_step FROM agent_task_workspace_run_steps
      WHERE run_id = p_release_run_id
        AND step_key = 'approved-publication'
        AND capability_id = 'qa.release.publish';
    IF decision_record.decision_id IS NULL OR snapshot_record.snapshot_id IS NULL
       OR run_record.id IS NULL OR step_record.id IS NULL OR publication_step.id IS NULL
       OR run_record.workspace_id <> decision_record.workspace_id
       OR run_record.route_journey <> 'J7_RELEASE_GATE'
       OR step_record.step_key <> 'deterministic-decision'
       OR step_record.capability_id <> 'qa.release.decision'
       OR NOT EXISTS (
            SELECT 1 FROM agent_runtime_tasks task
            WHERE task.id = step_record.queue_task_id
              AND task.status IN ('CLAIMED', 'RUNNING')) THEN
        RAISE EXCEPTION 'J7 exact decision task is unavailable' USING ERRCODE = '55001';
    END IF;
    SELECT * INTO existing FROM agent_release_gate_review_requests
      WHERE decision_id = p_decision_id OR request_id = p_request_id OR review_id = p_review_id;
    IF FOUND THEN
        IF existing.request_id <> p_request_id OR existing.review_id <> p_review_id
           OR existing.decision_id <> p_decision_id
           OR existing.snapshot_id <> decision_record.snapshot_id
           OR existing.publication_step_id <> publication_step.id
           OR existing.publication_task_id <> publication_step.queue_task_id
           OR existing.decision_hash <> decision_record.decision_hash
           OR existing.snapshot_hash <> decision_record.snapshot_hash THEN
            RAISE EXCEPTION 'J7 review request replay has different content' USING ERRCODE = '23505';
        END IF;
        RETURN NEXT existing;
        RETURN;
    END IF;
    requested_at := clock_timestamp();
    expires_at := requested_at + INTERVAL '24 hours';
    request_hash := agent_release_review_request_hash(
        p_request_id, p_review_id, p_decision_id, decision_record.snapshot_id,
        publication_step.id, publication_step.queue_task_id,
        decision_record.decision_hash, decision_record.snapshot_hash,
        decision_record.outcome, run_record.created_by, requested_at, expires_at);
    INSERT INTO agent_release_gate_review_requests(
        request_id, review_id, decision_id, snapshot_id, workspace_id,
        release_run_id, decision_step_id, publication_step_id, publication_task_id,
        decision_hash, snapshot_hash,
        reviewed_outcome, requested_by, requested_at, expires_at, request_hash
    ) VALUES (
        p_request_id, p_review_id, p_decision_id, decision_record.snapshot_id,
        decision_record.workspace_id, p_release_run_id, p_decision_step_id,
        publication_step.id, publication_step.queue_task_id,
        decision_record.decision_hash, decision_record.snapshot_hash,
        decision_record.outcome, run_record.created_by, requested_at, expires_at, request_hash
    ) RETURNING * INTO existing;
    RETURN NEXT existing;
END;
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
    SELECT encode(digest(convert_to(
        'j7-review-resume-v1' || chr(10)
        || p_resume_id::TEXT || chr(0) || p_request_id::TEXT || chr(0)
        || p_authority_decision_id::TEXT || chr(0)
        || p_publication_task_id::TEXT || chr(0) || p_publication_step_id::TEXT || chr(0)
        || BTRIM(p_disposition) || chr(0) || LOWER(p_server_receipt_hash) || chr(0)
        || (extract(epoch from p_resumed_at)::numeric(20,6))::TEXT,
        'UTF8'), 'sha256'), 'hex')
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
    receipt_hash := encode(digest(convert_to(
        'j7-review-authority-receipt-v1' || chr(10)
        || p_authority_decision_id || chr(0) || p_request_id || chr(0)
        || request_record.review_id || chr(0) || request_record.decision_hash || chr(0)
        || request_record.snapshot_hash || chr(0) || p_disposition || chr(0)
        || BTRIM(p_reviewer_subject) || chr(0) || p_authority_role || chr(0)
        || reviewed_at || chr(0) || LOWER(p_reason_hash), 'UTF8'), 'sha256'), 'hex');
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

CREATE OR REPLACE FUNCTION wait_agent_release_gate_review(
    p_request_id UUID, p_publication_task_id UUID,
    p_worker_id VARCHAR, p_fencing_token BIGINT
)
RETURNS TABLE(
    task_status VARCHAR, review_state VARCHAR, request_hash CHAR(64), resumed_new BOOLEAN
)
LANGUAGE plpgsql
AS $$
DECLARE
    request_record agent_release_gate_review_requests%ROWTYPE;
    authority_record agent_release_gate_review_authority_decisions%ROWTYPE;
    task_record agent_runtime_tasks%ROWTYPE;
    existing_resume agent_release_gate_review_resume_events%ROWTYPE;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    resume_id UUID;
    resume_hash CHAR(64);
BEGIN
    IF p_request_id IS NULL OR p_publication_task_id IS NULL
       OR NULLIF(BTRIM(p_worker_id), '') IS NULL
       OR p_fencing_token IS NULL OR p_fencing_token < 1 THEN
        RAISE EXCEPTION 'J7 review wait coordinates are incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_request_id::TEXT, 400));
    SELECT * INTO request_record FROM agent_release_gate_review_requests
      WHERE request_id = p_request_id;
    SELECT * INTO authority_record FROM agent_release_gate_review_authority_decisions
      WHERE request_id = p_request_id;
    SELECT * INTO existing_resume FROM agent_release_gate_review_resume_events
      WHERE request_id = p_request_id;
    SELECT * INTO task_record FROM agent_runtime_tasks
      WHERE id = p_publication_task_id FOR UPDATE;
    IF request_record.request_id IS NULL OR task_record.id IS NULL
       OR request_record.publication_task_id <> p_publication_task_id
       OR request_record.expires_at <= database_now THEN
        RAISE EXCEPTION 'J7 exact unexpired review wait is unavailable' USING ERRCODE = '55001';
    END IF;
    IF task_record.status = 'WAITING_APPROVAL' AND authority_record.authority_decision_id IS NULL THEN
        RETURN QUERY SELECT task_record.status, 'PENDING'::VARCHAR,
            request_record.request_hash, FALSE;
        RETURN;
    END IF;
    IF task_record.status NOT IN ('CLAIMED', 'RUNNING', 'WAITING_APPROVAL', 'QUEUED') THEN
        RAISE EXCEPTION 'J7 publication task cannot enter or leave approval wait'
            USING ERRCODE = '55000';
    END IF;
    IF task_record.status IN ('CLAIMED', 'RUNNING') AND NOT EXISTS (
        SELECT 1 FROM agent_runtime_task_leases lease
        WHERE lease.task_id = p_publication_task_id
          AND lease.worker_id = BTRIM(p_worker_id)
          AND lease.fencing_token = p_fencing_token
          AND lease.expires_at > database_now
    ) THEN
        RAISE EXCEPTION 'J7 publication task has no active exact lease'
            USING ERRCODE = '55000';
    END IF;

    IF authority_record.authority_decision_id IS NULL THEN
        IF task_record.status NOT IN ('CLAIMED', 'RUNNING') THEN
            RAISE EXCEPTION 'J7 pending review requires the actively leased publication task'
                USING ERRCODE = '55000';
        END IF;
        PERFORM set_config(
            'app.j7_approval_transition_task', p_publication_task_id::TEXT, TRUE);
        UPDATE agent_runtime_tasks
        SET status = 'WAITING_APPROVAL', blocked_reason = 'J7_QA_LEAD_REVIEW_PENDING',
            updated_at = database_now
        WHERE id = p_publication_task_id AND status IN ('CLAIMED', 'RUNNING');
        IF NOT FOUND THEN
            RAISE EXCEPTION 'J7 publication task lost its active state' USING ERRCODE = '55000';
        END IF;
        DELETE FROM agent_runtime_task_leases WHERE task_id = p_publication_task_id;
        INSERT INTO agent_task_workspace_step_events(
            event_id, run_id, step_id, event_type, step_status, details_json, created_at
        ) VALUES (
            gen_random_uuid(), request_record.release_run_id,
            request_record.publication_step_id, 'J7_RELEASE_REVIEW_WAIT_STARTED',
            'WAITING_APPROVAL', jsonb_build_object(
                'requestId', p_request_id,
                'decisionId', request_record.decision_id,
                'requestHash', request_record.request_hash)::TEXT,
            database_now
        );
        RETURN QUERY SELECT 'WAITING_APPROVAL'::VARCHAR, 'PENDING'::VARCHAR,
            request_record.request_hash, FALSE;
        RETURN;
    END IF;

    IF existing_resume.resume_id IS NULL THEN
        IF task_record.status NOT IN ('CLAIMED', 'RUNNING', 'WAITING_APPROVAL') THEN
            RAISE EXCEPTION 'J7 resolved review has no resumable publication task'
                USING ERRCODE = '55000';
        END IF;
        resume_id := gen_random_uuid();
        resume_hash := agent_release_review_resume_hash(
            resume_id, p_request_id, authority_record.authority_decision_id,
            p_publication_task_id, request_record.publication_step_id,
            authority_record.disposition, authority_record.server_receipt_hash, database_now);
        INSERT INTO agent_release_gate_review_resume_events(
            resume_id, request_id, authority_decision_id,
            publication_task_id, publication_step_id, disposition,
            server_receipt_hash, resumed_at, resume_hash
        ) VALUES (
            resume_id, p_request_id, authority_record.authority_decision_id,
            p_publication_task_id, request_record.publication_step_id,
            authority_record.disposition, authority_record.server_receipt_hash,
            database_now, resume_hash
        );
        PERFORM set_config(
            'app.j7_approval_transition_task', p_publication_task_id::TEXT, TRUE);
        UPDATE agent_runtime_tasks
        SET status = 'QUEUED', blocked_reason = NULL, updated_at = database_now
        WHERE id = p_publication_task_id
          AND status IN ('CLAIMED', 'RUNNING', 'WAITING_APPROVAL');
        IF NOT FOUND THEN
            RAISE EXCEPTION 'J7 publication task lost its resumable state' USING ERRCODE = '55000';
        END IF;
        DELETE FROM agent_runtime_task_leases WHERE task_id = p_publication_task_id;
        INSERT INTO agent_task_workspace_step_events(
            event_id, run_id, step_id, event_type, step_status, details_json, created_at
        ) VALUES (
            gen_random_uuid(), request_record.release_run_id,
            request_record.publication_step_id, 'J7_RELEASE_REVIEW_RESOLVED', 'QUEUED',
            jsonb_build_object(
                'requestId', p_request_id,
                'authorityDecisionId', authority_record.authority_decision_id,
                'disposition', authority_record.disposition,
                'resumeHash', resume_hash)::TEXT,
            database_now
        );
        RETURN QUERY SELECT 'QUEUED'::VARCHAR, authority_record.disposition,
            request_record.request_hash, TRUE;
        RETURN;
    END IF;
    RETURN QUERY SELECT task_record.status, authority_record.disposition,
        request_record.request_hash, FALSE;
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
    calculated_request_hash := encode(digest(convert_to(
        'j7-local-release-publication-v1' || chr(10)
        || p_publication_id || chr(0) || p_decision_id || chr(0) || p_review_id || chr(0)
        || LOWER(decision_record.snapshot_hash) || chr(0)
        || LOWER(decision_record.decision_hash) || chr(0)
        || LOWER(review_record.review_hash) || chr(0)
        || decision_record.outcome || chr(0)
        || (decision_record.outcome = 'GO')::TEXT || chr(0)
        || BTRIM(p_destination) || chr(0) || BTRIM(p_publication_key),
        'UTF8'), 'sha256'), 'hex');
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

DO $$
DECLARE
    table_name TEXT;
    trigger_name TEXT;
BEGIN
    FOREACH table_name IN ARRAY ARRAY[
        'agent_release_evidence_selections',
        'agent_release_evidence_selection_runs',
        'agent_release_gate_review_requests',
        'agent_release_gate_review_authority_decisions',
        'agent_release_gate_review_resume_events',
        'agent_release_gate_exception_authority_signatures',
        'agent_release_gate_publications'
    ] LOOP
        trigger_name := 'trg_j7_' || substring(md5(table_name), 1, 16);
        EXECUTE FORMAT('DROP TRIGGER IF EXISTS %I ON %I', trigger_name || '_u', table_name);
        EXECUTE FORMAT(
            'CREATE TRIGGER %I BEFORE UPDATE ON %I '
            'FOR EACH ROW EXECUTE FUNCTION reject_agent_release_gate_mutation()',
            trigger_name || '_u', table_name);
        EXECUTE FORMAT('DROP TRIGGER IF EXISTS %I ON %I', trigger_name || '_d', table_name);
        EXECUTE FORMAT(
            'CREATE TRIGGER %I BEFORE DELETE ON %I '
            'FOR EACH ROW EXECUTE FUNCTION reject_agent_release_gate_mutation()',
            trigger_name || '_d', table_name);
    END LOOP;
END;
$$;
