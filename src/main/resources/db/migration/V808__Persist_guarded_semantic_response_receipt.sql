-- Optional exact guard metadata only. Historical rows remain SQL NULL.
ALTER TABLE public.push_semantic_llm_exchanges
    ADD COLUMN guarded_response_receipt JSONB;

ALTER TABLE public.push_semantic_llm_exchanges
    ADD CONSTRAINT ck_push_semantic_guarded_response_receipt CHECK (
        guarded_response_receipt IS NULL OR COALESCE((
            jsonb_typeof(guarded_response_receipt) = 'object'
            AND guarded_response_receipt ?& ARRAY['receiptVersion','taskType','securedRequestDigest',
                'providerOutputDigest','providerReasoningDiscarded','inputTokens','outputTokens','totalDurationNanos','digest']
            AND guarded_response_receipt - ARRAY['receiptVersion','taskType','securedRequestDigest',
                'providerOutputDigest','providerReasoningDiscarded','inputTokens','outputTokens','totalDurationNanos','digest'] = '{}'::jsonb
            AND guarded_response_receipt->>'receiptVersion' = 'push-semantic-guarded-response-receipt-v1'
            AND jsonb_typeof(guarded_response_receipt->'taskType') = 'string'
            AND guarded_response_receipt->>'taskType' = semantic_task_type
            AND jsonb_typeof(guarded_response_receipt->'providerReasoningDiscarded') = 'boolean'
            AND jsonb_typeof(guarded_response_receipt->'securedRequestDigest') = 'string'
            AND (guarded_response_receipt->>'securedRequestDigest') ~ '^[a-f0-9]{64}$'
            AND jsonb_typeof(guarded_response_receipt->'providerOutputDigest') = 'string'
            AND (guarded_response_receipt->>'providerOutputDigest') ~ '^[a-f0-9]{64}$'
            AND jsonb_typeof(guarded_response_receipt->'digest') = 'string'
            AND (guarded_response_receipt->>'digest') ~ '^[a-f0-9]{64}$'
            AND jsonb_typeof(guarded_response_receipt->'inputTokens') = 'number'
            AND (guarded_response_receipt->>'inputTokens') ~ '^(0|[1-9][0-9]{0,9})$'
            AND (guarded_response_receipt->>'inputTokens')::numeric <= 2147483647
            AND jsonb_typeof(guarded_response_receipt->'outputTokens') = 'number'
            AND (guarded_response_receipt->>'outputTokens') ~ '^(0|[1-9][0-9]{0,9})$'
            AND (guarded_response_receipt->>'outputTokens')::numeric <= 2147483647
            AND jsonb_typeof(guarded_response_receipt->'totalDurationNanos') = 'number'
            AND (guarded_response_receipt->>'totalDurationNanos') ~ '^(0|[1-9][0-9]{0,18})$'
            AND (guarded_response_receipt->>'totalDurationNanos')::numeric <= 9223372036854775807
            AND response_text IS NOT NULL
            AND (NOT token_usage_confirmed OR (
                input_tokens = (guarded_response_receipt->>'inputTokens')::numeric
                AND output_tokens = (guarded_response_receipt->>'outputTokens')::numeric))
            AND (provider_total_duration_nanos IS NULL OR
                provider_total_duration_nanos = (guarded_response_receipt->>'totalDurationNanos')::numeric)
            AND guarded_response_receipt->>'providerOutputDigest' = encode(digest(
                int4send(octet_length(convert_to(response_text, 'UTF8'))) || convert_to(response_text, 'UTF8'), 'sha256'), 'hex')
            -- Canonical metadata JSON has sorted keys and no whitespace. All
            -- string values are fixed-version, task enum or lowercase hashes.
            AND guarded_response_receipt->>'digest' = encode(digest(convert_to(
                '{"inputTokens":' || (guarded_response_receipt->>'inputTokens') ||
                ',"outputTokens":' || (guarded_response_receipt->>'outputTokens') ||
                ',"providerOutputDigest":"' || (guarded_response_receipt->>'providerOutputDigest') ||
                '","providerReasoningDiscarded":' || (guarded_response_receipt->>'providerReasoningDiscarded') ||
                ',"receiptVersion":"push-semantic-guarded-response-receipt-v1","securedRequestDigest":"' ||
                (guarded_response_receipt->>'securedRequestDigest') || '","taskType":"' ||
                (guarded_response_receipt->>'taskType') || '","totalDurationNanos":' ||
                (guarded_response_receipt->>'totalDurationNanos') || '}', 'UTF8'), 'sha256'), 'hex')
        ), FALSE)
    );

COMMENT ON COLUMN public.push_semantic_llm_exchanges.guarded_response_receipt IS
    'Exact opaque response-guard receipt for apply-only recovery. NULL means UNKNOWN; never backfilled. Existing append-only exchange protection remains unchanged.';
