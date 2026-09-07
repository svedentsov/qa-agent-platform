-- Execution provenance is independent of INITIAL/FULL_RESCORE/ROW_CORRECTION
-- and independent of PRODUCT visibility/retention. Never filter spend by it.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

ALTER TABLE push_evaluation_runs
    ADD COLUMN dataset_test_run_id UUID,
    ADD CONSTRAINT fk_push_run_dataset_test_scope FOREIGN KEY(dataset_test_run_id,project_id)
        REFERENCES push_quality_dataset_test_runs(id,project_id) ON DELETE RESTRICT,
    ADD CONSTRAINT chk_push_run_single_test_scope CHECK(dataset_test_run_id IS NULL OR evaluator_test_run_id IS NULL);
CREATE UNIQUE INDEX uq_push_run_dataset_test_scope ON push_evaluation_runs(project_id,dataset_test_run_id)
    WHERE dataset_test_run_id IS NOT NULL;

CREATE FUNCTION guard_push_dataset_operational_scope() RETURNS TRIGGER
LANGUAGE plpgsql SET search_path=pg_catalog,pg_temp AS $$
DECLARE test public.push_quality_dataset_test_runs;
BEGIN
    IF TG_OP='UPDATE' AND NEW.dataset_test_run_id IS DISTINCT FROM OLD.dataset_test_run_id THEN
        IF OLD.dataset_test_run_id IS NOT NULL OR NEW.dataset_test_run_id IS NULL
            OR OLD.status<>'UPLOADED' OR OLD.started_at IS NOT NULL THEN
            RAISE EXCEPTION 'Dataset execution scope must be bound before admission and is immutable' USING ERRCODE='23514';
        END IF;
    END IF;
    IF NEW.dataset_test_run_id IS NULL THEN RETURN NEW; END IF;
    SELECT * INTO test FROM public.push_quality_dataset_test_runs
        WHERE id=NEW.dataset_test_run_id AND project_id=NEW.project_id FOR SHARE;
    IF test.id IS NULL OR NEW.evaluator_test_run_id IS NOT NULL
        OR (test.operational_run_id IS NOT NULL AND test.operational_run_id<>NEW.id)
        OR (NEW.profile_id IS NOT NULL AND (NEW.profile_id<>test.profile_id OR NEW.profile_version<>test.profile_version)) THEN
        RAISE EXCEPTION 'Invalid dataset operational scope' USING ERRCODE='23514';
    END IF;
    IF TG_OP='INSERT' OR OLD.dataset_test_run_id IS NULL THEN
        IF NEW.status<>'UPLOADED' OR NEW.started_at IS NOT NULL OR test.status<>'PREPARING' THEN
            RAISE EXCEPTION 'Dataset execution scope must be bound before admission' USING ERRCODE='23514';
        END IF;
    ELSIF OLD.started_at IS NULL AND NEW.started_at IS NOT NULL AND test.status NOT IN ('PREPARING','RUNNING') THEN
        -- A crashed preparer cannot resume a draft after its durable test failed.
        RAISE EXCEPTION 'Dataset test is no longer admitted' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_push_dataset_operational_scope BEFORE INSERT OR UPDATE ON push_evaluation_runs
    FOR EACH ROW EXECUTE FUNCTION guard_push_dataset_operational_scope();

CREATE FUNCTION guard_push_dataset_operational_link() RETURNS TRIGGER
LANGUAGE plpgsql SET search_path=pg_catalog,pg_temp AS $$
DECLARE draft public.push_evaluation_runs;
BEGIN
    SELECT * INTO draft FROM public.push_evaluation_runs
        WHERE project_id=NEW.project_id AND dataset_test_run_id=NEW.id FOR KEY SHARE;
    IF draft.id IS NOT NULL THEN
        IF (TG_OP='UPDATE' AND OLD.operational_run_id IS NOT NULL AND NEW.operational_run_id IS DISTINCT FROM OLD.operational_run_id)
            OR (NEW.operational_run_id IS NOT NULL AND (NEW.operational_run_id<>draft.id OR draft.started_at IS NULL)) THEN
            RAISE EXCEPTION 'Dataset operational link must match its admitted draft' USING ERRCODE='23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_push_dataset_operational_link BEFORE INSERT OR UPDATE OF operational_run_id ON push_quality_dataset_test_runs
    FOR EACH ROW EXECUTE FUNCTION guard_push_dataset_operational_link();

-- BEGIN EXECUTION SCOPE FUNCTION
CREATE FUNCTION push_quality_execution_scope_v1(p_project_id UUID,p_run_id UUID) RETURNS TEXT
LANGUAGE sql STABLE SECURITY INVOKER SET search_path=pg_catalog,pg_temp AS $$
    SELECT CASE WHEN run.evaluator_test_run_id IS NOT NULL THEN 'DIAGNOSTIC'
        WHEN run.dataset_test_run_id IS NOT NULL OR EXISTS(
            SELECT 1 FROM public.push_quality_dataset_test_runs test
                WHERE test.project_id=run.project_id AND test.operational_run_id=run.id
        ) THEN 'DATASET_TEST' ELSE 'PRODUCTION' END
    FROM public.push_evaluation_runs run WHERE run.project_id=p_project_id AND run.id=p_run_id;
$$;
-- END EXECUTION SCOPE FUNCTION

CREATE FUNCTION reject_push_nonproduction_agentops_publication() RETURNS TRIGGER
LANGUAGE plpgsql SET search_path=pg_catalog,pg_temp AS $$
BEGIN
    IF public.push_quality_execution_scope_v1(NEW.project_id,NEW.run_id) IS DISTINCT FROM 'PRODUCTION' THEN
        RAISE EXCEPTION 'Test execution cannot publish a production quality scorecard' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_push_agentops_execution_scope BEFORE INSERT OR UPDATE OF project_id,run_id ON push_agentops_publication_outbox
    FOR EACH ROW EXECUTE FUNCTION reject_push_nonproduction_agentops_publication();

REVOKE ALL ON FUNCTION guard_push_dataset_operational_scope() FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_push_dataset_operational_link() FROM PUBLIC;
REVOKE ALL ON FUNCTION push_quality_execution_scope_v1(UUID,UUID) FROM PUBLIC;
REVOKE ALL ON FUNCTION reject_push_nonproduction_agentops_publication() FROM PUBLIC;
DO $execution_scope_acl$
BEGIN
    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
        GRANT UPDATE(dataset_test_run_id) ON TABLE push_evaluation_runs TO qa_runtime;
        GRANT EXECUTE ON FUNCTION push_quality_execution_scope_v1(UUID,UUID) TO qa_runtime;
    END IF;
END;
$execution_scope_acl$;

COMMENT ON COLUMN push_evaluation_runs.dataset_test_run_id IS
    'Server-owned immutable test provenance bound on the uploaded draft before enqueue; legacy dataset links remain a read-only compatibility fallback. Not a caller-supplied KPI override.';
COMMENT ON FUNCTION push_quality_execution_scope_v1(UUID,UUID) IS
    'Exact project/run scope for production quality projections only. No filtering by source retention, outcome or cancellation; budgets and total spend must include every scope.';
