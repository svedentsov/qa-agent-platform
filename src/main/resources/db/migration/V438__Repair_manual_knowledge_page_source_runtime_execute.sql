-- V430 removed PUBLIC function execution before the manual-page source
-- registration function was introduced in V435. The runtime calls this exact
-- SECURITY INVOKER function after an owner saves a standalone knowledge page.

REVOKE ALL ON FUNCTION public.register_manual_knowledge_page_source(UUID, UUID, VARCHAR) FROM PUBLIC;

DO $manual_knowledge_page_source_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT EXECUTE ON FUNCTION public.register_manual_knowledge_page_source(UUID, UUID, VARCHAR)
            TO qa_runtime;
    END IF;
END;
$manual_knowledge_page_source_acl$;

