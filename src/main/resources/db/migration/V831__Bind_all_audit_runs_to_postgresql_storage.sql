-- Every kind of audit owns the same PostgreSQL payload storage.
-- This registers identity only. It never restores missing values or reads files.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '60s';

DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM (
            SELECT id AS run_id, project_id FROM push_evaluation_runs
            UNION ALL
            SELECT id, project_id FROM push_evaluator_test_runs
            UNION ALL
            SELECT run_id, project_id FROM push_quality_dataset_run_artifact_scopes
        ) owners GROUP BY run_id HAVING count(DISTINCT project_id) > 1
    ) THEN
        RAISE EXCEPTION 'AUDIT_DATABASE_STORAGE_PROJECT_CONFLICT' USING ERRCODE='23514';
    END IF;
END;
$$;

INSERT INTO push_quality_dataset_run_artifact_scopes(project_id, run_id)
SELECT project_id, id FROM push_evaluation_runs
UNION
SELECT project_id, id FROM push_evaluator_test_runs
ON CONFLICT (run_id) DO NOTHING;

CREATE FUNCTION bind_audit_database_storage_v831()
RETURNS TRIGGER LANGUAGE plpgsql SECURITY DEFINER
SET search_path = pg_catalog, public AS $$
BEGIN
    INSERT INTO public.push_quality_dataset_run_artifact_scopes(project_id, run_id)
    VALUES (NEW.project_id, NEW.id) ON CONFLICT (run_id) DO NOTHING;
    IF NOT EXISTS (
        SELECT 1 FROM public.push_quality_dataset_run_artifact_scopes
        WHERE run_id=NEW.id AND project_id=NEW.project_id
    ) THEN
        RAISE EXCEPTION 'AUDIT_DATABASE_STORAGE_PROJECT_CONFLICT' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;

REVOKE ALL ON FUNCTION bind_audit_database_storage_v831() FROM PUBLIC;

CREATE TRIGGER trg_evaluation_run_database_storage_v831
AFTER INSERT ON push_evaluation_runs FOR EACH ROW
EXECUTE FUNCTION bind_audit_database_storage_v831();

CREATE TRIGGER trg_evaluator_test_run_database_storage_v831
AFTER INSERT ON push_evaluator_test_runs FOR EACH ROW
EXECUTE FUNCTION bind_audit_database_storage_v831();
