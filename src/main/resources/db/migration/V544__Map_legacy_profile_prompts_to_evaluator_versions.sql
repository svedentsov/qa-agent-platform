-- Append-only bridge for the lazy, artifact-safe migration from a legacy
-- profile-owned Tone of Voice prompt to exact evaluator-owned versions.
--
-- Existing profile snapshots and encrypted legacy artifacts are not changed.
-- A migration worker decrypts the legacy artifact through its original AAD,
-- re-encrypts one evaluator-scoped copy when required, and records the exact
-- mapping here. Multiple legacy versions may map to one evaluator version only
-- when their full decision fingerprint is identical.

CREATE TABLE push_evaluator_prompt_legacy_mappings
(
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    legacy_prompt_version_id UUID NOT NULL,
    evaluator_version_id UUID NOT NULL,
    legacy_prompt_digest CHAR(64) NOT NULL,
    decision_fingerprint CHAR(64) NOT NULL,
    imported_by VARCHAR(255) NOT NULL,
    imported_at TIMESTAMPTZ NOT NULL,

    PRIMARY KEY (
        project_id, evaluator_code, legacy_prompt_version_id
    ),
    CONSTRAINT fk_push_evaluator_legacy_mapping_project
        FOREIGN KEY (project_id)
        REFERENCES test_case_projects(id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_legacy_mapping_legacy
        FOREIGN KEY (
            legacy_prompt_version_id, project_id
        )
        REFERENCES push_semantic_task_profile_versions(
            id, project_id
        )
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_legacy_mapping_evaluator
        FOREIGN KEY (
            evaluator_version_id, project_id, evaluator_code
        )
        REFERENCES push_evaluator_prompt_versions(
            id, project_id, evaluator_code
        )
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_evaluator_legacy_mapping_code
        CHECK (evaluator_code ~ '^TOV_[A-Z0-9_]{1,116}$'),
    CONSTRAINT chk_push_evaluator_legacy_mapping_hashes
        CHECK (
            legacy_prompt_digest ~ '^[0-9a-f]{64}$'
            AND decision_fingerprint ~ '^[0-9a-f]{64}$'
        ),
    CONSTRAINT chk_push_evaluator_legacy_mapping_actor
        CHECK (btrim(imported_by) <> '')
);

CREATE INDEX idx_push_evaluator_prompt_legacy_dedup
    ON push_evaluator_prompt_legacy_mappings(
        project_id, evaluator_code, decision_fingerprint,
        imported_at, legacy_prompt_version_id
    );

CREATE INDEX idx_push_evaluator_prompt_legacy_reverse
    ON push_evaluator_prompt_legacy_mappings(
        project_id, evaluator_version_id
    );

CREATE TRIGGER trg_push_evaluator_prompt_legacy_append_only
    BEFORE UPDATE OR DELETE ON push_evaluator_prompt_legacy_mappings
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

REVOKE ALL ON TABLE push_evaluator_prompt_legacy_mappings FROM PUBLIC;

DO $push_evaluator_prompt_legacy_runtime_acl$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        RETURN;
    END IF;

    REVOKE ALL PRIVILEGES ON TABLE
        push_evaluator_prompt_legacy_mappings
    FROM qa_runtime;

    GRANT SELECT, INSERT ON TABLE
        push_evaluator_prompt_legacy_mappings
    TO qa_runtime;
END
$push_evaluator_prompt_legacy_runtime_acl$;

COMMENT ON TABLE push_evaluator_prompt_legacy_mappings IS
    'Append-only exact bridge; legacy snapshots remain immutable rollback authority.';
