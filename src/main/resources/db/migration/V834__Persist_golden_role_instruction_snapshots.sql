-- Exact role instructions are platform data. Hash-only configuration is not executable.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE TABLE push_quality_golden_ai_role_instructions (
    principal_grant_id UUID PRIMARY KEY REFERENCES push_quality_golden_ai_principal_grants(id) ON DELETE RESTRICT,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    instruction_hash CHAR(64) NOT NULL,
    instruction_text TEXT NOT NULL,
    stored_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    CHECK (length(btrim(instruction_text)) BETWEEN 1 AND 32768),
    CHECK (octet_length(instruction_text) <= 131072),
    CHECK (instruction_hash=encode(digest(convert_to(instruction_text,'UTF8'),'sha256'),'hex'))
);

CREATE FUNCTION guard_golden_role_instruction_v834() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP<>'INSERT' THEN
        RAISE EXCEPTION 'GOLDEN_AI_INSTRUCTION_IMMUTABLE' USING ERRCODE='23514';
    END IF;
    IF NOT EXISTS(SELECT 1 FROM push_quality_golden_ai_principal_grants g
        WHERE g.id=NEW.principal_grant_id AND g.project_id=NEW.project_id AND g.instruction_hash=NEW.instruction_hash) THEN
        RAISE EXCEPTION 'GOLDEN_AI_INSTRUCTION_GRANT_MISMATCH' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_golden_role_instruction_guard_v834 BEFORE INSERT OR UPDATE OR DELETE
ON push_quality_golden_ai_role_instructions FOR EACH ROW EXECUTE FUNCTION guard_golden_role_instruction_v834();

CREATE FUNCTION require_golden_role_instruction_v834() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS(SELECT 1 FROM push_quality_golden_ai_role_instructions i
        WHERE i.principal_grant_id=NEW.id AND i.project_id=NEW.project_id AND i.instruction_hash=NEW.instruction_hash) THEN
        RAISE EXCEPTION 'GOLDEN_AI_INSTRUCTION_SNAPSHOT_MISSING' USING ERRCODE='23514';
    END IF;
    RETURN NULL;
END;
$$;
CREATE CONSTRAINT TRIGGER trg_golden_role_instruction_required_v834 AFTER INSERT
ON push_quality_golden_ai_principal_grants DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION require_golden_role_instruction_v834();

COMMENT ON TABLE push_quality_golden_ai_role_instructions IS
    'Exact immutable instructions matching the authority grant hash. Existing hash-only grants require explicit verified migration before native execution; no defaults, script reader or runtime fallback.';

REVOKE ALL ON push_quality_golden_ai_role_instructions FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_golden_role_instruction_v834(),require_golden_role_instruction_v834() FROM PUBLIC;
DO $$ DECLARE role_name TEXT; BEGIN
    FOR role_name IN SELECT rolname FROM pg_roles WHERE rolname IN ('qa_runtime','qa_readonly','qa_read_only') LOOP
        EXECUTE format('REVOKE ALL ON public.push_quality_golden_ai_role_instructions FROM %I',role_name);
    END LOOP;
    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
        GRANT SELECT,INSERT ON push_quality_golden_ai_role_instructions TO qa_runtime;
    END IF;
END $$;
