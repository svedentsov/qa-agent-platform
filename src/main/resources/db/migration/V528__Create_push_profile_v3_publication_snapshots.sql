-- Immutable, raw-prompt-free publication authority for profile schema v3.
-- Existing v1/v2 profile rows and lifecycle tables are not rewritten.

CREATE TABLE push_profile_v3_publication_snapshots
(
    project_id UUID NOT NULL,
    profile_id UUID NOT NULL,
    profile_family_id UUID NOT NULL,
    snapshot_version VARCHAR(80) NOT NULL,
    form_schema_version VARCHAR(80) NOT NULL,
    profile_schema_version VARCHAR(80) NOT NULL,
    form_fingerprint VARCHAR(64) NOT NULL,
    snapshot_fingerprint VARCHAR(64) NOT NULL,
    policy_version VARCHAR(160) NOT NULL,
    policy_digest VARCHAR(64) NOT NULL,
    rule_catalog_digest VARCHAR(64) NOT NULL,
    score_definition_version VARCHAR(160) NOT NULL,
    score_definition_digest VARCHAR(64) NOT NULL,
    publication_snapshot_json JSONB NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    PRIMARY KEY (project_id, profile_id),
    CONSTRAINT fk_push_profile_v3_snapshot_profile
        FOREIGN KEY (profile_id, project_id)
        REFERENCES push_evaluation_profile_version_bindings(
            profile_id, project_id
        )
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_profile_v3_snapshot_family
        FOREIGN KEY (profile_family_id, project_id)
        REFERENCES push_evaluation_profile_families(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_profile_v3_snapshot_versions
        CHECK (
            snapshot_version = 'push-profile-v3-publication-snapshot-v1'
            AND form_schema_version = 'push-profile-builder-form-v3'
            AND profile_schema_version = 'push-evaluation-profile-v3'
            AND btrim(policy_version) <> ''
            AND btrim(score_definition_version) <> ''
        ),
    CONSTRAINT chk_push_profile_v3_snapshot_hashes
        CHECK (
            form_fingerprint ~ '^[0-9a-f]{64}$'
            AND snapshot_fingerprint ~ '^[0-9a-f]{64}$'
            AND policy_digest ~ '^[0-9a-f]{64}$'
            AND rule_catalog_digest ~ '^[0-9a-f]{64}$'
            AND score_definition_digest ~ '^[0-9a-f]{64}$'
        ),
    CONSTRAINT chk_push_profile_v3_snapshot_payload
        CHECK (
            jsonb_typeof(publication_snapshot_json) = 'object'
            AND publication_snapshot_json ->> 'snapshotVersion'
                = snapshot_version
            AND publication_snapshot_json ->> 'formSchemaVersion'
                = form_schema_version
            AND publication_snapshot_json ->> 'profileSchemaVersion'
                = profile_schema_version
            AND publication_snapshot_json ->> 'formFingerprint'
                = form_fingerprint
            AND publication_snapshot_json ->> 'snapshotFingerprint'
                = snapshot_fingerprint
        )
);

CREATE INDEX idx_push_profile_v3_snapshots_family
    ON push_profile_v3_publication_snapshots(
        project_id, profile_family_id, created_at DESC, profile_id
    );

CREATE TRIGGER trg_push_profile_v3_snapshots_append_only
    BEFORE UPDATE OR DELETE ON push_profile_v3_publication_snapshots
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

REVOKE ALL ON TABLE push_profile_v3_publication_snapshots FROM PUBLIC;

DO $push_profile_v3_publication_runtime_acl$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        RETURN;
    END IF;

    GRANT SELECT, INSERT ON TABLE
        push_profile_v3_publication_snapshots
    TO qa_runtime;
END
$push_profile_v3_publication_runtime_acl$;

COMMENT ON TABLE push_profile_v3_publication_snapshots IS
    'Immutable typed profile-v3 authority; contains prompt metadata only, never raw prompt text.';
