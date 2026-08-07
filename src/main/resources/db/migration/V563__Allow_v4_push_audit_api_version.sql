-- V4 is a negotiated immutable transport value for newly uploaded runs.
-- Do not rewrite historical V1/V3 rows: their version remains audit evidence.
ALTER TABLE push_evaluation_runs
    DROP CONSTRAINT chk_push_evaluation_runs_audit_api_version;

ALTER TABLE push_evaluation_runs
    ADD CONSTRAINT chk_push_evaluation_runs_audit_api_version
        CHECK (audit_api_version IN ('V1', 'V3', 'V4'));
