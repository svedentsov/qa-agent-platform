-- A retirement decision never copies a profile configuration or push content.
-- It is append-only evidence used to admit deletion of explicitly test-only
-- profiles whose evaluator configuration cannot be reconstructed exactly.

CREATE TABLE push_legacy_profile_retirement_evidence
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    legacy_profile_id UUID NOT NULL,
    legacy_profile_version BIGINT NOT NULL,
    legacy_profile_schema_version VARCHAR(80) NOT NULL,
    disposition VARCHAR(40) NOT NULL,
    data_classification VARCHAR(40) NOT NULL,
    reason_code VARCHAR(120) NOT NULL,
    source_evidence_digest CHAR(64) NOT NULL,
    decided_by VARCHAR(255) NOT NULL,
    decided_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT fk_push_legacy_profile_retirement_evidence_project
        FOREIGN KEY (project_id)
        REFERENCES test_case_projects(id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_push_legacy_profile_retirement_evidence_target
        UNIQUE (project_id, legacy_profile_id, legacy_profile_version),
    CONSTRAINT chk_push_legacy_profile_retirement_evidence_version
        CHECK (legacy_profile_version > 0),
    CONSTRAINT chk_push_legacy_profile_retirement_evidence_disposition
        CHECK (disposition IN ('DELETE_TEST_ONLY', 'RETAIN')),
    CONSTRAINT chk_push_legacy_profile_retirement_evidence_classification
        CHECK (data_classification IN (
            'TEST_ONLY', 'PRODUCTION_OR_UNKNOWN', 'REQUIRED_AUDIT'
        )),
    CONSTRAINT chk_push_legacy_profile_retirement_evidence_delete_scope
        CHECK (
            disposition <> 'DELETE_TEST_ONLY'
            OR data_classification = 'TEST_ONLY'
        ),
    CONSTRAINT chk_push_legacy_profile_retirement_evidence_text
        CHECK (
            btrim(legacy_profile_schema_version) <> ''
            AND btrim(reason_code) <> ''
            AND btrim(decided_by) <> ''
        ),
    CONSTRAINT chk_push_legacy_profile_retirement_evidence_digest
        CHECK (source_evidence_digest ~ '^[0-9a-f]{64}$')
);

CREATE TRIGGER trg_push_legacy_profile_retirement_evidence_append_only
    BEFORE UPDATE OR DELETE ON push_legacy_profile_retirement_evidence
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

REVOKE ALL ON TABLE push_legacy_profile_retirement_evidence FROM PUBLIC;

DO $push_legacy_profile_retirement_evidence_acl$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        RETURN;
    END IF;

    REVOKE ALL PRIVILEGES ON TABLE push_legacy_profile_retirement_evidence
    FROM qa_runtime;
    GRANT SELECT, INSERT ON TABLE push_legacy_profile_retirement_evidence
    TO qa_runtime;
END
$push_legacy_profile_retirement_evidence_acl$;

COMMENT ON TABLE push_legacy_profile_retirement_evidence IS
    'Append-only, raw-text-free disposition for legacy profiles. Only DELETE_TEST_ONLY plus TEST_ONLY permits a future controlled deletion.';
