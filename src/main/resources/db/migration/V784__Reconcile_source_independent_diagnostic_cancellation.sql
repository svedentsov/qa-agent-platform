-- Preserve the start timestamp when a claimed diagnostic item is cancelled.
DO $diagnostic_cancel_lifecycle$
DECLARE
    state_constraint TEXT;
    original_body TEXT;
    upgraded_body TEXT;
BEGIN
    SELECT conname INTO STRICT state_constraint FROM pg_constraint
    WHERE conrelid='public.push_evaluator_test_run_items'::REGCLASS AND contype='c'
        AND pg_get_constraintdef(oid) LIKE '%QUEUED%'
        AND pg_get_constraintdef(oid) LIKE '%CANCELLED%'
        AND pg_get_constraintdef(oid) LIKE '%started_at%';
    EXECUTE format('ALTER TABLE public.push_evaluator_test_run_items DROP CONSTRAINT %I',state_constraint);
    ALTER TABLE public.push_evaluator_test_run_items ADD CONSTRAINT chk_diagnostic_item_timestamps_v784 CHECK (
        (status='QUEUED' AND started_at IS NULL AND completed_at IS NULL)
        OR (status='RUNNING' AND started_at IS NOT NULL AND completed_at IS NULL)
        OR (status IN ('COMPLETED','FAILED') AND started_at IS NOT NULL AND completed_at IS NOT NULL)
        OR (status='CANCELLED' AND completed_at IS NOT NULL));

    SELECT pg_get_functiondef('public.guard_push_evaluator_test_run_item()'::REGPROCEDURE) INTO original_body;
    upgraded_body:=replace(original_body,
        'OR (OLD.status = ''RUNNING'' AND NEW.status IN (''COMPLETED'',''FAILED'')))',
        'OR (OLD.status = ''RUNNING'' AND NEW.status IN (''COMPLETED'',''FAILED'',''CANCELLED'')))');
    IF upgraded_body=original_body THEN RAISE EXCEPTION 'Diagnostic item lifecycle upgrade did not match'; END IF;
    original_body:=upgraded_body;
    upgraded_body:=regexp_replace(original_body,'    RETURN NEW;[[:space:]]+END;', $guard$
    IF OLD.status='RUNNING' AND NEW.status='CANCELLED' THEN
        IF job.status<>'CANCEL_REQUESTED' OR EXISTS (
            SELECT 1 FROM push_semantic_stage_attempts attempt
            JOIN push_row_evaluations evaluation ON evaluation.id=attempt.row_evaluation_id
            WHERE evaluation.project_id=NEW.project_id AND evaluation.source_run_id=NEW.run_id
                AND evaluation.source_row_id=NEW.execution_item_id AND attempt.status IN ('QUEUED','RUNNING')) THEN
            RAISE EXCEPTION 'Diagnostic cancellation requires settled attempts and a prior request' USING ERRCODE='23514';
        END IF;
    END IF;
    RETURN NEW;
END;$guard$);
    IF upgraded_body=original_body THEN RAISE EXCEPTION 'Diagnostic cancellation settlement guard did not match'; END IF;
    -- CREATE OR REPLACE retains the existing function owner, ACL and security mode.
    EXECUTE upgraded_body;
END
$diagnostic_cancel_lifecycle$;

-- New attempts must serialize against the cancellation request. Pre-existing
-- calls may still record late exchange/usage facts; those facts are not deleted.
CREATE FUNCTION guard_cancelled_diagnostic_attempt_v784() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE diagnostic_status TEXT;
BEGIN
    SELECT status INTO diagnostic_status FROM push_evaluator_test_runs
    WHERE project_id=NEW.project_id AND id=NEW.run_id FOR UPDATE;
    IF diagnostic_status IN ('CANCEL_REQUESTED','CANCELLED') THEN
        RAISE EXCEPTION 'Cancelled diagnostic cannot create another attempt' USING ERRCODE='23514';
    END IF;
    IF diagnostic_status IN ('COMPLETED','PARTIAL','FAILED') THEN
        RAISE EXCEPTION 'Terminal diagnostic cannot create another attempt' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;
-- Scope and exact evaluator identity are derived/validated before this guard.
CREATE TRIGGER trg_zz_cancelled_diagnostic_attempt_v784 BEFORE INSERT ON push_semantic_stage_attempts
    FOR EACH ROW EXECUTE FUNCTION guard_cancelled_diagnostic_attempt_v784();
REVOKE ALL ON FUNCTION guard_cancelled_diagnostic_attempt_v784() FROM PUBLIC;

-- Accounting-only wakeup after a late exchange, never a source/model retry.
-- No raw request, response, prompt, oracle or artifact locator is projected.
CREATE VIEW push_evaluator_test_pending_accounting_v784 AS
SELECT DISTINCT diagnostic.project_id,diagnostic.id AS run_id
FROM push_evaluator_test_runs diagnostic
JOIN push_semantic_stage_attempts attempt ON attempt.project_id=diagnostic.project_id AND attempt.run_id=diagnostic.id
    AND attempt.evaluator_version_id=diagnostic.evaluator_version_id AND attempt.semantic_task_type='CONFIGURABLE_EVALUATOR_EXECUTE'
JOIN push_semantic_llm_exchanges exchange ON exchange.project_id=attempt.project_id AND exchange.run_id=attempt.run_id
    AND exchange.semantic_batch_id=attempt.semantic_batch_id AND exchange.attempt_id=attempt.id
    AND exchange.semantic_task_type=attempt.semantic_task_type
LEFT JOIN push_semantic_budget_reservations reservation ON reservation.project_id=attempt.project_id
    AND reservation.run_id=attempt.run_id AND reservation.attempt_id=attempt.id
LEFT JOIN push_evaluator_quality_attempt_attributions attribution ON attribution.project_id=attempt.project_id
    AND attribution.run_id=attempt.run_id AND attribution.attempt_id=attempt.id AND attribution.evaluator_version_id=attempt.evaluator_version_id
WHERE diagnostic.status IN ('CANCEL_REQUESTED','CANCELLED') AND (
    (exchange.provider_name IS NOT NULL AND attribution.attempt_id IS NULL)
    OR (exchange.token_usage_confirmed AND (reservation.telemetry_recorded_at IS NULL
        OR reservation.actual_input_tokens IS DISTINCT FROM exchange.input_tokens
        OR reservation.actual_output_tokens IS DISTINCT FROM exchange.output_tokens)));

REVOKE ALL ON push_evaluator_test_pending_accounting_v784 FROM PUBLIC;
DO $diagnostic_cancel_acl$
DECLARE protected_role TEXT;
BEGIN
    FOREACH protected_role IN ARRAY ARRAY['qa_runtime','qa_audit_query','qa_audit_retention','qa_audit_retention_operator'] LOOP
        IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname=protected_role) THEN
            EXECUTE format('REVOKE ALL ON push_evaluator_test_pending_accounting_v784 FROM %I',protected_role);
            EXECUTE format('REVOKE ALL ON FUNCTION guard_cancelled_diagnostic_attempt_v784() FROM %I',protected_role);
        END IF;
    END LOOP;
    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
        GRANT SELECT ON push_evaluator_test_pending_accounting_v784 TO qa_runtime;
    END IF;
END
$diagnostic_cancel_acl$;
