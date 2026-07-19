-- J7 context preparation is a separate, append-only server execution.
-- The browser supplies release labels and six selected run ids only. PostgreSQL
-- verifies the exact J1-J6 executions and derives the J2 source revision.

CREATE TABLE IF NOT EXISTS agent_j7_release_context_captures
(
    capture_id              UUID PRIMARY KEY,
    workspace_id            UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    board_id                UUID                     NOT NULL
        REFERENCES agent_runtime_task_boards(id) ON DELETE RESTRICT,
    run_id                  UUID                     NOT NULL UNIQUE
        REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    candidate_step_id       UUID                     NOT NULL UNIQUE
        REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    candidate_task_id       UUID                     NOT NULL UNIQUE
        REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    candidate_artifact_id   UUID                     NOT NULL UNIQUE
        REFERENCES agent_task_workspace_execution_artifacts(artifact_id) ON DELETE RESTRICT,
    candidate_receipt_id    UUID                     NOT NULL UNIQUE
        REFERENCES agent_task_workspace_step_receipts(receipt_id) ON DELETE RESTRICT,
    candidate_evidence_id   UUID                     NOT NULL UNIQUE
        REFERENCES agent_task_workspace_evidence_receipts(id) ON DELETE RESTRICT,
    quality_step_id         UUID                     NOT NULL UNIQUE
        REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    quality_task_id         UUID                     NOT NULL UNIQUE
        REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    quality_artifact_id     UUID                     NOT NULL UNIQUE
        REFERENCES agent_task_workspace_execution_artifacts(artifact_id) ON DELETE RESTRICT,
    quality_receipt_id      UUID                     NOT NULL UNIQUE
        REFERENCES agent_task_workspace_step_receipts(receipt_id) ON DELETE RESTRICT,
    quality_evidence_id     UUID                     NOT NULL UNIQUE
        REFERENCES agent_task_workspace_evidence_receipts(id) ON DELETE RESTRICT,
    tenant_id               VARCHAR(120)             NOT NULL,
    project_id              UUID                     NOT NULL,
    session_id              UUID                     NOT NULL,
    release_id              VARCHAR(160)             NOT NULL,
    release_version         VARCHAR(120)             NOT NULL,
    candidate_id            VARCHAR(160)             NOT NULL,
    environment             VARCHAR(80)              NOT NULL,
    source_revision         VARCHAR(64)              NOT NULL,
    as_of                   TIMESTAMP WITH TIME ZONE NOT NULL,
    change_set_artifact_id  UUID                     NOT NULL
        REFERENCES agent_task_workspace_execution_artifacts(artifact_id) ON DELETE RESTRICT,
    change_set_evidence_id  UUID                     NOT NULL
        REFERENCES agent_task_workspace_evidence_receipts(id) ON DELETE RESTRICT,
    change_set_content_hash CHAR(64)                 NOT NULL,
    source_runs_json        JSONB                    NOT NULL,
    source_receipt_set_hash CHAR(64)                 NOT NULL,
    requested_by            VARCHAR(160)             NOT NULL,
    idempotency_key         VARCHAR(160)             NOT NULL,
    request_hash            CHAR(64)                 NOT NULL UNIQUE,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    completed_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_agent_j7_release_context_request UNIQUE (workspace_id, idempotency_key),
    CONSTRAINT chk_agent_j7_release_context_tokens CHECK (
        release_id ~ '^[A-Za-z0-9][A-Za-z0-9._:/-]{0,159}$'
        AND release_version ~ '^[A-Za-z0-9][A-Za-z0-9._:/-]{0,119}$'
        AND candidate_id ~ '^[A-Za-z0-9][A-Za-z0-9._:/-]{0,159}$'
        AND environment ~ '^[A-Za-z0-9][A-Za-z0-9._:/-]{0,79}$'
        AND NULLIF(BTRIM(tenant_id), '') IS NOT NULL
        AND NULLIF(BTRIM(requested_by), '') IS NOT NULL
        AND NULLIF(BTRIM(idempotency_key), '') IS NOT NULL
    ),
    CONSTRAINT chk_agent_j7_release_context_hashes CHECK (
        source_revision ~ '^(?:[0-9a-f]{40}|[0-9a-f]{64})$'
        AND change_set_content_hash ~ '^[0-9a-f]{64}$'
        AND source_receipt_set_hash ~ '^[0-9a-f]{64}$'
        AND request_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_j7_release_context_source_runs CHECK (
        jsonb_typeof(source_runs_json) = 'object'
        AND source_runs_json ?& ARRAY[
            'J1_REQUIREMENTS','J2_REGRESSION','J3_DEFECT_RETEST',
            'J4_EXPLORATORY_UI','J5_SECURITY','J6_TEST_DATA'
        ]::TEXT[]
        AND source_runs_json - ARRAY[
            'J1_REQUIREMENTS','J2_REGRESSION','J3_DEFECT_RETEST',
            'J4_EXPLORATORY_UI','J5_SECURITY','J6_TEST_DATA'
        ]::TEXT[] = '{}'::JSONB
    ),
    CONSTRAINT chk_agent_j7_release_context_time CHECK (
        completed_at >= created_at AND as_of = created_at
    )
);

CREATE TABLE IF NOT EXISTS agent_j7_release_context_source_runs
(
    capture_id           UUID                     NOT NULL
        REFERENCES agent_j7_release_context_captures(capture_id) ON DELETE RESTRICT,
    journey_source       VARCHAR(40)              NOT NULL,
    source_run_id        UUID                     NOT NULL
        REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    route_journey        VARCHAR(80)              NOT NULL,
    terminal_event_id    UUID                     NOT NULL
        REFERENCES agent_task_workspace_step_events(event_id) ON DELETE RESTRICT,
    run_receipt_set_hash CHAR(64)                 NOT NULL,
    completed_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    bound_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (capture_id, journey_source),
    UNIQUE (capture_id, source_run_id),
    CONSTRAINT chk_agent_j7_release_context_source_route CHECK (
        (journey_source = 'J1_REQUIREMENTS' AND route_journey = 'J1_REQUIREMENTS_TO_TESTS')
        OR (journey_source = 'J2_REGRESSION' AND route_journey = 'J2_IMPACT_REGRESSION')
        OR (journey_source = 'J3_DEFECT_RETEST' AND route_journey = 'J3_FAILURE_TRIAGE')
        OR (journey_source = 'J4_EXPLORATORY_UI' AND route_journey = 'J4_EXPLORATORY_UI')
        OR (journey_source = 'J5_SECURITY' AND route_journey = 'J5_SECURITY_REVIEW')
        OR (journey_source = 'J6_TEST_DATA' AND route_journey = 'J6_TEST_DATA')
    ),
    CONSTRAINT chk_agent_j7_release_context_source_hash CHECK (
        run_receipt_set_hash ~ '^[0-9a-f]{64}$'
    )
);

CREATE INDEX IF NOT EXISTS idx_agent_j7_release_context_scope
    ON agent_j7_release_context_captures(
        workspace_id, tenant_id, project_id, session_id, completed_at DESC);

DROP TRIGGER IF EXISTS trg_agent_j7_release_context_append_only
    ON agent_j7_release_context_captures;
CREATE TRIGGER trg_agent_j7_release_context_append_only
    BEFORE UPDATE OR DELETE ON agent_j7_release_context_captures
    FOR EACH ROW EXECUTE FUNCTION reject_agent_task_workspace_execution_mutation();

DROP TRIGGER IF EXISTS trg_agent_j7_release_context_source_append_only
    ON agent_j7_release_context_source_runs;
CREATE TRIGGER trg_agent_j7_release_context_source_append_only
    BEFORE UPDATE OR DELETE ON agent_j7_release_context_source_runs
    FOR EACH ROW EXECUTE FUNCTION reject_agent_task_workspace_execution_mutation();

CREATE OR REPLACE FUNCTION agent_j7_safe_jsonb(p_value TEXT)
RETURNS JSONB
LANGUAGE plpgsql
IMMUTABLE
AS $$
BEGIN
    RETURN p_value::JSONB;
EXCEPTION WHEN OTHERS THEN
    RETURN NULL;
END;
$$;

CREATE OR REPLACE FUNCTION agent_j7_expected_source_route(p_source VARCHAR)
RETURNS VARCHAR
LANGUAGE SQL
IMMUTABLE
AS $$
    SELECT CASE p_source
        WHEN 'J1_REQUIREMENTS' THEN 'J1_REQUIREMENTS_TO_TESTS'
        WHEN 'J2_REGRESSION' THEN 'J2_IMPACT_REGRESSION'
        WHEN 'J3_DEFECT_RETEST' THEN 'J3_FAILURE_TRIAGE'
        WHEN 'J4_EXPLORATORY_UI' THEN 'J4_EXPLORATORY_UI'
        WHEN 'J5_SECURITY' THEN 'J5_SECURITY_REVIEW'
        WHEN 'J6_TEST_DATA' THEN 'J6_TEST_DATA'
        ELSE NULL
    END
$$;

CREATE OR REPLACE FUNCTION agent_j7_required_source_artifacts(p_source VARCHAR)
RETURNS TEXT[]
LANGUAGE SQL
IMMUTABLE
AS $$
    SELECT CASE p_source
        WHEN 'J1_REQUIREMENTS' THEN ARRAY['j1.coverage-matrix','j1.tms-publish-receipt']::TEXT[]
        WHEN 'J2_REGRESSION' THEN ARRAY['j2.regression-plan','j2.ci-run-receipt']::TEXT[]
        WHEN 'J3_DEFECT_RETEST' THEN ARRAY['j3.root-cause','j3.retest-receipt']::TEXT[]
        WHEN 'J4_EXPLORATORY_UI' THEN ARRAY['j4.browser-artifacts','j4.findings']::TEXT[]
        WHEN 'J5_SECURITY' THEN ARRAY['j5.security-findings','j5.security-sandbox-receipt']::TEXT[]
        WHEN 'J6_TEST_DATA' THEN ARRAY['j6.lifecycle-decision','j6.cleanup-receipt']::TEXT[]
        ELSE NULL
    END
$$;

CREATE OR REPLACE FUNCTION agent_j7_source_run_is_eligible(
    p_run_id UUID,
    p_source VARCHAR,
    p_workspace_id UUID,
    p_tenant_id VARCHAR,
    p_project_id UUID,
    p_session_id UUID,
    p_as_of TIMESTAMP WITH TIME ZONE
)
RETURNS BOOLEAN
LANGUAGE plpgsql
STABLE
AS $$
DECLARE
    source_run agent_task_workspace_runs%ROWTYPE;
    source_step RECORD;
    source_artifact agent_task_workspace_execution_artifacts%ROWTYPE;
    required_type TEXT;
    required_types TEXT[] := agent_j7_required_source_artifacts(p_source);
    expected_route VARCHAR := agent_j7_expected_source_route(p_source);
    receipt_document JSONB;
    receipt_claims JSONB;
    claim_count INTEGER;
    artifact_count INTEGER;
BEGIN
    IF p_run_id IS NULL OR p_workspace_id IS NULL OR p_project_id IS NULL
       OR p_session_id IS NULL OR p_as_of IS NULL
       OR NULLIF(BTRIM(p_tenant_id), '') IS NULL
       OR expected_route IS NULL OR required_types IS NULL THEN
        RETURN FALSE;
    END IF;

    SELECT run.* INTO source_run
    FROM agent_task_workspace_runs run
    WHERE run.id = p_run_id;
    IF source_run.id IS NULL OR source_run.execution_kind <> 'ROUTE'
       OR source_run.workspace_id <> p_workspace_id
       OR source_run.tenant_id <> BTRIM(p_tenant_id)
       OR source_run.project_id <> p_project_id
       OR source_run.session_id <> p_session_id
       OR source_run.route_journey <> expected_route
       OR source_run.started_at > p_as_of
       OR NOT EXISTS (
            SELECT 1 FROM agent_task_workspace_step_events terminal
            WHERE terminal.run_id = p_run_id AND terminal.step_id IS NULL
              AND terminal.run_status = 'SUCCEEDED'
              AND terminal.created_at <= p_as_of)
       OR NOT EXISTS (
            SELECT 1 FROM agent_task_workspace_run_steps step
            WHERE step.run_id = p_run_id) THEN
        RETURN FALSE;
    END IF;

    FOR source_step IN
        SELECT step.id AS step_id, step.queue_task_id, step.capability_id,
               step.capability_version, step.input_payload_json, step.input_hash,
               receipt.receipt_id, receipt.task_id AS receipt_task_id,
               receipt.board_id AS receipt_board_id, receipt.worker_id,
               receipt.fencing_token, receipt.capability_id AS receipt_capability_id,
               receipt.capability_version AS receipt_capability_version,
               receipt.input_hash AS receipt_input_hash, receipt.outcome,
               receipt.exit_code, receipt.artifacts_json, receipt.verified_at,
               receipt.receipt_digest, receipt.receipt_json,
               task.id AS stored_task_id, task.board_id AS task_board_id,
               task.status AS task_status, task.claim_version, task.input_payload
        FROM agent_task_workspace_run_steps step
        LEFT JOIN agent_task_workspace_step_receipts receipt ON receipt.step_id = step.id
        LEFT JOIN agent_runtime_tasks task ON task.id = step.queue_task_id
        WHERE step.run_id = p_run_id
    LOOP
        receipt_document := agent_j7_safe_jsonb(source_step.receipt_json);
        receipt_claims := agent_j7_safe_jsonb(source_step.artifacts_json);
        IF source_step.receipt_id IS NULL OR source_step.stored_task_id IS NULL
           OR source_step.receipt_task_id <> source_step.queue_task_id
           OR source_step.receipt_board_id <> source_run.board_id
           OR source_step.task_board_id <> source_run.board_id
           OR source_step.task_status <> 'SUCCEEDED'
           OR source_step.claim_version <> source_step.fencing_token
           OR source_step.outcome <> 'SUCCEEDED' OR source_step.exit_code <> 0
           OR source_step.receipt_capability_id <> source_step.capability_id
           OR source_step.receipt_capability_version <> source_step.capability_version
           OR source_step.receipt_input_hash <> source_step.input_hash
           OR source_step.input_hash <> encode(digest(
                convert_to(source_step.input_payload_json, 'UTF8'), 'sha256'), 'hex')
           OR source_step.input_payload <> source_step.input_payload_json
           OR source_step.receipt_digest <> encode(digest(
                convert_to(source_step.receipt_json, 'UTF8'), 'sha256'), 'hex')
           OR source_step.verified_at < source_run.started_at
           OR source_step.verified_at > p_as_of
           OR receipt_document IS NULL OR jsonb_typeof(receipt_document) <> 'object'
           OR receipt_claims IS NULL OR jsonb_typeof(receipt_claims) <> 'array'
           OR receipt_document -> 'artifacts' IS DISTINCT FROM receipt_claims
           OR receipt_document ->> 'runId' <> p_run_id::TEXT
           OR receipt_document ->> 'stepId' <> source_step.step_id::TEXT
           OR receipt_document ->> 'taskId' <> source_step.queue_task_id::TEXT
           OR receipt_document ->> 'outcome' <> 'SUCCEEDED'
           OR COALESCE((receipt_document ->> 'exitCode')::INTEGER, -1) <> 0 THEN
            RETURN FALSE;
        END IF;

        SELECT COUNT(*) INTO artifact_count
        FROM agent_task_workspace_execution_artifacts artifact
        WHERE artifact.run_id = p_run_id
          AND artifact.step_id = source_step.step_id
          AND artifact.task_id = source_step.queue_task_id;
        IF artifact_count <> jsonb_array_length(receipt_claims) THEN
            RETURN FALSE;
        END IF;

        FOR source_artifact IN
            SELECT artifact.*
            FROM agent_task_workspace_execution_artifacts artifact
            WHERE artifact.run_id = p_run_id
              AND artifact.step_id = source_step.step_id
              AND artifact.task_id = source_step.queue_task_id
        LOOP
            SELECT COUNT(*) INTO claim_count
            FROM jsonb_array_elements(receipt_claims) claim
            WHERE jsonb_typeof(claim) = 'object'
              AND (SELECT array_agg(key ORDER BY key) FROM jsonb_object_keys(claim) key)
                  = ARRAY['artifactId','artifactType','contentHash','size','verificationId']::TEXT[]
              AND claim ->> 'artifactId' = source_artifact.artifact_id::TEXT
              AND claim ->> 'artifactType' = source_artifact.artifact_type
              AND claim ->> 'contentHash' = source_artifact.content_hash
              AND (claim ->> 'size')::BIGINT = source_artifact.content_size;
            IF claim_count <> 1
               OR source_artifact.workspace_id <> p_workspace_id
               OR source_artifact.board_id <> source_run.board_id
               OR source_artifact.tenant_id <> BTRIM(p_tenant_id)
               OR source_artifact.project_id <> p_project_id
               OR source_artifact.session_id <> p_session_id
               OR source_artifact.content_hash <> encode(digest(
                    convert_to(source_artifact.payload_json, 'UTF8'), 'sha256'), 'hex')
               OR source_artifact.content_size <> octet_length(
                    convert_to(source_artifact.payload_json, 'UTF8'))
               OR source_artifact.created_at > source_step.verified_at THEN
                RETURN FALSE;
            END IF;
        END LOOP;

        IF EXISTS (
            SELECT 1
            FROM jsonb_array_elements(receipt_claims) claim
            LEFT JOIN agent_task_workspace_execution_artifacts artifact
              ON artifact.artifact_id::TEXT = claim ->> 'artifactId'
             AND artifact.run_id = p_run_id
             AND artifact.step_id = source_step.step_id
             AND artifact.task_id = source_step.queue_task_id
             AND artifact.artifact_type = claim ->> 'artifactType'
             AND artifact.content_hash = claim ->> 'contentHash'
             AND artifact.content_size = (claim ->> 'size')::BIGINT
            WHERE artifact.artifact_id IS NULL) THEN
            RETURN FALSE;
        END IF;

        IF EXISTS (
            SELECT 1
            FROM agent_task_workspace_evidence_receipts evidence
            WHERE evidence.execution_receipt_id = source_step.receipt_id
              AND (evidence.workspace_id <> p_workspace_id
                   OR evidence.run_id <> p_run_id
                   OR evidence.step_id <> source_step.step_id
                   OR evidence.task_id <> source_step.queue_task_id
                   OR evidence.worker_id <> source_step.worker_id
                   OR evidence.fencing_token <> source_step.fencing_token
                   OR evidence.origin <> 'EXECUTION_RECEIPT'
                   OR evidence.integrity <> 'VERIFIED'
                   OR evidence.source_receipt_digest <> source_step.receipt_digest
                   OR evidence.observed_at <> source_step.verified_at
                   OR evidence.verified_at <> source_step.verified_at)) THEN
            RETURN FALSE;
        END IF;
    END LOOP;

    FOREACH required_type IN ARRAY required_types LOOP
        SELECT COUNT(*) INTO artifact_count
        FROM agent_task_workspace_execution_artifacts artifact
        WHERE artifact.run_id = p_run_id AND artifact.artifact_type = required_type;
        IF artifact_count <> 1 THEN
            RETURN FALSE;
        END IF;
    END LOOP;
    RETURN TRUE;
EXCEPTION WHEN OTHERS THEN
    RETURN FALSE;
END;
$$;

CREATE OR REPLACE FUNCTION agent_j7_source_run_receipt_set_hash(p_run_id UUID)
RETURNS CHAR(64)
LANGUAGE SQL
STABLE
AS $$
    SELECT encode(digest(convert_to(string_agg(
        length(step.step_key)::TEXT || ':' || step.step_key || ';'
        || length(receipt.receipt_digest)::TEXT || ':' || receipt.receipt_digest || ';',
        '' ORDER BY step.step_key, step.id), 'UTF8'), 'sha256'), 'hex')::CHAR(64)
    FROM agent_task_workspace_run_steps step
    JOIN agent_task_workspace_step_receipts receipt ON receipt.step_id = step.id
    WHERE step.run_id = p_run_id
$$;

CREATE OR REPLACE FUNCTION agent_j7_verified_j2_source_revision(
    p_run_id UUID,
    p_workspace_id UUID,
    p_tenant_id VARCHAR,
    p_project_id UUID,
    p_session_id UUID,
    p_as_of TIMESTAMP WITH TIME ZONE
)
RETURNS VARCHAR
LANGUAGE plpgsql
STABLE
AS $$
DECLARE
    input_document JSONB;
    context_references JSONB;
    context_reference JSONB;
    change_payload JSONB;
    proof RECORD;
    reference_count INTEGER;
    matching_claims INTEGER;
BEGIN
    IF NOT agent_j7_source_run_is_eligible(
        p_run_id, 'J2_REGRESSION', p_workspace_id, p_tenant_id,
        p_project_id, p_session_id, p_as_of) THEN
        RETURN NULL;
    END IF;

    SELECT agent_j7_safe_jsonb(step.input_payload_json) INTO input_document
    FROM agent_task_workspace_run_steps step
    WHERE step.run_id = p_run_id AND step.step_key = 'resolve-diff';
    IF input_document IS NULL THEN RETURN NULL; END IF;
    context_references := input_document #> '{workspaceJourneyAuthority,contextReferences}';
    IF context_references IS NULL OR jsonb_typeof(context_references) <> 'array' THEN
        RETURN NULL;
    END IF;
    SELECT COUNT(*), MIN(reference::TEXT)::JSONB
      INTO reference_count, context_reference
    FROM jsonb_array_elements(context_references) reference
    WHERE reference ->> 'kind' = 'CHANGE_SET';
    IF reference_count <> 1 OR context_reference IS NULL
       OR jsonb_typeof(context_reference) <> 'object'
       OR (SELECT array_agg(key ORDER BY key) FROM jsonb_object_keys(context_reference) key)
          <> ARRAY['artifactId','artifactRef','artifactType','contentHash','evidenceId',
                   'evidenceSource','kind','schemaVersion','verifiedAt']::TEXT[]
       OR context_reference ->> 'artifactId' !~
          '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
       OR context_reference ->> 'evidenceId' !~
          '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
       OR context_reference ->> 'artifactRef' <> context_reference ->> 'artifactId'
       OR context_reference ->> 'artifactType' <> 'qa.context.change-set'
       OR (context_reference ->> 'schemaVersion')::INTEGER <> 1
       OR context_reference ->> 'evidenceSource' <> 'workspace-evidence-receipt' THEN
        RETURN NULL;
    END IF;

    SELECT artifact.artifact_id, artifact.artifact_type, artifact.content_hash,
           artifact.content_size, artifact.payload_json, artifact.created_at,
           receipt.receipt_id, receipt.run_id AS receipt_run_id,
           receipt.step_id AS receipt_step_id, receipt.task_id AS receipt_task_id,
           receipt.outcome, receipt.exit_code, receipt.output_hash,
           receipt.artifacts_json, receipt.receipt_json, receipt.receipt_digest,
           receipt.verified_at,
           evidence.id AS evidence_id, evidence.evidence_kind,
           evidence.origin, evidence.integrity, evidence.result_status,
           evidence.content_hash AS evidence_content_hash,
           evidence.source_receipt_digest, evidence.observed_at,
           evidence.verified_at AS evidence_verified_at
      INTO proof
    FROM agent_task_workspace_execution_artifacts artifact
    JOIN agent_task_workspace_step_receipts receipt
      ON receipt.run_id = artifact.run_id
     AND receipt.step_id = artifact.step_id
     AND receipt.task_id = artifact.task_id
    JOIN agent_task_workspace_evidence_receipts evidence
      ON evidence.execution_receipt_id = receipt.receipt_id
     AND evidence.workspace_id = artifact.workspace_id
     AND evidence.run_id = artifact.run_id
     AND evidence.step_id = artifact.step_id
     AND evidence.task_id = artifact.task_id
    WHERE artifact.artifact_id = (context_reference ->> 'artifactId')::UUID
      AND evidence.id = (context_reference ->> 'evidenceId')::UUID
      AND artifact.workspace_id = p_workspace_id
      AND artifact.tenant_id = BTRIM(p_tenant_id)
      AND artifact.project_id = p_project_id
      AND artifact.session_id = p_session_id;
    IF proof.artifact_id IS NULL THEN RETURN NULL; END IF;

    change_payload := agent_j7_safe_jsonb(proof.payload_json);
    SELECT COUNT(*) INTO matching_claims
    FROM jsonb_array_elements(agent_j7_safe_jsonb(proof.artifacts_json)) claim
    WHERE jsonb_typeof(claim) = 'object'
      AND (SELECT array_agg(key ORDER BY key) FROM jsonb_object_keys(claim) key)
          = ARRAY['artifactId','artifactType','contentHash','size','verificationId']::TEXT[]
      AND claim ->> 'artifactId' = proof.artifact_id::TEXT
      AND claim ->> 'artifactType' = proof.artifact_type
      AND claim ->> 'contentHash' = proof.content_hash
      AND (claim ->> 'size')::BIGINT = proof.content_size;
    IF proof.artifact_type <> 'qa.context.change-set'
       OR proof.content_hash <> context_reference ->> 'contentHash'
       OR proof.content_hash <> encode(digest(convert_to(proof.payload_json, 'UTF8'), 'sha256'), 'hex')
       OR proof.content_size <> octet_length(convert_to(proof.payload_json, 'UTF8'))
       OR proof.receipt_digest <> encode(digest(convert_to(proof.receipt_json, 'UTF8'), 'sha256'), 'hex')
       OR proof.outcome <> 'SUCCEEDED' OR proof.exit_code <> 0
       OR proof.output_hash <> proof.content_hash OR matching_claims <> 1
       OR proof.evidence_kind <> 'CONTEXT'
       OR proof.origin <> 'EXECUTION_RECEIPT' OR proof.integrity <> 'VERIFIED'
       OR proof.result_status <> 'PASSED'
       OR proof.evidence_content_hash <> proof.content_hash
       OR proof.source_receipt_digest <> proof.receipt_digest
       OR proof.observed_at <> proof.verified_at
       OR proof.evidence_verified_at <> proof.verified_at
       OR proof.created_at > proof.verified_at
       OR (context_reference ->> 'verifiedAt')::TIMESTAMP WITH TIME ZONE
          <> proof.evidence_verified_at
       OR change_payload IS NULL OR jsonb_typeof(change_payload) <> 'object'
       OR (SELECT array_agg(key ORDER BY key) FROM jsonb_object_keys(change_payload) key)
          <> ARRAY['baseCommit','baseRef','evidenceHash','headCommit','headRef',
                   'observedAt','repositoryId','schemaVersion']::TEXT[]
       OR change_payload ->> 'schemaVersion' <> 'qa-context-change-set-v1'
       OR change_payload ->> 'headCommit' !~ '^(?:[0-9a-f]{40}|[0-9a-f]{64})$'
       OR change_payload ->> 'baseCommit' !~ '^(?:[0-9a-f]{40}|[0-9a-f]{64})$'
       OR change_payload ->> 'baseCommit' = change_payload ->> 'headCommit'
       OR change_payload ->> 'evidenceHash' <>
          workspace_change_set_capture_evidence_hash(
              proof.receipt_json::JSONB ->> 'inputHash',
              change_payload ->> 'baseCommit', change_payload ->> 'headCommit',
              change_payload ->> 'observedAt') THEN
        RETURN NULL;
    END IF;
    RETURN LOWER(change_payload ->> 'headCommit');
EXCEPTION WHEN OTHERS THEN
    RETURN NULL;
END;
$$;

CREATE OR REPLACE FUNCTION create_agent_j7_release_context_capture(
    p_capture_id UUID,
    p_run_id UUID,
    p_candidate_step_id UUID,
    p_candidate_task_id UUID,
    p_candidate_artifact_id UUID,
    p_candidate_receipt_id UUID,
    p_candidate_evidence_id UUID,
    p_quality_step_id UUID,
    p_quality_task_id UUID,
    p_quality_artifact_id UUID,
    p_quality_receipt_id UUID,
    p_quality_evidence_id UUID,
    p_workspace_id UUID,
    p_tenant_id VARCHAR,
    p_project_id UUID,
    p_session_id UUID,
    p_release_id VARCHAR,
    p_release_version VARCHAR,
    p_candidate_id VARCHAR,
    p_environment VARCHAR,
    p_source_runs JSONB,
    p_requested_by VARCHAR,
    p_idempotency_key VARCHAR
)
RETURNS TABLE(capture_id UUID)
LANGUAGE plpgsql
AS $$
DECLARE
    workspace_record agent_task_workspaces%ROWTYPE;
    board_record agent_runtime_task_boards%ROWTYPE;
    existing agent_j7_release_context_captures%ROWTYPE;
    source_pair RECORD;
    terminal_record agent_task_workspace_step_events%ROWTYPE;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    source_revision VARCHAR;
    source_receipt_hash CHAR(64);
    source_receipt_set_hash CHAR(64);
    source_runs_array JSONB;
    candidate_payload TEXT;
    quality_payload TEXT;
    candidate_hash CHAR(64);
    quality_hash CHAR(64);
    candidate_size BIGINT;
    quality_size BIGINT;
    input_json TEXT;
    input_hash CHAR(64);
    request_hash CHAR(64);
    route_json TEXT;
    route_hash CHAR(64);
    profile_json TEXT;
    profile_hash CHAR(64);
    plan_json TEXT;
    plan_hash CHAR(64);
    definition_hash CHAR(64);
    candidate_artifacts TEXT;
    quality_artifacts TEXT;
    candidate_receipt_json TEXT;
    quality_receipt_json TEXT;
    candidate_receipt_digest CHAR(64);
    quality_receipt_digest CHAR(64);
    change_set_artifact_id UUID;
    change_set_evidence_id UUID;
    change_set_content_hash CHAR(64);
BEGIN
    IF p_capture_id IS NULL OR p_run_id IS NULL
       OR p_candidate_step_id IS NULL OR p_candidate_task_id IS NULL
       OR p_candidate_artifact_id IS NULL OR p_candidate_receipt_id IS NULL
       OR p_candidate_evidence_id IS NULL OR p_quality_step_id IS NULL
       OR p_quality_task_id IS NULL OR p_quality_artifact_id IS NULL
       OR p_quality_receipt_id IS NULL OR p_quality_evidence_id IS NULL
       OR p_workspace_id IS NULL OR p_project_id IS NULL OR p_session_id IS NULL
       OR NULLIF(BTRIM(p_tenant_id), '') IS NULL OR LENGTH(BTRIM(p_tenant_id)) > 120
       OR BTRIM(p_release_id) !~ '^[A-Za-z0-9][A-Za-z0-9._:/-]{0,159}$'
       OR BTRIM(p_release_version) !~ '^[A-Za-z0-9][A-Za-z0-9._:/-]{0,119}$'
       OR BTRIM(p_candidate_id) !~ '^[A-Za-z0-9][A-Za-z0-9._:/-]{0,159}$'
       OR BTRIM(p_environment) !~ '^[A-Za-z0-9][A-Za-z0-9._:/-]{0,79}$'
       OR NULLIF(BTRIM(p_requested_by), '') IS NULL OR LENGTH(BTRIM(p_requested_by)) > 160
       OR BTRIM(p_idempotency_key) !~ '^[A-Za-z0-9][A-Za-z0-9._:-]{0,159}$'
       OR p_source_runs IS NULL OR jsonb_typeof(p_source_runs) <> 'object'
       OR (SELECT array_agg(key ORDER BY key) FROM jsonb_each(p_source_runs))
          <> ARRAY['J1_REQUIREMENTS','J2_REGRESSION','J3_DEFECT_RETEST',
                   'J4_EXPLORATORY_UI','J5_SECURITY','J6_TEST_DATA']::TEXT[]
       OR EXISTS (
            SELECT 1 FROM jsonb_each_text(p_source_runs)
            WHERE value !~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$')
       OR (SELECT COUNT(DISTINCT value) FROM jsonb_each_text(p_source_runs)) <> 6 THEN
        RAISE EXCEPTION 'J7 release context command is incomplete' USING ERRCODE = '22023';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_workspace_id::TEXT || ':' || BTRIM(p_idempotency_key), 402));
    SELECT capture.* INTO existing
    FROM agent_j7_release_context_captures capture
    WHERE capture.workspace_id = p_workspace_id
      AND capture.idempotency_key = BTRIM(p_idempotency_key);
    IF FOUND THEN
        IF existing.tenant_id <> BTRIM(p_tenant_id)
           OR existing.project_id <> p_project_id OR existing.session_id <> p_session_id
           OR existing.release_id <> BTRIM(p_release_id)
           OR existing.release_version <> BTRIM(p_release_version)
           OR existing.candidate_id <> BTRIM(p_candidate_id)
           OR existing.environment <> BTRIM(p_environment)
           OR existing.source_runs_json IS DISTINCT FROM p_source_runs
           OR existing.requested_by <> BTRIM(p_requested_by) THEN
            RAISE EXCEPTION 'J7 release context idempotency key is bound to different input'
                USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.capture_id;
        RETURN;
    END IF;

    SELECT workspace.* INTO workspace_record
    FROM agent_task_workspaces workspace WHERE workspace.id = p_workspace_id FOR SHARE;
    SELECT board.* INTO board_record
    FROM agent_runtime_task_boards board WHERE board.id = workspace_record.task_board_id FOR SHARE;
    IF workspace_record.id IS NULL OR board_record.id IS NULL
       OR workspace_record.status <> 'READY'
       OR board_record.tenant_id IS DISTINCT FROM BTRIM(p_tenant_id)
       OR board_record.project_id IS DISTINCT FROM p_project_id
       OR board_record.session_id IS DISTINCT FROM p_session_id
       OR board_record.workspace_id IS DISTINCT FROM p_workspace_id::TEXT THEN
        RAISE EXCEPTION 'J7 release context workspace scope is unavailable'
            USING ERRCODE = '42501';
    END IF;

    FOR source_pair IN SELECT key, value FROM jsonb_each_text(p_source_runs) ORDER BY key LOOP
        IF NOT agent_j7_source_run_is_eligible(
            source_pair.value::UUID, source_pair.key, p_workspace_id,
            p_tenant_id, p_project_id, p_session_id, database_now) THEN
            RAISE EXCEPTION 'J7 source run is not an exact verified success: %',
                source_pair.key USING ERRCODE = '55001';
        END IF;
    END LOOP;

    source_revision := agent_j7_verified_j2_source_revision(
        (p_source_runs ->> 'J2_REGRESSION')::UUID, p_workspace_id,
        p_tenant_id, p_project_id, p_session_id, database_now);
    IF source_revision IS NULL THEN
        RAISE EXCEPTION 'J7 source revision is not proven by the selected J2 change set'
            USING ERRCODE = '55001';
    END IF;

    SELECT (reference ->> 'artifactId')::UUID, (reference ->> 'evidenceId')::UUID,
           reference ->> 'contentHash'
      INTO change_set_artifact_id, change_set_evidence_id, change_set_content_hash
    FROM agent_task_workspace_run_steps step,
         LATERAL jsonb_array_elements(
             agent_j7_safe_jsonb(step.input_payload_json)
             #> '{workspaceJourneyAuthority,contextReferences}') reference
    WHERE step.run_id = (p_source_runs ->> 'J2_REGRESSION')::UUID
      AND step.step_key = 'resolve-diff' AND reference ->> 'kind' = 'CHANGE_SET';

    SELECT encode(digest(convert_to(string_agg(
        length(run_pair.key)::TEXT || ':' || run_pair.key || ';'
        || length(agent_j7_source_run_receipt_set_hash(run_pair.value::UUID))::TEXT || ':'
        || agent_j7_source_run_receipt_set_hash(run_pair.value::UUID) || ';',
        '' ORDER BY run_pair.key), 'UTF8'), 'sha256'), 'hex')
      INTO source_receipt_set_hash
    FROM jsonb_each_text(p_source_runs) run_pair;
    source_runs_array := jsonb_build_array(
        jsonb_build_object('source', 'J1_REQUIREMENTS', 'runId', p_source_runs ->> 'J1_REQUIREMENTS'),
        jsonb_build_object('source', 'J2_REGRESSION', 'runId', p_source_runs ->> 'J2_REGRESSION'),
        jsonb_build_object('source', 'J3_DEFECT_RETEST', 'runId', p_source_runs ->> 'J3_DEFECT_RETEST'),
        jsonb_build_object('source', 'J4_EXPLORATORY_UI', 'runId', p_source_runs ->> 'J4_EXPLORATORY_UI'),
        jsonb_build_object('source', 'J5_SECURITY', 'runId', p_source_runs ->> 'J5_SECURITY'),
        jsonb_build_object('source', 'J6_TEST_DATA', 'runId', p_source_runs ->> 'J6_TEST_DATA'));
    candidate_payload := jsonb_build_object(
        'schemaVersion', 'qa-context-release-candidate-v1',
        'releaseId', BTRIM(p_release_id), 'releaseVersion', BTRIM(p_release_version),
        'candidateId', BTRIM(p_candidate_id), 'environment', BTRIM(p_environment),
        'sourceRevision', source_revision, 'asOf', database_now)::TEXT;
    quality_payload := jsonb_build_object(
        'schemaVersion', 'qa-context-quality-evidence-v1',
        'sourceRuns', source_runs_array)::TEXT;
    candidate_hash := encode(digest(convert_to(candidate_payload, 'UTF8'), 'sha256'), 'hex');
    quality_hash := encode(digest(convert_to(quality_payload, 'UTF8'), 'sha256'), 'hex');
    candidate_size := octet_length(convert_to(candidate_payload, 'UTF8'));
    quality_size := octet_length(convert_to(quality_payload, 'UTF8'));
    input_json := jsonb_build_object(
        'captureId', p_capture_id, 'candidateHash', candidate_hash,
        'qualityHash', quality_hash, 'sourceReceiptSetHash', source_receipt_set_hash,
        'changeSetArtifactId', change_set_artifact_id,
        'scope', jsonb_build_object('tenantId', BTRIM(p_tenant_id),
            'projectId', p_project_id, 'sessionId', p_session_id,
            'workspaceId', p_workspace_id))::TEXT;
    input_hash := encode(digest(convert_to(input_json, 'UTF8'), 'sha256'), 'hex');
    request_hash := encode(digest(convert_to(concat_ws('|',
        'j7-release-context-request-v1', p_workspace_id::TEXT,
        BTRIM(p_release_id), BTRIM(p_release_version), BTRIM(p_candidate_id),
        BTRIM(p_environment), source_revision, p_source_runs::TEXT,
        source_receipt_set_hash, change_set_content_hash,
        BTRIM(p_requested_by), BTRIM(p_idempotency_key)), 'UTF8'), 'sha256'), 'hex');
    route_json := jsonb_build_object(
        'schemaVersion', 'j7-release-context-route-v1', 'captureId', p_capture_id,
        'workspaceId', p_workspace_id, 'kind', 'CONTEXT_CAPTURE')::TEXT;
    route_hash := encode(digest(convert_to(route_json, 'UTF8'), 'sha256'), 'hex');
    profile_json := jsonb_build_object(
        'schemaVersion', 'j7-release-context-profile-v1',
        'runtimeModeId', 'DETERMINISTIC',
        'allowedCapabilityId', 'qa.context.release.capture')::TEXT;
    profile_hash := encode(digest(convert_to(profile_json, 'UTF8'), 'sha256'), 'hex');
    plan_json := jsonb_build_object(
        'schemaVersion', 'j7-release-context-plan-v1', 'captureId', p_capture_id,
        'candidateStepId', p_candidate_step_id, 'qualityStepId', p_quality_step_id,
        'inputHash', input_hash)::TEXT;
    plan_hash := encode(digest(convert_to(plan_json, 'UTF8'), 'sha256'), 'hex');
    definition_hash := encode(digest(convert_to(
        'qa.context.release.capture@1', 'UTF8'), 'sha256'), 'hex');

    candidate_artifacts := jsonb_build_array(jsonb_build_object(
        'artifactId', p_candidate_artifact_id,
        'artifactType', 'qa.context.release-candidate',
        'contentHash', candidate_hash, 'size', candidate_size,
        'verificationId', 'postgres-j7-release-candidate-v1'))::TEXT;
    quality_artifacts := jsonb_build_array(jsonb_build_object(
        'artifactId', p_quality_artifact_id,
        'artifactType', 'qa.context.quality-evidence',
        'contentHash', quality_hash, 'size', quality_size,
        'verificationId', 'postgres-j7-quality-evidence-v1'))::TEXT;
    candidate_receipt_json := jsonb_build_object(
        'schemaVersion', '1.0', 'receiptId', p_candidate_receipt_id,
        'workspaceId', p_workspace_id, 'boardId', board_record.id, 'runId', p_run_id,
        'stepId', p_candidate_step_id, 'taskId', p_candidate_task_id,
        'tenantId', BTRIM(p_tenant_id), 'projectId', p_project_id, 'sessionId', p_session_id,
        'workerId', 'postgres-j7-context', 'fencingToken', 1,
        'capabilityId', 'qa.context.release-candidate.capture', 'capabilityVersion', '1',
        'inputHash', input_hash, 'outputHash', candidate_hash,
        'outcome', 'SUCCEEDED', 'exitCode', 0, 'artifacts', candidate_artifacts::JSONB,
        'verifierId', 'postgres-j7-context-verifier-v1',
        'verificationEvidenceHash', candidate_hash, 'verifiedAt', database_now)::TEXT;
    quality_receipt_json := jsonb_build_object(
        'schemaVersion', '1.0', 'receiptId', p_quality_receipt_id,
        'workspaceId', p_workspace_id, 'boardId', board_record.id, 'runId', p_run_id,
        'stepId', p_quality_step_id, 'taskId', p_quality_task_id,
        'tenantId', BTRIM(p_tenant_id), 'projectId', p_project_id, 'sessionId', p_session_id,
        'workerId', 'postgres-j7-context', 'fencingToken', 1,
        'capabilityId', 'qa.context.quality-evidence.capture', 'capabilityVersion', '1',
        'inputHash', input_hash, 'outputHash', quality_hash,
        'outcome', 'SUCCEEDED', 'exitCode', 0, 'artifacts', quality_artifacts::JSONB,
        'verifierId', 'postgres-j7-context-verifier-v1',
        'verificationEvidenceHash', quality_hash, 'verifiedAt', database_now)::TEXT;
    candidate_receipt_digest := encode(digest(
        convert_to(candidate_receipt_json, 'UTF8'), 'sha256'), 'hex');
    quality_receipt_digest := encode(digest(
        convert_to(quality_receipt_json, 'UTF8'), 'sha256'), 'hex');

    INSERT INTO agent_task_workspace_runs(
        id, workspace_id, board_id, route_id, route_journey, route_schema_version,
        route_definition_id, route_definition_version, route_definition_hash,
        route_snapshot_hash, route_snapshot_json, runtime_mode_id,
        runtime_mode_fingerprint, runtime_profile_hash, runtime_profile_json,
        idempotency_key, plan_hash, plan_json, tenant_id, project_id, session_id,
        created_by, deadline_at, started_at, execution_kind
    ) VALUES (
        p_run_id, p_workspace_id, board_record.id, p_capture_id, 'CONTEXT_CAPTURE', 1,
        'qa.context.release.capture', 1, definition_hash, route_hash, route_json,
        'DETERMINISTIC', 'j7-release-context-v1', profile_hash, profile_json,
        'j7-release-context:' || request_hash, plan_hash, plan_json,
        BTRIM(p_tenant_id), p_project_id, p_session_id, BTRIM(p_requested_by),
        NULL, database_now, 'CONTEXT_CAPTURE');

    INSERT INTO agent_task_workspace_run_steps(
        id, run_id, step_key, queue_task_id, capability_id, capability_version,
        capability_type, assigned_agent, capability_profile, input_payload_json,
        input_hash, trace_id, created_at
    ) VALUES
        (p_candidate_step_id, p_run_id, 'J7_RELEASE_CANDIDATE_CONTEXT', p_candidate_task_id,
         'qa.context.release-candidate.capture', '1', 'TOOL_AGENT',
         'postgres-j7-context', 'TASK_WORKER', input_json, input_hash,
         'j7-context:' || p_capture_id::TEXT || ':candidate', database_now),
        (p_quality_step_id, p_run_id, 'J7_QUALITY_EVIDENCE_CONTEXT', p_quality_task_id,
         'qa.context.quality-evidence.capture', '1', 'TOOL_AGENT',
         'postgres-j7-context', 'TASK_WORKER', input_json, input_hash,
         'j7-context:' || p_capture_id::TEXT || ':quality', database_now);

    INSERT INTO agent_runtime_tasks(
        id, board_id, parent_task_id, status, assigned_agent, capability_profile,
        input_payload, failure_count, claim_version, trace_id, created_at, updated_at
    ) VALUES
        (p_candidate_task_id, board_record.id, NULL, 'SUCCEEDED', 'postgres-j7-context',
         'TASK_WORKER', input_json, 0, 1,
         'j7-context:' || p_capture_id::TEXT || ':candidate', database_now, database_now),
        (p_quality_task_id, board_record.id, NULL, 'SUCCEEDED', 'postgres-j7-context',
         'TASK_WORKER', input_json, 0, 1,
         'j7-context:' || p_capture_id::TEXT || ':quality', database_now, database_now);

    INSERT INTO agent_task_workspace_execution_artifacts(
        artifact_id, workspace_id, board_id, run_id, step_id, task_id,
        tenant_id, project_id, session_id, artifact_type, content_hash,
        content_size, payload_json, created_at
    ) VALUES
        (p_candidate_artifact_id, p_workspace_id, board_record.id, p_run_id,
         p_candidate_step_id, p_candidate_task_id, BTRIM(p_tenant_id), p_project_id,
         p_session_id, 'qa.context.release-candidate', candidate_hash,
         candidate_size, candidate_payload, database_now),
        (p_quality_artifact_id, p_workspace_id, board_record.id, p_run_id,
         p_quality_step_id, p_quality_task_id, BTRIM(p_tenant_id), p_project_id,
         p_session_id, 'qa.context.quality-evidence', quality_hash,
         quality_size, quality_payload, database_now);

    INSERT INTO agent_task_workspace_step_receipts(
        receipt_id, run_id, step_id, task_id, board_id, worker_id, fencing_token,
        capability_id, capability_version, input_hash, output_hash, outcome,
        exit_code, artifacts_json, verifier_id, verification_evidence_hash,
        verified_at, receipt_digest, receipt_json, created_at
    ) VALUES
        (p_candidate_receipt_id, p_run_id, p_candidate_step_id, p_candidate_task_id,
         board_record.id, 'postgres-j7-context', 1,
         'qa.context.release-candidate.capture', '1', input_hash, candidate_hash,
         'SUCCEEDED', 0, candidate_artifacts, 'postgres-j7-context-verifier-v1',
         candidate_hash, database_now, candidate_receipt_digest,
         candidate_receipt_json, database_now),
        (p_quality_receipt_id, p_run_id, p_quality_step_id, p_quality_task_id,
         board_record.id, 'postgres-j7-context', 1,
         'qa.context.quality-evidence.capture', '1', input_hash, quality_hash,
         'SUCCEEDED', 0, quality_artifacts, 'postgres-j7-context-verifier-v1',
         quality_hash, database_now, quality_receipt_digest,
         quality_receipt_json, database_now);

    INSERT INTO agent_task_workspace_evidence_receipts(
        id, workspace_id, run_id, step_id, task_id, worker_id, fencing_token,
        execution_receipt_id, evidence_kind, origin, integrity, result_status,
        content_hash, source_receipt_digest, observed_at, verified_at,
        idempotency_key, created_at
    ) VALUES
        (p_candidate_evidence_id, p_workspace_id, p_run_id, p_candidate_step_id,
         p_candidate_task_id, 'postgres-j7-context', 1, p_candidate_receipt_id,
         'CONTEXT', 'EXECUTION_RECEIPT', 'VERIFIED', 'PASSED', candidate_hash,
         candidate_receipt_digest, database_now, database_now,
         'j7-candidate-evidence:' || p_capture_id::TEXT, database_now),
        (p_quality_evidence_id, p_workspace_id, p_run_id, p_quality_step_id,
         p_quality_task_id, 'postgres-j7-context', 1, p_quality_receipt_id,
         'CONTEXT', 'EXECUTION_RECEIPT', 'VERIFIED', 'PASSED', quality_hash,
         quality_receipt_digest, database_now, database_now,
         'j7-quality-evidence:' || p_capture_id::TEXT, database_now);

    INSERT INTO agent_j7_release_context_captures(
        capture_id, workspace_id, board_id, run_id,
        candidate_step_id, candidate_task_id, candidate_artifact_id,
        candidate_receipt_id, candidate_evidence_id,
        quality_step_id, quality_task_id, quality_artifact_id,
        quality_receipt_id, quality_evidence_id,
        tenant_id, project_id, session_id, release_id, release_version,
        candidate_id, environment, source_revision, as_of,
        change_set_artifact_id, change_set_evidence_id, change_set_content_hash,
        source_runs_json, source_receipt_set_hash, requested_by,
        idempotency_key, request_hash, created_at, completed_at
    ) VALUES (
        p_capture_id, p_workspace_id, board_record.id, p_run_id,
        p_candidate_step_id, p_candidate_task_id, p_candidate_artifact_id,
        p_candidate_receipt_id, p_candidate_evidence_id,
        p_quality_step_id, p_quality_task_id, p_quality_artifact_id,
        p_quality_receipt_id, p_quality_evidence_id,
        BTRIM(p_tenant_id), p_project_id, p_session_id,
        BTRIM(p_release_id), BTRIM(p_release_version), BTRIM(p_candidate_id),
        BTRIM(p_environment), source_revision, database_now,
        change_set_artifact_id, change_set_evidence_id, change_set_content_hash,
        p_source_runs, source_receipt_set_hash, BTRIM(p_requested_by),
        BTRIM(p_idempotency_key), request_hash, database_now, database_now);

    FOR source_pair IN SELECT key, value FROM jsonb_each_text(p_source_runs) ORDER BY key LOOP
        source_receipt_hash := agent_j7_source_run_receipt_set_hash(source_pair.value::UUID);
        SELECT terminal.* INTO terminal_record
        FROM agent_task_workspace_step_events terminal
        WHERE terminal.run_id = source_pair.value::UUID
          AND terminal.step_id IS NULL AND terminal.run_status = 'SUCCEEDED';
        INSERT INTO agent_j7_release_context_source_runs(
            capture_id, journey_source, source_run_id, route_journey,
            terminal_event_id, run_receipt_set_hash, completed_at, bound_at
        ) VALUES (
            p_capture_id, source_pair.key, source_pair.value::UUID,
            agent_j7_expected_source_route(source_pair.key), terminal_record.event_id,
            source_receipt_hash, terminal_record.created_at, database_now);
    END LOOP;

    INSERT INTO agent_task_workspace_step_events(
        event_id, run_id, step_id, event_type, run_status, step_status,
        receipt_id, details_json, created_at
    ) VALUES
        (gen_random_uuid(), p_run_id, NULL, 'J7_CONTEXT_CAPTURE_STARTED',
         'RUNNING', NULL, NULL, jsonb_build_object('captureId', p_capture_id)::TEXT, database_now),
        (gen_random_uuid(), p_run_id, p_candidate_step_id, 'J7_RELEASE_CANDIDATE_CONTEXT_SUCCEEDED',
         NULL, 'SUCCEEDED', p_candidate_receipt_id,
         jsonb_build_object('captureId', p_capture_id)::TEXT, database_now),
        (gen_random_uuid(), p_run_id, p_quality_step_id, 'J7_QUALITY_EVIDENCE_CONTEXT_SUCCEEDED',
         NULL, 'SUCCEEDED', p_quality_receipt_id,
         jsonb_build_object('captureId', p_capture_id)::TEXT, database_now),
        (gen_random_uuid(), p_run_id, NULL, 'J7_CONTEXT_CAPTURE_COMPLETED',
         'SUCCEEDED', NULL, NULL, jsonb_build_object('captureId', p_capture_id)::TEXT, database_now);

    RETURN QUERY SELECT p_capture_id;
END;
$$;

REVOKE ALL ON FUNCTION agent_j7_safe_jsonb(TEXT) FROM PUBLIC;
REVOKE ALL ON FUNCTION agent_j7_source_run_is_eligible(
    UUID, VARCHAR, UUID, VARCHAR, UUID, UUID, TIMESTAMP WITH TIME ZONE) FROM PUBLIC;
REVOKE ALL ON FUNCTION agent_j7_source_run_receipt_set_hash(UUID) FROM PUBLIC;
REVOKE ALL ON FUNCTION agent_j7_verified_j2_source_revision(
    UUID, UUID, VARCHAR, UUID, UUID, TIMESTAMP WITH TIME ZONE) FROM PUBLIC;
REVOKE ALL ON FUNCTION create_agent_j7_release_context_capture(
    UUID, UUID, UUID, UUID, UUID, UUID, UUID,
    UUID, UUID, UUID, UUID, UUID,
    UUID, VARCHAR, UUID, UUID, VARCHAR, VARCHAR, VARCHAR, VARCHAR,
    JSONB, VARCHAR, VARCHAR) FROM PUBLIC;

COMMENT ON TABLE agent_j7_release_context_captures IS
    'Неизменяемый серверный пакет кандидата выпуска и шести проверенных запусков J1-J6.';
