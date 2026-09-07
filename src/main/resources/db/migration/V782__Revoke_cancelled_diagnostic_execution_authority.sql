-- Revoke existing execution authority in the same transaction as cancellation.
-- No new dispatch may rely on an ACTIVE approval after cancel has committed.
-- In-flight results/usage remain durable and are reconciled by the owning worker.
CREATE FUNCTION revoke_cancelled_push_evaluator_test_authority() RETURNS TRIGGER
LANGUAGE plpgsql SET search_path=pg_catalog,pg_temp AS $$
BEGIN
    UPDATE public.push_semantic_execution_approvals
       SET status='REVOKED',revocation_reason='DIAGNOSTIC_CANCELLED',
           revoked_at=GREATEST(clock_timestamp(),created_at,NEW.updated_at)
     WHERE project_id=NEW.project_id AND run_id=NEW.id AND evaluation_subject_type='BATCH_RUN'
         AND evaluation_subject_id=NEW.id AND status='ACTIVE';
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_push_evaluator_test_cancel_authority AFTER UPDATE OF status ON push_evaluator_test_runs
    FOR EACH ROW WHEN (NEW.status IN ('CANCEL_REQUESTED','CANCELLED') AND NEW.status IS DISTINCT FROM OLD.status)
    EXECUTE FUNCTION revoke_cancelled_push_evaluator_test_authority();
REVOKE ALL ON FUNCTION revoke_cancelled_push_evaluator_test_authority() FROM PUBLIC;
