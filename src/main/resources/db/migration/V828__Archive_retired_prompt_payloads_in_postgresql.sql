-- One-way recovery of authenticated legacy prompt files belonging to a recorded
-- retired project-catalog object. Never recreates an evaluator or deleted project.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE TABLE push_quality_retired_prompt_artifacts (
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE CASCADE,
    artifact_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    cutover_object_id UUID NOT NULL UNIQUE REFERENCES push_global_evaluator_cutover_objects(id),
    payload BYTEA NOT NULL,
    plaintext_sha256 CHAR(64) NOT NULL,
    plaintext_bytes INTEGER NOT NULL,
    source_file_sha256 CHAR(64) NOT NULL,
    source_file_bytes INTEGER NOT NULL,
    committed_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    verified_at TIMESTAMPTZ,
    source_deleted_at TIMESTAMPTZ,
    PRIMARY KEY(project_id,artifact_id),
    CHECK (evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$'),
    CHECK (plaintext_bytes BETWEEN 1 AND 1048543),
    CHECK (plaintext_bytes=octet_length(payload)),
    CHECK (plaintext_sha256 ~ '^[0-9a-f]{64}$'
        AND plaintext_sha256=encode(digest(payload,'sha256'),'hex')),
    CHECK (source_file_sha256 ~ '^[0-9a-f]{64}$' AND source_file_bytes=plaintext_bytes+33),
    CHECK (verified_at IS NULL OR verified_at>=committed_at),
    CHECK (source_deleted_at IS NULL OR (verified_at IS NOT NULL AND source_deleted_at>=verified_at))
);

CREATE FUNCTION guard_push_quality_retired_prompt_v828() RETURNS TRIGGER
LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='INSERT' THEN
        IF NOT EXISTS (SELECT 1 FROM push_global_evaluator_cutover_objects o
            WHERE o.id=NEW.cutover_object_id AND o.object_kind='PROJECT_PROMPT_ARTIFACT'
              AND o.project_id=NEW.project_id AND o.object_id=NEW.artifact_id
              AND o.evaluator_code=NEW.evaluator_code
              AND o.artifact_locator=('pushquality://projects/'||NEW.project_id::text
                  ||'/evaluator-prompts/'||NEW.evaluator_code||'/'||NEW.artifact_id::text)) THEN
            RAISE EXCEPTION 'RETIRED_PROMPT_SCOPE_NOT_PROVEN' USING ERRCODE='23514';
        END IF;
        IF NEW.verified_at IS NOT NULL OR NEW.source_deleted_at IS NOT NULL THEN
            RAISE EXCEPTION 'RETIRED_PROMPT_RECEIPT_NOT_VERIFIED' USING ERRCODE='23514';
        END IF;
    ELSE
        IF (to_jsonb(NEW)-'verified_at'-'source_deleted_at')
                IS DISTINCT FROM (to_jsonb(OLD)-'verified_at'-'source_deleted_at')
            OR (OLD.verified_at IS NOT NULL AND NEW.verified_at IS DISTINCT FROM OLD.verified_at)
            OR (OLD.source_deleted_at IS NOT NULL AND NEW.source_deleted_at IS DISTINCT FROM OLD.source_deleted_at) THEN
            RAISE EXCEPTION 'RETIRED_PROMPT_ARCHIVE_IMMUTABLE' USING ERRCODE='23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_retired_prompt_archive_v828 BEFORE INSERT OR UPDATE
ON push_quality_retired_prompt_artifacts FOR EACH ROW
EXECUTE FUNCTION guard_push_quality_retired_prompt_v828();

REVOKE ALL ON TABLE push_quality_retired_prompt_artifacts FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_push_quality_retired_prompt_v828() FROM PUBLIC;
DO $$
DECLARE principal TEXT;
BEGIN
    FOREACH principal IN ARRAY ARRAY['qa_runtime','qa_audit_query','qa_audit_retention',
        'qa_audit_retention_operator'] LOOP
        IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname=principal) THEN
            EXECUTE format('REVOKE ALL ON TABLE push_quality_retired_prompt_artifacts FROM %I',principal);
            EXECUTE format('REVOKE ALL ON FUNCTION guard_push_quality_retired_prompt_v828() FROM %I',principal);
        END IF;
    END LOOP;
END;
$$;
COMMENT ON TABLE push_quality_retired_prompt_artifacts IS
    'Maintenance-only plaintext history of recorded retired prompt artifacts; not an active catalog or runtime fallback.';
