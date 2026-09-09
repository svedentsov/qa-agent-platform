-- Append-only exchange metadata. Historical NULL remains unknown; no backfill.
ALTER TABLE public.push_semantic_llm_exchanges
    ADD COLUMN runtime_contract_receipt JSONB,
    ADD CONSTRAINT ck_push_semantic_runtime_contract_receipt CHECK (
        runtime_contract_receipt IS NULL OR (
            jsonb_typeof(runtime_contract_receipt)='object'
            AND runtime_contract_receipt->>'receiptVersion'='push-semantic-runtime-contract-receipt-v1'
            AND jsonb_typeof(runtime_contract_receipt->'contracts')='object'
            AND runtime_contract_receipt->>'digest' ~ '^[a-f0-9]{64}$'
            AND runtime_contract_receipt - ARRAY['receiptVersion','contracts','digest'] = '{}'::jsonb
        ) IS TRUE
    );
COMMENT ON COLUMN public.push_semantic_llm_exchanges.runtime_contract_receipt IS
    'Source-free LLM-boundary runtime versions and canonical digest verified on read. NULL is historical unknown, never current defaults. Not complete pipeline attestation.';
