-- CHECK evaluation needs EXECUTE on this pure SQL, immutable invoker function.
-- Keep the public and privileged cleanup boundaries closed.
REVOKE ALL ON FUNCTION public.push_golden_isolation_projection_valid_v805(jsonb) FROM PUBLIC;
DO $$ BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT EXECUTE ON FUNCTION public.push_golden_isolation_projection_valid_v805(jsonb) TO qa_runtime;
    END IF;
END $$;
