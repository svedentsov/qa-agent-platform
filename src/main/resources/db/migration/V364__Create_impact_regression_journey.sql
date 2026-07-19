CREATE TABLE IF NOT EXISTS agent_workspace_regression_assessments
(
    journey_id                  UUID PRIMARY KEY,
    workspace_id                UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    idempotency_key             VARCHAR(160)             NOT NULL,
    repository_id               VARCHAR(256)             NOT NULL,
    base_ref                    VARCHAR(255)             NOT NULL,
    base_commit                 VARCHAR(64)              NOT NULL,
    head_ref                    VARCHAR(255)             NOT NULL,
    head_commit                 VARCHAR(64)              NOT NULL,
    diff_snapshot_hash          CHAR(64)                 NOT NULL,
    diff_hash                   CHAR(64)                 NOT NULL,
    impact_hash                 CHAR(64)                 NOT NULL,
    affected_test_set_hash      CHAR(64)                 NOT NULL,
    plan_status                 VARCHAR(32)              NOT NULL,
    plan_hash                   CHAR(64)                 NOT NULL,
    selected_test_set_hash      CHAR(64)                 NOT NULL,
    evaluation_status           VARCHAR(32)              NOT NULL,
    recall_basis_points         INTEGER,
    precision_basis_points      INTEGER,
    target_recall_basis_points  INTEGER                  NOT NULL,
    target_precision_basis_points INTEGER                NOT NULL,
    assessment_hash             CHAR(64)                 NOT NULL UNIQUE,
    document_hash               CHAR(64)                 NOT NULL,
    assessment_json             TEXT                     NOT NULL,
    observed_at                 TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at                  TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at                 TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_workspace_regression_assessment_idempotency
        UNIQUE (workspace_id, idempotency_key),
    CONSTRAINT chk_workspace_regression_commits CHECK (
        base_commit ~ '^([0-9a-f]{40}|[0-9a-f]{64})$'
        AND head_commit ~ '^([0-9a-f]{40}|[0-9a-f]{64})$'
    ),
    CONSTRAINT chk_workspace_regression_hashes CHECK (
        diff_snapshot_hash ~ '^[0-9a-f]{64}$'
        AND diff_hash ~ '^[0-9a-f]{64}$'
        AND impact_hash ~ '^[0-9a-f]{64}$'
        AND affected_test_set_hash ~ '^[0-9a-f]{64}$'
        AND plan_hash ~ '^[0-9a-f]{64}$'
        AND selected_test_set_hash ~ '^[0-9a-f]{64}$'
        AND assessment_hash ~ '^[0-9a-f]{64}$'
        AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_workspace_regression_plan_status
        CHECK (plan_status IN ('READY', 'NOT_EVALUATED')),
    CONSTRAINT chk_workspace_regression_evaluation_status
        CHECK (evaluation_status IN ('PASSED', 'FAILED', 'NOT_EVALUATED')),
    CONSTRAINT chk_workspace_regression_metrics CHECK (
        target_recall_basis_points BETWEEN 1 AND 10000
        AND target_precision_basis_points BETWEEN 1 AND 10000
        AND (
            (evaluation_status = 'NOT_EVALUATED'
                AND recall_basis_points IS NULL AND precision_basis_points IS NULL)
            OR
            (evaluation_status IN ('PASSED', 'FAILED')
                AND recall_basis_points BETWEEN 0 AND 10000
                AND precision_basis_points BETWEEN 0 AND 10000)
        )
    ),
    CONSTRAINT chk_workspace_regression_document_hash CHECK (
        document_hash = encode(digest(convert_to(assessment_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_workspace_regression_document_binding CHECK (
        assessment_json::JSONB ->> 'journeyId' = journey_id::TEXT
        AND assessment_json::JSONB ->> 'workspaceId' = workspace_id::TEXT
        AND assessment_json::JSONB ->> 'assessmentHash' = assessment_hash
        AND assessment_json::JSONB #>> '{diff,snapshotHash}' = diff_snapshot_hash
        AND assessment_json::JSONB #>> '{diff,diffHash}' = diff_hash
        AND assessment_json::JSONB #>> '{impact,impactHash}' = impact_hash
        AND assessment_json::JSONB #>> '{affectedTests,testSetHash}' = affected_test_set_hash
        AND assessment_json::JSONB #>> '{plan,status}' = plan_status
        AND assessment_json::JSONB #>> '{plan,planHash}' = plan_hash
        AND assessment_json::JSONB #>> '{plan,selectedTestSetHash}' = selected_test_set_hash
        AND assessment_json::JSONB #>> '{evaluation,status}' = evaluation_status
    )
);

CREATE INDEX IF NOT EXISTS idx_workspace_regression_assessment_workspace_time
    ON agent_workspace_regression_assessments(workspace_id, recorded_at DESC);

CREATE TABLE IF NOT EXISTS agent_workspace_regression_ci_receipts
(
    receipt_id              UUID PRIMARY KEY,
    journey_id              UUID                     NOT NULL
        REFERENCES agent_workspace_regression_assessments(journey_id) ON DELETE RESTRICT,
    workspace_id            UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    idempotency_key         VARCHAR(160)             NOT NULL,
    provider                VARCHAR(80)              NOT NULL,
    ci_project              VARCHAR(256)             NOT NULL,
    pipeline                VARCHAR(256)             NOT NULL,
    external_run_id         VARCHAR(256)             NOT NULL,
    attempt                 INTEGER                  NOT NULL,
    request_binding_hash    CHAR(64)                 NOT NULL,
    diff_snapshot_hash      CHAR(64)                 NOT NULL,
    base_commit             VARCHAR(64)              NOT NULL,
    head_commit             VARCHAR(64)              NOT NULL,
    plan_hash               CHAR(64)                 NOT NULL,
    selected_test_set_hash  CHAR(64)                 NOT NULL,
    ci_configuration_hash   CHAR(64)                 NOT NULL,
    outcome                 VARCHAR(32)              NOT NULL,
    exit_code               INTEGER                  NOT NULL,
    result_digest           CHAR(64)                 NOT NULL,
    verifier_id             VARCHAR(160)             NOT NULL,
    started_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    finished_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    verified_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    receipt_hash            CHAR(64)                 NOT NULL UNIQUE,
    document_hash           CHAR(64)                 NOT NULL,
    receipt_json            TEXT                     NOT NULL,
    recorded_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_workspace_regression_ci_idempotency UNIQUE (journey_id, idempotency_key),
    CONSTRAINT uq_workspace_regression_ci_external_run
        UNIQUE (provider, ci_project, pipeline, external_run_id, attempt),
    CONSTRAINT chk_workspace_regression_ci_attempt CHECK (attempt > 0),
    CONSTRAINT chk_workspace_regression_ci_outcome
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT')),
    CONSTRAINT chk_workspace_regression_ci_success_exit
        CHECK ((outcome = 'SUCCEEDED' AND exit_code = 0) OR outcome <> 'SUCCEEDED'),
    CONSTRAINT chk_workspace_regression_ci_time
        CHECK (finished_at >= started_at AND verified_at >= finished_at),
    CONSTRAINT chk_workspace_regression_ci_commits CHECK (
        base_commit ~ '^([0-9a-f]{40}|[0-9a-f]{64})$'
        AND head_commit ~ '^([0-9a-f]{40}|[0-9a-f]{64})$'
    ),
    CONSTRAINT chk_workspace_regression_ci_hashes CHECK (
        request_binding_hash ~ '^[0-9a-f]{64}$'
        AND diff_snapshot_hash ~ '^[0-9a-f]{64}$'
        AND plan_hash ~ '^[0-9a-f]{64}$'
        AND selected_test_set_hash ~ '^[0-9a-f]{64}$'
        AND ci_configuration_hash ~ '^[0-9a-f]{64}$'
        AND result_digest ~ '^[0-9a-f]{64}$'
        AND receipt_hash ~ '^[0-9a-f]{64}$'
        AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_workspace_regression_ci_document_hash CHECK (
        document_hash = encode(digest(convert_to(receipt_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_workspace_regression_ci_document_binding CHECK (
        receipt_json::JSONB ->> 'receiptId' = receipt_id::TEXT
        AND receipt_json::JSONB ->> 'journeyId' = journey_id::TEXT
        AND receipt_json::JSONB ->> 'receiptHash' = receipt_hash
        AND receipt_json::JSONB #>> '{binding,workspaceId}' = workspace_id::TEXT
        AND receipt_json::JSONB #>> '{binding,bindingHash}' = request_binding_hash
        AND receipt_json::JSONB #>> '{binding,diffSnapshotHash}' = diff_snapshot_hash
        AND receipt_json::JSONB #>> '{binding,baseCommit}' = base_commit
        AND receipt_json::JSONB #>> '{binding,headCommit}' = head_commit
        AND receipt_json::JSONB #>> '{binding,regressionPlanHash}' = plan_hash
        AND receipt_json::JSONB #>> '{binding,selectedTestSetHash}' = selected_test_set_hash
        AND receipt_json::JSONB #>> '{binding,ciConfigurationHash}' = ci_configuration_hash
        AND receipt_json::JSONB ->> 'outcome' = outcome
        AND JSONB_ARRAY_LENGTH(receipt_json::JSONB -> 'evidence') > 0
    )
);

CREATE INDEX IF NOT EXISTS idx_workspace_regression_ci_journey_time
    ON agent_workspace_regression_ci_receipts(journey_id, verified_at DESC);

CREATE OR REPLACE FUNCTION append_workspace_regression_assessment(
    p_journey_id UUID,
    p_workspace_id UUID,
    p_idempotency_key VARCHAR,
    p_repository_id VARCHAR,
    p_base_ref VARCHAR,
    p_base_commit VARCHAR,
    p_head_ref VARCHAR,
    p_head_commit VARCHAR,
    p_diff_snapshot_hash CHAR(64),
    p_diff_hash CHAR(64),
    p_impact_hash CHAR(64),
    p_affected_hash CHAR(64),
    p_plan_status VARCHAR,
    p_plan_hash CHAR(64),
    p_selected_hash CHAR(64),
    p_evaluation_status VARCHAR,
    p_recall INTEGER,
    p_precision INTEGER,
    p_target_recall INTEGER,
    p_target_precision INTEGER,
    p_assessment_hash CHAR(64),
    p_document_hash CHAR(64),
    p_document_json TEXT,
    p_observed_at TIMESTAMP WITH TIME ZONE,
    p_created_at TIMESTAMP WITH TIME ZONE
)
RETURNS TABLE(stored_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    existing agent_workspace_regression_assessments%ROWTYPE;
BEGIN
    IF p_journey_id IS NULL OR p_workspace_id IS NULL OR p_document_json IS NULL
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL
       OR encode(digest(convert_to(p_document_json, 'UTF8'), 'sha256'), 'hex') <> p_document_hash THEN
        RAISE EXCEPTION 'Regression assessment command is incomplete or corrupt' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_workspace_id::TEXT || ':' || BTRIM(p_idempotency_key), 364));
    SELECT item.* INTO existing
    FROM agent_workspace_regression_assessments item
    WHERE item.workspace_id = p_workspace_id AND item.idempotency_key = BTRIM(p_idempotency_key)
    FOR SHARE;
    IF existing.journey_id IS NOT NULL THEN
        IF existing.journey_id <> p_journey_id
           OR existing.assessment_hash <> p_assessment_hash
           OR existing.document_hash <> p_document_hash THEN
            RAISE EXCEPTION 'Regression assessment idempotency payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.assessment_hash, FALSE;
        RETURN;
    END IF;
    INSERT INTO agent_workspace_regression_assessments(
        journey_id, workspace_id, idempotency_key, repository_id,
        base_ref, base_commit, head_ref, head_commit,
        diff_snapshot_hash, diff_hash, impact_hash, affected_test_set_hash,
        plan_status, plan_hash, selected_test_set_hash, evaluation_status,
        recall_basis_points, precision_basis_points,
        target_recall_basis_points, target_precision_basis_points,
        assessment_hash, document_hash, assessment_json, observed_at, created_at
    ) VALUES (
        p_journey_id, p_workspace_id, BTRIM(p_idempotency_key), p_repository_id,
        p_base_ref, p_base_commit, p_head_ref, p_head_commit,
        p_diff_snapshot_hash, p_diff_hash, p_impact_hash, p_affected_hash,
        p_plan_status, p_plan_hash, p_selected_hash, p_evaluation_status,
        p_recall, p_precision, p_target_recall, p_target_precision,
        p_assessment_hash, p_document_hash, p_document_json, p_observed_at, p_created_at
    );
    RETURN QUERY SELECT p_assessment_hash, TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION append_workspace_regression_ci_receipt(
    p_receipt_id UUID,
    p_journey_id UUID,
    p_workspace_id UUID,
    p_idempotency_key VARCHAR,
    p_provider VARCHAR,
    p_project VARCHAR,
    p_pipeline VARCHAR,
    p_external_run_id VARCHAR,
    p_attempt INTEGER,
    p_binding_hash CHAR(64),
    p_diff_snapshot_hash CHAR(64),
    p_base_commit VARCHAR,
    p_head_commit VARCHAR,
    p_plan_hash CHAR(64),
    p_selected_hash CHAR(64),
    p_config_hash CHAR(64),
    p_outcome VARCHAR,
    p_exit_code INTEGER,
    p_result_digest CHAR(64),
    p_verifier_id VARCHAR,
    p_started_at TIMESTAMP WITH TIME ZONE,
    p_finished_at TIMESTAMP WITH TIME ZONE,
    p_verified_at TIMESTAMP WITH TIME ZONE,
    p_receipt_hash CHAR(64),
    p_document_hash CHAR(64),
    p_document_json TEXT
)
RETURNS TABLE(stored_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    assessment agent_workspace_regression_assessments%ROWTYPE;
    existing agent_workspace_regression_ci_receipts%ROWTYPE;
BEGIN
    IF p_receipt_id IS NULL OR p_journey_id IS NULL OR p_workspace_id IS NULL
       OR p_document_json IS NULL
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL
       OR encode(digest(convert_to(p_document_json, 'UTF8'), 'sha256'), 'hex') <> p_document_hash THEN
        RAISE EXCEPTION 'Regression CI receipt command is incomplete or corrupt' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_journey_id::TEXT || ':' || BTRIM(p_idempotency_key), 364));
    SELECT item.* INTO existing
    FROM agent_workspace_regression_ci_receipts item
    WHERE item.journey_id = p_journey_id AND item.idempotency_key = BTRIM(p_idempotency_key)
    FOR SHARE;
    IF existing.receipt_id IS NOT NULL THEN
        IF existing.receipt_id <> p_receipt_id
           OR existing.receipt_hash <> p_receipt_hash
           OR existing.document_hash <> p_document_hash THEN
            RAISE EXCEPTION 'Regression CI receipt idempotency payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.receipt_hash, FALSE;
        RETURN;
    END IF;
    SELECT item.* INTO assessment
    FROM agent_workspace_regression_assessments item
    WHERE item.journey_id = p_journey_id FOR SHARE;
    IF assessment.journey_id IS NULL
       OR assessment.workspace_id <> p_workspace_id
       OR assessment.plan_status <> 'READY'
       OR assessment.diff_snapshot_hash <> p_diff_snapshot_hash
       OR assessment.base_commit <> p_base_commit
       OR assessment.head_commit <> p_head_commit
       OR assessment.plan_hash <> p_plan_hash
       OR assessment.selected_test_set_hash <> p_selected_hash THEN
        RAISE EXCEPTION 'CI receipt is not exactly bound to a READY regression assessment'
            USING ERRCODE = '23514';
    END IF;
    INSERT INTO agent_workspace_regression_ci_receipts(
        receipt_id, journey_id, workspace_id, idempotency_key,
        provider, ci_project, pipeline, external_run_id, attempt,
        request_binding_hash, diff_snapshot_hash, base_commit, head_commit,
        plan_hash, selected_test_set_hash, ci_configuration_hash,
        outcome, exit_code, result_digest, verifier_id,
        started_at, finished_at, verified_at,
        receipt_hash, document_hash, receipt_json
    ) VALUES (
        p_receipt_id, p_journey_id, p_workspace_id, BTRIM(p_idempotency_key),
        p_provider, p_project, p_pipeline, p_external_run_id, p_attempt,
        p_binding_hash, p_diff_snapshot_hash, p_base_commit, p_head_commit,
        p_plan_hash, p_selected_hash, p_config_hash,
        p_outcome, p_exit_code, p_result_digest, p_verifier_id,
        p_started_at, p_finished_at, p_verified_at,
        p_receipt_hash, p_document_hash, p_document_json
    );
    RETURN QUERY SELECT p_receipt_hash, TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION reject_workspace_regression_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION '% is append-only', TG_TABLE_NAME USING ERRCODE = '23514';
END;
$$;

DROP TRIGGER IF EXISTS trg_workspace_regression_assessment_update
    ON agent_workspace_regression_assessments;
CREATE TRIGGER trg_workspace_regression_assessment_update
    BEFORE UPDATE ON agent_workspace_regression_assessments
    FOR EACH ROW EXECUTE FUNCTION reject_workspace_regression_mutation();
DROP TRIGGER IF EXISTS trg_workspace_regression_assessment_delete
    ON agent_workspace_regression_assessments;
CREATE TRIGGER trg_workspace_regression_assessment_delete
    BEFORE DELETE ON agent_workspace_regression_assessments
    FOR EACH ROW EXECUTE FUNCTION reject_workspace_regression_mutation();

DROP TRIGGER IF EXISTS trg_workspace_regression_ci_update
    ON agent_workspace_regression_ci_receipts;
CREATE TRIGGER trg_workspace_regression_ci_update
    BEFORE UPDATE ON agent_workspace_regression_ci_receipts
    FOR EACH ROW EXECUTE FUNCTION reject_workspace_regression_mutation();
DROP TRIGGER IF EXISTS trg_workspace_regression_ci_delete
    ON agent_workspace_regression_ci_receipts;
CREATE TRIGGER trg_workspace_regression_ci_delete
    BEFORE DELETE ON agent_workspace_regression_ci_receipts
    FOR EACH ROW EXECUTE FUNCTION reject_workspace_regression_mutation();

COMMENT ON TABLE agent_workspace_regression_assessments IS
    'Неизменяемый типизированный снимок J2: diff, влияние, тесты, план и измерение качества выбора.';
COMMENT ON TABLE agent_workspace_regression_ci_receipts IS
    'Неизменяемая квитанция CI, повторно прочитанная из авторитетного API и точно связанная с J2-планом.';
