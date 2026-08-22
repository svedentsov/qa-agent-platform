-- Push candidate input v2: insight-aware operational rows and calibration data.
-- Existing operational runs are intentionally reset by the separate operator
-- command; nullable columns keep the schema migration safe before that window.

ALTER TABLE push_evaluation_runs
    DROP CONSTRAINT IF EXISTS chk_push_evaluation_runs_preflight;

ALTER TABLE push_evaluation_runs
    ADD CONSTRAINT chk_push_evaluation_runs_preflight CHECK (
        preflight_status IN ('READY', 'NEEDS_MAPPING', 'INVALID_SCHEMA')
    );

ALTER TABLE push_content_revisions
    ADD COLUMN insight_hash CHAR(64),
    ADD CONSTRAINT chk_push_content_revisions_insight_hash
        CHECK (insight_hash IS NULL OR insight_hash ~ '^[0-9a-f]{64}$');

ALTER TABLE push_evaluation_rows
    ADD COLUMN insight_hash CHAR(64),
    ADD CONSTRAINT chk_push_evaluation_rows_insight_hash
        CHECK (insight_hash IS NULL OR insight_hash ~ '^[0-9a-f]{64}$');

CREATE INDEX ix_push_evaluation_rows_subject_group
    ON push_evaluation_rows (
        project_id,
        run_id,
        user_id_hmac,
        row_number
    );

ALTER TABLE push_quality_dataset_items
    ADD COLUMN insight_title VARCHAR(160),
    ADD COLUMN insight_description VARCHAR(2000),
    ADD COLUMN subject_group_key VARCHAR(128),
    ADD CONSTRAINT ck_push_quality_dataset_item_insight_pair CHECK (
        (insight_title IS NULL AND insight_description IS NULL)
        OR (
            insight_title IS NOT NULL
            AND insight_description IS NOT NULL
            AND btrim(insight_title) <> ''
            AND btrim(insight_description) <> ''
        )
    ),
    ADD CONSTRAINT ck_push_quality_dataset_item_subject_group CHECK (
        subject_group_key IS NULL OR btrim(subject_group_key) <> ''
    );

COMMENT ON COLUMN push_quality_dataset_items.subject_group_key IS
    'Synthetic dataset-only grouping key; production user identifiers are forbidden.';
COMMENT ON COLUMN push_quality_dataset_items.insight_title IS
    'Nullable personalization insight title. NULL preserves text-only datasets.';
COMMENT ON COLUMN push_quality_dataset_items.insight_description IS
    'Nullable personalization insight detail. NULL preserves text-only datasets.';
