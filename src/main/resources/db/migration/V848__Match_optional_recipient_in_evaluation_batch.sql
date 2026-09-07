-- Recipient identity is optional for ordinary and Golden dataset inputs.
-- NULL/NULL is an exact match; different known identities must still fail.
-- Keep the existing source/hash/origin/lease/checkpoint/coverage guards intact.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '30s';

DO $repair_optional_recipient$
DECLARE
    definition TEXT;
    previous_clause CONSTANT TEXT := 'AND target.user_id_hmac = projected.item ->> ''userIdHmac''';
    corrected_clause CONSTANT TEXT := 'AND target.user_id_hmac IS NOT DISTINCT FROM (projected.item ->> ''userIdHmac'')';
BEGIN
    SELECT pg_get_functiondef('public.promote_push_evaluation_batch(uuid)'::regprocedure)
      INTO STRICT definition;
    IF length(definition) - length(replace(definition, previous_clause, ''))
       <> length(previous_clause) THEN
        RAISE EXCEPTION 'EVALUATION_BATCH_RECIPIENT_REPAIR_SOURCE_MISMATCH';
    END IF;
    -- CREATE OR REPLACE preserves the function identity, owner and existing ACL.
    EXECUTE replace(definition, previous_clause, corrected_clause);
END
$repair_optional_recipient$;
