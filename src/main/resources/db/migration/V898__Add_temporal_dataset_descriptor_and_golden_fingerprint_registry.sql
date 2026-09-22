-- P1 temporal dataset foundation.  This migration deliberately creates no
-- ready-manifest or import/export-job surface: those have their own P1 steps.

ALTER TABLE push_quality_datasets
    ADD COLUMN dataset_key VARCHAR(160),
    ADD COLUMN current_revision BIGINT,
    ADD COLUMN latest_ready_revision BIGINT,
    ADD COLUMN target_evaluator_code VARCHAR(120),
    ADD COLUMN anchor_evaluator_version_id UUID
        REFERENCES push_evaluator_template_versions(id) ON DELETE RESTRICT,
    ADD COLUMN lock_version BIGINT NOT NULL DEFAULT 0;

ALTER TABLE push_quality_dataset_items
    ADD COLUMN item_key VARCHAR(160),
    ADD COLUMN provenance JSONB NOT NULL DEFAULT '{}'::jsonb;

CREATE TABLE push_quality_dataset_versions
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL
        REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    dataset_id UUID NOT NULL
        REFERENCES push_quality_datasets(id) ON DELETE RESTRICT,
    revision BIGINT NOT NULL,
    valid_from_revision BIGINT NOT NULL,
    valid_to_revision BIGINT,
    name VARCHAR(160) NOT NULL,
    description VARCHAR(2000) NOT NULL DEFAULT '',
    purpose VARCHAR(24) NOT NULL,
    status VARCHAR(24) NOT NULL,
    subject_type VARCHAR(120) NOT NULL,
    adapter_version INTEGER NOT NULL,
    input_schema_id VARCHAR(120) NOT NULL,
    input_schema_version INTEGER NOT NULL,
    input_schema_fingerprint CHAR(64) NOT NULL,
    expected_output_schema_id VARCHAR(120) NOT NULL,
    expected_output_schema_version INTEGER NOT NULL,
    expected_output_schema_fingerprint CHAR(64) NOT NULL,
    oracle_schema_id VARCHAR(120) NOT NULL,
    oracle_schema_version INTEGER NOT NULL,
    oracle_schema_fingerprint CHAR(64) NOT NULL,
    metric_set_id VARCHAR(120) NOT NULL,
    metric_set_version INTEGER NOT NULL,
    metric_set_fingerprint CHAR(64) NOT NULL,
    review_policy JSONB NOT NULL DEFAULT '{}'::jsonb,
    coverage_policy JSONB NOT NULL DEFAULT '{}'::jsonb,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    change_type VARCHAR(48) NOT NULL,
    change_summary VARCHAR(1000) NOT NULL DEFAULT '',
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_push_quality_dataset_version_shape_v898 CHECK (
        revision > 0
        AND valid_from_revision > 0
        AND (valid_to_revision IS NULL
             OR valid_to_revision > valid_from_revision)
        AND adapter_version > 0
        AND input_schema_version > 0
        AND expected_output_schema_version > 0
        AND oracle_schema_version > 0
        AND metric_set_version > 0
        AND input_schema_fingerprint ~ '^[0-9a-f]{64}$'
        AND expected_output_schema_fingerprint ~ '^[0-9a-f]{64}$'
        AND oracle_schema_fingerprint ~ '^[0-9a-f]{64}$'
        AND metric_set_fingerprint ~ '^[0-9a-f]{64}$'
        AND jsonb_typeof(review_policy) = 'object'
        AND jsonb_typeof(coverage_policy) = 'object'
        AND jsonb_typeof(metadata) = 'object'
        AND btrim(name) <> ''
        AND btrim(subject_type) <> ''
        AND btrim(change_type) <> ''
        AND btrim(created_by) <> ''
    )
);

CREATE TABLE push_quality_dataset_item_versions
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL
        REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    dataset_id UUID NOT NULL
        REFERENCES push_quality_datasets(id) ON DELETE RESTRICT,
    item_id UUID NOT NULL
        REFERENCES push_quality_dataset_items(id) ON DELETE RESTRICT,
    revision BIGINT NOT NULL,
    valid_from_revision BIGINT NOT NULL,
    valid_to_revision BIGINT,
    input_payload JSONB NOT NULL,
    oracle_payload JSONB NOT NULL,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    label_status VARCHAR(16) NOT NULL,
    review_state VARCHAR(24) NOT NULL,
    adjudication_state VARCHAR(24) NOT NULL,
    lifecycle VARCHAR(16) NOT NULL,
    source_type VARCHAR(48) NOT NULL,
    source_run_id UUID,
    source_row_id UUID,
    input_sha256 CHAR(64) NOT NULL,
    oracle_sha256 CHAR(64) NOT NULL,
    normalized_search_text TEXT NOT NULL,
    change_type VARCHAR(48) NOT NULL,
    change_summary VARCHAR(1000) NOT NULL DEFAULT '',
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_push_quality_dataset_item_version_shape_v898 CHECK (
        revision > 0
        AND valid_from_revision > 0
        AND (valid_to_revision IS NULL
             OR valid_to_revision > valid_from_revision)
        AND jsonb_typeof(input_payload) = 'object'
        AND jsonb_typeof(oracle_payload) = 'object'
        AND jsonb_typeof(metadata) = 'object'
        AND label_status IN (
            'UNLABELED', 'LABELED', 'REVIEWED', 'ADJUDICATED'
        )
        AND lifecycle IN ('ACTIVE', 'ARCHIVED', 'DELETED')
        AND input_sha256 ~ '^[0-9a-f]{64}$'
        AND oracle_sha256 ~ '^[0-9a-f]{64}$'
        AND btrim(review_state) <> ''
        AND btrim(adjudication_state) <> ''
        AND btrim(source_type) <> ''
        AND btrim(change_type) <> ''
        AND btrim(created_by) <> ''
    )
);

CREATE TABLE push_quality_golden_input_fingerprints
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL
        REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    dataset_id UUID NOT NULL
        REFERENCES push_quality_datasets(id) ON DELETE RESTRICT,
    item_id UUID NOT NULL
        REFERENCES push_quality_dataset_items(id) ON DELETE RESTRICT,
    target_evaluator_code VARCHAR(120) NOT NULL,
    anchor_evaluator_version_id UUID NOT NULL
        REFERENCES push_evaluator_template_versions(id) ON DELETE RESTRICT,
    fingerprint_kind VARCHAR(24) NOT NULL,
    fingerprint CHAR(64) NOT NULL,
    source_type VARCHAR(48) NOT NULL,
    source_run_id UUID,
    source_row_id UUID,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_push_quality_golden_input_fingerprint_shape_v898 CHECK (
        fingerprint_kind IN ('EXACT', 'NORMALIZED', 'SEMANTIC', 'TEMPLATE')
        AND fingerprint ~ '^[0-9a-f]{64}$'
        AND btrim(target_evaluator_code) <> ''
        AND btrim(source_type) <> ''
        AND btrim(created_by) <> ''
    )
);

CREATE FUNCTION guard_push_quality_dataset_held_out_target_v898()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'UPDATE'
       AND NEW.purpose IS DISTINCT FROM OLD.purpose THEN
        RAISE EXCEPTION
            'Dataset purpose is immutable; create a new dataset'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.purpose = 'HELD_OUT' THEN
        IF NEW.target_evaluator_code IS NULL
           OR NEW.anchor_evaluator_version_id IS NULL THEN
            RAISE EXCEPTION
                'HELD_OUT dataset requires one exact target evaluator and anchor'
                USING ERRCODE = '23514';
        END IF;
        IF TG_OP = 'UPDATE'
           AND (
               NEW.target_evaluator_code
                   IS DISTINCT FROM OLD.target_evaluator_code
               OR NEW.anchor_evaluator_version_id
                   IS DISTINCT FROM OLD.anchor_evaluator_version_id
           ) THEN
            RAISE EXCEPTION
                'Golden dataset target is immutable; create a new dataset'
                USING ERRCODE = '23514';
        END IF;
    ELSIF NEW.target_evaluator_code IS NOT NULL
       OR NEW.anchor_evaluator_version_id IS NOT NULL THEN
        RAISE EXCEPTION
            'Only HELD_OUT datasets may define a Golden target'
            USING ERRCODE = '23514';
    END IF;

    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_dataset_held_out_target_insert_v898
    BEFORE INSERT ON push_quality_datasets
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_dataset_held_out_target_v898();

CREATE TRIGGER trg_push_quality_dataset_held_out_target_update_v898
    BEFORE UPDATE OF purpose, target_evaluator_code, anchor_evaluator_version_id
    ON push_quality_datasets
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_dataset_held_out_target_v898();

CREATE TRIGGER trg_push_quality_golden_input_fingerprints_append_only_v898
    BEFORE UPDATE OR DELETE ON push_quality_golden_input_fingerprints
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

COMMENT ON TABLE push_quality_dataset_versions IS
    'Immutable descriptor-version facts; P1-04 adds the temporal interval and open-row constraints.';
COMMENT ON TABLE push_quality_dataset_item_versions IS
    'Immutable item-version facts; P1-04 adds the temporal interval and open-row constraints.';
COMMENT ON TABLE push_quality_golden_input_fingerprints IS
    'Append-only privacy-safe Golden fingerprint registry; it contains no input or oracle payload.';
