-- pg_restore clears the session search_path while loading table data. The audit CHECK
-- constraints invoke this recursive function during COPY, so both its own lookup and
-- all built-in function lookups must be deterministic.
CREATE OR REPLACE FUNCTION public.audit_jsonb_contains_forbidden_key(payload JSONB)
RETURNS BOOLEAN
LANGUAGE plpgsql
IMMUTABLE
STRICT
PARALLEL SAFE
SET search_path = pg_catalog, public
AS $$
DECLARE
    entry RECORD;
    normalized_key TEXT;
BEGIN
    IF pg_catalog.jsonb_typeof(payload) = 'object' THEN
        FOR entry IN SELECT key, value FROM pg_catalog.jsonb_each(payload)
        LOOP
            normalized_key := pg_catalog.lower(pg_catalog.regexp_replace(entry.key, '[-_]', '', 'g'));
            IF normalized_key IN (
                'content', 'rawcontent', 'prompt', 'rawprompt', 'response', 'answer',
                'password', 'passwd', 'secret', 'credential', 'authorization', 'apikey',
                'accesstoken', 'refreshtoken', 'idtoken', 'cookie', 'setcookie', 'csrf',
                'connectionstring'
            )
                OR normalized_key LIKE '%password%'
                OR normalized_key LIKE '%secret%'
                OR normalized_key LIKE '%credential%'
                OR normalized_key ~ '(access|refresh|id)?token$'
            THEN
                RETURN TRUE;
            END IF;
            IF pg_catalog.jsonb_typeof(entry.value) IN ('object', 'array')
                AND public.audit_jsonb_contains_forbidden_key(entry.value)
            THEN
                RETURN TRUE;
            END IF;
        END LOOP;
    ELSIF pg_catalog.jsonb_typeof(payload) = 'array' THEN
        FOR entry IN SELECT value FROM pg_catalog.jsonb_array_elements(payload)
        LOOP
            IF pg_catalog.jsonb_typeof(entry.value) IN ('object', 'array')
                AND public.audit_jsonb_contains_forbidden_key(entry.value)
            THEN
                RETURN TRUE;
            END IF;
        END LOOP;
    END IF;
    RETURN FALSE;
END;
$$;

COMMENT ON FUNCTION public.audit_jsonb_contains_forbidden_key(JSONB) IS
    'Recursive DB backstop for forbidden secret and raw AI-content keys; restore-safe with fixed search_path.';
