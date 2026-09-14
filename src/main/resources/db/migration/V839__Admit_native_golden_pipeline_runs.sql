SET LOCAL lock_timeout='2s';
SET LOCAL statement_timeout='30s';

CREATE TABLE push_quality_golden_native_admissions (
    run_id UUID PRIMARY KEY REFERENCES push_quality_golden_pipeline_runs(id) ON DELETE RESTRICT,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    program_id UUID NOT NULL REFERENCES push_quality_golden_programs(id) ON DELETE RESTRICT,
    initiated_by_user_id UUID NOT NULL REFERENCES iam_users(id) ON DELETE RESTRICT,
    configuration_hash CHAR(64) NOT NULL CHECK (configuration_hash ~ '^[0-9a-f]{64}$'),
    context_tokens INTEGER NOT NULL CHECK (context_tokens BETWEEN 2048 AND 131072),
    maximum_output_tokens INTEGER NOT NULL CHECK (maximum_output_tokens>=512 AND maximum_output_tokens<context_tokens-128),
    timeout_seconds INTEGER NOT NULL CHECK (timeout_seconds BETWEEN 1 AND 3600),
    packet_size INTEGER NOT NULL CHECK (packet_size BETWEEN 1 AND 100),
    maximum_attempts INTEGER NOT NULL CHECK (maximum_attempts BETWEEN 1 AND 5),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
CREATE TABLE push_quality_golden_native_targets (
    run_id UUID NOT NULL REFERENCES push_quality_golden_native_admissions(run_id) ON DELETE RESTRICT,
    golden_dataset_id UUID NOT NULL REFERENCES push_quality_golden_datasets(id) ON DELETE RESTRICT,
    evaluator_code VARCHAR(120) NOT NULL,
    admitted_revision BIGINT NOT NULL CHECK (admitted_revision>0),
    source_manifest_hash CHAR(64) NOT NULL CHECK (source_manifest_hash ~ '^[0-9a-f]{64}$'),
    authority_manifest_hash CHAR(64) NOT NULL CHECK (authority_manifest_hash ~ '^[0-9a-f]{64}$'),
    source_count INTEGER NOT NULL CHECK (source_count>0),
    wave_id UUID UNIQUE REFERENCES push_quality_golden_dataset_waves(id) ON DELETE RESTRICT,
    admitted_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY(run_id,golden_dataset_id)
);
CREATE TABLE push_quality_golden_native_setting_origins (
    run_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL,
    role VARCHAR(24) NOT NULL,
    settings_source VARCHAR(32) NOT NULL CHECK (settings_source IN ('ROLE_DECLARATION','PROJECT_DEFAULT','EVALUATOR_OVERRIDE')),
    project_revision BIGINT NOT NULL CHECK (project_revision>=0),
    evaluator_revision BIGINT NOT NULL CHECK (evaluator_revision>=0),
    PRIMARY KEY(run_id,golden_dataset_id,role),
    FOREIGN KEY(run_id,golden_dataset_id) REFERENCES push_quality_golden_native_targets(run_id,golden_dataset_id) ON DELETE RESTRICT
);

CREATE FUNCTION guard_native_golden_admission_v839() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP<>'INSERT' THEN RAISE EXCEPTION 'GOLDEN_NATIVE_ADMISSION_IMMUTABLE' USING ERRCODE='23514'; END IF;
    IF NOT EXISTS(SELECT 1 FROM push_quality_golden_pipeline_runs r WHERE r.id=NEW.run_id AND r.project_id=NEW.project_id
        AND r.program_id=NEW.program_id AND r.configuration_fingerprint=NEW.configuration_hash AND r.status='RUNNING'
        AND public.push_quality_golden_curator_allowed_v761(NEW.initiated_by_user_id,NEW.project_id)) THEN
        RAISE EXCEPTION 'GOLDEN_NATIVE_ADMISSION_SCOPE_INVALID' USING ERRCODE='23514';
    END IF;
    INSERT INTO push_quality_golden_native_run_dispatch(run_id) VALUES(NEW.run_id) ON CONFLICT DO NOTHING;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_native_golden_admission_v839 BEFORE INSERT OR UPDATE OR DELETE ON push_quality_golden_native_admissions
FOR EACH ROW EXECUTE FUNCTION guard_native_golden_admission_v839();

CREATE FUNCTION guard_native_golden_target_v839() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='DELETE' OR (TG_OP='UPDATE' AND (OLD.wave_id IS NOT NULL OR NEW.wave_id IS NULL
        OR (to_jsonb(NEW)-'wave_id') IS DISTINCT FROM (to_jsonb(OLD)-'wave_id'))) THEN
        RAISE EXCEPTION 'GOLDEN_NATIVE_TARGET_IMMUTABLE' USING ERRCODE='23514';
    END IF;
    IF TG_OP='INSERT' AND NOT EXISTS(SELECT 1 FROM push_quality_golden_datasets d
        JOIN push_quality_golden_native_admissions a ON a.run_id=NEW.run_id AND a.project_id=d.project_id AND a.program_id=d.program_id
        WHERE d.id=NEW.golden_dataset_id AND d.evaluator_code=NEW.evaluator_code AND d.aggregate_revision=NEW.admitted_revision
            AND d.source_manifest_hash=NEW.source_manifest_hash AND d.authority_manifest_hash=NEW.authority_manifest_hash
            AND d.source_item_count=NEW.source_count AND d.authority_model='AI_OPERATED' AND d.status='CORPUS_FROZEN') THEN
        RAISE EXCEPTION 'GOLDEN_NATIVE_TARGET_NOT_PREPARED' USING ERRCODE='23514';
    END IF;
    IF NEW.wave_id IS NOT NULL AND NOT EXISTS(SELECT 1 FROM push_quality_golden_wave_executions e
        WHERE e.wave_id=NEW.wave_id AND e.run_id=NEW.run_id AND e.golden_dataset_id=NEW.golden_dataset_id) THEN
        RAISE EXCEPTION 'GOLDEN_NATIVE_TARGET_WAVE_SCOPE_INVALID' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_native_golden_target_v839 BEFORE INSERT OR UPDATE OR DELETE ON push_quality_golden_native_targets
FOR EACH ROW EXECUTE FUNCTION guard_native_golden_target_v839();

CREATE FUNCTION require_complete_native_golden_admission_v839() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF EXISTS(SELECT 1 FROM push_quality_golden_pipeline_run_datasets d WHERE d.run_id=NEW.run_id AND NOT EXISTS(
        SELECT 1 FROM push_quality_golden_native_targets t WHERE t.run_id=d.run_id AND t.golden_dataset_id=d.golden_dataset_id))
        OR EXISTS(SELECT 1 FROM push_quality_golden_native_targets t WHERE t.run_id=NEW.run_id AND
            (5<>(SELECT count(*) FROM push_quality_golden_inference_settings s
                WHERE s.run_id=t.run_id AND s.golden_dataset_id=t.golden_dataset_id)
             OR 5<>(SELECT count(*) FROM push_quality_golden_native_setting_origins o
                WHERE o.run_id=t.run_id AND o.golden_dataset_id=t.golden_dataset_id))) THEN
        RAISE EXCEPTION 'GOLDEN_NATIVE_ADMISSION_INCOMPLETE' USING ERRCODE='23514';
    END IF;
    RETURN NULL;
END;
$$;
CREATE CONSTRAINT TRIGGER trg_native_admission_complete_v839 AFTER INSERT ON push_quality_golden_native_admissions
DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION require_complete_native_golden_admission_v839();

CREATE TRIGGER trg_native_setting_origin_immutable_v839 BEFORE UPDATE OR DELETE ON push_quality_golden_native_setting_origins
FOR EACH ROW EXECUTE FUNCTION guard_push_quality_golden_pipeline_event_v815();
REVOKE ALL ON FUNCTION guard_native_golden_admission_v839(),guard_native_golden_target_v839(),require_complete_native_golden_admission_v839() FROM PUBLIC;
REVOKE ALL ON push_quality_golden_native_admissions,push_quality_golden_native_targets,push_quality_golden_native_setting_origins FROM PUBLIC;
DO $$ DECLARE role_name TEXT; BEGIN
    FOR role_name IN SELECT rolname FROM pg_roles WHERE rolname IN ('qa_runtime','qa_readonly','qa_read_only') LOOP
        EXECUTE format('REVOKE ALL ON public.push_quality_golden_native_admissions,public.push_quality_golden_native_targets,public.push_quality_golden_native_setting_origins FROM %I',role_name);
    END LOOP;
    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
        GRANT SELECT,INSERT ON push_quality_golden_native_admissions,push_quality_golden_native_setting_origins TO qa_runtime;
        GRANT SELECT,INSERT,UPDATE ON push_quality_golden_native_targets TO qa_runtime;
    END IF;
END $$;
