-- Separate ownership from immutable diagnostic request/selection. Database time
-- is authoritative; a new token is required after expiry, including same owner.
CREATE TABLE push_evaluator_test_work (
    project_id UUID NOT NULL,
    run_id UUID NOT NULL,
    lease_owner VARCHAR(160) NOT NULL,
    fencing_token UUID NOT NULL,
    claimed_at TIMESTAMPTZ NOT NULL,
    renewed_at TIMESTAMPTZ NOT NULL,
    lease_expires_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY(project_id,run_id),
    FOREIGN KEY(project_id,run_id) REFERENCES push_evaluator_test_runs(project_id,id) ON DELETE RESTRICT,
    CHECK(lease_owner ~ '^[a-zA-Z0-9._:-]{1,160}$'),
    CHECK(renewed_at>=claimed_at AND lease_expires_at>=claimed_at)
);
CREATE INDEX idx_push_evaluator_test_work_expiry ON push_evaluator_test_work(lease_expires_at,run_id);
CREATE FUNCTION guard_push_evaluator_test_work() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='DELETE' OR (TG_OP='UPDATE' AND (
        NEW.project_id IS DISTINCT FROM OLD.project_id OR NEW.run_id IS DISTINCT FROM OLD.run_id
        OR (NEW.fencing_token=OLD.fencing_token AND (NEW.lease_owner<>OLD.lease_owner OR NEW.claimed_at<>OLD.claimed_at))
        OR (NEW.fencing_token<>OLD.fencing_token AND OLD.lease_expires_at>clock_timestamp())
        OR NEW.renewed_at<OLD.renewed_at)) THEN
        RAISE EXCEPTION 'Diagnostic worker ownership is fenced' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_push_evaluator_test_work_guard BEFORE UPDATE OR DELETE ON push_evaluator_test_work
    FOR EACH ROW EXECUTE FUNCTION guard_push_evaluator_test_work();
REVOKE ALL ON TABLE push_evaluator_test_work FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_push_evaluator_test_work() FROM PUBLIC;
DO $diagnostic_work_acl$
DECLARE protected_role TEXT;
BEGIN
    FOREACH protected_role IN ARRAY ARRAY['qa_runtime','qa_audit_query','qa_audit_retention','qa_audit_retention_operator'] LOOP
        IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname=protected_role) THEN
            EXECUTE format('REVOKE ALL ON TABLE push_evaluator_test_work FROM %I',protected_role);
        END IF;
    END LOOP;
    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
        GRANT SELECT,INSERT ON TABLE push_evaluator_test_work TO qa_runtime;
        GRANT UPDATE(lease_owner,fencing_token,claimed_at,renewed_at,lease_expires_at) ON push_evaluator_test_work TO qa_runtime;
    END IF;
END
$diagnostic_work_acl$;
