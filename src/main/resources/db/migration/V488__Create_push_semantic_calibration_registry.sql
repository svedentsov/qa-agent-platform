CREATE TABLE push_semantic_calibration_reports (
    report_digest CHAR(64) PRIMARY KEY,
    harness_version VARCHAR(80) NOT NULL,
    threshold_version VARCHAR(80) NOT NULL,
    corpus_manifest_digest CHAR(64) NOT NULL,
    profile_version VARCHAR(80) NOT NULL,
    model_fingerprint CHAR(64) NOT NULL,
    locale VARCHAR(35) NOT NULL,
    semantic_task_type VARCHAR(48) NOT NULL,
    rubric_version VARCHAR(80) NOT NULL,
    taxonomy_version VARCHAR(80) NOT NULL,
    repeat_count SMALLINT NOT NULL,
    evaluated_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    status VARCHAR(24) NOT NULL,
    gating_mode VARCHAR(40) NOT NULL,
    calibrated_reliability NUMERIC(7, 6),
    report_json JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_push_semantic_calibration_report_digest
        CHECK (report_digest ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_push_semantic_calibration_corpus_digest
        CHECK (corpus_manifest_digest ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_push_semantic_calibration_model_fingerprint
        CHECK (model_fingerprint ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_push_semantic_calibration_task
        CHECK (semantic_task_type IN (
            'CLAIM_EXTRACT',
            'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY',
            'FINDING_VERIFY',
            'REMEDIATION_PLAN'
        )),
    CONSTRAINT chk_push_semantic_calibration_repeat_count
        CHECK (repeat_count = 3),
    CONSTRAINT chk_push_semantic_calibration_expiry
        CHECK (expires_at = evaluated_at + INTERVAL '90 days'),
    CONSTRAINT chk_push_semantic_calibration_status
        CHECK (status IN (
            'UNCALIBRATED',
            'CALIBRATED',
            'DEGRADED'
        )),
    CONSTRAINT chk_push_semantic_calibration_gating
        CHECK (
            (status = 'CALIBRATED'
                AND gating_mode = 'AUTOMATIC_GATE_ELIGIBLE'
                AND calibrated_reliability IS NOT NULL)
            OR
            (status = 'DEGRADED'
                AND gating_mode = 'ADVISORY_ONLY')
            OR
            (status = 'UNCALIBRATED'
                AND gating_mode = 'ADVISORY_ONLY'
                AND calibrated_reliability IS NULL)
        ),
    CONSTRAINT chk_push_semantic_calibration_reliability
        CHECK (
            calibrated_reliability IS NULL
            OR calibrated_reliability BETWEEN 0 AND 1
        ),
    CONSTRAINT chk_push_semantic_calibration_report_json
        CHECK (jsonb_typeof(report_json) = 'object'),
    CONSTRAINT uq_push_semantic_calibration_profile_evaluation
        UNIQUE (
            profile_version,
            model_fingerprint,
            locale,
            semantic_task_type,
            rubric_version,
            taxonomy_version,
            evaluated_at
        )
);

CREATE INDEX idx_push_semantic_calibration_latest
    ON push_semantic_calibration_reports (
        profile_version,
        model_fingerprint,
        locale,
        semantic_task_type,
        rubric_version,
        taxonomy_version,
        evaluated_at DESC
    );

CREATE TRIGGER trg_push_semantic_calibration_report_immutable
    BEFORE UPDATE OR DELETE ON push_semantic_calibration_reports
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

REVOKE ALL ON TABLE push_semantic_calibration_reports FROM PUBLIC;

DO $push_semantic_calibration_registry_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT
            ON TABLE push_semantic_calibration_reports
            TO qa_runtime;
    END IF;
END
$push_semantic_calibration_registry_acl$;

COMMENT ON TABLE push_semantic_calibration_reports IS
    'Append-only exact model/locale/task/rubric/taxonomy calibration reports.';
COMMENT ON COLUMN
    push_semantic_calibration_reports.calibrated_reliability IS
    'One-sided 95% Wilson lower bound; never per-row model confidence.';
COMMENT ON COLUMN push_semantic_calibration_reports.report_json IS
    'Immutable machine report without prompts, private content or model reasoning.';
