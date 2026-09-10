-- A clone is a new DRAFT identity, with immutable provenance to the selected version.
CREATE TABLE push_evaluator_clone_sources (
    evaluator_code VARCHAR(120) PRIMARY KEY REFERENCES push_evaluator_template_definitions(evaluator_code) ON DELETE RESTRICT,
    version_id UUID NOT NULL UNIQUE REFERENCES push_evaluator_template_versions(id) ON DELETE RESTRICT,
    source_evaluator_code VARCHAR(120) NOT NULL REFERENCES push_evaluator_template_definitions(evaluator_code) ON DELETE RESTRICT,
    source_version_id UUID NOT NULL REFERENCES push_evaluator_template_versions(id) ON DELETE RESTRICT,
    source_version INTEGER NOT NULL CHECK(source_version>0),
    source_content_digest CHAR(64) NOT NULL CHECK(source_content_digest ~ '^[0-9a-f]{64}$'),
    source_prompt_digest CHAR(64) NOT NULL CHECK(source_prompt_digest ~ '^[0-9a-f]{64}$'),
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL CHECK(idempotency_key_hash ~ '^[0-9a-f]{64}$'),
    request_fingerprint CHAR(64) NOT NULL CHECK(request_fingerprint ~ '^[0-9a-f]{64}$'),
    UNIQUE(created_by,idempotency_key_hash),
    CHECK(evaluator_code<>source_evaluator_code)
);

CREATE FUNCTION guard_push_evaluator_clone_source() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM push_evaluator_template_versions source
        JOIN push_evaluator_template_versions target ON target.id=NEW.version_id
        JOIN push_evaluator_template_definitions definition ON definition.evaluator_code=target.evaluator_code
        WHERE source.id=NEW.source_version_id AND source.evaluator_code=NEW.source_evaluator_code
          AND source.version_number=NEW.source_version AND source.content_digest=NEW.source_content_digest
          AND source.prompt_digest=NEW.source_prompt_digest AND target.evaluator_code=NEW.evaluator_code
          AND target.version_number=1 AND target.base_version_id IS NULL
          AND target.content_json=source.content_json AND target.model_configuration_json=source.model_configuration_json
          AND target.runtime_configuration_json=source.runtime_configuration_json
          AND definition.lifecycle_state='DRAFT' AND definition.production_version_id IS NULL
          AND definition.current_version_id=target.id
    ) THEN RAISE EXCEPTION 'Invalid exact evaluator clone provenance' USING ERRCODE='23514'; END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_push_evaluator_clone_source_insert BEFORE INSERT ON push_evaluator_clone_sources
    FOR EACH ROW EXECUTE FUNCTION guard_push_evaluator_clone_source();
CREATE TRIGGER trg_push_evaluator_clone_sources_append_only BEFORE UPDATE OR DELETE ON push_evaluator_clone_sources
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();
REVOKE ALL ON TABLE push_evaluator_clone_sources FROM PUBLIC;
DO $$ BEGIN
    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
        GRANT SELECT,INSERT ON push_evaluator_clone_sources TO qa_runtime;
    END IF;
END $$;
