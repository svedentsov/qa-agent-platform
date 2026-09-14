SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE TABLE push_quality_golden_native_run_dispatch (
    run_id UUID PRIMARY KEY REFERENCES push_quality_golden_pipeline_runs(id) ON DELETE RESTRICT,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    consecutive_failures INTEGER NOT NULL DEFAULT 0 CHECK (consecutive_failures>=0),
    last_failure_code VARCHAR(160) CHECK (last_failure_code ~ '^[A-Z][A-Z0-9_]{1,159}$'),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX ix_golden_native_dispatch_due_v838 ON push_quality_golden_native_run_dispatch(next_attempt_at,run_id);
CREATE INDEX ix_golden_native_wave_run_v838 ON push_quality_golden_wave_executions(run_id,state,created_at,wave_id);

CREATE FUNCTION enqueue_native_golden_run_v838() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO push_quality_golden_native_run_dispatch(run_id) VALUES (NEW.run_id) ON CONFLICT DO NOTHING;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_enqueue_native_golden_run_v838 AFTER INSERT ON push_quality_golden_wave_executions
FOR EACH ROW EXECUTE FUNCTION enqueue_native_golden_run_v838();
INSERT INTO push_quality_golden_native_run_dispatch(run_id)
SELECT DISTINCT run_id FROM push_quality_golden_wave_executions;

REVOKE ALL ON push_quality_golden_native_run_dispatch FROM PUBLIC;
REVOKE ALL ON FUNCTION enqueue_native_golden_run_v838() FROM PUBLIC;
DO $$ DECLARE role_name TEXT; BEGIN
    FOR role_name IN SELECT rolname FROM pg_roles WHERE rolname IN ('qa_runtime','qa_readonly','qa_read_only') LOOP
        EXECUTE format('REVOKE ALL ON public.push_quality_golden_native_run_dispatch FROM %I',role_name);
    END LOOP;
    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
        GRANT SELECT,INSERT,UPDATE ON push_quality_golden_native_run_dispatch TO qa_runtime;
    END IF;
END $$;
COMMENT ON TABLE push_quality_golden_native_run_dispatch IS
    'Native worker scheduling/backoff metadata only. Ownership remains the exact pipeline run lease; legacy operators are never enrolled.';
