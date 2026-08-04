-- Project-owned Tone of Voice dictionaries are edited as drafts and published
-- as immutable, project-scoped versions. Central policy references remain
-- read-only and are deliberately not stored in these tables.

CREATE TABLE push_tov_project_reference_versions
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL
        REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    reference_type VARCHAR(48) NOT NULL,
    version INTEGER NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PUBLISHED',
    entries_ciphertext BYTEA NOT NULL,
    entries_plaintext_sha256 VARCHAR(64) NOT NULL,
    entries_plaintext_bytes INTEGER NOT NULL,
    content_digest VARCHAR(64) NOT NULL,
    published_by VARCHAR(255) NOT NULL,
    published_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_tov_ref_version_id_project
        UNIQUE (id, project_id),
    CONSTRAINT uq_push_tov_ref_version_identity
        UNIQUE (id, project_id, reference_type),
    CONSTRAINT uq_push_tov_ref_version_number
        UNIQUE (project_id, reference_type, version),
    CONSTRAINT chk_push_tov_ref_version_type
        CHECK (reference_type IN (
            'EDITORIAL_LEXICON', 'PAIN_WORD_LIST', 'BRAND_DICTIONARY',
            'WORD_REPLACEMENTS', 'EXCEPTIONS', 'EMOJI_ALLOWLIST'
        )),
    CONSTRAINT chk_push_tov_ref_version_number
        CHECK (version > 0),
    CONSTRAINT chk_push_tov_ref_version_status
        CHECK (status IN ('PUBLISHED', 'RETIRED')),
    CONSTRAINT chk_push_tov_ref_version_payload
        CHECK (
            octet_length(entries_ciphertext) >= 33
            AND octet_length(entries_ciphertext) <= 4194337
            AND entries_plaintext_sha256 ~ '^[0-9a-f]{64}$'
            AND entries_plaintext_bytes BETWEEN 2 AND 4194304
        ),
    CONSTRAINT chk_push_tov_ref_version_digest
        CHECK (content_digest ~ '^[0-9a-f]{64}$')
);

CREATE TABLE push_tov_project_reference_drafts
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL
        REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    reference_type VARCHAR(48) NOT NULL,
    base_version_id UUID,
    status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    revision BIGINT NOT NULL DEFAULT 1,
    entries_ciphertext BYTEA NOT NULL,
    entries_plaintext_sha256 VARCHAR(64) NOT NULL,
    entries_plaintext_bytes INTEGER NOT NULL,
    content_digest VARCHAR(64) NOT NULL,
    idempotency_key_hash VARCHAR(64) NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_tov_ref_draft_id_project
        UNIQUE (id, project_id),
    CONSTRAINT uq_push_tov_ref_draft_idempotency
        UNIQUE (project_id, idempotency_key_hash),
    CONSTRAINT fk_push_tov_ref_draft_base
        FOREIGN KEY (base_version_id, project_id, reference_type)
        REFERENCES push_tov_project_reference_versions(
            id, project_id, reference_type
        )
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_tov_ref_draft_type
        CHECK (reference_type IN (
            'EDITORIAL_LEXICON', 'PAIN_WORD_LIST', 'BRAND_DICTIONARY',
            'WORD_REPLACEMENTS', 'EXCEPTIONS', 'EMOJI_ALLOWLIST'
        )),
    CONSTRAINT chk_push_tov_ref_draft_status
        CHECK (status IN ('DRAFT', 'PUBLISHED', 'ABANDONED')),
    CONSTRAINT chk_push_tov_ref_draft_revision
        CHECK (revision > 0),
    CONSTRAINT chk_push_tov_ref_draft_payload
        CHECK (
            octet_length(entries_ciphertext) >= 33
            AND octet_length(entries_ciphertext) <= 4194337
            AND entries_plaintext_sha256 ~ '^[0-9a-f]{64}$'
            AND entries_plaintext_bytes BETWEEN 2 AND 4194304
        ),
    CONSTRAINT chk_push_tov_ref_draft_hashes
        CHECK (
            content_digest ~ '^[0-9a-f]{64}$'
            AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
            AND request_fingerprint ~ '^[0-9a-f]{64}$'
        ),
    CONSTRAINT chk_push_tov_ref_draft_timestamps
        CHECK (updated_at >= created_at)
);

CREATE UNIQUE INDEX uq_push_tov_ref_one_active_draft
    ON push_tov_project_reference_drafts(project_id, reference_type)
    WHERE status = 'DRAFT';

CREATE TABLE push_tov_project_reference_commands
(
    project_id UUID NOT NULL
        REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    operation VARCHAR(24) NOT NULL,
    idempotency_key_hash VARCHAR(64) NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL,
    draft_id UUID NOT NULL,
    result_version_id UUID NOT NULL,
    actor_id VARCHAR(255) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,

    PRIMARY KEY (project_id, operation, idempotency_key_hash),
    CONSTRAINT fk_push_tov_ref_command_draft
        FOREIGN KEY (draft_id, project_id)
        REFERENCES push_tov_project_reference_drafts(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_tov_ref_command_version
        FOREIGN KEY (result_version_id, project_id)
        REFERENCES push_tov_project_reference_versions(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_tov_ref_command_operation
        CHECK (operation = 'PUBLISH'),
    CONSTRAINT chk_push_tov_ref_command_hashes
        CHECK (
            idempotency_key_hash ~ '^[0-9a-f]{64}$'
            AND request_fingerprint ~ '^[0-9a-f]{64}$'
        )
);

CREATE TABLE push_tov_project_reference_events
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL
        REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    reference_type VARCHAR(48) NOT NULL,
    draft_id UUID,
    version_id UUID,
    event_type VARCHAR(24) NOT NULL,
    actor_id VARCHAR(255) NOT NULL,
    old_content_digest VARCHAR(64),
    new_content_digest VARCHAR(64) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT fk_push_tov_ref_event_draft
        FOREIGN KEY (draft_id, project_id)
        REFERENCES push_tov_project_reference_drafts(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_tov_ref_event_version
        FOREIGN KEY (version_id, project_id)
        REFERENCES push_tov_project_reference_versions(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_tov_ref_event_type
        CHECK (event_type IN (
            'DRAFT_CREATED', 'DRAFT_UPDATED', 'VERSION_PUBLISHED'
        )),
    CONSTRAINT chk_push_tov_ref_event_hashes
        CHECK (
            (old_content_digest IS NULL
                OR old_content_digest ~ '^[0-9a-f]{64}$')
            AND new_content_digest ~ '^[0-9a-f]{64}$'
        )
);

CREATE INDEX idx_push_tov_ref_versions_catalog
    ON push_tov_project_reference_versions(
        project_id, reference_type, version DESC
    );
CREATE INDEX idx_push_tov_ref_events_timeline
    ON push_tov_project_reference_events(
        project_id, reference_type, occurred_at DESC, id
    );

CREATE OR REPLACE FUNCTION guard_push_tov_reference_version_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'Published Tone of Voice reference versions are immutable';
END;
$$;

CREATE TRIGGER trg_guard_push_tov_reference_version_update
BEFORE UPDATE OR DELETE ON push_tov_project_reference_versions
FOR EACH ROW EXECUTE FUNCTION guard_push_tov_reference_version_mutation();

DO $push_tov_reference_runtime_acl$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        RETURN;
    END IF;

    REVOKE ALL ON TABLE
        push_tov_project_reference_versions,
        push_tov_project_reference_drafts,
        push_tov_project_reference_commands,
        push_tov_project_reference_events
    FROM qa_runtime;

    GRANT SELECT, INSERT ON TABLE
        push_tov_project_reference_versions,
        push_tov_project_reference_commands,
        push_tov_project_reference_events
    TO qa_runtime;
    GRANT SELECT, INSERT, UPDATE ON TABLE
        push_tov_project_reference_drafts
    TO qa_runtime;
END
$push_tov_reference_runtime_acl$;
