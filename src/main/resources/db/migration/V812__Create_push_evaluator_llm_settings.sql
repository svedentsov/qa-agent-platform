-- Project defaults and project-scoped evaluator overrides are append-only.
-- Existing runs keep their frozen inference snapshot; these rows are resolved
-- only while a new run is being created.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE TABLE push_project_llm_setting_versions (
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    revision BIGINT NOT NULL CHECK (revision > 0),
    provider VARCHAR(32) NOT NULL CHECK (provider = 'OLLAMA'),
    model_name VARCHAR(200) NOT NULL CHECK (btrim(model_name) <> ''),
    temperature NUMERIC(5,4) NOT NULL CHECK (temperature BETWEEN 0 AND 2),
    created_by VARCHAR(255) NOT NULL CHECK (btrim(created_by) <> ''),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (project_id, revision)
);

CREATE TABLE push_evaluator_llm_setting_versions (
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    evaluator_code VARCHAR(120) NOT NULL
        REFERENCES push_evaluator_template_definitions(evaluator_code) ON DELETE RESTRICT,
    revision BIGINT NOT NULL CHECK (revision > 0),
    active BOOLEAN NOT NULL,
    provider VARCHAR(32),
    model_name VARCHAR(200),
    temperature NUMERIC(5,4),
    created_by VARCHAR(255) NOT NULL CHECK (btrim(created_by) <> ''),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (project_id, evaluator_code, revision),
    CONSTRAINT chk_push_evaluator_llm_setting_state
        CHECK ((active AND provider IS NOT NULL AND provider = 'OLLAMA'
               AND model_name IS NOT NULL AND btrim(model_name) <> ''
               AND temperature IS NOT NULL AND temperature BETWEEN 0 AND 2)
        OR (NOT active AND provider IS NULL AND model_name IS NULL
               AND temperature IS NULL))
);

CREATE FUNCTION guard_push_project_llm_setting_version()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE previous_revision BIGINT;
BEGIN
    IF TG_OP <> 'INSERT' THEN
        RAISE EXCEPTION 'Project LLM setting history is immutable'
            USING ERRCODE = '55000';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(
        'push-project-llm-setting:' || NEW.project_id::text, 812));
    SELECT COALESCE(MAX(revision), 0)
      INTO previous_revision
      FROM public.push_project_llm_setting_versions
     WHERE project_id = NEW.project_id;
    IF NEW.revision <> previous_revision + 1 THEN
        RAISE EXCEPTION 'PUSH_LLM_PROJECT_SETTINGS_REVISION_CONFLICT'
            USING ERRCODE = '23514';
    END IF;
    NEW.created_at := clock_timestamp();
    RETURN NEW;
END;
$$;

CREATE FUNCTION guard_push_evaluator_llm_setting_version()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE previous_revision BIGINT;
BEGIN
    IF TG_OP <> 'INSERT' THEN
        RAISE EXCEPTION 'Evaluator LLM setting history is immutable'
            USING ERRCODE = '55000';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(
        'push-evaluator-llm-setting:' || NEW.project_id::text || ':'
            || NEW.evaluator_code, 812));
    SELECT COALESCE(MAX(revision), 0)
      INTO previous_revision
      FROM public.push_evaluator_llm_setting_versions
     WHERE project_id = NEW.project_id
       AND evaluator_code = NEW.evaluator_code;
    IF NEW.revision <> previous_revision + 1 THEN
        RAISE EXCEPTION 'PUSH_LLM_EVALUATOR_SETTINGS_REVISION_CONFLICT'
            USING ERRCODE = '23514';
    END IF;
    NEW.created_at := clock_timestamp();
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_project_llm_setting_version
BEFORE INSERT OR UPDATE OR DELETE ON push_project_llm_setting_versions
FOR EACH ROW EXECUTE FUNCTION guard_push_project_llm_setting_version();

CREATE TRIGGER trg_push_evaluator_llm_setting_version
BEFORE INSERT OR UPDATE OR DELETE ON push_evaluator_llm_setting_versions
FOR EACH ROW EXECUTE FUNCTION guard_push_evaluator_llm_setting_version();

CREATE INDEX ix_push_project_llm_setting_latest
    ON push_project_llm_setting_versions(project_id, revision DESC);
CREATE INDEX ix_push_evaluator_llm_setting_latest
    ON push_evaluator_llm_setting_versions(project_id, evaluator_code, revision DESC);

REVOKE ALL ON TABLE push_project_llm_setting_versions,
    push_evaluator_llm_setting_versions FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_push_project_llm_setting_version(),
    guard_push_evaluator_llm_setting_version() FROM PUBLIC;

DO $push_llm_settings_acl$
DECLARE protected_role TEXT;
BEGIN
    FOREACH protected_role IN ARRAY ARRAY[
        'qa_runtime', 'qa_audit_query', 'qa_audit_retention',
        'qa_audit_retention_operator'
    ] LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = protected_role) THEN
            EXECUTE format(
                'REVOKE ALL ON TABLE public.push_project_llm_setting_versions, '
                || 'public.push_evaluator_llm_setting_versions FROM %I',
                protected_role);
        END IF;
    END LOOP;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT ON TABLE push_project_llm_setting_versions,
            push_evaluator_llm_setting_versions TO qa_runtime;
    END IF;
END;
$push_llm_settings_acl$;

COMMENT ON TABLE push_project_llm_setting_versions IS
    'Append-only project defaults for new Push evaluator LLM runs. Existing run snapshots are never re-resolved.';
COMMENT ON TABLE push_evaluator_llm_setting_versions IS
    'Append-only project/evaluator overrides. An inactive head is an explicit inheritance tombstone.';
