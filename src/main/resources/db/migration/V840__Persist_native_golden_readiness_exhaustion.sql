SET LOCAL lock_timeout='2s';
SET LOCAL statement_timeout='30s';

CREATE TABLE push_quality_golden_native_readiness_exhaustions (
    run_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL,
    wave_id UUID NOT NULL UNIQUE REFERENCES push_quality_golden_dataset_waves(id) ON DELETE RESTRICT,
    failure_code VARCHAR(120) NOT NULL CHECK (failure_code IN
        ('GOLDEN_MAXIMUM_INDEPENDENT_EVIDENCE_EXHAUSTED','GOLDEN_INDEPENDENT_SOURCE_EXHAUSTED')),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY(run_id,golden_dataset_id),
    FOREIGN KEY(run_id,golden_dataset_id) REFERENCES push_quality_golden_native_targets(run_id,golden_dataset_id) ON DELETE RESTRICT
);
CREATE FUNCTION guard_native_readiness_exhaustion_v840() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE dataset push_quality_golden_datasets%ROWTYPE; remaining BIGINT;
BEGIN
    IF TG_OP<>'INSERT' THEN RAISE EXCEPTION 'GOLDEN_READINESS_EXHAUSTION_IMMUTABLE' USING ERRCODE='23514'; END IF;
    SELECT d.* INTO dataset FROM push_quality_golden_datasets d
        JOIN push_quality_golden_dataset_waves w ON w.golden_dataset_id=d.id AND w.project_id=d.project_id
        JOIN push_quality_golden_wave_executions e ON e.wave_id=w.id AND e.golden_dataset_id=d.id
        JOIN push_quality_golden_pipeline_runs r ON r.id=e.run_id AND r.project_id=d.project_id AND r.program_id=d.program_id
        WHERE d.id=NEW.golden_dataset_id AND w.id=NEW.wave_id AND e.run_id=NEW.run_id AND e.state='ANNOTATED'
            AND w.source_purpose='INDEPENDENT_SOURCE' AND w.wave_number=d.current_wave_number
            AND w.status='INSUFFICIENT_EVIDENCE' AND d.status='INSUFFICIENT_EVIDENCE'
            AND r.status='RUNNING' AND r.lease_until>clock_timestamp() FOR SHARE OF d,w;
    IF NOT FOUND THEN RAISE EXCEPTION 'GOLDEN_READINESS_EXHAUSTION_SCOPE_INVALID' USING ERRCODE='23514'; END IF;
    SELECT count(*) INTO remaining FROM push_quality_golden_dataset_source_items s
        WHERE s.golden_dataset_id=dataset.id AND s.project_id=dataset.project_id AND s.eligibility_status='ELIGIBLE'
            AND NOT EXISTS(SELECT 1 FROM push_quality_golden_dataset_annotation_units u
                WHERE u.golden_dataset_id=s.golden_dataset_id AND u.source_item_id=s.id);
    IF (NEW.failure_code='GOLDEN_MAXIMUM_INDEPENDENT_EVIDENCE_EXHAUSTED' AND dataset.labeled_count+60<=dataset.maximum_target)
        OR (NEW.failure_code='GOLDEN_INDEPENDENT_SOURCE_EXHAUSTED' AND
            (remaining>=60 OR dataset.labeled_count+60>dataset.maximum_target)) THEN
        RAISE EXCEPTION 'GOLDEN_READINESS_EXHAUSTION_NOT_PROVEN' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_native_readiness_exhaustion_v840 BEFORE INSERT OR UPDATE OR DELETE
ON push_quality_golden_native_readiness_exhaustions FOR EACH ROW EXECUTE FUNCTION guard_native_readiness_exhaustion_v840();
REVOKE ALL ON push_quality_golden_native_readiness_exhaustions FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_native_readiness_exhaustion_v840() FROM PUBLIC;
DO $$ DECLARE role_name TEXT; BEGIN
    FOR role_name IN SELECT rolname FROM pg_roles WHERE rolname IN ('qa_runtime','qa_readonly','qa_read_only') LOOP
        EXECUTE format('REVOKE ALL ON public.push_quality_golden_native_readiness_exhaustions FROM %I',role_name);
    END LOOP;
    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
        GRANT SELECT,INSERT ON push_quality_golden_native_readiness_exhaustions TO qa_runtime;
    END IF;
END $$;
COMMENT ON TABLE push_quality_golden_native_readiness_exhaustions IS
    'Immutable database-proven exhaustion of an insufficient independent sample. Does not approve readiness or publish a dataset.';
