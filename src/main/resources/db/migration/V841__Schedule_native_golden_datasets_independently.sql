SET LOCAL lock_timeout='2s';
SET LOCAL statement_timeout='30s';

CREATE TABLE push_quality_golden_native_dataset_dispatch (
    run_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    consecutive_failures INTEGER NOT NULL DEFAULT 0 CHECK (consecutive_failures>=0),
    last_failure_code VARCHAR(160) CHECK (last_failure_code ~ '^[A-Z][A-Z0-9_]{1,159}$'),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY(run_id,golden_dataset_id),
    FOREIGN KEY(run_id,golden_dataset_id) REFERENCES push_quality_golden_pipeline_run_datasets(run_id,golden_dataset_id) ON DELETE RESTRICT
);
CREATE FUNCTION enqueue_native_golden_dataset_v841() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO push_quality_golden_native_dataset_dispatch(run_id,golden_dataset_id)
        VALUES(NEW.run_id,NEW.golden_dataset_id) ON CONFLICT DO NOTHING;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_enqueue_native_target_v841 AFTER INSERT ON push_quality_golden_native_targets
FOR EACH ROW EXECUTE FUNCTION enqueue_native_golden_dataset_v841();
CREATE TRIGGER trg_enqueue_native_wave_v841 AFTER INSERT ON push_quality_golden_wave_executions
FOR EACH ROW EXECUTE FUNCTION enqueue_native_golden_dataset_v841();
INSERT INTO push_quality_golden_native_dataset_dispatch(run_id,golden_dataset_id)
SELECT run_id,golden_dataset_id FROM push_quality_golden_native_targets
UNION SELECT run_id,golden_dataset_id FROM push_quality_golden_wave_executions;

REVOKE ALL ON push_quality_golden_native_dataset_dispatch FROM PUBLIC;
REVOKE ALL ON FUNCTION enqueue_native_golden_dataset_v841() FROM PUBLIC;
DO $$ DECLARE role_name TEXT; BEGIN
    FOR role_name IN SELECT rolname FROM pg_roles WHERE rolname IN ('qa_runtime','qa_readonly','qa_read_only') LOOP
        EXECUTE format('REVOKE ALL ON public.push_quality_golden_native_dataset_dispatch FROM %I',role_name);
    END LOOP;
    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
        GRANT SELECT,INSERT,UPDATE ON push_quality_golden_native_dataset_dispatch TO qa_runtime;
    END IF;
END $$;
COMMENT ON TABLE push_quality_golden_native_dataset_dispatch IS
    'Native per-dataset scheduling: a delayed or unavailable dataset must not block another admitted dataset. No external operator state is enrolled.';
