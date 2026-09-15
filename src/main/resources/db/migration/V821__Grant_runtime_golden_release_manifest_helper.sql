-- V769 revokes PUBLIC execution of the oracle manifest helper but omits its
-- runtime grant. Both materialization SQL and the release validation trigger
-- call it as qa_runtime. It returns only source/unit identifiers and hashes;
-- keep SECURITY INVOKER and the existing table/row authority unchanged.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

REVOKE ALL ON FUNCTION
    public.push_quality_golden_ds_oracle_manifest_v769(UUID)
FROM PUBLIC;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT EXECUTE ON FUNCTION
            public.push_quality_golden_ds_oracle_manifest_v769(UUID)
        TO qa_runtime;
    END IF;
END;
$$;
