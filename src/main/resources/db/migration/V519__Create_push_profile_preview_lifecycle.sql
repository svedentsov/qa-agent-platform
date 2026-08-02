-- Bounded lifecycle for synthetic and one-message private profile previews.
-- Raw title/description never enter PostgreSQL: private input is stored only
-- as an AES-GCM artifact and normally deleted before the response is returned.

CREATE TABLE push_profile_preview_requests
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    draft_id UUID NOT NULL,
    draft_revision BIGINT NOT NULL,
    profile_family_id UUID NOT NULL,
    preview_mode VARCHAR(24) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'PROCESSING',
    catalog_version VARCHAR(80) NOT NULL,
    synthetic_example_id VARCHAR(80),

    artifact_id UUID,
    artifact_locator VARCHAR(255),
    input_sha256 VARCHAR(64),
    input_bytes INTEGER,
    expires_at TIMESTAMPTZ,
    input_deleted_at TIMESTAMPTZ,

    result_json JSONB,
    failure_code VARCHAR(96),
    idempotency_key_hash VARCHAR(64) NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL,
    requested_by VARCHAR(255) NOT NULL,
    requested_at TIMESTAMPTZ NOT NULL,
    completed_at TIMESTAMPTZ,

    CONSTRAINT fk_push_profile_preview_draft
        FOREIGN KEY (draft_id, project_id)
        REFERENCES push_evaluation_profile_drafts(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_profile_preview_family
        FOREIGN KEY (profile_family_id, project_id)
        REFERENCES push_evaluation_profile_families(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_push_profile_preview_id_project
        UNIQUE (id, project_id),
    CONSTRAINT uq_push_profile_preview_idempotency
        UNIQUE (project_id, idempotency_key_hash),
    CONSTRAINT chk_push_profile_preview_mode
        CHECK (preview_mode IN ('SYNTHETIC', 'PRIVATE')),
    CONSTRAINT chk_push_profile_preview_status
        CHECK (status IN ('PROCESSING', 'COMPLETED', 'FAILED', 'EXPIRED')),
    CONSTRAINT chk_push_profile_preview_hashes
        CHECK (
            idempotency_key_hash ~ '^[0-9a-f]{64}$'
            AND request_fingerprint ~ '^[0-9a-f]{64}$'
            AND (
                input_sha256 IS NULL
                OR input_sha256 ~ '^[0-9a-f]{64}$'
            )
        ),
    CONSTRAINT chk_push_profile_preview_result
        CHECK (
            result_json IS NULL
            OR jsonb_typeof(result_json) = 'object'
        ),
    CONSTRAINT chk_push_profile_preview_source_boundary
        CHECK (
            (
                preview_mode = 'SYNTHETIC'
                AND synthetic_example_id IS NOT NULL
                AND artifact_id IS NULL
                AND artifact_locator IS NULL
                AND input_sha256 IS NULL
                AND input_bytes IS NULL
                AND expires_at IS NULL
                AND input_deleted_at IS NULL
            )
            OR
            (
                preview_mode = 'PRIVATE'
                AND synthetic_example_id IS NULL
                AND artifact_id IS NOT NULL
                AND artifact_locator IS NOT NULL
                AND input_sha256 IS NOT NULL
                AND input_bytes BETWEEN 1 AND 4096
                AND expires_at > requested_at
                AND expires_at <= requested_at + INTERVAL '24 hours'
            )
        ),
    CONSTRAINT chk_push_profile_preview_lifecycle
        CHECK (
            draft_revision > 0
            AND (
                status = 'PROCESSING'
                AND result_json IS NULL
                AND failure_code IS NULL
                AND completed_at IS NULL
                OR status = 'COMPLETED'
                AND result_json IS NOT NULL
                AND failure_code IS NULL
                AND completed_at IS NOT NULL
                AND (
                    preview_mode = 'SYNTHETIC'
                    OR input_deleted_at IS NOT NULL
                )
                OR status IN ('FAILED', 'EXPIRED')
                AND result_json IS NULL
                AND failure_code IS NOT NULL
                AND completed_at IS NOT NULL
            )
        )
);

CREATE INDEX idx_push_profile_preview_rate_limit
    ON push_profile_preview_requests(
        project_id, requested_by, preview_mode, requested_at DESC
    );
CREATE INDEX idx_push_profile_preview_cleanup
    ON push_profile_preview_requests(expires_at, id)
    WHERE preview_mode = 'PRIVATE' AND input_deleted_at IS NULL;

REVOKE ALL ON TABLE push_profile_preview_requests FROM PUBLIC;

DO $push_profile_preview_runtime_acl$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        RETURN;
    END IF;

    GRANT SELECT, INSERT, UPDATE ON TABLE push_profile_preview_requests
    TO qa_runtime;
END
$push_profile_preview_runtime_acl$;
