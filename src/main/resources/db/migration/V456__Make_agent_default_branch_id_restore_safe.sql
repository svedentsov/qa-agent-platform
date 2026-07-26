-- pg_restore deliberately clears the session search_path. This function is executed by a CHECK
-- constraint while agent_chat_branches data is copied, so every referenced routine must resolve
-- through an explicit, immutable function search_path.
CREATE OR REPLACE FUNCTION public.agent_default_branch_id(p_session_id UUID)
RETURNS UUID
LANGUAGE plpgsql
IMMUTABLE
STRICT
PARALLEL SAFE
SET search_path = pg_catalog, public
AS $$
DECLARE
    namespace_id CONSTANT UUID := '52a7d4c6-1e2b-4f31-9b58-a40f6d8372c5';
    digest_bytes BYTEA;
    digest_hex TEXT;
BEGIN
    digest_bytes := public.digest(
        pg_catalog.uuid_send(namespace_id) || pg_catalog.uuid_send(p_session_id),
        'md5'
    );
    digest_bytes := pg_catalog.set_byte(
        digest_bytes,
        6,
        (pg_catalog.get_byte(digest_bytes, 6) & 15) | 48
    );
    digest_bytes := pg_catalog.set_byte(
        digest_bytes,
        8,
        (pg_catalog.get_byte(digest_bytes, 8) & 63) | 128
    );
    digest_hex := pg_catalog.encode(digest_bytes, 'hex');
    RETURN (
        pg_catalog.substr(digest_hex, 1, 8) || '-' ||
        pg_catalog.substr(digest_hex, 9, 4) || '-' ||
        pg_catalog.substr(digest_hex, 13, 4) || '-' ||
        pg_catalog.substr(digest_hex, 17, 4) || '-' ||
        pg_catalog.substr(digest_hex, 21, 12)
    )::UUID;
END
$$;

COMMENT ON FUNCTION public.agent_default_branch_id(UUID) IS
    'Deterministic RFC 4122 v3-style default branch identifier; restore-safe with fixed search_path.';
