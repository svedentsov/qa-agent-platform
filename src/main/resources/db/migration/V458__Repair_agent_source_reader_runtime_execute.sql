-- V430 removed broad runtime/PUBLIC function execution before the effective
-- reader projection was introduced in V434. Source registry reads call this
-- exact SECURITY INVOKER function after file-source registration.

REVOKE ALL ON FUNCTION public.agent_source_effective_reader_ids(UUID) FROM PUBLIC;

DO $agent_source_reader_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT EXECUTE ON FUNCTION public.agent_source_effective_reader_ids(UUID)
            TO qa_runtime;
    END IF;
END;
$agent_source_reader_acl$;
