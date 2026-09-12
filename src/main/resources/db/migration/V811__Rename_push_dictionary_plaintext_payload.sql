-- Dictionary entries are stored in the versioned PQDA v2 plaintext envelope.
-- Keep the binary column type and metadata so existing PQDA v1 rows can be
-- migrated and verified without changing dictionary identity or history.

ALTER TABLE push_project_dictionary_drafts
    RENAME COLUMN entries_ciphertext TO entries_payload;

ALTER TABLE push_project_dictionary_versions
    RENAME COLUMN entries_ciphertext TO entries_payload;

ALTER TABLE push_project_dictionary_drafts
    DROP CONSTRAINT IF EXISTS chk_push_tov_ref_draft_payload,
    DROP CONSTRAINT IF EXISTS chk_push_project_dictionary_draft_payload,
    ADD CONSTRAINT chk_push_project_dictionary_draft_payload
        CHECK (
            octet_length(entries_payload) BETWEEN 33 AND 4194381
            AND entries_plaintext_sha256 ~ '^[0-9a-f]{64}$'
            AND entries_plaintext_bytes BETWEEN 2 AND 4194304
        );

ALTER TABLE push_project_dictionary_versions
    DROP CONSTRAINT IF EXISTS chk_push_tov_ref_version_payload,
    DROP CONSTRAINT IF EXISTS chk_push_project_dictionary_version_payload,
    ADD CONSTRAINT chk_push_project_dictionary_version_payload
        CHECK (
            octet_length(entries_payload) BETWEEN 33 AND 4194381
            AND entries_plaintext_sha256 ~ '^[0-9a-f]{64}$'
            AND entries_plaintext_bytes BETWEEN 2 AND 4194304
        );

COMMENT ON COLUMN push_project_dictionary_drafts.entries_payload IS
    'Versioned dictionary payload: PQDA v2 plaintext for new rows; legacy PQDA v1 only until migration completes.';

COMMENT ON COLUMN push_project_dictionary_versions.entries_payload IS
    'Versioned immutable dictionary payload: PQDA v2 plaintext for new rows; legacy PQDA v1 only until migration completes.';

COMMENT ON TABLE push_project_dictionary_drafts IS
    'Mutable project dictionary drafts with versioned plaintext payloads.';

COMMENT ON TABLE push_project_dictionary_versions IS
    'Immutable project dictionary versions with versioned plaintext payloads.';
