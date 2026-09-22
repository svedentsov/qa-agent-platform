-- P2 review/adjudication evidence: bounded machine-safe reason codes only.

ALTER TABLE push_quality_dataset_item_versions
    ADD COLUMN review_reason_code VARCHAR(120),
    ADD COLUMN adjudication_reason_code VARCHAR(120),
    ADD CONSTRAINT ck_push_quality_dataset_item_review_reason_code_v904
        CHECK (
            review_reason_code IS NULL
            OR review_reason_code ~ '^[A-Z][A-Z0-9_]{0,119}$'
        ),
    ADD CONSTRAINT ck_push_quality_dataset_item_adjudication_reason_code_v904
        CHECK (
            adjudication_reason_code IS NULL
            OR adjudication_reason_code ~ '^[A-Z][A-Z0-9_]{0,119}$'
        );

COMMENT ON COLUMN push_quality_dataset_item_versions.review_reason_code IS
    'Safe review decision reason code; never a free-text payload or oracle.';
COMMENT ON COLUMN push_quality_dataset_item_versions.adjudication_reason_code IS
    'Safe adjudication reason code; never a free-text payload or oracle.';
