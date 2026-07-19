CREATE TABLE IF NOT EXISTS orchestration_integrity_audit_runs
(
    id              UUID PRIMARY KEY,
    audit_type      VARCHAR(80)              NOT NULL,
    status          VARCHAR(40)              NOT NULL,
    started_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    completed_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    summary_json    TEXT                     NOT NULL,
    created_by      VARCHAR(160)             NOT NULL
);

CREATE TABLE IF NOT EXISTS orchestration_integrity_audit_findings
(
    id                   UUID PRIMARY KEY,
    audit_run_id         UUID                     NOT NULL REFERENCES orchestration_integrity_audit_runs(id),
    record_type          VARCHAR(80)              NOT NULL,
    record_id            TEXT                     NOT NULL,
    classification       VARCHAR(80)              NOT NULL,
    excluded_from_truth  BOOLEAN                  NOT NULL,
    reason_code          VARCHAR(120)             NOT NULL,
    remediation          TEXT                     NOT NULL,
    snapshot_hash        VARCHAR(64)              NOT NULL,
    details_json         TEXT                     NOT NULL,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

ALTER TABLE agent_task_workspaces
    ADD COLUMN IF NOT EXISTS integrity_status VARCHAR(80) NOT NULL DEFAULT 'VERIFIED_CURRENT_PATH',
    ADD COLUMN IF NOT EXISTS excluded_from_execution_metrics BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE agent_task_workspace_events
    ADD COLUMN IF NOT EXISTS integrity_status VARCHAR(80) NOT NULL DEFAULT 'VERIFIED_CURRENT_PATH',
    ADD COLUMN IF NOT EXISTS excluded_from_execution_metrics BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE agent_task_workspace_checks
    ADD COLUMN IF NOT EXISTS integrity_status VARCHAR(80) NOT NULL DEFAULT 'VERIFIED_CURRENT_PATH',
    ADD COLUMN IF NOT EXISTS excluded_from_execution_metrics BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE agent_learning_candidates
    ADD COLUMN IF NOT EXISTS integrity_status VARCHAR(80) NOT NULL DEFAULT 'VERIFIED_CURRENT_PATH',
    ADD COLUMN IF NOT EXISTS integrity_reason VARCHAR(160),
    ADD COLUMN IF NOT EXISTS excluded_from_learning BOOLEAN NOT NULL DEFAULT FALSE;

UPDATE agent_task_workspace_events
SET integrity_status = 'UNVERIFIABLE_LEGACY_EXECUTION',
    excluded_from_execution_metrics = TRUE
WHERE event_type IN (
    'SUBAGENT_STARTED', 'SUBAGENT_PROGRESS', 'SUBAGENT_FINISHED',
    'ROUTE_STARTED', 'ROUTE_STEP_ARTIFACT_RECORDED', 'ROUTE_GATE_PASSED'
);

UPDATE agent_task_workspaces workspace
SET integrity_status = 'UNVERIFIABLE_LEGACY_EXECUTION',
    excluded_from_execution_metrics = TRUE
WHERE workspace.last_run_id IS NOT NULL
  AND NOT EXISTS (
      SELECT 1
      FROM agent_task_workspace_events event
      WHERE event.workspace_id = workspace.id
        AND event.event_type = 'RETEST_EXECUTION_RECEIPT'
        AND event.details_json LIKE '%"verified":true%'
  );

UPDATE agent_task_workspace_checks
SET integrity_status = 'UNRESOLVABLE_LEGACY_ARTIFACT',
    excluded_from_execution_metrics = TRUE
WHERE log_ref LIKE 'runtime-artifact-%'
  AND log_ref NOT LIKE 'runtime-artifact-v2-%';

UPDATE agent_learning_candidates
SET integrity_status = CASE
        WHEN patch_json ~ '"source"[[:space:]]*:[[:space:]]*"post_run_review"'
         AND patch_json ~ '"evidenceProvenance"[[:space:]]*:[[:space:]]*"REAL"'
         AND patch_json ~ '"productionLearningEligible"[[:space:]]*:[[:space:]]*true'
            THEN 'VERIFIED_REAL_EVIDENCE'
        ELSE 'UNVERIFIABLE_LEGACY_EVIDENCE'
    END,
    integrity_reason = CASE
        WHEN patch_json ~ '"source"[[:space:]]*:[[:space:]]*"post_run_review"'
         AND patch_json ~ '"evidenceProvenance"[[:space:]]*:[[:space:]]*"REAL"'
         AND patch_json ~ '"productionLearningEligible"[[:space:]]*:[[:space:]]*true'
            THEN NULL
        ELSE 'LEGACY_PROVENANCE_NOT_PROVABLE'
    END,
    excluded_from_learning = NOT (
        patch_json ~ '"source"[[:space:]]*:[[:space:]]*"post_run_review"'
        AND patch_json ~ '"evidenceProvenance"[[:space:]]*:[[:space:]]*"REAL"'
        AND patch_json ~ '"productionLearningEligible"[[:space:]]*:[[:space:]]*true'
    );

UPDATE agent_learning_candidates
SET status = 'BLOCKED',
    gate_verdict = 'BLOCKED',
    decision_reason = COALESCE(decision_reason, 'Excluded by V342 integrity audit: legacy evidence provenance is not provable'),
    updated_at = NOW()
WHERE excluded_from_learning
  AND status IN ('DRAFT', 'PENDING_EVALUATION', 'EVALUATING', 'EVALUATED', 'CANARY');

INSERT INTO orchestration_integrity_audit_runs
    (id, audit_type, status, started_at, completed_at, summary_json, created_by)
VALUES
    ('00000000-0000-0000-0000-000000000342', 'LEGACY_ORCHESTRATION_BACKFILL', 'COMPLETED', NOW(), NOW(),
     '{"scope":["workspace_runs","artifact_references","learning_candidates"],"policy":"fail_closed"}',
     'flyway-v342');

INSERT INTO orchestration_integrity_audit_findings
    (id, audit_run_id, record_type, record_id, classification, excluded_from_truth,
     reason_code, remediation, snapshot_hash, details_json)
SELECT md5('workspace:' || id::text)::UUID, '00000000-0000-0000-0000-000000000342',
       'WORKSPACE_RUN', id::text, integrity_status, excluded_from_execution_metrics,
       CASE WHEN excluded_from_execution_metrics THEN 'EXECUTION_RECEIPT_NOT_PROVABLE' ELSE 'CURRENT_TRUSTED_PATH' END,
       CASE WHEN excluded_from_execution_metrics
            THEN 'Exclude from execution metrics and rerun through a fenced worker with a verified receipt.'
            ELSE 'No remediation required.' END,
       md5(concat_ws('|', id::text, last_run_id::text, status, route_status, updated_at::text)),
       json_build_object('lastRunId', last_run_id, 'status', status, 'routeStatus', route_status)::text
FROM agent_task_workspaces;

INSERT INTO orchestration_integrity_audit_findings
    (id, audit_run_id, record_type, record_id, classification, excluded_from_truth,
     reason_code, remediation, snapshot_hash, details_json)
SELECT md5('workspace-event:' || id::text)::UUID, '00000000-0000-0000-0000-000000000342',
       'WORKSPACE_EVENT', id::text, integrity_status, excluded_from_execution_metrics,
       CASE WHEN excluded_from_execution_metrics THEN 'LEGACY_SYNTHETIC_EVENT' ELSE 'CURRENT_TRUSTED_PATH' END,
       CASE WHEN excluded_from_execution_metrics
            THEN 'Retain for audit only; never count this event as execution evidence.'
            ELSE 'No remediation required.' END,
       md5(concat_ws('|', id::text, workspace_id::text, event_type, created_at::text)),
       json_build_object('workspaceId', workspace_id, 'eventType', event_type)::text
FROM agent_task_workspace_events;

INSERT INTO orchestration_integrity_audit_findings
    (id, audit_run_id, record_type, record_id, classification, excluded_from_truth,
     reason_code, remediation, snapshot_hash, details_json)
SELECT md5('workspace-check:' || id::text)::UUID, '00000000-0000-0000-0000-000000000342',
       'ARTIFACT_REFERENCE', id::text, integrity_status, excluded_from_execution_metrics,
       CASE WHEN excluded_from_execution_metrics THEN 'LEGACY_ARTIFACT_PAYLOAD_MISSING' ELSE 'CURRENT_TRUSTED_PATH' END,
       CASE WHEN excluded_from_execution_metrics
            THEN 'Regenerate the check and persist its full payload in the v2 durable artifact store.'
            ELSE 'No remediation required.' END,
       md5(concat_ws('|', id::text, workspace_id::text, log_ref, updated_at::text)),
       json_build_object('workspaceId', workspace_id, 'logRef', log_ref)::text
FROM agent_task_workspace_checks;

INSERT INTO orchestration_integrity_audit_findings
    (id, audit_run_id, record_type, record_id, classification, excluded_from_truth,
     reason_code, remediation, snapshot_hash, details_json)
SELECT md5('learning:' || id::text)::UUID, '00000000-0000-0000-0000-000000000342',
       'LEARNING_CANDIDATE', id::text, integrity_status, excluded_from_learning,
       COALESCE(integrity_reason, 'REAL_EVIDENCE_PROVENANCE'),
       CASE WHEN excluded_from_learning
            THEN 'Keep blocked; recreate from a completed REAL post-run evidence corpus and reevaluate.'
            ELSE 'No remediation required.' END,
       md5(concat_ws('|', id::text, status, patch_json, updated_at::text)),
       json_build_object('status', status, 'sourceExecutionId', source_execution_id)::text
FROM agent_learning_candidates;

CREATE INDEX IF NOT EXISTS idx_orchestration_integrity_findings_classification
    ON orchestration_integrity_audit_findings (classification, record_type, created_at DESC);

CREATE OR REPLACE VIEW orchestration_integrity_audit_report AS
SELECT audit_run_id,
       record_type,
       classification,
       excluded_from_truth,
       COUNT(*) AS record_count,
       MIN(created_at) AS first_recorded_at,
       MAX(created_at) AS last_recorded_at
FROM orchestration_integrity_audit_findings
GROUP BY audit_run_id, record_type, classification, excluded_from_truth;

CREATE OR REPLACE FUNCTION prevent_orchestration_integrity_audit_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'orchestration integrity audit records are immutable';
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_immutable_orchestration_integrity_findings ON orchestration_integrity_audit_findings;
CREATE TRIGGER trg_immutable_orchestration_integrity_findings
    BEFORE UPDATE OR DELETE ON orchestration_integrity_audit_findings
    FOR EACH ROW EXECUTE FUNCTION prevent_orchestration_integrity_audit_mutation();

DROP TRIGGER IF EXISTS trg_immutable_orchestration_integrity_runs ON orchestration_integrity_audit_runs;
CREATE TRIGGER trg_immutable_orchestration_integrity_runs
    BEFORE UPDATE OR DELETE ON orchestration_integrity_audit_runs
    FOR EACH ROW EXECUTE FUNCTION prevent_orchestration_integrity_audit_mutation();

COMMENT ON TABLE orchestration_integrity_audit_findings IS
    'Append-only classification and remediation evidence for historical orchestration records.';
