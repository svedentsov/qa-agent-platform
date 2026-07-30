-- PCQG-REF-06 bounded index phase.  A short lock wait fails the deployment
-- instead of allowing an unbounded writer outage; the representative lock
-- window is measured by the PostgreSQL migration contract.

SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE UNIQUE INDEX IF NOT EXISTS
    uq_push_rows_project_run_identity_ref06
    ON push_evaluation_rows(project_id, run_id, id);

CREATE UNIQUE INDEX IF NOT EXISTS
    uq_push_row_eval_project_run_identity_ref06
    ON push_row_evaluations(project_id, source_run_id, id);

CREATE UNIQUE INDEX IF NOT EXISTS
    uq_push_findings_scope_identity_ref06
    ON push_evaluation_findings(
        project_id, run_id, row_id, row_evaluation_id, id
    );

CREATE UNIQUE INDEX IF NOT EXISTS
    uq_push_semantic_batches_scope_identity_ref06
    ON push_semantic_batches(project_id, run_id, id);

CREATE UNIQUE INDEX IF NOT EXISTS
    uq_push_semantic_batches_contract_ref06
    ON push_semantic_batches(
        project_id, run_id, id, semantic_task_type, config_fingerprint
    );

CREATE UNIQUE INDEX IF NOT EXISTS
    uq_push_semantic_attempts_contract_ref06
    ON push_semantic_stage_attempts(
        project_id, run_id, semantic_batch_id,
        semantic_execution_id, semantic_task_type, id
    );

CREATE UNIQUE INDEX IF NOT EXISTS
    uq_push_semantic_results_scope_identity_ref06
    ON push_semantic_stage_results(
        project_id, run_id, semantic_batch_id, id
    );
