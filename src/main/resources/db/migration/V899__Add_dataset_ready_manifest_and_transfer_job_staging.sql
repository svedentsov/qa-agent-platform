-- P1 ready-manifest and transfer storage foundation.  Publish, worker and
-- retention behavior are implemented by their own later plan items.

CREATE TABLE push_quality_dataset_ready_manifests
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL
        REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    dataset_id UUID NOT NULL
        REFERENCES push_quality_datasets(id) ON DELETE RESTRICT,
    dataset_version_id UUID NOT NULL
        REFERENCES push_quality_dataset_versions(id) ON DELETE RESTRICT,
    revision BIGINT NOT NULL,
    purpose VARCHAR(24) NOT NULL,
    manifest_contract_version VARCHAR(120) NOT NULL,
    canonicalizer_version VARCHAR(120) NOT NULL,
    hash_algorithm VARCHAR(32) NOT NULL,
    manifest_sha256 CHAR(64) NOT NULL,
    subject_type VARCHAR(120) NOT NULL,
    adapter_version INTEGER NOT NULL,
    input_schema_fingerprint CHAR(64) NOT NULL,
    expected_output_schema_fingerprint CHAR(64) NOT NULL,
    oracle_schema_fingerprint CHAR(64) NOT NULL,
    metric_set_fingerprint CHAR(64) NOT NULL,
    review_policy_version VARCHAR(120) NOT NULL,
    coverage_policy_version VARCHAR(120) NOT NULL,
    target_evaluator_code VARCHAR(120),
    anchor_evaluator_version_id UUID
        REFERENCES push_evaluator_template_versions(id) ON DELETE RESTRICT,
    compatibility_metadata JSONB,
    pinned_reference_coordinates JSONB,
    item_count INTEGER NOT NULL,
    aggregate_counts JSONB NOT NULL DEFAULT '{}'::jsonb,
    coverage_summary JSONB NOT NULL DEFAULT '{}'::jsonb,
    published_by VARCHAR(255) NOT NULL,
    published_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_push_quality_dataset_ready_manifest_revision_v899
        UNIQUE (dataset_id, revision),
    CONSTRAINT ck_push_quality_dataset_ready_manifest_shape_v899 CHECK (
        revision > 0
        AND purpose IN ('REGRESSION', 'CALIBRATION', 'HELD_OUT')
        AND manifest_contract_version = 'push-dataset-ready-manifest-v1'
        AND canonicalizer_version =
            'push-evaluator-quality-canonical-json-v1'
        AND hash_algorithm = 'SHA-256'
        AND manifest_sha256 ~ '^[0-9a-f]{64}$'
        AND adapter_version > 0
        AND input_schema_fingerprint ~ '^[0-9a-f]{64}$'
        AND expected_output_schema_fingerprint ~ '^[0-9a-f]{64}$'
        AND oracle_schema_fingerprint ~ '^[0-9a-f]{64}$'
        AND metric_set_fingerprint ~ '^[0-9a-f]{64}$'
        AND item_count >= 0
        AND jsonb_typeof(aggregate_counts) = 'object'
        AND jsonb_typeof(coverage_summary) = 'object'
        AND btrim(subject_type) <> ''
        AND btrim(review_policy_version) <> ''
        AND btrim(coverage_policy_version) <> ''
        AND btrim(published_by) <> ''
        AND (
            purpose = 'HELD_OUT'
            AND target_evaluator_code IS NOT NULL
            AND anchor_evaluator_version_id IS NOT NULL
            AND jsonb_typeof(compatibility_metadata) = 'object'
            AND jsonb_typeof(pinned_reference_coordinates) = 'object'
            OR purpose <> 'HELD_OUT'
            AND target_evaluator_code IS NULL
            AND anchor_evaluator_version_id IS NULL
            AND compatibility_metadata IS NULL
            AND pinned_reference_coordinates IS NULL
        )
    )
);

CREATE TABLE push_quality_dataset_ready_manifest_items
(
    manifest_id UUID NOT NULL
        REFERENCES push_quality_dataset_ready_manifests(id) ON DELETE RESTRICT,
    ordinal INTEGER NOT NULL,
    item_id UUID NOT NULL
        REFERENCES push_quality_dataset_items(id) ON DELETE RESTRICT,
    item_version_id UUID NOT NULL
        REFERENCES push_quality_dataset_item_versions(id) ON DELETE RESTRICT,
    item_revision BIGINT NOT NULL,
    input_sha256 CHAR(64) NOT NULL,
    oracle_sha256 CHAR(64) NOT NULL,
    final_label_status VARCHAR(16) NOT NULL,
    coverage_slice_fingerprint CHAR(64) NOT NULL,
    PRIMARY KEY (manifest_id, ordinal),
    CONSTRAINT uq_push_quality_dataset_ready_manifest_item_v899
        UNIQUE (manifest_id, item_id),
    CONSTRAINT ck_push_quality_dataset_ready_manifest_item_shape_v899 CHECK (
        ordinal > 0
        AND item_revision > 0
        AND input_sha256 ~ '^[0-9a-f]{64}$'
        AND oracle_sha256 ~ '^[0-9a-f]{64}$'
        AND coverage_slice_fingerprint ~ '^[0-9a-f]{64}$'
        AND final_label_status IN (
            'UNLABELED', 'LABELED', 'REVIEWED', 'ADJUDICATED'
        )
    )
);

CREATE TABLE push_quality_dataset_import_jobs
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL
        REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    dataset_id UUID NOT NULL
        REFERENCES push_quality_datasets(id) ON DELETE RESTRICT,
    base_revision BIGINT NOT NULL,
    source_format VARCHAR(16) NOT NULL,
    source_sha256 CHAR(64) NOT NULL,
    source_size_bytes BIGINT NOT NULL,
    parser_contract_version VARCHAR(120) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    status VARCHAR(24) NOT NULL,
    staged_row_count INTEGER NOT NULL DEFAULT 0,
    valid_row_count INTEGER NOT NULL DEFAULT 0,
    invalid_row_count INTEGER NOT NULL DEFAULT 0,
    failure_code VARCHAR(120),
    lease_owner VARCHAR(255),
    lease_expires_at TIMESTAMPTZ,
    fence_generation BIGINT NOT NULL DEFAULT 0,
    retention_expires_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    completed_at TIMESTAMPTZ,
    CONSTRAINT uq_push_quality_dataset_import_job_idempotency_v899
        UNIQUE (project_id, created_by, idempotency_key_hash),
    CONSTRAINT ck_push_quality_dataset_import_job_shape_v899 CHECK (
        base_revision > 0
        AND source_format = 'CSV'
        AND source_sha256 ~ '^[0-9a-f]{64}$'
        AND source_size_bytes BETWEEN 1 AND 10485760
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND status IN (
            'PENDING', 'STAGING', 'VALIDATING', 'READY_TO_COMMIT',
            'COMMITTING', 'COMPLETED', 'FAILED', 'CANCELLED'
        )
        AND staged_row_count BETWEEN 0 AND 100000
        AND valid_row_count BETWEEN 0 AND staged_row_count
        AND invalid_row_count BETWEEN 0 AND staged_row_count
        AND valid_row_count + invalid_row_count <= staged_row_count
        AND fence_generation >= 0
        AND retention_expires_at > created_at
        AND btrim(parser_contract_version) <> ''
        AND btrim(created_by) <> ''
        AND updated_at >= created_at
    )
);

CREATE TABLE push_quality_dataset_import_staging_sources
(
    id UUID PRIMARY KEY,
    import_job_id UUID NOT NULL
        REFERENCES push_quality_dataset_import_jobs(id) ON DELETE RESTRICT,
    project_id UUID NOT NULL
        REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    dataset_id UUID NOT NULL
        REFERENCES push_quality_datasets(id) ON DELETE RESTRICT,
    payload BYTEA NOT NULL,
    content_sha256 CHAR(64) NOT NULL,
    content_length BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_push_quality_dataset_import_staging_source_v899
        UNIQUE (import_job_id),
    CONSTRAINT ck_push_quality_dataset_import_staging_source_shape_v899 CHECK (
        octet_length(payload) BETWEEN 1 AND 10485760
        AND content_sha256 ~ '^[0-9a-f]{64}$'
        AND content_sha256 = encode(digest(payload, 'sha256'), 'hex')
        AND content_length = octet_length(payload)
        AND expires_at > created_at
        AND expires_at <= created_at + INTERVAL '24 hours'
    )
);

CREATE TABLE push_quality_dataset_import_rows
(
    id UUID PRIMARY KEY,
    import_job_id UUID NOT NULL
        REFERENCES push_quality_dataset_import_jobs(id) ON DELETE RESTRICT,
    project_id UUID NOT NULL
        REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    dataset_id UUID NOT NULL
        REFERENCES push_quality_datasets(id) ON DELETE RESTRICT,
    source_row_number INTEGER NOT NULL,
    raw_record JSONB NOT NULL,
    raw_record_sha256 CHAR(64) NOT NULL,
    input_payload JSONB,
    oracle_payload JSONB,
    validation_status VARCHAR(16) NOT NULL DEFAULT 'STAGED',
    failure_code VARCHAR(120),
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_push_quality_dataset_import_row_number_v899
        UNIQUE (import_job_id, source_row_number),
    CONSTRAINT ck_push_quality_dataset_import_row_shape_v899 CHECK (
        source_row_number BETWEEN 1 AND 100000
        AND jsonb_typeof(raw_record) = 'array'
        AND octet_length(convert_to(raw_record::text, 'UTF8')) <= 65536
        AND raw_record_sha256 ~ '^[0-9a-f]{64}$'
        AND (input_payload IS NULL OR jsonb_typeof(input_payload) = 'object')
        AND (oracle_payload IS NULL OR jsonb_typeof(oracle_payload) = 'object')
        AND validation_status IN ('STAGED', 'VALID', 'INVALID', 'COMMITTED')
        AND (
            validation_status = 'INVALID' AND failure_code IS NOT NULL
            OR validation_status <> 'INVALID'
        )
    )
);

CREATE TABLE push_quality_dataset_export_jobs
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL
        REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    dataset_id UUID NOT NULL
        REFERENCES push_quality_datasets(id) ON DELETE RESTRICT,
    resolved_revision BIGINT NOT NULL,
    export_format VARCHAR(16) NOT NULL,
    query_fingerprint CHAR(64) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    status VARCHAR(24) NOT NULL,
    exported_row_count INTEGER,
    artifact_sha256 CHAR(64),
    artifact_size_bytes BIGINT,
    failure_code VARCHAR(120),
    lease_owner VARCHAR(255),
    lease_expires_at TIMESTAMPTZ,
    fence_generation BIGINT NOT NULL DEFAULT 0,
    retention_expires_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    completed_at TIMESTAMPTZ,
    CONSTRAINT uq_push_quality_dataset_export_job_idempotency_v899
        UNIQUE (project_id, created_by, idempotency_key_hash),
    CONSTRAINT ck_push_quality_dataset_export_job_shape_v899 CHECK (
        resolved_revision > 0
        AND export_format IN ('CSV', 'JSON')
        AND query_fingerprint ~ '^[0-9a-f]{64}$'
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND status IN (
            'PENDING', 'RUNNING', 'COMPLETED', 'FAILED', 'CANCELLED'
        )
        AND (exported_row_count IS NULL OR exported_row_count >= 0)
        AND (artifact_sha256 IS NULL
             OR artifact_sha256 ~ '^[0-9a-f]{64}$')
        AND (artifact_size_bytes IS NULL OR artifact_size_bytes > 0)
        AND fence_generation >= 0
        AND retention_expires_at > created_at
        AND btrim(created_by) <> ''
        AND updated_at >= created_at
    )
);

CREATE TABLE push_quality_dataset_export_artifacts
(
    id UUID PRIMARY KEY,
    export_job_id UUID NOT NULL
        REFERENCES push_quality_dataset_export_jobs(id) ON DELETE RESTRICT,
    project_id UUID NOT NULL
        REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    dataset_id UUID NOT NULL
        REFERENCES push_quality_datasets(id) ON DELETE RESTRICT,
    export_format VARCHAR(16) NOT NULL,
    payload BYTEA NOT NULL,
    content_sha256 CHAR(64) NOT NULL,
    content_length BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_push_quality_dataset_export_artifact_job_v899
        UNIQUE (export_job_id),
    CONSTRAINT ck_push_quality_dataset_export_artifact_shape_v899 CHECK (
        export_format IN ('CSV', 'JSON')
        AND octet_length(payload) > 0
        AND content_sha256 ~ '^[0-9a-f]{64}$'
        AND content_sha256 = encode(digest(payload, 'sha256'), 'hex')
        AND content_length = octet_length(payload)
        AND expires_at > created_at
        AND expires_at <= created_at + INTERVAL '24 hours'
    )
);

COMMENT ON TABLE push_quality_dataset_ready_manifests IS
    'Exact ready-manifest headers; ordered entries are normalized separately and contain no raw item values.';
COMMENT ON TABLE push_quality_dataset_ready_manifest_items IS
    'Canonical ready-manifest item order and hashes; no input or oracle payload is stored here.';
COMMENT ON TABLE push_quality_dataset_import_jobs IS
    'Payload-free import job metadata. Raw CSV is retained only in PostgreSQL staging storage.';
COMMENT ON TABLE push_quality_dataset_import_staging_sources IS
    'Bounded PostgreSQL-only raw CSV staging payload; no filesystem spool is permitted.';
COMMENT ON TABLE push_quality_dataset_export_jobs IS
    'Payload-free export job metadata. Export content is retained only in PostgreSQL artifact storage.';
COMMENT ON TABLE push_quality_dataset_export_artifacts IS
    'Bounded PostgreSQL-only export artifact; no filesystem export path is permitted.';
