CREATE TABLE push_quality_datasets (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    name VARCHAR(160) NOT NULL,
    description VARCHAR(2000) NOT NULL DEFAULT '',
    purpose VARCHAR(24) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    revision BIGINT NOT NULL DEFAULT 1,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_push_quality_dataset_purpose
        CHECK (purpose IN ('REGRESSION', 'CALIBRATION', 'HELD_OUT')),
    CONSTRAINT ck_push_quality_dataset_status
        CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT ck_push_quality_dataset_revision CHECK (revision > 0)
);

CREATE UNIQUE INDEX uq_push_quality_dataset_active_name
    ON push_quality_datasets (project_id, lower(name))
    WHERE status = 'ACTIVE';

CREATE INDEX ix_push_quality_datasets_project_updated
    ON push_quality_datasets (project_id, updated_at DESC, id);

CREATE TABLE push_quality_dataset_items (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    dataset_id UUID NOT NULL REFERENCES push_quality_datasets(id) ON DELETE CASCADE,
    item_name VARCHAR(160) NOT NULL,
    push_title VARCHAR(200) NOT NULL,
    push_body VARCHAR(1000) NOT NULL,
    locale VARCHAR(32) NOT NULL,
    platform VARCHAR(32) NOT NULL,
    campaign_type VARCHAR(64) NOT NULL,
    overall_verdict VARCHAR(16) NOT NULL,
    evaluator_expectations JSONB NOT NULL DEFAULT '{}'::jsonb,
    label_status VARCHAR(16) NOT NULL DEFAULT 'LABELED',
    lifecycle VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    revision BIGINT NOT NULL DEFAULT 1,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_push_quality_item_verdict
        CHECK (overall_verdict IN ('PASS', 'WARN', 'REVIEW', 'BLOCK')),
    CONSTRAINT ck_push_quality_item_label_status
        CHECK (label_status IN ('UNLABELED', 'LABELED', 'REVIEWED', 'ADJUDICATED')),
    CONSTRAINT ck_push_quality_item_lifecycle
        CHECK (lifecycle IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT ck_push_quality_item_revision CHECK (revision > 0)
);

CREATE INDEX ix_push_quality_dataset_items_dataset
    ON push_quality_dataset_items (project_id, dataset_id, lifecycle, updated_at DESC, id);

CREATE TABLE push_quality_dataset_quality_runs (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    dataset_id UUID NOT NULL REFERENCES push_quality_datasets(id) ON DELETE RESTRICT,
    dataset_revision BIGINT NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    evaluator_version VARCHAR(120) NOT NULL,
    purpose VARCHAR(24) NOT NULL,
    status VARCHAR(24) NOT NULL,
    predictions_sha256 CHAR(64) NOT NULL,
    metrics JSONB,
    failure_code VARCHAR(120),
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    completed_at TIMESTAMPTZ,
    CONSTRAINT ck_push_quality_dataset_run_purpose
        CHECK (purpose IN ('REGRESSION', 'CALIBRATION', 'HELD_OUT')),
    CONSTRAINT ck_push_quality_dataset_run_status
        CHECK (status IN ('PREDICTIONS_FROZEN', 'COMPLETED', 'FAILED')),
    CONSTRAINT ck_push_quality_dataset_run_terminal_state
        CHECK (
            (status = 'COMPLETED' AND metrics IS NOT NULL AND failure_code IS NULL)
            OR (status = 'FAILED' AND metrics IS NULL AND failure_code IS NOT NULL)
            OR (status = 'PREDICTIONS_FROZEN' AND metrics IS NULL AND failure_code IS NULL)
        )
);

CREATE TABLE push_quality_dataset_predictions (
    run_id UUID NOT NULL REFERENCES push_quality_dataset_quality_runs(id) ON DELETE CASCADE,
    item_id UUID NOT NULL REFERENCES push_quality_dataset_items(id) ON DELETE RESTRICT,
    predicted_decision VARCHAR(16) NOT NULL,
    score DOUBLE PRECISION,
    finding_codes JSONB NOT NULL DEFAULT '[]'::jsonb,
    PRIMARY KEY (run_id, item_id),
    CONSTRAINT ck_push_quality_prediction_decision
        CHECK (predicted_decision IN ('PASS', 'WARN', 'REVIEW', 'BLOCK', 'ABSTAIN')),
    CONSTRAINT ck_push_quality_prediction_score
        CHECK (score IS NULL OR (score >= 0.0 AND score <= 1.0))
);

CREATE INDEX ix_push_quality_dataset_runs_dataset
    ON push_quality_dataset_quality_runs (project_id, dataset_id, created_at DESC, id);

COMMENT ON TABLE push_quality_dataset_quality_runs IS
    'Predictions are persisted before oracle comparison. HELD_OUT oracle data is never part of the public response.';

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT, UPDATE ON TABLE
            push_quality_datasets,
            push_quality_dataset_items,
            push_quality_dataset_quality_runs,
            push_quality_dataset_predictions
        TO qa_runtime;
    END IF;
END
$$;
