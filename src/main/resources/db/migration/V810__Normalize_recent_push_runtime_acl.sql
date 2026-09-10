-- V413 leaves broad ALTER DEFAULT PRIVILEGES on fresh installations, while
-- the supported V466 baseline path does not inherit them.  Tables introduced
-- after the last full Push ACL reconciliation must therefore be normalized
-- explicitly so both paths expose the same least-privilege runtime contract.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE ALL PRIVILEGES ON TABLE
            push_evaluator_clone_sources,
            push_quality_dataset_mutation_receipts,
            push_quality_dataset_run_provisioning
        FROM qa_runtime;

        GRANT SELECT, INSERT ON TABLE
            push_evaluator_clone_sources,
            push_quality_dataset_mutation_receipts
        TO qa_runtime;

        GRANT SELECT, INSERT, UPDATE ON TABLE
            push_quality_dataset_run_provisioning
        TO qa_runtime;

        REVOKE ALL PRIVILEGES ON SEQUENCE
            push_quality_dataset_provisioning_epoch
        FROM qa_runtime;
        GRANT USAGE, SELECT ON SEQUENCE
            push_quality_dataset_provisioning_epoch
        TO qa_runtime;
    END IF;
END
$$;

COMMENT ON TABLE push_quality_dataset_run_provisioning IS
    'Fenced dataset-run provisioning state; runtime may advance guarded phases but cannot delete rows.';
