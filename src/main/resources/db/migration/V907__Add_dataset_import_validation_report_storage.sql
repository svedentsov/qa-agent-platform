-- P2 CSV staging/validation.  This migration deliberately does not introduce
-- import commit, export, retention workers or a filesystem fallback.

ALTER TABLE push_quality_dataset_import_rows
    ADD COLUMN item_key VARCHAR(160),
    ADD COLUMN failure_path VARCHAR(240);

-- CSV limits apply to the decoded source record. JSONB escapes quotes and
-- backslashes, so the PostgreSQL representation needs a bounded encoding
-- allowance while the shared parser remains authoritative for 65,536 bytes.
ALTER TABLE push_quality_dataset_import_rows
    DROP CONSTRAINT ck_push_quality_dataset_import_row_shape_v899;

ALTER TABLE push_quality_dataset_import_rows
    ADD CONSTRAINT ck_push_quality_dataset_import_row_shape_v907 CHECK (
        source_row_number BETWEEN 1 AND 100000
        AND jsonb_typeof(raw_record) = 'array'
        AND octet_length(convert_to(raw_record::text, 'UTF8')) <= 132096
        AND raw_record_sha256 ~ '^[0-9a-f]{64}$'
        AND (input_payload IS NULL OR jsonb_typeof(input_payload) = 'object')
        AND (oracle_payload IS NULL OR jsonb_typeof(oracle_payload) = 'object')
        AND validation_status IN ('STAGED', 'VALID', 'INVALID', 'COMMITTED')
        AND (
            validation_status = 'INVALID' AND failure_code IS NOT NULL
            OR validation_status <> 'INVALID'
        )
    );

ALTER TABLE push_quality_dataset_import_rows
    ADD CONSTRAINT ck_push_quality_dataset_import_row_v907 CHECK (
        (item_key IS NULL OR btrim(item_key) <> '')
        AND (
            failure_path IS NULL
            OR (
                char_length(failure_path) <= 240
                AND failure_path ~ '^[A-Za-z][A-Za-z0-9_.\[\]-]*$'
            )
        )
    );

CREATE INDEX ix_push_quality_dataset_import_rows_duplicate_item_key_v907
    ON push_quality_dataset_import_rows (
        import_job_id,
        lower(item_key)
    )
    WHERE item_key IS NOT NULL;

CREATE TABLE push_quality_dataset_import_failure_reports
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
    CONSTRAINT uq_push_quality_dataset_import_failure_report_v907
        UNIQUE (import_job_id),
    CONSTRAINT ck_push_quality_dataset_import_failure_report_shape_v907 CHECK (
        octet_length(payload) BETWEEN 1 AND 10485760
        AND content_sha256 ~ '^[0-9a-f]{64}$'
        AND content_sha256 = encode(digest(payload, 'sha256'), 'hex')
        AND content_length = octet_length(payload)
        AND expires_at > created_at
        AND expires_at <= created_at + INTERVAL '24 hours'
    )
);

COMMENT ON TABLE push_quality_dataset_import_failure_reports IS
    'PostgreSQL-only protected import validation report; it contains bounded safe metadata only and no filesystem copy.';
