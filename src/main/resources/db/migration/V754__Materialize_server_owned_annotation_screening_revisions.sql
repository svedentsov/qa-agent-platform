-- Server-owned annotation screening revisions are private execution material.
-- They carry encrypted source-artifact coordinates and placeholder oracle data
-- only long enough to drive exact evaluator screening. They are not Golden or
-- Production evidence and must never be user-created or projected as quality.

ALTER TABLE push_quality_datasets
    DROP CONSTRAINT ck_push_quality_dataset_purpose;
ALTER TABLE push_quality_datasets
    ADD CONSTRAINT ck_push_quality_dataset_purpose CHECK (
        purpose IN (
            'REGRESSION', 'CALIBRATION', 'HELD_OUT',
            'PRODUCTION_MONITORING', 'SCREENING'
        )
    );

ALTER TABLE push_quality_dataset_revisions
    DROP CONSTRAINT ck_push_quality_dataset_revision_values;
ALTER TABLE push_quality_dataset_revisions
    ADD CONSTRAINT ck_push_quality_dataset_revision_values CHECK (
        revision_number > 0
        AND dataset_revision > 0
        AND item_count > 0
        AND purpose IN (
            'REGRESSION', 'CALIBRATION', 'HELD_OUT',
            'PRODUCTION_MONITORING', 'SCREENING'
        )
        AND content_sha256 ~ '^[0-9a-f]{64}$'
    );

ALTER TABLE push_quality_dataset_test_runs
    DROP CONSTRAINT ck_push_quality_dataset_test_run_shape;
ALTER TABLE push_quality_dataset_test_runs
    ADD CONSTRAINT ck_push_quality_dataset_test_run_shape CHECK (
        profile_version > 0
        AND revision > 0
        AND attempt > 0
        AND item_count > 0
        AND completed_item_count BETWEEN 0 AND item_count
        AND failed_item_count BETWEEN 0 AND item_count
        AND purpose IN (
            'REGRESSION', 'CALIBRATION', 'HELD_OUT',
            'PRODUCTION_MONITORING', 'SCREENING'
        )
        AND execution_plan_digest ~ '^[0-9a-f]{64}$'
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND jsonb_typeof(run_plan) = 'object'
        AND (metrics IS NULL OR jsonb_typeof(metrics) = 'object')
    );

ALTER TABLE push_quality_dataset_quality_runs
    DROP CONSTRAINT ck_push_quality_dataset_run_purpose;
ALTER TABLE push_quality_dataset_quality_runs
    ADD CONSTRAINT ck_push_quality_dataset_run_purpose CHECK (
        purpose IN (
            'REGRESSION', 'CALIBRATION', 'HELD_OUT',
            'PRODUCTION_MONITORING', 'SCREENING'
        )
    );

COMMENT ON COLUMN push_quality_datasets.purpose IS
    'REGRESSION/CALIBRATION/HELD_OUT are curated datasets; '
    'PRODUCTION_MONITORING is adjudicated evidence; SCREENING is a private, '
    'server-owned exact-run input and is never quality evidence.';
