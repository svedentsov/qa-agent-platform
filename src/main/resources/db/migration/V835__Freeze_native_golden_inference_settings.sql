-- Native workers read immutable, normalized settings; request callers cannot substitute them.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE FUNCTION golden_inference_settings_hash_v835(TEXT,TEXT,INTEGER,INTEGER,NUMERIC,INTEGER)
RETURNS TEXT LANGUAGE SQL IMMUTABLE STRICT AS $$
    SELECT encode(digest(convert_to(concat_ws(chr(10),'golden-inference-settings-v1',
        $1,$2,$3::TEXT,$4::TEXT,trim_scale($5)::TEXT,$6::TEXT),'UTF8'),'sha256'),'hex')
$$;

CREATE TABLE push_quality_golden_inference_settings (
    run_id UUID NOT NULL REFERENCES push_quality_golden_pipeline_runs(id) ON DELETE RESTRICT,
    golden_dataset_id UUID NOT NULL REFERENCES push_quality_golden_datasets(id) ON DELETE RESTRICT,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    program_id UUID NOT NULL REFERENCES push_quality_golden_programs(id) ON DELETE RESTRICT,
    role VARCHAR(24) NOT NULL CHECK (role IN ('CURATOR','REVIEWER_A','REVIEWER_B','ADJUDICATOR','QA_LEAD')),
    principal_grant_id UUID NOT NULL REFERENCES push_quality_golden_ai_role_instructions(principal_grant_id) ON DELETE RESTRICT,
    provider VARCHAR(24) NOT NULL CHECK (provider IN ('LOCAL_AI','OLLAMA')),
    model VARCHAR(160) NOT NULL CHECK (model ~ '^[A-Za-z0-9][A-Za-z0-9:._/-]{0,159}$'),
    context_tokens INTEGER NOT NULL CHECK (context_tokens BETWEEN 2048 AND 131072),
    maximum_output_tokens INTEGER NOT NULL CHECK (maximum_output_tokens >= 512 AND maximum_output_tokens < context_tokens - 128),
    temperature NUMERIC NOT NULL CHECK (temperature >= 0 AND temperature <= 2),
    timeout_seconds INTEGER NOT NULL CHECK (timeout_seconds BETWEEN 1 AND 3600),
    settings_hash CHAR(64) NOT NULL,
    stored_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (run_id,golden_dataset_id,role),
    CHECK (settings_hash=golden_inference_settings_hash_v835(provider,model,context_tokens,
        maximum_output_tokens,temperature,timeout_seconds))
);

CREATE FUNCTION guard_golden_inference_settings_v835() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP<>'INSERT' THEN
        RAISE EXCEPTION 'GOLDEN_INFERENCE_SETTINGS_IMMUTABLE' USING ERRCODE='23514';
    END IF;
    IF NOT EXISTS(
        SELECT 1 FROM push_quality_golden_pipeline_runs r
        JOIN push_quality_golden_datasets d ON d.program_id=r.program_id AND d.project_id=r.project_id
        JOIN push_quality_golden_dataset_participants p ON p.golden_dataset_id=d.id AND p.project_id=d.project_id
            AND p.participant_role=NEW.role AND p.principal_type='AI_AGENT' AND p.revoked_at IS NULL
        JOIN push_quality_golden_ai_principal_grants g ON g.id=p.ai_principal_grant_id AND g.project_id=d.project_id
            AND g.principal_user_id=p.participant_user_id AND g.workflow_role=NEW.role AND g.revoked_at IS NULL
        WHERE r.id=NEW.run_id AND r.project_id=NEW.project_id AND r.program_id=NEW.program_id
            AND r.status='RUNNING' AND r.lease_until>clock_timestamp() AND d.id=NEW.golden_dataset_id
            AND d.authority_model='AI_OPERATED' AND g.id=NEW.principal_grant_id
            AND g.provider=NEW.provider AND g.model=NEW.model
    ) THEN
        RAISE EXCEPTION 'GOLDEN_INFERENCE_SETTINGS_SCOPE_MISMATCH' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_golden_inference_settings_v835 BEFORE INSERT OR UPDATE OR DELETE
ON push_quality_golden_inference_settings FOR EACH ROW EXECUTE FUNCTION guard_golden_inference_settings_v835();

CREATE FUNCTION require_golden_inference_settings_v835() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS(SELECT 1 FROM push_quality_golden_inference_settings s
        WHERE s.run_id=NEW.original_run_id AND s.project_id=NEW.project_id AND s.program_id=NEW.program_id
            AND s.golden_dataset_id=NEW.golden_dataset_id AND s.role=NEW.role AND s.principal_grant_id=NEW.principal_grant_id
            AND s.provider=NEW.provider AND s.model=NEW.model AND s.context_tokens=NEW.context_tokens
            AND s.maximum_output_tokens=NEW.maximum_output_tokens AND s.temperature=NEW.temperature
            AND s.timeout_seconds=NEW.timeout_seconds) THEN
        RAISE EXCEPTION 'GOLDEN_INFERENCE_SETTINGS_NOT_FROZEN' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_golden_inference_frozen_settings_v835 BEFORE INSERT ON push_quality_golden_inference_operations
FOR EACH ROW EXECUTE FUNCTION require_golden_inference_settings_v835();

REVOKE ALL ON push_quality_golden_inference_settings FROM PUBLIC;
REVOKE ALL ON FUNCTION golden_inference_settings_hash_v835(TEXT,TEXT,INTEGER,INTEGER,NUMERIC,INTEGER),
    guard_golden_inference_settings_v835(),require_golden_inference_settings_v835() FROM PUBLIC;
DO $$ DECLARE role_name TEXT; BEGIN
    FOR role_name IN SELECT rolname FROM pg_roles WHERE rolname IN ('qa_runtime','qa_readonly','qa_read_only') LOOP
        EXECUTE format('REVOKE ALL ON public.push_quality_golden_inference_settings FROM %I',role_name);
    END LOOP;
    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
        GRANT SELECT,INSERT ON push_quality_golden_inference_settings TO qa_runtime;
        GRANT EXECUTE ON FUNCTION golden_inference_settings_hash_v835(TEXT,TEXT,INTEGER,INTEGER,NUMERIC,INTEGER) TO qa_runtime;
    END IF;
END $$;
