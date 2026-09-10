-- Trigger functions run as qa_runtime. On installations whose migrator revokes
-- default PUBLIC function execution, V818's nested helper calls need an explicit
-- allowlist. Keep SECURITY INVOKER: this grants no new table or owner authority.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

REVOKE ALL ON FUNCTION
    public.push_quality_sync_golden_working_value_v818(UUID, UUID, UUID),
    public.push_quality_normalized_dataset_payload_v818(BYTEA)
FROM PUBLIC;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT EXECUTE ON FUNCTION
            public.push_quality_sync_golden_working_value_v818(UUID, UUID, UUID),
            public.push_quality_normalized_dataset_payload_v818(BYTEA)
        TO qa_runtime;
    END IF;
END;
$$;
