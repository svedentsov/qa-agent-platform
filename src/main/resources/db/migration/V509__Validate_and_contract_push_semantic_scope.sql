-- PCQG-REF-06 validate/contract phase.

SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

ALTER TABLE push_evaluation_rows
    VALIDATE CONSTRAINT fk_push_rows_project_run_ref06;

ALTER TABLE push_row_evaluations
    VALIDATE CONSTRAINT fk_push_row_eval_source_run_ref06,
    VALIDATE CONSTRAINT fk_push_row_eval_root_run_ref06,
    VALIDATE CONSTRAINT fk_push_row_eval_source_row_ref06;

ALTER TABLE push_evaluation_findings
    VALIDATE CONSTRAINT fk_push_finding_scope_ref06;

ALTER TABLE push_semantic_batches
    VALIDATE CONSTRAINT fk_push_batch_scope_ref06,
    VALIDATE CONSTRAINT chk_push_batch_exact_locator_ref06;

ALTER TABLE push_semantic_stage_attempts
    VALIDATE CONSTRAINT chk_push_attempt_project_not_null_ref06,
    VALIDATE CONSTRAINT chk_push_attempt_run_not_null_ref06,
    VALIDATE CONSTRAINT fk_push_attempt_batch_scope_ref06,
    VALIDATE CONSTRAINT fk_push_attempt_evaluation_scope_ref06;

ALTER TABLE push_semantic_stage_results
    VALIDATE CONSTRAINT fk_push_result_batch_contract_ref06,
    VALIDATE CONSTRAINT fk_push_result_attempt_contract_ref06,
    VALIDATE CONSTRAINT chk_push_result_exact_locator_ref06;

ALTER TABLE push_semantic_finding_lineage
    VALIDATE CONSTRAINT fk_push_lineage_finding_scope_ref06,
    VALIDATE CONSTRAINT fk_push_lineage_source_result_ref06,
    VALIDATE CONSTRAINT fk_push_lineage_verification_result_ref06,
    VALIDATE CONSTRAINT fk_push_lineage_remediation_result_ref06;

ALTER TABLE push_semantic_stage_attempts
    ALTER COLUMN project_id SET NOT NULL,
    ALTER COLUMN run_id SET NOT NULL,
    DROP CONSTRAINT chk_push_attempt_project_not_null_ref06,
    DROP CONSTRAINT chk_push_attempt_run_not_null_ref06;

-- Retire the independent UUID-only relationships only after every composite
-- replacement has been validated.
ALTER TABLE push_evaluation_rows
    DROP CONSTRAINT push_evaluation_rows_run_id_fkey;

ALTER TABLE push_row_evaluations
    DROP CONSTRAINT push_row_evaluations_source_run_id_fkey,
    DROP CONSTRAINT push_row_evaluations_root_run_id_fkey,
    DROP CONSTRAINT push_row_evaluations_source_row_id_fkey;

ALTER TABLE push_evaluation_findings
    DROP CONSTRAINT push_evaluation_findings_run_id_fkey,
    DROP CONSTRAINT push_evaluation_findings_row_id_fkey,
    DROP CONSTRAINT push_evaluation_findings_row_evaluation_id_fkey;

ALTER TABLE push_semantic_batches
    DROP CONSTRAINT push_semantic_batches_run_id_fkey;

ALTER TABLE push_semantic_stage_attempts
    DROP CONSTRAINT push_semantic_stage_attempts_row_evaluation_id_fkey;

ALTER TABLE push_semantic_stage_results
    DROP CONSTRAINT push_semantic_stage_results_run_id_fkey,
    DROP CONSTRAINT push_semantic_stage_results_semantic_batch_id_fkey,
    DROP CONSTRAINT push_semantic_stage_results_stage_attempt_id_fkey;

-- PostgreSQL truncates several generated lineage FK names at 63 bytes.  Select
-- the legacy relationships by catalog identity instead of guessing those names;
-- the direct project FK is intentionally retained.
DO $drop_loose_push_semantic_lineage_fks$
DECLARE
    loose_fk RECORD;
BEGIN
    FOR loose_fk IN
        SELECT constraint_row.conname
          FROM pg_constraint constraint_row
         WHERE constraint_row.conrelid =
               'push_semantic_finding_lineage'::regclass
           AND constraint_row.contype = 'f'
           AND constraint_row.conname NOT LIKE '%_ref06'
           AND constraint_row.confrelid <>
               'test_case_projects'::regclass
    LOOP
        EXECUTE format(
            'ALTER TABLE push_semantic_finding_lineage '
            || 'DROP CONSTRAINT %I',
            loose_fk.conname
        );
    END LOOP;
END
$drop_loose_push_semantic_lineage_fks$;
