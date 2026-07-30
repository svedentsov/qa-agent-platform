-- PCQG-REF-06 enforce phase.  NOT VALID constraints protect every new write
-- immediately while deferring legacy-table scans to the dedicated validate step.

SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

ALTER TABLE push_evaluation_rows
    ADD CONSTRAINT fk_push_rows_project_run_ref06
        FOREIGN KEY (project_id, run_id)
        REFERENCES push_evaluation_runs(project_id, id)
        ON DELETE RESTRICT NOT VALID;

ALTER TABLE push_row_evaluations
    ADD CONSTRAINT fk_push_row_eval_source_run_ref06
        FOREIGN KEY (project_id, source_run_id)
        REFERENCES push_evaluation_runs(project_id, id)
        ON DELETE RESTRICT NOT VALID,
    ADD CONSTRAINT fk_push_row_eval_root_run_ref06
        FOREIGN KEY (project_id, root_run_id)
        REFERENCES push_evaluation_runs(project_id, id)
        ON DELETE RESTRICT NOT VALID,
    ADD CONSTRAINT fk_push_row_eval_source_row_ref06
        FOREIGN KEY (project_id, source_run_id, source_row_id)
        REFERENCES push_evaluation_rows(project_id, run_id, id)
        ON DELETE RESTRICT NOT VALID;

ALTER TABLE push_evaluation_findings
    ADD CONSTRAINT fk_push_finding_scope_ref06
        FOREIGN KEY (
            project_id, run_id, row_id, row_evaluation_id
        )
        REFERENCES push_row_evaluations(
            project_id, source_run_id, source_row_id, id
        )
        ON DELETE RESTRICT NOT VALID;

ALTER TABLE push_semantic_batches
    ADD CONSTRAINT fk_push_batch_scope_ref06
        FOREIGN KEY (project_id, run_id)
        REFERENCES push_evaluation_runs(project_id, id)
        ON DELETE RESTRICT NOT VALID,
    ADD CONSTRAINT chk_push_batch_exact_locator_ref06
        CHECK (
            artifact_locator =
                'pushquality://projects/' || project_id::text
                || '/runs/' || run_id::text
                || '/semantic/batches/' || artifact_id::text
        ) NOT VALID;

ALTER TABLE push_semantic_stage_attempts
    ADD CONSTRAINT chk_push_attempt_project_not_null_ref06
        CHECK (project_id IS NOT NULL) NOT VALID,
    ADD CONSTRAINT chk_push_attempt_run_not_null_ref06
        CHECK (run_id IS NOT NULL) NOT VALID,
    ADD CONSTRAINT fk_push_attempt_batch_scope_ref06
        FOREIGN KEY (project_id, run_id, semantic_batch_id)
        REFERENCES push_semantic_batches(project_id, run_id, id)
        ON DELETE RESTRICT NOT VALID,
    ADD CONSTRAINT fk_push_attempt_evaluation_scope_ref06
        FOREIGN KEY (project_id, run_id, row_evaluation_id)
        REFERENCES push_row_evaluations(
            project_id, source_run_id, id
        )
        ON DELETE RESTRICT NOT VALID;

ALTER TABLE push_semantic_stage_results
    ADD CONSTRAINT fk_push_result_batch_contract_ref06
        FOREIGN KEY (
            project_id, run_id, semantic_batch_id,
            semantic_task_type, config_fingerprint
        )
        REFERENCES push_semantic_batches(
            project_id, run_id, id,
            semantic_task_type, config_fingerprint
        )
        ON DELETE RESTRICT NOT VALID,
    ADD CONSTRAINT fk_push_result_attempt_contract_ref06
        FOREIGN KEY (
            project_id, run_id, semantic_batch_id,
            semantic_execution_id, semantic_task_type,
            stage_attempt_id
        )
        REFERENCES push_semantic_stage_attempts(
            project_id, run_id, semantic_batch_id,
            semantic_execution_id, semantic_task_type, id
        )
        ON DELETE RESTRICT NOT VALID,
    ADD CONSTRAINT chk_push_result_exact_locator_ref06
        CHECK (
            artifact_locator =
                'pushquality://projects/' || project_id::text
                || '/runs/' || run_id::text
                || '/semantic/results/' || artifact_id::text
        ) NOT VALID;

ALTER TABLE push_semantic_finding_lineage
    ADD CONSTRAINT fk_push_lineage_finding_scope_ref06
        FOREIGN KEY (
            project_id, run_id, row_id,
            row_evaluation_id, finding_id
        )
        REFERENCES push_evaluation_findings(
            project_id, run_id, row_id,
            row_evaluation_id, id
        )
        ON DELETE RESTRICT NOT VALID,
    ADD CONSTRAINT fk_push_lineage_source_result_ref06
        FOREIGN KEY (
            project_id, run_id,
            source_semantic_batch_id, source_stage_result_id
        )
        REFERENCES push_semantic_stage_results(
            project_id, run_id, semantic_batch_id, id
        )
        ON DELETE RESTRICT NOT VALID,
    ADD CONSTRAINT fk_push_lineage_verification_result_ref06
        FOREIGN KEY (
            project_id, run_id,
            verification_semantic_batch_id,
            verification_stage_result_id
        )
        REFERENCES push_semantic_stage_results(
            project_id, run_id, semantic_batch_id, id
        )
        ON DELETE RESTRICT NOT VALID,
    ADD CONSTRAINT fk_push_lineage_remediation_result_ref06
        FOREIGN KEY (
            project_id, run_id,
            remediation_semantic_batch_id,
            remediation_stage_result_id
        )
        REFERENCES push_semantic_stage_results(
            project_id, run_id, semantic_batch_id, id
        )
        ON DELETE RESTRICT NOT VALID;

