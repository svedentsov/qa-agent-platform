-- Project-wide admission shares the existing attempt ledger. No second usage
-- ledger, refund on cancellation, caller-supplied amount, or provider call.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE TABLE push_project_semantic_budget_policies (
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    revision BIGINT NOT NULL CHECK (revision > 0),
    monthly_call_limit BIGINT NOT NULL CHECK (monthly_call_limit >= 0),
    monthly_token_limit BIGINT NOT NULL CHECK (monthly_token_limit >= 0),
    diagnostic_call_limit BIGINT NOT NULL CHECK (diagnostic_call_limit BETWEEN 0 AND monthly_call_limit),
    diagnostic_token_limit BIGINT NOT NULL CHECK (diagnostic_token_limit BETWEEN 0 AND monthly_token_limit),
    created_by VARCHAR(255) NOT NULL CHECK (btrim(created_by) <> ''),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (project_id, revision)
);

CREATE FUNCTION guard_push_project_semantic_budget_policy() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE previous_revision BIGINT;
BEGIN
    IF TG_OP <> 'INSERT' THEN
        RAISE EXCEPTION 'Project budget policy history is immutable' USING ERRCODE='55000';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended('push-project-semantic-budget:' || NEW.project_id::text,785));
    SELECT COALESCE(MAX(revision),0) INTO previous_revision FROM public.push_project_semantic_budget_policies WHERE project_id=NEW.project_id;
    IF NEW.revision <> previous_revision+1 THEN
        RAISE EXCEPTION 'PROJECT_BUDGET_REVISION_CONFLICT' USING ERRCODE='23514';
    END IF;
    NEW.created_at := clock_timestamp();
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_push_project_semantic_budget_policy BEFORE INSERT OR UPDATE OR DELETE ON push_project_semantic_budget_policies
    FOR EACH ROW EXECUTE FUNCTION guard_push_project_semantic_budget_policy();

CREATE INDEX ix_push_semantic_budget_project_period ON push_semantic_budget_reservations(project_id,reserved_at,attempt_id);

-- Called inside both SECURITY DEFINER admission functions, after their exact
-- run/row/attempt checks and idempotent replay, before the common INSERT.
CREATE FUNCTION check_push_project_semantic_budget(p_project_id UUID,p_run_id UUID,p_requested_tokens BIGINT,p_reserved_at TIMESTAMPTZ)
RETURNS VARCHAR LANGUAGE plpgsql SET search_path=pg_catalog,pg_temp AS $$
DECLARE
    policy public.push_project_semantic_budget_policies;
    diagnostic BOOLEAN;
    period_start TIMESTAMPTZ;
    period_end TIMESTAMPTZ;
    project_calls BIGINT;
    project_tokens NUMERIC;
    test_calls BIGINT;
    test_tokens NUMERIC;
BEGIN
    IF p_project_id IS NULL OR p_run_id IS NULL OR p_requested_tokens IS NULL OR p_requested_tokens <= 0 OR p_reserved_at IS NULL THEN
        RAISE EXCEPTION 'Project budget command is invalid' USING ERRCODE='22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended('push-project-semantic-budget:' || p_project_id::text,785));
    SELECT run.evaluator_test_run_id IS NOT NULL INTO diagnostic
      FROM public.push_evaluation_runs run WHERE run.project_id=p_project_id AND run.id=p_run_id;
    IF NOT FOUND THEN RAISE EXCEPTION 'Project budget scope is invalid' USING ERRCODE='23514'; END IF;
    SELECT * INTO policy FROM public.push_project_semantic_budget_policies
      WHERE project_id=p_project_id ORDER BY revision DESC LIMIT 1;
    IF policy.project_id IS NULL THEN
        -- Explicit opt-in for existing profile-only projects; new diagnostics
        -- cannot use this compatibility branch to obtain an unbounded quota.
        RETURN CASE WHEN diagnostic THEN 'PROJECT_BUDGET_NOT_CONFIGURED' ELSE 'ACCEPTED' END;
    END IF;
    -- Use the same DB timestamp that the admission function persists, even if
    -- its lock wait crosses a UTC month boundary.
    period_start := date_trunc('month',p_reserved_at AT TIME ZONE 'UTC') AT TIME ZONE 'UTC';
    period_end := (period_start AT TIME ZONE 'UTC' + INTERVAL '1 month') AT TIME ZONE 'UTC';
    SELECT COUNT(*),COALESCE(SUM(COALESCE(reservation.actual_input_tokens::numeric+reservation.actual_output_tokens,reservation.reserved_tokens)),0),
        COUNT(*) FILTER(WHERE run.evaluator_test_run_id IS NOT NULL),
        COALESCE(SUM(COALESCE(reservation.actual_input_tokens::numeric+reservation.actual_output_tokens,reservation.reserved_tokens))
            FILTER(WHERE run.evaluator_test_run_id IS NOT NULL),0)
      INTO project_calls,project_tokens,test_calls,test_tokens
      FROM public.push_semantic_budget_reservations reservation
      JOIN public.push_evaluation_runs run ON run.project_id=reservation.project_id AND run.id=reservation.run_id
      WHERE reservation.project_id=p_project_id AND reservation.reserved_at>=period_start AND reservation.reserved_at<period_end;
    RETURN CASE
        WHEN project_calls>=policy.monthly_call_limit THEN 'PROJECT_CALL_BUDGET_EXHAUSTED'
        WHEN project_tokens+p_requested_tokens>policy.monthly_token_limit THEN 'PROJECT_TOKEN_BUDGET_EXHAUSTED'
        WHEN diagnostic AND test_calls>=policy.diagnostic_call_limit THEN 'DIAGNOSTIC_CALL_BUDGET_EXHAUSTED'
        WHEN diagnostic AND test_tokens+p_requested_tokens>policy.diagnostic_token_limit THEN 'DIAGNOSTIC_TOKEN_BUDGET_EXHAUSTED'
        ELSE 'ACCEPTED' END;
END;
$$;

CREATE FUNCTION lock_push_project_semantic_usage_settlement() RETURNS TRIGGER LANGUAGE plpgsql SET search_path=pg_catalog,pg_temp AS $$
BEGIN
    PERFORM pg_advisory_xact_lock(hashtextextended('push-project-semantic-budget:' || OLD.project_id::text,785));
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_push_project_semantic_usage_lock BEFORE UPDATE ON push_semantic_budget_reservations
    FOR EACH ROW EXECUTE FUNCTION lock_push_project_semantic_usage_settlement();

DO $project_budget_admission$
DECLARE signature REGPROCEDURE; definition TEXT; marker TEXT := 'IF decision <> ''ACCEPTED'' THEN';
BEGIN
    FOREACH signature IN ARRAY ARRAY[
        'public.reserve_push_semantic_budget_attempt(uuid,uuid,uuid,uuid,uuid,uuid,character varying,integer,integer)'::REGPROCEDURE,
        'public.reserve_push_semantic_budget_attempt_schema_aware(uuid,uuid,uuid,uuid,uuid,uuid,character varying,integer,integer)'::REGPROCEDURE
    ] LOOP
        SELECT pg_get_functiondef(signature) INTO definition;
        IF position(marker IN definition)=0 OR position('push-semantic-budget:' IN definition)=0
            OR position('IF existing_matches IS TRUE THEN' IN definition)=0 THEN
            RAISE EXCEPTION 'Project budget requires the existing serialized idempotent admission function';
        END IF;
        definition := replace(definition,marker,$check$
    IF decision='ACCEPTED' THEN
        decision := public.check_push_project_semantic_budget(p_project_id,p_run_id,requested_tokens,scope_now);
    END IF;
    IF decision <> 'ACCEPTED' THEN
$check$);
        EXECUTE definition;
    END LOOP;
END;
$project_budget_admission$;

REVOKE ALL ON TABLE push_project_semantic_budget_policies FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_push_project_semantic_budget_policy(),check_push_project_semantic_budget(UUID,UUID,BIGINT,TIMESTAMPTZ),
    lock_push_project_semantic_usage_settlement() FROM PUBLIC;
DO $project_budget_acl$
DECLARE protected_role TEXT;
BEGIN
    FOREACH protected_role IN ARRAY ARRAY['qa_runtime','qa_audit_query','qa_audit_retention','qa_audit_retention_operator'] LOOP
        IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname=protected_role) THEN
            EXECUTE format('REVOKE ALL ON TABLE public.push_project_semantic_budget_policies FROM %I',protected_role);
            EXECUTE format('REVOKE ALL ON FUNCTION public.check_push_project_semantic_budget(UUID,UUID,BIGINT,TIMESTAMPTZ) FROM %I',protected_role);
        END IF;
    END LOOP;
    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
        GRANT SELECT,INSERT ON TABLE push_project_semantic_budget_policies TO qa_runtime;
    END IF;
END;
$project_budget_acl$;

COMMENT ON TABLE push_project_semantic_budget_policies IS
    'Append-only admin-owned monthly UTC call/token limits. Shared ledger total includes diagnostic retries/cancellation; missing policy blocks new diagnostic provider attempts, not legacy profile admission. Monetary spend is separate from these token/call limits.';
