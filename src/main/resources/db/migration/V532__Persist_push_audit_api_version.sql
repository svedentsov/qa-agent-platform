-- Persist the negotiated HTTP contract before a draft can be reloaded.
-- Legacy rows remain V1 unless their immutable published profile is V3.

ALTER TABLE push_evaluation_runs
    ADD COLUMN audit_api_version VARCHAR(2) NOT NULL DEFAULT 'V1';

UPDATE push_evaluation_runs run
   SET audit_api_version = 'V3'
  FROM push_evaluation_profiles profile
 WHERE profile.id = run.profile_id
   AND profile.project_id = run.project_id
   AND profile.profile_schema_version = 'push-evaluation-profile-v3';

ALTER TABLE push_evaluation_runs
    ADD CONSTRAINT chk_push_evaluation_runs_audit_api_version
        CHECK (audit_api_version IN ('V1', 'V3'));

CREATE INDEX idx_push_evaluation_runs_project_api_created
    ON push_evaluation_runs(
        project_id,
        audit_api_version,
        created_at DESC,
        id DESC
    );

CREATE FUNCTION push_inherit_audit_api_version()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    inherited_version VARCHAR(2);
BEGIN
    IF NEW.parent_run_id IS NULL THEN
        RETURN NEW;
    END IF;

    SELECT parent.audit_api_version
      INTO inherited_version
      FROM push_evaluation_runs parent
     WHERE parent.project_id = NEW.project_id
       AND parent.id = NEW.parent_run_id;

    IF inherited_version IS NULL THEN
        RAISE EXCEPTION 'Push audit API parent is missing'
            USING ERRCODE = '23503';
    END IF;

    NEW.audit_api_version := inherited_version;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_inherit_audit_api_version
    BEFORE INSERT ON push_evaluation_runs
    FOR EACH ROW
    EXECUTE FUNCTION push_inherit_audit_api_version();

CREATE FUNCTION push_guard_audit_api_version()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.audit_api_version IS NOT DISTINCT FROM OLD.audit_api_version THEN
        RETURN NEW;
    END IF;

    RAISE EXCEPTION 'Push audit API version is immutable after upload negotiation'
        USING ERRCODE = '23514';
END;
$$;

CREATE TRIGGER trg_push_guard_audit_api_version
    BEFORE UPDATE OF audit_api_version ON push_evaluation_runs
    FOR EACH ROW
    EXECUTE FUNCTION push_guard_audit_api_version();
