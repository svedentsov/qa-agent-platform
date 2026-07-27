-- V430 removed default function execution before the atomic knowledge ownership
-- transfer function was introduced in V433. The runtime calls this exact
-- SECURITY INVOKER signature after the current owner confirms the transfer.

REVOKE ALL ON FUNCTION public.transfer_knowledge_page_source_ownership(UUID, UUID, UUID) FROM PUBLIC;

DO $knowledge_ownership_transfer_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT EXECUTE ON FUNCTION public.transfer_knowledge_page_source_ownership(UUID, UUID, UUID)
            TO qa_runtime;
    END IF;
END;
$knowledge_ownership_transfer_acl$;
