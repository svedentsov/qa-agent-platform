-- Final v2 candidate contract: only push_title/push_text are required.
-- id and the insight pair are nullable enrichment and remain visible to
-- authorized project users without field-level masking.

ALTER TABLE push_evaluation_rows
    ADD COLUMN IF NOT EXISTS user_id VARCHAR(128);

ALTER TABLE push_evaluation_rows
    ALTER COLUMN user_id_hmac DROP NOT NULL;

ALTER TABLE push_evaluation_rows
    DROP CONSTRAINT IF EXISTS chk_push_evaluation_rows_hashes;

ALTER TABLE push_evaluation_rows
    ADD CONSTRAINT chk_push_evaluation_rows_hashes CHECK (
        (user_id_hmac IS NULL OR user_id_hmac ~ '^[0-9a-f]{64}$')
        AND content_hash ~ '^[0-9a-f]{64}$'
    ),
    ADD CONSTRAINT chk_push_evaluation_rows_optional_user_id CHECK (
        user_id IS NULL OR (
            user_id <> ''
            AND octet_length(user_id) <= 128
            AND user_id = btrim(user_id)
        )
    );

DROP INDEX IF EXISTS ix_push_evaluation_rows_subject_group;

CREATE INDEX ix_push_evaluation_rows_subject_group
    ON push_evaluation_rows (
        project_id,
        run_id,
        user_id_hmac,
        row_number
    )
    WHERE user_id_hmac IS NOT NULL;

ALTER TABLE push_quality_dataset_items
    ADD COLUMN IF NOT EXISTS user_id VARCHAR(128);

ALTER TABLE push_quality_dataset_items
    ADD CONSTRAINT ck_push_quality_dataset_item_user_id CHECK (
        user_id IS NULL OR (
            user_id <> ''
            AND octet_length(user_id) <= 128
            AND user_id = btrim(user_id)
        )
    );

COMMENT ON COLUMN push_evaluation_rows.user_id IS
    'Exact optional id from the uploaded file; visible in authorized UI/API.';
COMMENT ON COLUMN push_evaluation_rows.user_id_hmac IS
    'Nullable internal project-scoped grouping key for rows with id.';
COMMENT ON COLUMN push_quality_dataset_items.user_id IS
    'Exact optional dataset subject id; visible in authorized UI/API.';
COMMENT ON COLUMN push_quality_dataset_items.subject_group_key IS
    'Optional synthetic dataset grouping key for reproducible scenarios.';
