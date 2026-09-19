-- The project usage registry reads only project_id and counts matching rows.
-- qa_runtime intentionally has no access to the payloads in these tables, but
-- that least-privilege boundary must not turn an empty project into
-- USAGE_UNAVAILABLE. V874's FK/trigger fences remain the delete arbiter.

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT USAGE ON SCHEMA public TO qa_runtime;

        GRANT SELECT (project_id)
            ON TABLE public.push_evaluation_batch_promotions,
                       public.push_evaluation_batch_staging,
                       public.push_quality_retired_prompt_artifacts
            TO qa_runtime;

        GRANT EXECUTE ON FUNCTION
            public.project_reference_uuid_v874(TEXT)
            TO qa_runtime;
    END IF;
END;
$$;
