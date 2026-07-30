-- PCQG-REF-06 expand/audit phase.
--
-- The nullable columns and binding triggers keep this migration compatible with
-- the previous application binary.  The audit is deliberately fail-closed: no
-- tenant/run coordinate is inferred when the batch and row evaluation disagree.

SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

ALTER TABLE push_semantic_stage_attempts
    ADD COLUMN project_id UUID,
    ADD COLUMN run_id UUID;

CREATE OR REPLACE FUNCTION bind_push_semantic_batch_scope()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM push_evaluation_runs run
         WHERE run.project_id = NEW.project_id
           AND run.id = NEW.run_id
    ) THEN
        RAISE EXCEPTION
            'push semantic batch project/run scope is invalid'
            USING ERRCODE = '23503';
    END IF;

    IF NEW.evaluation_subject_type = 'ROW_REVISION'
       AND NOT EXISTS (
            SELECT 1
              FROM push_row_evaluations evaluation
             WHERE evaluation.project_id = NEW.project_id
               AND evaluation.source_run_id = NEW.run_id
               AND evaluation.id = NEW.evaluation_subject_id
       ) THEN
        RAISE EXCEPTION
            'push semantic row-revision subject scope is invalid'
            USING ERRCODE = '23503';
    END IF;

    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_semantic_batches_scope
    BEFORE INSERT OR UPDATE OF
        project_id, run_id, evaluation_subject_type, evaluation_subject_id
    ON push_semantic_batches
    FOR EACH ROW
    EXECUTE FUNCTION bind_push_semantic_batch_scope();

CREATE OR REPLACE FUNCTION bind_push_semantic_stage_attempt_scope()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    batch_project_id UUID;
    batch_run_id UUID;
    evaluation_project_id UUID;
    evaluation_run_id UUID;
BEGIN
    SELECT batch.project_id, batch.run_id
      INTO batch_project_id, batch_run_id
      FROM push_semantic_batches batch
     WHERE batch.id = NEW.semantic_batch_id;

    SELECT evaluation.project_id, evaluation.source_run_id
      INTO evaluation_project_id, evaluation_run_id
      FROM push_row_evaluations evaluation
     WHERE evaluation.id = NEW.row_evaluation_id;

    IF batch_project_id IS NULL OR evaluation_project_id IS NULL THEN
        RAISE EXCEPTION
            'push semantic stage attempt parent is missing'
            USING ERRCODE = '23503';
    END IF;

    IF batch_project_id <> evaluation_project_id
       OR batch_run_id <> evaluation_run_id THEN
        RAISE EXCEPTION
            'push semantic stage attempt parents have different scope'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.project_id IS NOT NULL
       AND NEW.project_id <> batch_project_id THEN
        RAISE EXCEPTION
            'push semantic stage attempt project binding is invalid'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.run_id IS NOT NULL
       AND NEW.run_id <> batch_run_id THEN
        RAISE EXCEPTION
            'push semantic stage attempt run binding is invalid'
            USING ERRCODE = '23514';
    END IF;

    NEW.project_id := batch_project_id;
    NEW.run_id := batch_run_id;
    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_semantic_stage_attempts_scope
    BEFORE INSERT OR UPDATE OF
        project_id, run_id, semantic_batch_id, row_evaluation_id
    ON push_semantic_stage_attempts
    FOR EACH ROW
    EXECUTE FUNCTION bind_push_semantic_stage_attempt_scope();

UPDATE push_semantic_stage_attempts attempt
   SET project_id = batch.project_id,
       run_id = batch.run_id
  FROM push_semantic_batches batch,
       push_row_evaluations evaluation
 WHERE batch.id = attempt.semantic_batch_id
   AND evaluation.id = attempt.row_evaluation_id
   AND evaluation.project_id = batch.project_id
   AND evaluation.source_run_id = batch.run_id;

DO $push_semantic_scope_audit$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_evaluation_rows row
          LEFT JOIN push_evaluation_runs run
            ON run.id = row.run_id
         WHERE run.id IS NULL
            OR run.project_id <> row.project_id
    ) THEN
        RAISE EXCEPTION 'PCQG_REF06_AUDIT_ROW_SCOPE'
            USING ERRCODE = '23514';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM push_row_evaluations evaluation
          LEFT JOIN push_evaluation_runs source_run
            ON source_run.id = evaluation.source_run_id
          LEFT JOIN push_evaluation_runs root_run
            ON root_run.id = evaluation.root_run_id
          LEFT JOIN push_evaluation_rows source_row
            ON source_row.id = evaluation.source_row_id
         WHERE source_run.id IS NULL
            OR source_run.project_id <> evaluation.project_id
            OR root_run.id IS NULL
            OR root_run.project_id <> evaluation.project_id
            OR source_row.id IS NULL
            OR source_row.project_id <> evaluation.project_id
            OR source_row.run_id <> evaluation.source_run_id
    ) THEN
        RAISE EXCEPTION 'PCQG_REF06_AUDIT_ROW_EVALUATION_SCOPE'
            USING ERRCODE = '23514';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM push_evaluation_findings finding
          LEFT JOIN push_evaluation_rows row
            ON row.id = finding.row_id
          LEFT JOIN push_row_evaluations evaluation
            ON evaluation.id = finding.row_evaluation_id
         WHERE row.id IS NULL
            OR row.project_id <> finding.project_id
            OR row.run_id <> finding.run_id
            OR evaluation.id IS NULL
            OR evaluation.project_id <> finding.project_id
            OR evaluation.source_run_id <> finding.run_id
            OR evaluation.source_row_id <> finding.row_id
    ) THEN
        RAISE EXCEPTION 'PCQG_REF06_AUDIT_FINDING_SCOPE'
            USING ERRCODE = '23514';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM push_semantic_batches batch
          LEFT JOIN push_evaluation_runs run
            ON run.id = batch.run_id
          LEFT JOIN push_row_evaluations evaluation
            ON batch.evaluation_subject_type = 'ROW_REVISION'
           AND evaluation.id = batch.evaluation_subject_id
         WHERE run.id IS NULL
            OR run.project_id <> batch.project_id
            OR (
                batch.evaluation_subject_type = 'ROW_REVISION'
                AND (
                    evaluation.id IS NULL
                    OR evaluation.project_id <> batch.project_id
                    OR evaluation.source_run_id <> batch.run_id
                )
            )
    ) THEN
        RAISE EXCEPTION 'PCQG_REF06_AUDIT_BATCH_SCOPE'
            USING ERRCODE = '23514';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM push_semantic_batches batch
         WHERE batch.artifact_locator <>
               'pushquality://projects/' || batch.project_id::text
               || '/runs/' || batch.run_id::text
               || '/semantic/batches/' || batch.artifact_id::text
    ) THEN
        RAISE EXCEPTION 'PCQG_REF06_AUDIT_BATCH_LOCATOR'
            USING ERRCODE = '23514';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM push_semantic_stage_attempts attempt
          LEFT JOIN push_semantic_batches batch
            ON batch.id = attempt.semantic_batch_id
          LEFT JOIN push_row_evaluations evaluation
            ON evaluation.id = attempt.row_evaluation_id
         WHERE attempt.project_id IS NULL
            OR attempt.run_id IS NULL
            OR batch.id IS NULL
            OR evaluation.id IS NULL
            OR attempt.project_id <> batch.project_id
            OR attempt.run_id <> batch.run_id
            OR evaluation.project_id <> attempt.project_id
            OR evaluation.source_run_id <> attempt.run_id
            OR attempt.semantic_task_type <> batch.semantic_task_type
    ) THEN
        RAISE EXCEPTION 'PCQG_REF06_AUDIT_STAGE_ATTEMPT_SCOPE'
            USING ERRCODE = '23514';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM push_semantic_stage_results result
          LEFT JOIN push_semantic_batches batch
            ON batch.id = result.semantic_batch_id
          LEFT JOIN push_semantic_stage_attempts attempt
            ON attempt.id = result.stage_attempt_id
         WHERE batch.id IS NULL
            OR attempt.id IS NULL
            OR result.project_id <> batch.project_id
            OR result.run_id <> batch.run_id
            OR result.semantic_task_type <> batch.semantic_task_type
            OR result.config_fingerprint <> batch.config_fingerprint
            OR attempt.project_id <> result.project_id
            OR attempt.run_id <> result.run_id
            OR attempt.semantic_batch_id <> result.semantic_batch_id
            OR attempt.semantic_execution_id <> result.semantic_execution_id
            OR attempt.semantic_task_type <> result.semantic_task_type
    ) THEN
        RAISE EXCEPTION 'PCQG_REF06_AUDIT_STAGE_RESULT_SCOPE'
            USING ERRCODE = '23514';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM push_semantic_stage_results result
         WHERE result.artifact_locator <>
               'pushquality://projects/' || result.project_id::text
               || '/runs/' || result.run_id::text
               || '/semantic/results/' || result.artifact_id::text
    ) THEN
        RAISE EXCEPTION 'PCQG_REF06_AUDIT_RESULT_LOCATOR'
            USING ERRCODE = '23514';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM push_semantic_finding_lineage lineage
          LEFT JOIN push_evaluation_findings finding
            ON finding.id = lineage.finding_id
          LEFT JOIN push_semantic_stage_results source_result
            ON source_result.id = lineage.source_stage_result_id
          LEFT JOIN push_semantic_stage_results verification_result
            ON verification_result.id = lineage.verification_stage_result_id
          LEFT JOIN push_semantic_stage_results remediation_result
            ON remediation_result.id = lineage.remediation_stage_result_id
         WHERE finding.id IS NULL
            OR finding.project_id <> lineage.project_id
            OR finding.run_id <> lineage.run_id
            OR finding.row_id <> lineage.row_id
            OR finding.row_evaluation_id <> lineage.row_evaluation_id
            OR source_result.id IS NULL
            OR source_result.project_id <> lineage.project_id
            OR source_result.run_id <> lineage.run_id
            OR source_result.semantic_batch_id <>
               lineage.source_semantic_batch_id
            OR verification_result.id IS NULL
            OR verification_result.project_id <> lineage.project_id
            OR verification_result.run_id <> lineage.run_id
            OR verification_result.semantic_batch_id <>
               lineage.verification_semantic_batch_id
            OR (
                lineage.remediation_stage_result_id IS NOT NULL
                AND (
                    remediation_result.id IS NULL
                    OR remediation_result.project_id <> lineage.project_id
                    OR remediation_result.run_id <> lineage.run_id
                    OR remediation_result.semantic_batch_id <>
                       lineage.remediation_semantic_batch_id
                )
            )
    ) THEN
        RAISE EXCEPTION 'PCQG_REF06_AUDIT_FINDING_LINEAGE_SCOPE'
            USING ERRCODE = '23514';
    END IF;
END
$push_semantic_scope_audit$;

REVOKE ALL ON FUNCTION bind_push_semantic_batch_scope() FROM PUBLIC;
REVOKE ALL ON FUNCTION bind_push_semantic_stage_attempt_scope() FROM PUBLIC;

COMMENT ON COLUMN push_semantic_stage_attempts.project_id IS
    'Derived tenant coordinate; validated against both semantic batch and row evaluation.';
COMMENT ON COLUMN push_semantic_stage_attempts.run_id IS
    'Derived run coordinate; validated against both semantic batch and row evaluation.';

