CREATE TABLE IF NOT EXISTS agent_task_workspace_evidence_receipts
(
    id                      UUID PRIMARY KEY,
    workspace_id            UUID                     NOT NULL REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    run_id                  UUID                     NOT NULL REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    step_id                 UUID                     NOT NULL REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    task_id                 UUID                     NOT NULL REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    worker_id               VARCHAR(160)             NOT NULL,
    fencing_token           BIGINT                   NOT NULL,
    execution_receipt_id    UUID                     NOT NULL REFERENCES agent_task_workspace_step_receipts(receipt_id) ON DELETE RESTRICT,
    evidence_kind           VARCHAR(40)              NOT NULL,
    origin                  VARCHAR(40)              NOT NULL,
    integrity               VARCHAR(40)              NOT NULL,
    result_status           VARCHAR(40)              NOT NULL,
    content_hash            CHAR(64)                 NOT NULL,
    source_receipt_digest   CHAR(64)                 NOT NULL,
    observed_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    verified_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    idempotency_key         VARCHAR(160)             NOT NULL,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_workspace_evidence_idempotency UNIQUE (workspace_id, idempotency_key),
    CONSTRAINT uq_workspace_evidence_receipt_kind UNIQUE (execution_receipt_id, evidence_kind),
    CONSTRAINT chk_workspace_evidence_kind CHECK (evidence_kind IN ('CHECK', 'FINDING', 'DEFECT', 'RETEST_RUN')),
    CONSTRAINT chk_workspace_evidence_origin CHECK (origin = 'EXECUTION_RECEIPT'),
    CONSTRAINT chk_workspace_evidence_integrity CHECK (integrity = 'VERIFIED'),
    CONSTRAINT chk_workspace_evidence_result CHECK (
        result_status IN ('PASSED', 'FAILED', 'CANCELLED', 'TIMED_OUT', 'SKIPPED')
    ),
    CONSTRAINT chk_workspace_evidence_hashes CHECK (
        content_hash ~ '^[0-9a-f]{64}$' AND source_receipt_digest ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_workspace_evidence_time CHECK (verified_at >= observed_at),
    CONSTRAINT chk_workspace_evidence_fencing CHECK (fencing_token >= 0)
);

ALTER TABLE agent_task_workspace_checks
    ADD COLUMN IF NOT EXISTS run_id UUID REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS execution_step_id UUID REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS task_id UUID REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS evidence_receipt_id UUID REFERENCES agent_task_workspace_evidence_receipts(id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS evidence_origin VARCHAR(40) NOT NULL DEFAULT 'LEGACY_UNVERIFIED',
    ADD COLUMN IF NOT EXISTS evidence_integrity VARCHAR(40) NOT NULL DEFAULT 'LEGACY_UNVERIFIED',
    ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS ready_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS blocked_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS timed_out_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS cancelled_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS skipped_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS verified_at TIMESTAMP WITH TIME ZONE;

ALTER TABLE agent_task_workspace_checks DROP CONSTRAINT IF EXISTS chk_agent_task_workspace_checks_status;

UPDATE agent_task_workspace_checks
SET status = 'UNKNOWN',
    evidence_origin = 'MANUAL_NOTE',
    evidence_integrity = 'MANUAL_UNVERIFIED',
    evidence_receipt_id = NULL,
    verified_at = NULL,
    integrity_status = 'MANUAL_UNVERIFIED',
    excluded_from_execution_metrics = TRUE,
    version = GREATEST(version, 1),
    updated_at = clock_timestamp()
WHERE evidence_receipt_id IS NULL;

ALTER TABLE agent_task_workspace_checks
    ADD CONSTRAINT chk_agent_task_workspace_checks_status CHECK (
        status IN ('UNKNOWN', 'READY', 'RUNNING', 'PASSED', 'FAILED', 'BLOCKED', 'TIMED_OUT', 'CANCELLED', 'SKIPPED')
    );
ALTER TABLE agent_task_workspace_checks
    ADD CONSTRAINT chk_agent_task_workspace_checks_evidence CHECK (
        (evidence_integrity = 'VERIFIED'
            AND evidence_origin = 'EXECUTION_RECEIPT'
            AND evidence_receipt_id IS NOT NULL
            AND run_id IS NOT NULL
            AND execution_step_id IS NOT NULL
            AND task_id IS NOT NULL)
        OR (evidence_integrity IN ('MANUAL_UNVERIFIED', 'LEGACY_UNVERIFIED', 'INVALID')
            AND evidence_origin IN ('MANUAL_NOTE', 'MANUAL_OBSERVATION', 'LEGACY_UNVERIFIED'))
    );
ALTER TABLE agent_task_workspace_checks
    ADD CONSTRAINT chk_agent_task_workspace_checks_manual_not_passed CHECK (
        status <> 'PASSED' OR (evidence_origin = 'EXECUTION_RECEIPT' AND evidence_integrity = 'VERIFIED')
    );
ALTER TABLE agent_task_workspace_checks
    ADD CONSTRAINT chk_agent_task_workspace_checks_version CHECK (version >= 0);

CREATE TABLE IF NOT EXISTS agent_task_workspace_findings
(
    id                    UUID PRIMARY KEY,
    workspace_id          UUID                     NOT NULL REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    run_id                UUID REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    step_id               UUID REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    task_id               UUID REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    finding_type          VARCHAR(160)             NOT NULL,
    severity              VARCHAR(40)              NOT NULL,
    summary               TEXT                     NOT NULL,
    status                VARCHAR(40)              NOT NULL,
    evidence_origin       VARCHAR(40)              NOT NULL,
    evidence_integrity    VARCHAR(40)              NOT NULL,
    evidence_receipt_id   UUID REFERENCES agent_task_workspace_evidence_receipts(id) ON DELETE RESTRICT,
    version               BIGINT                   NOT NULL DEFAULT 0,
    ready_at              TIMESTAMP WITH TIME ZONE,
    started_at            TIMESTAMP WITH TIME ZONE,
    finished_at           TIMESTAMP WITH TIME ZONE,
    blocked_at            TIMESTAMP WITH TIME ZONE,
    timed_out_at          TIMESTAMP WITH TIME ZONE,
    cancelled_at          TIMESTAMP WITH TIME ZONE,
    skipped_at            TIMESTAMP WITH TIME ZONE,
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    updated_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_workspace_finding_status CHECK (
        status IN ('UNKNOWN', 'READY', 'RUNNING', 'PASSED', 'FAILED', 'BLOCKED', 'TIMED_OUT', 'CANCELLED', 'SKIPPED')
    ),
    CONSTRAINT chk_workspace_finding_origin CHECK (
        evidence_origin IN ('EXECUTION_RECEIPT', 'MANUAL_OBSERVATION', 'LEGACY_UNVERIFIED')
    ),
    CONSTRAINT chk_workspace_finding_integrity CHECK (
        evidence_integrity IN ('VERIFIED', 'MANUAL_UNVERIFIED', 'LEGACY_UNVERIFIED', 'INVALID')
    ),
    CONSTRAINT chk_workspace_finding_manual_not_confirmed CHECK (
        status <> 'PASSED' OR (evidence_origin = 'EXECUTION_RECEIPT' AND evidence_integrity = 'VERIFIED')
    ),
    CONSTRAINT chk_workspace_finding_context CHECK (
        (evidence_integrity = 'VERIFIED' AND run_id IS NOT NULL AND step_id IS NOT NULL
            AND task_id IS NOT NULL AND evidence_receipt_id IS NOT NULL)
        OR evidence_integrity <> 'VERIFIED'
    ),
    CONSTRAINT chk_workspace_finding_version CHECK (version >= 0)
);

ALTER TABLE agent_task_workspace_defects
    ADD COLUMN IF NOT EXISTS source_run_id UUID REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS source_finding_id UUID REFERENCES agent_task_workspace_findings(id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS original_evidence_receipt_id UUID REFERENCES agent_task_workspace_evidence_receipts(id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS fix_reference TEXT,
    ADD COLUMN IF NOT EXISTS current_retest_run_id UUID,
    ADD COLUMN IF NOT EXISTS evidence_origin VARCHAR(40) NOT NULL DEFAULT 'LEGACY_UNVERIFIED',
    ADD COLUMN IF NOT EXISTS evidence_integrity VARCHAR(40) NOT NULL DEFAULT 'LEGACY_UNVERIFIED',
    ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS opened_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS fixed_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS ready_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS running_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS blocked_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS timed_out_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS cancelled_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS skipped_at TIMESTAMP WITH TIME ZONE;

ALTER TABLE agent_task_workspace_defects DROP CONSTRAINT IF EXISTS chk_agent_task_workspace_defects_status;

UPDATE agent_task_workspace_defects
SET status = CASE
        WHEN status IN ('RETEST_PASSED', 'RETEST_FAILED') THEN 'RETEST_UNKNOWN'
        WHEN status = 'CLOSED' THEN 'UNKNOWN'
        ELSE status
    END,
    retest_status = CASE
        WHEN retest_status = 'RETEST_PASSED' OR status IN ('RETEST_PASSED', 'RETEST_FAILED') THEN 'RETEST_UNKNOWN'
        ELSE retest_status
    END,
    evidence_origin = 'MANUAL_OBSERVATION',
    evidence_integrity = 'LEGACY_UNVERIFIED',
    original_evidence_receipt_id = NULL,
    closed_at = CASE WHEN status = 'CLOSED' THEN NULL ELSE closed_at END,
    version = GREATEST(version, 1),
    updated_at = clock_timestamp();

ALTER TABLE agent_task_workspace_defects
    ADD CONSTRAINT chk_agent_task_workspace_defects_status CHECK (
        status IN ('UNKNOWN', 'READY', 'RUNNING', 'OPEN', 'FIXED', 'RETEST_READY', 'RETEST_RUNNING',
                   'RETEST_PASSED', 'RETEST_FAILED', 'RETEST_UNKNOWN', 'BLOCKED', 'TIMED_OUT',
                   'CANCELLED', 'SKIPPED', 'CLOSED')
    );
ALTER TABLE agent_task_workspace_defects
    ADD CONSTRAINT chk_workspace_defect_verified_source CHECK (
        (evidence_integrity = 'VERIFIED' AND evidence_origin = 'EXECUTION_RECEIPT'
            AND source_run_id IS NOT NULL AND source_finding_id IS NOT NULL
            AND original_evidence_receipt_id IS NOT NULL)
        OR evidence_integrity <> 'VERIFIED'
    );
ALTER TABLE agent_task_workspace_defects
    ADD CONSTRAINT chk_workspace_defect_evidence_classification CHECK (
        evidence_origin IN ('EXECUTION_RECEIPT', 'MANUAL_OBSERVATION', 'LEGACY_UNVERIFIED')
        AND evidence_integrity IN ('VERIFIED', 'MANUAL_UNVERIFIED', 'LEGACY_UNVERIFIED', 'INVALID')
    );
ALTER TABLE agent_task_workspace_defects
    ADD CONSTRAINT chk_workspace_defect_close_receipt CHECK (
        status <> 'CLOSED' OR (current_retest_run_id IS NOT NULL AND closed_at IS NOT NULL)
    );
ALTER TABLE agent_task_workspace_defects
    ADD CONSTRAINT chk_workspace_defect_version CHECK (version >= 0);

CREATE TABLE IF NOT EXISTS agent_task_workspace_retest_runs
(
    id                    UUID PRIMARY KEY,
    workspace_id          UUID                     NOT NULL REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    defect_id             UUID                     NOT NULL REFERENCES agent_task_workspace_defects(id) ON DELETE RESTRICT,
    source_run_id         UUID                     NOT NULL REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    execution_run_id      UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    fix_reference         TEXT                     NOT NULL,
    status                VARCHAR(40)              NOT NULL,
    execution_receipt_id  UUID REFERENCES agent_task_workspace_step_receipts(receipt_id) ON DELETE RESTRICT,
    evidence_receipt_id   UUID REFERENCES agent_task_workspace_evidence_receipts(id) ON DELETE RESTRICT,
    version               BIGINT                   NOT NULL DEFAULT 0,
    ready_at              TIMESTAMP WITH TIME ZONE,
    started_at            TIMESTAMP WITH TIME ZONE,
    finished_at           TIMESTAMP WITH TIME ZONE,
    blocked_at            TIMESTAMP WITH TIME ZONE,
    timed_out_at          TIMESTAMP WITH TIME ZONE,
    cancelled_at          TIMESTAMP WITH TIME ZONE,
    skipped_at            TIMESTAMP WITH TIME ZONE,
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    updated_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_workspace_retest_defect_run UNIQUE (defect_id, execution_run_id),
    CONSTRAINT chk_workspace_retest_separate_run CHECK (source_run_id <> execution_run_id),
    CONSTRAINT chk_workspace_retest_status CHECK (
        status IN ('UNKNOWN', 'READY', 'RUNNING', 'PASSED', 'FAILED', 'BLOCKED', 'TIMED_OUT', 'CANCELLED', 'SKIPPED')
    ),
    CONSTRAINT chk_workspace_retest_passed_receipt CHECK (
        status <> 'PASSED' OR (execution_receipt_id IS NOT NULL AND evidence_receipt_id IS NOT NULL)
    ),
    CONSTRAINT chk_workspace_retest_version CHECK (version >= 0)
);

ALTER TABLE agent_task_workspace_defects
    ADD CONSTRAINT fk_workspace_defect_current_retest
        FOREIGN KEY (current_retest_run_id) REFERENCES agent_task_workspace_retest_runs(id) ON DELETE RESTRICT;

CREATE TABLE IF NOT EXISTS agent_task_workspace_verification_events
(
    sequence_no          BIGSERIAL PRIMARY KEY,
    event_id             UUID                     NOT NULL UNIQUE,
    workspace_id         UUID                     NOT NULL REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    entity_type          VARCHAR(40)              NOT NULL,
    entity_id            UUID                     NOT NULL,
    idempotency_key      VARCHAR(160)             NOT NULL,
    version_before       BIGINT,
    version_after        BIGINT                   NOT NULL,
    status_before        VARCHAR(40),
    status_after         VARCHAR(40)              NOT NULL,
    evidence_receipt_id  UUID REFERENCES agent_task_workspace_evidence_receipts(id) ON DELETE RESTRICT,
    actor                VARCHAR(160)              NOT NULL,
    reason_code          VARCHAR(160)              NOT NULL,
    details_json         TEXT                     NOT NULL DEFAULT '{}',
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_workspace_verification_event_idempotency
        UNIQUE (workspace_id, idempotency_key, entity_type),
    CONSTRAINT chk_workspace_verification_entity_type CHECK (
        entity_type IN ('EVIDENCE_RECEIPT', 'CHECK', 'FINDING', 'DEFECT', 'RETEST_RUN')
    ),
    CONSTRAINT chk_workspace_verification_versions CHECK (
        version_after >= 0 AND (version_before IS NULL OR version_after >= version_before)
    )
);

CREATE INDEX IF NOT EXISTS idx_workspace_verification_events_entity
    ON agent_task_workspace_verification_events(entity_type, entity_id, sequence_no);
CREATE INDEX IF NOT EXISTS idx_workspace_findings_status
    ON agent_task_workspace_findings(workspace_id, status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_workspace_retests_defect
    ON agent_task_workspace_retest_runs(defect_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_workspace_evidence_context
    ON agent_task_workspace_evidence_receipts(workspace_id, run_id, step_id, task_id);

CREATE OR REPLACE FUNCTION reject_workspace_verification_append_only_mutation()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION '% is append-only', TG_TABLE_NAME USING ERRCODE = '23514';
END;
$$;

DROP TRIGGER IF EXISTS trg_workspace_evidence_append_only ON agent_task_workspace_evidence_receipts;
CREATE TRIGGER trg_workspace_evidence_append_only
    BEFORE UPDATE OR DELETE ON agent_task_workspace_evidence_receipts
    FOR EACH ROW EXECUTE FUNCTION reject_workspace_verification_append_only_mutation();

DROP TRIGGER IF EXISTS trg_workspace_verification_events_append_only ON agent_task_workspace_verification_events;
CREATE TRIGGER trg_workspace_verification_events_append_only
    BEFORE UPDATE OR DELETE ON agent_task_workspace_verification_events
    FOR EACH ROW EXECUTE FUNCTION reject_workspace_verification_append_only_mutation();

CREATE OR REPLACE FUNCTION protect_workspace_defect_original_evidence()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.workspace_id IS DISTINCT FROM NEW.workspace_id
       OR OLD.source_run_id IS DISTINCT FROM NEW.source_run_id
       OR OLD.source_finding_id IS DISTINCT FROM NEW.source_finding_id
       OR OLD.original_evidence_receipt_id IS DISTINCT FROM NEW.original_evidence_receipt_id
       OR OLD.evidence_origin IS DISTINCT FROM NEW.evidence_origin
       OR OLD.evidence_integrity IS DISTINCT FROM NEW.evidence_integrity THEN
        RAISE EXCEPTION 'Original defect evidence is immutable' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_protect_workspace_defect_original_evidence ON agent_task_workspace_defects;
CREATE TRIGGER trg_protect_workspace_defect_original_evidence
    BEFORE UPDATE ON agent_task_workspace_defects
    FOR EACH ROW EXECUTE FUNCTION protect_workspace_defect_original_evidence();

CREATE OR REPLACE FUNCTION protect_workspace_manual_evidence_provenance()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.evidence_origin IN ('MANUAL_NOTE', 'MANUAL_OBSERVATION', 'LEGACY_UNVERIFIED')
       AND (NEW.evidence_origin IS DISTINCT FROM OLD.evidence_origin
            OR NEW.evidence_integrity IS DISTINCT FROM OLD.evidence_integrity
            OR NEW.evidence_receipt_id IS DISTINCT FROM OLD.evidence_receipt_id) THEN
        RAISE EXCEPTION 'Manual or legacy verification provenance is immutable' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_protect_workspace_manual_check_evidence ON agent_task_workspace_checks;
CREATE TRIGGER trg_protect_workspace_manual_check_evidence
    BEFORE UPDATE ON agent_task_workspace_checks
    FOR EACH ROW EXECUTE FUNCTION protect_workspace_manual_evidence_provenance();

DROP TRIGGER IF EXISTS trg_protect_workspace_manual_finding_evidence ON agent_task_workspace_findings;
CREATE TRIGGER trg_protect_workspace_manual_finding_evidence
    BEFORE UPDATE ON agent_task_workspace_findings
    FOR EACH ROW EXECUTE FUNCTION protect_workspace_manual_evidence_provenance();

CREATE OR REPLACE FUNCTION workspace_result_status(p_outcome VARCHAR)
RETURNS VARCHAR LANGUAGE sql IMMUTABLE AS $$
    SELECT CASE p_outcome
        WHEN 'SUCCEEDED' THEN 'PASSED'
        WHEN 'FAILED' THEN 'FAILED'
        WHEN 'CANCELLED' THEN 'CANCELLED'
        WHEN 'TIMED_OUT' THEN 'TIMED_OUT'
        WHEN 'SKIPPED' THEN 'SKIPPED'
        ELSE 'UNKNOWN'
    END
$$;

CREATE OR REPLACE FUNCTION workspace_verification_transition_allowed(
    p_entity_type VARCHAR,
    p_from VARCHAR,
    p_to VARCHAR,
    p_verified BOOLEAN,
    p_newer BOOLEAN,
    p_separate_run BOOLEAN,
    p_fix_linked BOOLEAN,
    p_manual BOOLEAN
)
RETURNS BOOLEAN LANGUAGE plpgsql IMMUTABLE AS $$
BEGIN
    IF p_from = p_to THEN
        RETURN TRUE;
    END IF;
    IF p_entity_type = 'CHECK' THEN
        IF p_manual AND p_to = 'PASSED' THEN RETURN FALSE; END IF;
        RETURN CASE p_from
            WHEN 'UNKNOWN' THEN p_to IN ('READY', 'BLOCKED', 'CANCELLED', 'SKIPPED')
                OR (p_to IN ('PASSED', 'FAILED') AND p_verified)
            WHEN 'READY' THEN p_to IN ('RUNNING', 'BLOCKED', 'CANCELLED', 'SKIPPED')
                OR (p_to IN ('PASSED', 'FAILED') AND p_verified)
            WHEN 'RUNNING' THEN p_to IN ('BLOCKED', 'TIMED_OUT', 'CANCELLED', 'SKIPPED')
                OR (p_to IN ('PASSED', 'FAILED') AND p_verified)
            ELSE FALSE
        END;
    ELSIF p_entity_type = 'FINDING' THEN
        IF p_manual AND p_to IN ('PASSED', 'FAILED') THEN RETURN FALSE; END IF;
        RETURN CASE p_from
            WHEN 'UNKNOWN' THEN (p_to = 'READY' AND p_verified) OR p_to IN ('BLOCKED', 'CANCELLED', 'SKIPPED')
            WHEN 'READY' THEN p_to IN ('RUNNING', 'BLOCKED', 'CANCELLED', 'SKIPPED')
                OR (p_to IN ('PASSED', 'FAILED') AND p_verified)
            WHEN 'RUNNING' THEN p_to IN ('BLOCKED', 'TIMED_OUT', 'CANCELLED', 'SKIPPED')
                OR (p_to IN ('PASSED', 'FAILED') AND p_verified)
            ELSE FALSE
        END;
    ELSIF p_entity_type = 'RETEST_RUN' THEN
        RETURN CASE p_from
            WHEN 'UNKNOWN' THEN (p_to = 'READY' AND p_separate_run AND p_fix_linked)
                OR p_to IN ('BLOCKED', 'CANCELLED', 'SKIPPED')
            WHEN 'READY' THEN p_to IN ('RUNNING', 'BLOCKED', 'CANCELLED', 'SKIPPED')
                OR (p_to IN ('PASSED', 'FAILED') AND p_verified AND p_newer AND p_separate_run AND p_fix_linked)
            WHEN 'RUNNING' THEN p_to IN ('BLOCKED', 'TIMED_OUT', 'CANCELLED', 'SKIPPED')
                OR (p_to IN ('PASSED', 'FAILED') AND p_verified AND p_newer AND p_separate_run AND p_fix_linked)
            ELSE FALSE
        END;
    END IF;
    RETURN FALSE;
END;
$$;

CREATE OR REPLACE FUNCTION workspace_defect_transition_allowed(
    p_from VARCHAR,
    p_to VARCHAR,
    p_verified BOOLEAN,
    p_newer BOOLEAN,
    p_separate_run BOOLEAN,
    p_fix_linked BOOLEAN
)
RETURNS BOOLEAN LANGUAGE plpgsql IMMUTABLE AS $$
BEGIN
    IF p_from = p_to THEN RETURN TRUE; END IF;
    RETURN CASE p_from
        WHEN 'UNKNOWN' THEN (p_to IN ('READY', 'OPEN') AND p_verified) OR p_to IN ('BLOCKED', 'CANCELLED', 'SKIPPED')
        WHEN 'READY' THEN p_to = 'RUNNING' OR (p_to = 'OPEN' AND p_verified) OR p_to IN ('BLOCKED', 'CANCELLED', 'SKIPPED')
        WHEN 'RUNNING' THEN (p_to = 'OPEN' AND p_verified) OR p_to IN ('BLOCKED', 'TIMED_OUT', 'CANCELLED', 'SKIPPED')
        WHEN 'OPEN' THEN (p_to = 'FIXED' AND p_fix_linked) OR p_to IN ('BLOCKED', 'CANCELLED')
        WHEN 'FIXED' THEN (p_to = 'RETEST_READY' AND p_separate_run AND p_fix_linked)
            OR p_to IN ('BLOCKED', 'CANCELLED', 'SKIPPED')
        WHEN 'RETEST_READY' THEN p_to = 'RETEST_RUNNING'
            OR (p_to IN ('RETEST_PASSED', 'RETEST_FAILED') AND p_verified AND p_newer AND p_separate_run AND p_fix_linked)
            OR p_to IN ('BLOCKED', 'CANCELLED', 'SKIPPED')
        WHEN 'RETEST_RUNNING' THEN
            (p_to IN ('RETEST_PASSED', 'RETEST_FAILED') AND p_verified AND p_newer AND p_separate_run AND p_fix_linked)
            OR p_to IN ('BLOCKED', 'TIMED_OUT', 'CANCELLED', 'SKIPPED')
        WHEN 'RETEST_FAILED' THEN (p_to = 'FIXED' AND p_fix_linked) OR p_to IN ('BLOCKED', 'CANCELLED')
        WHEN 'RETEST_PASSED' THEN p_to = 'CLOSED' AND p_verified AND p_newer AND p_separate_run AND p_fix_linked
        WHEN 'RETEST_UNKNOWN' THEN (p_to = 'FIXED' AND p_fix_linked)
            OR (p_to = 'RETEST_READY' AND p_separate_run AND p_fix_linked)
        ELSE FALSE
    END;
END;
$$;

CREATE OR REPLACE FUNCTION append_workspace_verification_event(
    p_workspace_id UUID,
    p_entity_type VARCHAR,
    p_entity_id UUID,
    p_idempotency_key VARCHAR,
    p_version_before BIGINT,
    p_version_after BIGINT,
    p_status_before VARCHAR,
    p_status_after VARCHAR,
    p_evidence_receipt_id UUID,
    p_actor VARCHAR,
    p_reason_code VARCHAR,
    p_details JSONB
)
RETURNS VOID LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO agent_task_workspace_verification_events(
        event_id, workspace_id, entity_type, entity_id, idempotency_key,
        version_before, version_after, status_before, status_after,
        evidence_receipt_id, actor, reason_code, details_json
    ) VALUES (
        gen_random_uuid(), p_workspace_id, p_entity_type, p_entity_id, BTRIM(p_idempotency_key),
        p_version_before, p_version_after, p_status_before, p_status_after,
        p_evidence_receipt_id, BTRIM(p_actor), p_reason_code, COALESCE(p_details, '{}'::JSONB)::TEXT
    );
END;
$$;

CREATE OR REPLACE FUNCTION accept_workspace_execution_evidence(
    p_evidence_id UUID,
    p_execution_receipt_id UUID,
    p_evidence_kind VARCHAR,
    p_idempotency_key VARCHAR
)
RETURNS SETOF agent_task_workspace_evidence_receipts
LANGUAGE plpgsql AS $$
DECLARE
    source_receipt agent_task_workspace_step_receipts%ROWTYPE;
    source_step agent_task_workspace_run_steps%ROWTYPE;
    source_run agent_task_workspace_runs%ROWTYPE;
    source_task agent_runtime_tasks%ROWTYPE;
    source_workspace agent_task_workspaces%ROWTYPE;
    existing agent_task_workspace_evidence_receipts%ROWTYPE;
    mapped_status VARCHAR;
BEGIN
    IF p_evidence_id IS NULL OR p_execution_receipt_id IS NULL
       OR p_evidence_kind NOT IN ('CHECK', 'FINDING', 'DEFECT', 'RETEST_RUN')
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL THEN
        RAISE EXCEPTION 'Evidence command is incomplete' USING ERRCODE = '22023';
    END IF;

    SELECT receipt.* INTO source_receipt
    FROM agent_task_workspace_step_receipts receipt
    WHERE receipt.receipt_id = p_execution_receipt_id
    FOR SHARE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Execution receipt is absent' USING ERRCODE = '55000';
    END IF;

    SELECT step.* INTO source_step
    FROM agent_task_workspace_run_steps step
    WHERE step.id = source_receipt.step_id
      AND step.run_id = source_receipt.run_id
      AND step.queue_task_id = source_receipt.task_id
    FOR SHARE;
    SELECT run.* INTO source_run
    FROM agent_task_workspace_runs run
    WHERE run.id = source_receipt.run_id
      AND run.board_id = source_receipt.board_id
    FOR SHARE;
    SELECT task.* INTO source_task
    FROM agent_runtime_tasks task
    WHERE task.id = source_receipt.task_id
      AND task.board_id = source_receipt.board_id
    FOR SHARE;
    IF source_step.id IS NULL OR source_run.id IS NULL OR source_task.id IS NULL THEN
        RAISE EXCEPTION 'Execution context does not match receipt' USING ERRCODE = '55000';
    END IF;

    SELECT workspace.* INTO source_workspace
    FROM agent_task_workspaces workspace
    WHERE workspace.id = source_run.workspace_id
    FOR SHARE;
    mapped_status := workspace_result_status(source_receipt.outcome);
    IF source_workspace.id IS NULL
       OR source_task.claim_version <> source_receipt.fencing_token
       OR mapped_status = 'UNKNOWN'
       OR source_receipt.verified_at IS NULL
       OR NULLIF(BTRIM(source_receipt.verifier_id), '') IS NULL
       OR source_receipt.verified_at < source_run.started_at
       OR (source_receipt.outcome = 'SUCCEEDED' AND source_task.status <> 'SUCCEEDED')
       OR (source_receipt.outcome <> 'SUCCEEDED' AND source_task.status <> source_receipt.outcome)
       OR EXISTS (
            SELECT 1 FROM agent_runtime_task_leases lease
            WHERE lease.task_id = source_task.id
              AND (lease.worker_id <> source_receipt.worker_id
                   OR lease.fencing_token <> source_receipt.fencing_token)
       ) THEN
        RAISE EXCEPTION 'Receipt worker, lease, fencing, task, or time is not verified by database state'
            USING ERRCODE = '55000';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(
        source_workspace.id::TEXT || ':' || BTRIM(p_idempotency_key), 362));
    SELECT evidence.* INTO existing
    FROM agent_task_workspace_evidence_receipts evidence
    WHERE evidence.workspace_id = source_workspace.id
      AND evidence.idempotency_key = BTRIM(p_idempotency_key);
    IF FOUND THEN
        IF existing.id <> p_evidence_id
           OR existing.execution_receipt_id <> p_execution_receipt_id
           OR existing.evidence_kind <> p_evidence_kind THEN
            RAISE EXCEPTION 'Evidence idempotency key is bound to different input' USING ERRCODE = '23505';
        END IF;
        RETURN NEXT existing;
        RETURN;
    END IF;

    INSERT INTO agent_task_workspace_evidence_receipts(
        id, workspace_id, run_id, step_id, task_id, worker_id, fencing_token,
        execution_receipt_id, evidence_kind, origin, integrity, result_status,
        content_hash, source_receipt_digest, observed_at, verified_at, idempotency_key
    ) VALUES (
        p_evidence_id, source_workspace.id, source_run.id, source_step.id, source_task.id,
        source_receipt.worker_id, source_receipt.fencing_token, source_receipt.receipt_id,
        p_evidence_kind, 'EXECUTION_RECEIPT', 'VERIFIED', mapped_status,
        source_receipt.output_hash, source_receipt.receipt_digest,
        source_receipt.verified_at, source_receipt.verified_at, BTRIM(p_idempotency_key)
    ) RETURNING * INTO existing;

    PERFORM append_workspace_verification_event(
        existing.workspace_id, 'EVIDENCE_RECEIPT', existing.id, p_idempotency_key,
        NULL, 0, NULL, existing.result_status, existing.id, existing.worker_id,
        'EXECUTION_RECEIPT_VERIFIED', jsonb_build_object(
            'runId', existing.run_id,
            'stepId', existing.step_id,
            'taskId', existing.task_id,
            'fencingToken', existing.fencing_token
        )
    );
    RETURN NEXT existing;
END;
$$;

CREATE OR REPLACE FUNCTION record_workspace_manual_check(
    p_check_id UUID,
    p_workspace_id UUID,
    p_check_type VARCHAR,
    p_note TEXT,
    p_actor VARCHAR,
    p_idempotency_key VARCHAR
)
RETURNS SETOF agent_task_workspace_checks
LANGUAGE plpgsql AS $$
DECLARE
    result agent_task_workspace_checks%ROWTYPE;
    replay agent_task_workspace_verification_events%ROWTYPE;
BEGIN
    IF p_check_id IS NULL OR p_workspace_id IS NULL
       OR NULLIF(BTRIM(p_check_type), '') IS NULL OR NULLIF(BTRIM(p_note), '') IS NULL
       OR NULLIF(BTRIM(p_actor), '') IS NULL OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL
       OR NOT EXISTS (SELECT 1 FROM agent_task_workspaces workspace WHERE workspace.id = p_workspace_id) THEN
        RAISE EXCEPTION 'Manual check command is incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_workspace_id::TEXT || ':' || BTRIM(p_idempotency_key), 362));
    SELECT event.* INTO replay FROM agent_task_workspace_verification_events event
    WHERE event.workspace_id = p_workspace_id AND event.idempotency_key = BTRIM(p_idempotency_key)
      AND event.entity_type = 'CHECK' AND event.entity_id = p_check_id;
    IF FOUND THEN
        RETURN QUERY SELECT * FROM agent_task_workspace_checks check_record WHERE check_record.id = p_check_id;
        RETURN;
    END IF;

    INSERT INTO agent_task_workspace_checks(
        id, workspace_id, check_type, status, summary, evidence_json,
        evidence_origin, evidence_integrity, integrity_status, excluded_from_execution_metrics,
        version, created_at, updated_at
    ) VALUES (
        p_check_id, p_workspace_id, BTRIM(p_check_type), 'UNKNOWN', p_note,
        jsonb_build_object('origin', 'MANUAL_NOTE', 'actor', BTRIM(p_actor))::TEXT,
        'MANUAL_NOTE', 'MANUAL_UNVERIFIED', 'MANUAL_UNVERIFIED', TRUE,
        0, clock_timestamp(), clock_timestamp()
    ) RETURNING * INTO result;
    PERFORM append_workspace_verification_event(
        p_workspace_id, 'CHECK', p_check_id, p_idempotency_key, NULL, 0,
        NULL, 'UNKNOWN', NULL, p_actor, 'MANUAL_NOTE_RECORDED', '{}'::JSONB
    );
    RETURN NEXT result;
END;
$$;

CREATE OR REPLACE FUNCTION record_workspace_verified_check(
    p_check_id UUID,
    p_evidence_id UUID,
    p_check_type VARCHAR,
    p_summary TEXT,
    p_idempotency_key VARCHAR
)
RETURNS SETOF agent_task_workspace_checks
LANGUAGE plpgsql AS $$
DECLARE
    evidence agent_task_workspace_evidence_receipts%ROWTYPE;
    result agent_task_workspace_checks%ROWTYPE;
    replay agent_task_workspace_verification_events%ROWTYPE;
BEGIN
    SELECT receipt.* INTO evidence FROM agent_task_workspace_evidence_receipts receipt
    WHERE receipt.id = p_evidence_id AND receipt.evidence_kind = 'CHECK'
      AND receipt.integrity = 'VERIFIED' FOR SHARE;
    IF evidence.id IS NULL OR p_check_id IS NULL OR NULLIF(BTRIM(p_check_type), '') IS NULL
       OR NULLIF(BTRIM(p_summary), '') IS NULL OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL THEN
        RAISE EXCEPTION 'Verified check command is incomplete or evidence is invalid' USING ERRCODE = '55000';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(evidence.workspace_id::TEXT || ':' || BTRIM(p_idempotency_key), 362));
    SELECT event.* INTO replay FROM agent_task_workspace_verification_events event
    WHERE event.workspace_id = evidence.workspace_id AND event.idempotency_key = BTRIM(p_idempotency_key)
      AND event.entity_type = 'CHECK' AND event.entity_id = p_check_id;
    IF FOUND THEN
        RETURN QUERY SELECT * FROM agent_task_workspace_checks check_record WHERE check_record.id = p_check_id;
        RETURN;
    END IF;

    INSERT INTO agent_task_workspace_checks(
        id, workspace_id, run_id, execution_step_id, task_id, route_step_id, assigned_agent_id,
        check_type, status, summary, evidence_json, evidence_receipt_id,
        evidence_origin, evidence_integrity, integrity_status, excluded_from_execution_metrics,
        version, ready_at, finished_at, verified_at,
        created_at, updated_at
    ) VALUES (
        p_check_id, evidence.workspace_id, evidence.run_id, evidence.step_id, evidence.task_id,
        evidence.step_id::TEXT, evidence.worker_id, BTRIM(p_check_type), evidence.result_status,
        p_summary, jsonb_build_object('evidenceReceiptId', evidence.id)::TEXT, evidence.id,
        'EXECUTION_RECEIPT', 'VERIFIED', 'VERIFIED_EXECUTION_RECEIPT', FALSE,
        0, evidence.verified_at,
        CASE WHEN evidence.result_status IN ('PASSED', 'FAILED', 'CANCELLED', 'TIMED_OUT', 'SKIPPED')
            THEN evidence.verified_at ELSE NULL END,
        evidence.verified_at, clock_timestamp(), clock_timestamp()
    ) RETURNING * INTO result;
    PERFORM append_workspace_verification_event(
        evidence.workspace_id, 'CHECK', p_check_id, p_idempotency_key, NULL, 0,
        'UNKNOWN', result.status, evidence.id, evidence.worker_id,
        'VERIFIED_CHECK_RECORDED', '{}'::JSONB
    );
    RETURN NEXT result;
END;
$$;

CREATE OR REPLACE FUNCTION transition_workspace_check(
    p_check_id UUID,
    p_expected_version BIGINT,
    p_target_status VARCHAR,
    p_evidence_id UUID,
    p_reason TEXT,
    p_idempotency_key VARCHAR
)
RETURNS SETOF agent_task_workspace_checks
LANGUAGE plpgsql AS $$
DECLARE
    current_record agent_task_workspace_checks%ROWTYPE;
    result agent_task_workspace_checks%ROWTYPE;
    evidence agent_task_workspace_evidence_receipts%ROWTYPE;
    replay agent_task_workspace_verification_events%ROWTYPE;
    verified BOOLEAN;
    manual_origin BOOLEAN;
BEGIN
    SELECT check_record.* INTO current_record FROM agent_task_workspace_checks check_record
    WHERE check_record.id = p_check_id FOR UPDATE;
    IF current_record.id IS NULL OR p_expected_version IS NULL OR p_expected_version < 0
       OR p_target_status NOT IN ('UNKNOWN', 'READY', 'RUNNING', 'PASSED', 'FAILED', 'BLOCKED', 'TIMED_OUT', 'CANCELLED', 'SKIPPED')
       OR NULLIF(BTRIM(p_reason), '') IS NULL OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL THEN
        RAISE EXCEPTION 'Check transition command is incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(
        current_record.workspace_id::TEXT || ':' || BTRIM(p_idempotency_key), 362));
    SELECT event.* INTO replay FROM agent_task_workspace_verification_events event
    WHERE event.workspace_id = current_record.workspace_id AND event.idempotency_key = BTRIM(p_idempotency_key)
      AND event.entity_type = 'CHECK' AND event.entity_id = p_check_id;
    IF FOUND THEN RETURN NEXT current_record; RETURN; END IF;
    IF current_record.version <> p_expected_version THEN
        RAISE EXCEPTION 'Check version changed' USING ERRCODE = '40001';
    END IF;

    IF p_evidence_id IS NOT NULL THEN
        SELECT receipt.* INTO evidence FROM agent_task_workspace_evidence_receipts receipt
        WHERE receipt.id = p_evidence_id AND receipt.workspace_id = current_record.workspace_id
          AND receipt.evidence_kind = 'CHECK' AND receipt.integrity = 'VERIFIED' FOR SHARE;
        IF evidence.id IS NULL THEN
            RAISE EXCEPTION 'Check evidence is absent or belongs to another workspace' USING ERRCODE = '42501';
        END IF;
        IF p_target_status IN ('PASSED', 'FAILED') AND evidence.result_status <> p_target_status THEN
            RAISE EXCEPTION 'Check target differs from verified receipt outcome' USING ERRCODE = '55000';
        END IF;
    END IF;
    verified := current_record.evidence_integrity = 'VERIFIED' OR evidence.id IS NOT NULL;
    manual_origin := current_record.evidence_origin IN ('MANUAL_NOTE', 'MANUAL_OBSERVATION', 'LEGACY_UNVERIFIED');
    IF manual_origin AND evidence.id IS NOT NULL THEN
        RAISE EXCEPTION 'Manual check cannot be converted to execution evidence' USING ERRCODE = '55000';
    END IF;
    IF NOT workspace_verification_transition_allowed(
        'CHECK', current_record.status, p_target_status, verified, FALSE, FALSE, FALSE, manual_origin) THEN
        RAISE EXCEPTION 'Check transition is forbidden' USING ERRCODE = '55000';
    END IF;

    UPDATE agent_task_workspace_checks check_record
    SET status = p_target_status,
        run_id = COALESCE(evidence.run_id, check_record.run_id),
        execution_step_id = COALESCE(evidence.step_id, check_record.execution_step_id),
        task_id = COALESCE(evidence.task_id, check_record.task_id),
        evidence_receipt_id = COALESCE(evidence.id, check_record.evidence_receipt_id),
        evidence_origin = CASE WHEN evidence.id IS NOT NULL THEN 'EXECUTION_RECEIPT' ELSE check_record.evidence_origin END,
        evidence_integrity = CASE WHEN evidence.id IS NOT NULL THEN 'VERIFIED' ELSE check_record.evidence_integrity END,
        integrity_status = CASE WHEN evidence.id IS NOT NULL THEN 'VERIFIED_EXECUTION_RECEIPT' ELSE check_record.integrity_status END,
        excluded_from_execution_metrics = CASE WHEN evidence.id IS NOT NULL THEN FALSE ELSE check_record.excluded_from_execution_metrics END,
        ready_at = CASE WHEN p_target_status = 'READY' THEN clock_timestamp() ELSE check_record.ready_at END,
        started_at = CASE WHEN p_target_status = 'RUNNING' THEN clock_timestamp() ELSE check_record.started_at END,
        finished_at = CASE WHEN p_target_status IN ('PASSED', 'FAILED', 'BLOCKED', 'TIMED_OUT', 'CANCELLED', 'SKIPPED')
            THEN clock_timestamp() ELSE check_record.finished_at END,
        blocked_at = CASE WHEN p_target_status = 'BLOCKED' THEN clock_timestamp() ELSE check_record.blocked_at END,
        timed_out_at = CASE WHEN p_target_status = 'TIMED_OUT' THEN clock_timestamp() ELSE check_record.timed_out_at END,
        cancelled_at = CASE WHEN p_target_status = 'CANCELLED' THEN clock_timestamp() ELSE check_record.cancelled_at END,
        skipped_at = CASE WHEN p_target_status = 'SKIPPED' THEN clock_timestamp() ELSE check_record.skipped_at END,
        verified_at = CASE WHEN evidence.id IS NOT NULL THEN evidence.verified_at ELSE check_record.verified_at END,
        version = version + 1,
        updated_at = clock_timestamp()
    WHERE check_record.id = p_check_id AND check_record.version = p_expected_version
    RETURNING * INTO result;
    IF result.id IS NULL THEN RAISE EXCEPTION 'Check CAS conflict' USING ERRCODE = '40001'; END IF;
    PERFORM append_workspace_verification_event(
        result.workspace_id, 'CHECK', result.id, p_idempotency_key,
        current_record.version, result.version, current_record.status, result.status,
        result.evidence_receipt_id, COALESCE(evidence.worker_id, 'system'), 'CHECK_TRANSITION',
        jsonb_build_object('reason', p_reason)
    );
    RETURN NEXT result;
END;
$$;

CREATE OR REPLACE FUNCTION record_workspace_manual_finding(
    p_finding_id UUID,
    p_workspace_id UUID,
    p_finding_type VARCHAR,
    p_severity VARCHAR,
    p_observation TEXT,
    p_actor VARCHAR,
    p_idempotency_key VARCHAR
)
RETURNS SETOF agent_task_workspace_findings
LANGUAGE plpgsql AS $$
DECLARE
    result agent_task_workspace_findings%ROWTYPE;
    replay agent_task_workspace_verification_events%ROWTYPE;
BEGIN
    IF p_finding_id IS NULL OR p_workspace_id IS NULL
       OR NULLIF(BTRIM(p_finding_type), '') IS NULL OR NULLIF(BTRIM(p_severity), '') IS NULL
       OR NULLIF(BTRIM(p_observation), '') IS NULL OR NULLIF(BTRIM(p_actor), '') IS NULL
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL
       OR NOT EXISTS (SELECT 1 FROM agent_task_workspaces workspace WHERE workspace.id = p_workspace_id) THEN
        RAISE EXCEPTION 'Manual finding command is incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_workspace_id::TEXT || ':' || BTRIM(p_idempotency_key), 362));
    SELECT event.* INTO replay FROM agent_task_workspace_verification_events event
    WHERE event.workspace_id = p_workspace_id AND event.idempotency_key = BTRIM(p_idempotency_key)
      AND event.entity_type = 'FINDING' AND event.entity_id = p_finding_id;
    IF FOUND THEN
        RETURN QUERY SELECT * FROM agent_task_workspace_findings finding WHERE finding.id = p_finding_id;
        RETURN;
    END IF;
    INSERT INTO agent_task_workspace_findings(
        id, workspace_id, finding_type, severity, summary, status,
        evidence_origin, evidence_integrity, version
    ) VALUES (
        p_finding_id, p_workspace_id, BTRIM(p_finding_type), BTRIM(p_severity), p_observation,
        'UNKNOWN', 'MANUAL_OBSERVATION', 'MANUAL_UNVERIFIED', 0
    ) RETURNING * INTO result;
    PERFORM append_workspace_verification_event(
        p_workspace_id, 'FINDING', p_finding_id, p_idempotency_key, NULL, 0,
        NULL, 'UNKNOWN', NULL, p_actor, 'MANUAL_OBSERVATION_RECORDED', '{}'::JSONB
    );
    RETURN NEXT result;
END;
$$;

CREATE OR REPLACE FUNCTION record_workspace_verified_finding(
    p_finding_id UUID,
    p_evidence_id UUID,
    p_finding_type VARCHAR,
    p_severity VARCHAR,
    p_summary TEXT,
    p_idempotency_key VARCHAR
)
RETURNS SETOF agent_task_workspace_findings
LANGUAGE plpgsql AS $$
DECLARE
    evidence agent_task_workspace_evidence_receipts%ROWTYPE;
    result agent_task_workspace_findings%ROWTYPE;
    replay agent_task_workspace_verification_events%ROWTYPE;
BEGIN
    SELECT receipt.* INTO evidence FROM agent_task_workspace_evidence_receipts receipt
    WHERE receipt.id = p_evidence_id AND receipt.evidence_kind = 'FINDING'
      AND receipt.integrity = 'VERIFIED' FOR SHARE;
    IF evidence.id IS NULL OR p_finding_id IS NULL OR NULLIF(BTRIM(p_finding_type), '') IS NULL
       OR NULLIF(BTRIM(p_severity), '') IS NULL OR NULLIF(BTRIM(p_summary), '') IS NULL
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL THEN
        RAISE EXCEPTION 'Verified finding command is incomplete or evidence is invalid' USING ERRCODE = '55000';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(evidence.workspace_id::TEXT || ':' || BTRIM(p_idempotency_key), 362));
    SELECT event.* INTO replay FROM agent_task_workspace_verification_events event
    WHERE event.workspace_id = evidence.workspace_id AND event.idempotency_key = BTRIM(p_idempotency_key)
      AND event.entity_type = 'FINDING' AND event.entity_id = p_finding_id;
    IF FOUND THEN
        RETURN QUERY SELECT * FROM agent_task_workspace_findings finding WHERE finding.id = p_finding_id;
        RETURN;
    END IF;
    INSERT INTO agent_task_workspace_findings(
        id, workspace_id, run_id, step_id, task_id, finding_type, severity, summary,
        status, evidence_origin, evidence_integrity, evidence_receipt_id, version, ready_at
    ) VALUES (
        p_finding_id, evidence.workspace_id, evidence.run_id, evidence.step_id, evidence.task_id,
        BTRIM(p_finding_type), BTRIM(p_severity), p_summary, 'READY',
        'EXECUTION_RECEIPT', 'VERIFIED', evidence.id, 0, evidence.verified_at
    ) RETURNING * INTO result;
    PERFORM append_workspace_verification_event(
        evidence.workspace_id, 'FINDING', p_finding_id, p_idempotency_key, NULL, 0,
        'UNKNOWN', 'READY', evidence.id, evidence.worker_id, 'VERIFIED_FINDING_READY', '{}'::JSONB
    );
    RETURN NEXT result;
END;
$$;

CREATE OR REPLACE FUNCTION transition_workspace_finding(
    p_finding_id UUID,
    p_expected_version BIGINT,
    p_target_status VARCHAR,
    p_evidence_id UUID,
    p_reason TEXT,
    p_idempotency_key VARCHAR
)
RETURNS SETOF agent_task_workspace_findings
LANGUAGE plpgsql AS $$
DECLARE
    current_record agent_task_workspace_findings%ROWTYPE;
    result agent_task_workspace_findings%ROWTYPE;
    evidence agent_task_workspace_evidence_receipts%ROWTYPE;
    replay agent_task_workspace_verification_events%ROWTYPE;
    verified BOOLEAN;
    manual_origin BOOLEAN;
BEGIN
    SELECT finding.* INTO current_record FROM agent_task_workspace_findings finding
    WHERE finding.id = p_finding_id FOR UPDATE;
    IF current_record.id IS NULL OR p_expected_version IS NULL OR p_expected_version < 0
       OR p_target_status NOT IN ('UNKNOWN', 'READY', 'RUNNING', 'PASSED', 'FAILED', 'BLOCKED', 'TIMED_OUT', 'CANCELLED', 'SKIPPED')
       OR NULLIF(BTRIM(p_reason), '') IS NULL OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL THEN
        RAISE EXCEPTION 'Finding transition command is incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(
        current_record.workspace_id::TEXT || ':' || BTRIM(p_idempotency_key), 362));
    SELECT event.* INTO replay FROM agent_task_workspace_verification_events event
    WHERE event.workspace_id = current_record.workspace_id AND event.idempotency_key = BTRIM(p_idempotency_key)
      AND event.entity_type = 'FINDING' AND event.entity_id = p_finding_id;
    IF FOUND THEN RETURN NEXT current_record; RETURN; END IF;
    IF current_record.version <> p_expected_version THEN
        RAISE EXCEPTION 'Finding version changed' USING ERRCODE = '40001';
    END IF;
    IF p_evidence_id IS NOT NULL THEN
        SELECT receipt.* INTO evidence FROM agent_task_workspace_evidence_receipts receipt
        WHERE receipt.id = p_evidence_id AND receipt.workspace_id = current_record.workspace_id
          AND receipt.evidence_kind = 'FINDING' AND receipt.integrity = 'VERIFIED' FOR SHARE;
        IF evidence.id IS NULL THEN
            RAISE EXCEPTION 'Finding evidence is absent or belongs to another workspace' USING ERRCODE = '42501';
        END IF;
    END IF;
    verified := current_record.evidence_integrity = 'VERIFIED' OR evidence.id IS NOT NULL;
    manual_origin := current_record.evidence_origin IN ('MANUAL_OBSERVATION', 'LEGACY_UNVERIFIED');
    IF manual_origin AND evidence.id IS NOT NULL THEN
        RAISE EXCEPTION 'Manual finding cannot be converted to execution evidence' USING ERRCODE = '55000';
    END IF;
    IF NOT workspace_verification_transition_allowed(
        'FINDING', current_record.status, p_target_status, verified, FALSE, FALSE, FALSE, manual_origin) THEN
        RAISE EXCEPTION 'Finding transition is forbidden' USING ERRCODE = '55000';
    END IF;
    UPDATE agent_task_workspace_findings finding
    SET status = p_target_status,
        run_id = COALESCE(evidence.run_id, finding.run_id),
        step_id = COALESCE(evidence.step_id, finding.step_id),
        task_id = COALESCE(evidence.task_id, finding.task_id),
        evidence_receipt_id = COALESCE(evidence.id, finding.evidence_receipt_id),
        evidence_origin = CASE WHEN evidence.id IS NOT NULL THEN 'EXECUTION_RECEIPT' ELSE finding.evidence_origin END,
        evidence_integrity = CASE WHEN evidence.id IS NOT NULL THEN 'VERIFIED' ELSE finding.evidence_integrity END,
        ready_at = CASE WHEN p_target_status = 'READY' THEN clock_timestamp() ELSE finding.ready_at END,
        started_at = CASE WHEN p_target_status = 'RUNNING' THEN clock_timestamp() ELSE finding.started_at END,
        finished_at = CASE WHEN p_target_status IN ('PASSED', 'FAILED', 'BLOCKED', 'TIMED_OUT', 'CANCELLED', 'SKIPPED')
            THEN clock_timestamp() ELSE finding.finished_at END,
        blocked_at = CASE WHEN p_target_status = 'BLOCKED' THEN clock_timestamp() ELSE finding.blocked_at END,
        timed_out_at = CASE WHEN p_target_status = 'TIMED_OUT' THEN clock_timestamp() ELSE finding.timed_out_at END,
        cancelled_at = CASE WHEN p_target_status = 'CANCELLED' THEN clock_timestamp() ELSE finding.cancelled_at END,
        skipped_at = CASE WHEN p_target_status = 'SKIPPED' THEN clock_timestamp() ELSE finding.skipped_at END,
        version = version + 1,
        updated_at = clock_timestamp()
    WHERE finding.id = p_finding_id AND finding.version = p_expected_version
    RETURNING * INTO result;
    IF result.id IS NULL THEN RAISE EXCEPTION 'Finding CAS conflict' USING ERRCODE = '40001'; END IF;
    PERFORM append_workspace_verification_event(
        result.workspace_id, 'FINDING', result.id, p_idempotency_key,
        current_record.version, result.version, current_record.status, result.status,
        result.evidence_receipt_id, COALESCE(evidence.worker_id, 'system'), 'FINDING_TRANSITION',
        jsonb_build_object('reason', p_reason)
    );
    RETURN NEXT result;
END;
$$;

CREATE OR REPLACE FUNCTION open_verified_workspace_defect(
    p_defect_id UUID,
    p_finding_id UUID,
    p_severity VARCHAR,
    p_idempotency_key VARCHAR
)
RETURNS SETOF agent_task_workspace_defects
LANGUAGE plpgsql AS $$
DECLARE
    finding agent_task_workspace_findings%ROWTYPE;
    evidence agent_task_workspace_evidence_receipts%ROWTYPE;
    result agent_task_workspace_defects%ROWTYPE;
    replay agent_task_workspace_verification_events%ROWTYPE;
BEGIN
    SELECT finding_record.* INTO finding FROM agent_task_workspace_findings finding_record
    WHERE finding_record.id = p_finding_id FOR SHARE;
    IF finding.id IS NULL OR finding.status <> 'PASSED'
       OR finding.evidence_origin <> 'EXECUTION_RECEIPT' OR finding.evidence_integrity <> 'VERIFIED'
       OR p_defect_id IS NULL OR NULLIF(BTRIM(p_severity), '') IS NULL
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL THEN
        RAISE EXCEPTION 'Only a confirmed finding can open a defect' USING ERRCODE = '55000';
    END IF;
    SELECT receipt.* INTO evidence FROM agent_task_workspace_evidence_receipts receipt
    WHERE receipt.id = finding.evidence_receipt_id AND receipt.workspace_id = finding.workspace_id
      AND receipt.integrity = 'VERIFIED' FOR SHARE;
    IF evidence.id IS NULL OR evidence.run_id <> finding.run_id THEN
        RAISE EXCEPTION 'Finding evidence is absent or inconsistent' USING ERRCODE = '55000';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(
        finding.workspace_id::TEXT || ':' || BTRIM(p_idempotency_key), 362));
    SELECT event.* INTO replay FROM agent_task_workspace_verification_events event
    WHERE event.workspace_id = finding.workspace_id AND event.idempotency_key = BTRIM(p_idempotency_key)
      AND event.entity_type = 'DEFECT' AND event.entity_id = p_defect_id;
    IF FOUND THEN
        RETURN QUERY SELECT * FROM agent_task_workspace_defects defect WHERE defect.id = p_defect_id;
        RETURN;
    END IF;
    IF NOT workspace_defect_transition_allowed('UNKNOWN', 'OPEN', TRUE, FALSE, FALSE, FALSE) THEN
        RAISE EXCEPTION 'Defect open transition is forbidden' USING ERRCODE = '55000';
    END IF;
    INSERT INTO agent_task_workspace_defects(
        id, workspace_id, scenario_id, severity, status, observed, expected, evidence_json,
        route_step_id, assigned_agent_id, source_run_id, source_finding_id,
        original_evidence_receipt_id, evidence_origin, evidence_integrity,
        version, opened_at, created_at, updated_at
    ) VALUES (
        p_defect_id, finding.workspace_id, finding.id::TEXT, BTRIM(p_severity), 'OPEN',
        finding.summary, 'Требуется исправление подтверждённой находки',
        jsonb_build_object('originalEvidenceReceiptId', evidence.id)::TEXT,
        finding.step_id::TEXT, evidence.worker_id, finding.run_id, finding.id, evidence.id,
        'EXECUTION_RECEIPT', 'VERIFIED', 0, clock_timestamp(), clock_timestamp(), clock_timestamp()
    ) RETURNING * INTO result;
    PERFORM append_workspace_verification_event(
        result.workspace_id, 'DEFECT', result.id, p_idempotency_key, NULL, 0,
        'UNKNOWN', 'OPEN', evidence.id, evidence.worker_id, 'VERIFIED_DEFECT_OPENED', '{}'::JSONB
    );
    RETURN NEXT result;
END;
$$;

CREATE OR REPLACE FUNCTION link_workspace_defect_fix(
    p_defect_id UUID,
    p_expected_version BIGINT,
    p_fix_reference TEXT,
    p_idempotency_key VARCHAR
)
RETURNS SETOF agent_task_workspace_defects
LANGUAGE plpgsql AS $$
DECLARE
    current_record agent_task_workspace_defects%ROWTYPE;
    result agent_task_workspace_defects%ROWTYPE;
    replay agent_task_workspace_verification_events%ROWTYPE;
BEGIN
    SELECT defect.* INTO current_record FROM agent_task_workspace_defects defect
    WHERE defect.id = p_defect_id FOR UPDATE;
    IF current_record.id IS NULL OR p_expected_version IS NULL OR p_expected_version < 0
       OR NULLIF(BTRIM(p_fix_reference), '') IS NULL OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL THEN
        RAISE EXCEPTION 'Fix link command is incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(
        current_record.workspace_id::TEXT || ':' || BTRIM(p_idempotency_key), 362));
    SELECT event.* INTO replay FROM agent_task_workspace_verification_events event
    WHERE event.workspace_id = current_record.workspace_id AND event.idempotency_key = BTRIM(p_idempotency_key)
      AND event.entity_type = 'DEFECT' AND event.entity_id = p_defect_id;
    IF FOUND THEN RETURN NEXT current_record; RETURN; END IF;
    IF current_record.version <> p_expected_version THEN
        RAISE EXCEPTION 'Defect version changed' USING ERRCODE = '40001';
    END IF;
    IF NOT workspace_defect_transition_allowed(
        current_record.status, 'FIXED', current_record.evidence_integrity = 'VERIFIED',
        FALSE, FALSE, TRUE) THEN
        RAISE EXCEPTION 'Defect cannot accept a fix in current state' USING ERRCODE = '55000';
    END IF;
    UPDATE agent_task_workspace_defects defect
    SET status = 'FIXED', fix_reference = BTRIM(p_fix_reference), fix_summary = BTRIM(p_fix_reference),
        fixed_at = clock_timestamp(), current_retest_run_id = NULL,
        version = version + 1, updated_at = clock_timestamp()
    WHERE defect.id = p_defect_id AND defect.version = p_expected_version
    RETURNING * INTO result;
    IF result.id IS NULL THEN RAISE EXCEPTION 'Defect CAS conflict' USING ERRCODE = '40001'; END IF;
    PERFORM append_workspace_verification_event(
        result.workspace_id, 'DEFECT', result.id, p_idempotency_key,
        current_record.version, result.version, current_record.status, result.status,
        result.original_evidence_receipt_id, 'system', 'FIX_REFERENCE_LINKED',
        jsonb_build_object('fixReference', result.fix_reference)
    );
    RETURN NEXT result;
END;
$$;

CREATE OR REPLACE FUNCTION start_workspace_retest_run(
    p_retest_id UUID,
    p_defect_id UUID,
    p_execution_run_id UUID,
    p_expected_defect_version BIGINT,
    p_idempotency_key VARCHAR
)
RETURNS SETOF agent_task_workspace_retest_runs
LANGUAGE plpgsql AS $$
DECLARE
    defect agent_task_workspace_defects%ROWTYPE;
    execution_run agent_task_workspace_runs%ROWTYPE;
    result agent_task_workspace_retest_runs%ROWTYPE;
    replay agent_task_workspace_verification_events%ROWTYPE;
    next_defect agent_task_workspace_defects%ROWTYPE;
BEGIN
    SELECT defect_record.* INTO defect FROM agent_task_workspace_defects defect_record
    WHERE defect_record.id = p_defect_id FOR UPDATE;
    IF defect.id IS NULL OR p_retest_id IS NULL OR p_execution_run_id IS NULL
       OR p_expected_defect_version IS NULL OR p_expected_defect_version < 0
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL THEN
        RAISE EXCEPTION 'Retest start command is incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(
        defect.workspace_id::TEXT || ':' || BTRIM(p_idempotency_key), 362));
    SELECT event.* INTO replay FROM agent_task_workspace_verification_events event
    WHERE event.workspace_id = defect.workspace_id AND event.idempotency_key = BTRIM(p_idempotency_key)
      AND event.entity_type = 'RETEST_RUN' AND event.entity_id = p_retest_id;
    IF FOUND THEN
        RETURN QUERY SELECT * FROM agent_task_workspace_retest_runs retest WHERE retest.id = p_retest_id;
        RETURN;
    END IF;
    IF defect.version <> p_expected_defect_version THEN
        RAISE EXCEPTION 'Defect version changed' USING ERRCODE = '40001';
    END IF;
    SELECT run.* INTO execution_run FROM agent_task_workspace_runs run
    WHERE run.id = p_execution_run_id AND run.workspace_id = defect.workspace_id FOR SHARE;
    IF execution_run.id IS NULL OR execution_run.id = defect.source_run_id
       OR defect.fixed_at IS NULL OR execution_run.started_at <= defect.fixed_at
       OR NULLIF(BTRIM(defect.fix_reference), '') IS NULL
       OR NOT workspace_defect_transition_allowed(
            defect.status, 'RETEST_READY', defect.evidence_integrity = 'VERIFIED',
            FALSE, TRUE, TRUE) THEN
        RAISE EXCEPTION 'Retest must be a newer separate run linked to the stored fix' USING ERRCODE = '55000';
    END IF;
    IF NOT workspace_verification_transition_allowed(
        'RETEST_RUN', 'UNKNOWN', 'READY', FALSE, FALSE, TRUE, TRUE, FALSE) THEN
        RAISE EXCEPTION 'Retest READY transition is forbidden' USING ERRCODE = '55000';
    END IF;
    INSERT INTO agent_task_workspace_retest_runs(
        id, workspace_id, defect_id, source_run_id, execution_run_id,
        fix_reference, status, version, ready_at
    ) VALUES (
        p_retest_id, defect.workspace_id, defect.id, defect.source_run_id,
        execution_run.id, defect.fix_reference, 'READY', 0, clock_timestamp()
    ) RETURNING * INTO result;
    UPDATE agent_task_workspace_defects defect_record
    SET status = 'RETEST_READY', current_retest_run_id = result.id,
        version = version + 1, updated_at = clock_timestamp()
    WHERE defect_record.id = defect.id AND defect_record.version = p_expected_defect_version
    RETURNING * INTO next_defect;
    IF next_defect.id IS NULL THEN RAISE EXCEPTION 'Defect CAS conflict' USING ERRCODE = '40001'; END IF;
    PERFORM append_workspace_verification_event(
        result.workspace_id, 'RETEST_RUN', result.id, p_idempotency_key,
        NULL, 0, 'UNKNOWN', 'READY', NULL, 'system', 'SEPARATE_RETEST_CREATED',
        jsonb_build_object('sourceRunId', result.source_run_id, 'executionRunId', result.execution_run_id)
    );
    PERFORM append_workspace_verification_event(
        next_defect.workspace_id, 'DEFECT', next_defect.id, p_idempotency_key,
        defect.version, next_defect.version, defect.status, next_defect.status,
        next_defect.original_evidence_receipt_id, 'system', 'RETEST_LINKED',
        jsonb_build_object('retestRunId', result.id)
    );
    RETURN NEXT result;
END;
$$;

CREATE OR REPLACE FUNCTION transition_workspace_retest_run(
    p_retest_id UUID,
    p_expected_version BIGINT,
    p_target_status VARCHAR,
    p_reason TEXT,
    p_idempotency_key VARCHAR
)
RETURNS SETOF agent_task_workspace_retest_runs
LANGUAGE plpgsql AS $$
DECLARE
    retest agent_task_workspace_retest_runs%ROWTYPE;
    defect agent_task_workspace_defects%ROWTYPE;
    result agent_task_workspace_retest_runs%ROWTYPE;
    next_defect agent_task_workspace_defects%ROWTYPE;
    replay agent_task_workspace_verification_events%ROWTYPE;
    next_defect_status VARCHAR;
BEGIN
    SELECT retest_record.* INTO retest FROM agent_task_workspace_retest_runs retest_record
    WHERE retest_record.id = p_retest_id FOR UPDATE;
    IF retest.id IS NULL OR p_expected_version IS NULL OR p_expected_version < 0
       OR p_target_status NOT IN ('RUNNING', 'BLOCKED', 'TIMED_OUT', 'CANCELLED', 'SKIPPED')
       OR NULLIF(BTRIM(p_reason), '') IS NULL OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL THEN
        RAISE EXCEPTION 'Retest transition command is incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(
        retest.workspace_id::TEXT || ':' || BTRIM(p_idempotency_key), 362));
    SELECT event.* INTO replay FROM agent_task_workspace_verification_events event
    WHERE event.workspace_id = retest.workspace_id AND event.idempotency_key = BTRIM(p_idempotency_key)
      AND event.entity_type = 'RETEST_RUN' AND event.entity_id = p_retest_id;
    IF FOUND THEN RETURN NEXT retest; RETURN; END IF;
    IF retest.version <> p_expected_version THEN
        RAISE EXCEPTION 'Retest version changed' USING ERRCODE = '40001';
    END IF;
    SELECT defect_record.* INTO defect FROM agent_task_workspace_defects defect_record
    WHERE defect_record.id = retest.defect_id FOR UPDATE;
    IF defect.id IS NULL OR defect.current_retest_run_id <> retest.id
       OR NOT workspace_verification_transition_allowed(
            'RETEST_RUN', retest.status, p_target_status, FALSE, FALSE, TRUE, TRUE, FALSE) THEN
        RAISE EXCEPTION 'Retest transition is forbidden' USING ERRCODE = '55000';
    END IF;
    next_defect_status := CASE p_target_status
        WHEN 'RUNNING' THEN 'RETEST_RUNNING'
        ELSE p_target_status
    END;
    IF NOT workspace_defect_transition_allowed(
        defect.status, next_defect_status, FALSE, FALSE, TRUE, TRUE) THEN
        RAISE EXCEPTION 'Defect cannot accept retest transition' USING ERRCODE = '55000';
    END IF;
    UPDATE agent_task_workspace_retest_runs retest_record
    SET status = p_target_status,
        started_at = CASE WHEN p_target_status = 'RUNNING' THEN clock_timestamp() ELSE retest_record.started_at END,
        finished_at = CASE WHEN p_target_status IN ('BLOCKED', 'TIMED_OUT', 'CANCELLED', 'SKIPPED')
            THEN clock_timestamp() ELSE retest_record.finished_at END,
        blocked_at = CASE WHEN p_target_status = 'BLOCKED' THEN clock_timestamp() ELSE retest_record.blocked_at END,
        timed_out_at = CASE WHEN p_target_status = 'TIMED_OUT' THEN clock_timestamp() ELSE retest_record.timed_out_at END,
        cancelled_at = CASE WHEN p_target_status = 'CANCELLED' THEN clock_timestamp() ELSE retest_record.cancelled_at END,
        skipped_at = CASE WHEN p_target_status = 'SKIPPED' THEN clock_timestamp() ELSE retest_record.skipped_at END,
        version = version + 1, updated_at = clock_timestamp()
    WHERE retest_record.id = retest.id AND retest_record.version = p_expected_version
    RETURNING * INTO result;
    IF result.id IS NULL THEN RAISE EXCEPTION 'Retest CAS conflict' USING ERRCODE = '40001'; END IF;
    UPDATE agent_task_workspace_defects defect_record
    SET status = next_defect_status,
        version = version + 1, updated_at = clock_timestamp(),
        running_at = CASE WHEN next_defect_status = 'RETEST_RUNNING' THEN clock_timestamp() ELSE defect_record.running_at END,
        blocked_at = CASE WHEN next_defect_status = 'BLOCKED' THEN clock_timestamp() ELSE defect_record.blocked_at END,
        timed_out_at = CASE WHEN next_defect_status = 'TIMED_OUT' THEN clock_timestamp() ELSE defect_record.timed_out_at END,
        cancelled_at = CASE WHEN next_defect_status = 'CANCELLED' THEN clock_timestamp() ELSE defect_record.cancelled_at END,
        skipped_at = CASE WHEN next_defect_status = 'SKIPPED' THEN clock_timestamp() ELSE defect_record.skipped_at END
    WHERE defect_record.id = defect.id AND defect_record.version = defect.version
    RETURNING * INTO next_defect;
    IF next_defect.id IS NULL THEN RAISE EXCEPTION 'Defect CAS conflict' USING ERRCODE = '40001'; END IF;
    PERFORM append_workspace_verification_event(
        result.workspace_id, 'RETEST_RUN', result.id, p_idempotency_key,
        retest.version, result.version, retest.status, result.status,
        result.evidence_receipt_id, 'system', 'RETEST_TRANSITION', jsonb_build_object('reason', p_reason)
    );
    PERFORM append_workspace_verification_event(
        next_defect.workspace_id, 'DEFECT', next_defect.id, p_idempotency_key,
        defect.version, next_defect.version, defect.status, next_defect.status,
        next_defect.original_evidence_receipt_id, 'system', 'DEFECT_RETEST_TRANSITION',
        jsonb_build_object('retestRunId', result.id)
    );
    RETURN NEXT result;
END;
$$;

CREATE OR REPLACE FUNCTION complete_workspace_retest_run(
    p_retest_id UUID,
    p_expected_version BIGINT,
    p_evidence_id UUID,
    p_idempotency_key VARCHAR
)
RETURNS SETOF agent_task_workspace_retest_runs
LANGUAGE plpgsql AS $$
DECLARE
    retest agent_task_workspace_retest_runs%ROWTYPE;
    defect agent_task_workspace_defects%ROWTYPE;
    evidence agent_task_workspace_evidence_receipts%ROWTYPE;
    original_evidence agent_task_workspace_evidence_receipts%ROWTYPE;
    result agent_task_workspace_retest_runs%ROWTYPE;
    next_defect agent_task_workspace_defects%ROWTYPE;
    replay agent_task_workspace_verification_events%ROWTYPE;
    next_defect_status VARCHAR;
BEGIN
    SELECT retest_record.* INTO retest FROM agent_task_workspace_retest_runs retest_record
    WHERE retest_record.id = p_retest_id FOR UPDATE;
    IF retest.id IS NULL OR p_expected_version IS NULL OR p_expected_version < 0
       OR p_evidence_id IS NULL OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL THEN
        RAISE EXCEPTION 'Retest completion command is incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(
        retest.workspace_id::TEXT || ':' || BTRIM(p_idempotency_key), 362));
    SELECT event.* INTO replay FROM agent_task_workspace_verification_events event
    WHERE event.workspace_id = retest.workspace_id AND event.idempotency_key = BTRIM(p_idempotency_key)
      AND event.entity_type = 'RETEST_RUN' AND event.entity_id = p_retest_id;
    IF FOUND THEN RETURN NEXT retest; RETURN; END IF;
    IF retest.version <> p_expected_version THEN
        RAISE EXCEPTION 'Retest version changed' USING ERRCODE = '40001';
    END IF;
    SELECT defect_record.* INTO defect FROM agent_task_workspace_defects defect_record
    WHERE defect_record.id = retest.defect_id FOR UPDATE;
    SELECT receipt.* INTO evidence FROM agent_task_workspace_evidence_receipts receipt
    WHERE receipt.id = p_evidence_id AND receipt.workspace_id = retest.workspace_id
      AND receipt.evidence_kind = 'RETEST_RUN' AND receipt.integrity = 'VERIFIED' FOR SHARE;
    SELECT receipt.* INTO original_evidence FROM agent_task_workspace_evidence_receipts receipt
    WHERE receipt.id = defect.original_evidence_receipt_id FOR SHARE;
    IF defect.id IS NULL OR evidence.id IS NULL OR original_evidence.id IS NULL
       OR defect.current_retest_run_id <> retest.id
       OR evidence.run_id <> retest.execution_run_id
       OR evidence.run_id = retest.source_run_id
       OR evidence.verified_at <= original_evidence.verified_at
       OR defect.fixed_at IS NULL OR evidence.verified_at <= defect.fixed_at
       OR NOT workspace_verification_transition_allowed(
            'RETEST_RUN', retest.status, evidence.result_status, TRUE, TRUE, TRUE, TRUE, FALSE) THEN
        RAISE EXCEPTION 'Retest receipt is stale, unrelated, or unverified' USING ERRCODE = '55000';
    END IF;
    next_defect_status := CASE evidence.result_status
        WHEN 'PASSED' THEN 'RETEST_PASSED'
        WHEN 'FAILED' THEN 'RETEST_FAILED'
        WHEN 'BLOCKED' THEN 'BLOCKED'
        WHEN 'TIMED_OUT' THEN 'TIMED_OUT'
        WHEN 'CANCELLED' THEN 'CANCELLED'
        WHEN 'SKIPPED' THEN 'SKIPPED'
        ELSE NULL
    END;
    IF next_defect_status IS NULL OR NOT workspace_defect_transition_allowed(
        defect.status, next_defect_status, TRUE, TRUE, TRUE, TRUE) THEN
        RAISE EXCEPTION 'Defect cannot accept retest outcome' USING ERRCODE = '55000';
    END IF;
    UPDATE agent_task_workspace_retest_runs retest_record
    SET status = evidence.result_status,
        execution_receipt_id = evidence.execution_receipt_id,
        evidence_receipt_id = evidence.id,
        started_at = COALESCE(retest_record.started_at, retest_record.ready_at),
        finished_at = evidence.verified_at,
        timed_out_at = CASE WHEN evidence.result_status = 'TIMED_OUT' THEN evidence.verified_at ELSE retest_record.timed_out_at END,
        cancelled_at = CASE WHEN evidence.result_status = 'CANCELLED' THEN evidence.verified_at ELSE retest_record.cancelled_at END,
        skipped_at = CASE WHEN evidence.result_status = 'SKIPPED' THEN evidence.verified_at ELSE retest_record.skipped_at END,
        version = version + 1, updated_at = clock_timestamp()
    WHERE retest_record.id = retest.id AND retest_record.version = p_expected_version
    RETURNING * INTO result;
    IF result.id IS NULL THEN RAISE EXCEPTION 'Retest CAS conflict' USING ERRCODE = '40001'; END IF;
    UPDATE agent_task_workspace_defects defect_record
    SET status = next_defect_status,
        retest_status = next_defect_status,
        version = version + 1,
        updated_at = clock_timestamp()
    WHERE defect_record.id = defect.id AND defect_record.version = defect.version
    RETURNING * INTO next_defect;
    IF next_defect.id IS NULL THEN RAISE EXCEPTION 'Defect CAS conflict' USING ERRCODE = '40001'; END IF;
    PERFORM append_workspace_verification_event(
        result.workspace_id, 'RETEST_RUN', result.id, p_idempotency_key,
        retest.version, result.version, retest.status, result.status,
        evidence.id, evidence.worker_id, 'VERIFIED_RETEST_COMPLETED',
        jsonb_build_object('executionReceiptId', evidence.execution_receipt_id)
    );
    PERFORM append_workspace_verification_event(
        next_defect.workspace_id, 'DEFECT', next_defect.id, p_idempotency_key,
        defect.version, next_defect.version, defect.status, next_defect.status,
        evidence.id, evidence.worker_id, 'DEFECT_RETEST_RESULT_LINKED',
        jsonb_build_object('retestRunId', result.id)
    );
    RETURN NEXT result;
END;
$$;

CREATE OR REPLACE FUNCTION close_verified_workspace_defect(
    p_defect_id UUID,
    p_expected_version BIGINT,
    p_retest_id UUID,
    p_idempotency_key VARCHAR
)
RETURNS SETOF agent_task_workspace_defects
LANGUAGE plpgsql AS $$
DECLARE
    defect agent_task_workspace_defects%ROWTYPE;
    retest agent_task_workspace_retest_runs%ROWTYPE;
    evidence agent_task_workspace_evidence_receipts%ROWTYPE;
    original_evidence agent_task_workspace_evidence_receipts%ROWTYPE;
    result agent_task_workspace_defects%ROWTYPE;
    replay agent_task_workspace_verification_events%ROWTYPE;
BEGIN
    SELECT defect_record.* INTO defect FROM agent_task_workspace_defects defect_record
    WHERE defect_record.id = p_defect_id FOR UPDATE;
    IF defect.id IS NULL OR p_expected_version IS NULL OR p_expected_version < 0
       OR p_retest_id IS NULL OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL THEN
        RAISE EXCEPTION 'Defect close command is incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(
        defect.workspace_id::TEXT || ':' || BTRIM(p_idempotency_key), 362));
    SELECT event.* INTO replay FROM agent_task_workspace_verification_events event
    WHERE event.workspace_id = defect.workspace_id AND event.idempotency_key = BTRIM(p_idempotency_key)
      AND event.entity_type = 'DEFECT' AND event.entity_id = p_defect_id;
    IF FOUND THEN RETURN NEXT defect; RETURN; END IF;
    IF defect.version <> p_expected_version THEN
        RAISE EXCEPTION 'Defect version changed' USING ERRCODE = '40001';
    END IF;
    SELECT retest_record.* INTO retest FROM agent_task_workspace_retest_runs retest_record
    WHERE retest_record.id = p_retest_id AND retest_record.defect_id = defect.id FOR SHARE;
    SELECT receipt.* INTO evidence FROM agent_task_workspace_evidence_receipts receipt
    WHERE receipt.id = retest.evidence_receipt_id AND receipt.integrity = 'VERIFIED' FOR SHARE;
    SELECT receipt.* INTO original_evidence FROM agent_task_workspace_evidence_receipts receipt
    WHERE receipt.id = defect.original_evidence_receipt_id FOR SHARE;
    IF defect.status <> 'RETEST_PASSED' OR defect.current_retest_run_id <> retest.id
       OR retest.status <> 'PASSED' OR evidence.id IS NULL OR original_evidence.id IS NULL
       OR evidence.run_id <> retest.execution_run_id OR evidence.run_id = defect.source_run_id
       OR evidence.verified_at <= original_evidence.verified_at
       OR defect.fixed_at IS NULL OR evidence.verified_at <= defect.fixed_at
       OR NOT workspace_defect_transition_allowed('RETEST_PASSED', 'CLOSED', TRUE, TRUE, TRUE, TRUE) THEN
        RAISE EXCEPTION 'Defect requires a newer verified retest receipt before close' USING ERRCODE = '55000';
    END IF;
    UPDATE agent_task_workspace_defects defect_record
    SET status = 'CLOSED', closed_at = clock_timestamp(),
        version = version + 1, updated_at = clock_timestamp()
    WHERE defect_record.id = defect.id AND defect_record.version = p_expected_version
    RETURNING * INTO result;
    IF result.id IS NULL THEN RAISE EXCEPTION 'Defect CAS conflict' USING ERRCODE = '40001'; END IF;
    PERFORM append_workspace_verification_event(
        result.workspace_id, 'DEFECT', result.id, p_idempotency_key,
        defect.version, result.version, defect.status, result.status,
        evidence.id, evidence.worker_id, 'DEFECT_CLOSED_AFTER_VERIFIED_RETEST',
        jsonb_build_object('retestRunId', retest.id, 'executionReceiptId', evidence.execution_receipt_id)
    );
    RETURN NEXT result;
END;
$$;

COMMENT ON TABLE agent_task_workspace_evidence_receipts IS
    'Неизменяемые доказательства, принятые только из проверенных квитанций выполнения.';
COMMENT ON TABLE agent_task_workspace_findings IS
    'Ручные наблюдения и подтверждённые находки с явным происхождением доказательств.';
COMMENT ON TABLE agent_task_workspace_retest_runs IS
    'Отдельные долговечные прогоны ретеста, связанные с дефектом, исходным прогоном и исправлением.';
COMMENT ON TABLE agent_task_workspace_verification_events IS
    'Неизменяемый журнал переходов проверок, находок, дефектов, ретестов и доказательств.';
