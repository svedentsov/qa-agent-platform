ALTER TABLE push_semantic_llm_exchanges
    ADD COLUMN provider_total_duration_nanos BIGINT,
    ADD COLUMN provider_load_duration_nanos BIGINT;

ALTER TABLE push_semantic_llm_exchanges
    ADD CONSTRAINT chk_push_semantic_llm_exchange_lifecycle_timing
        CHECK (
            (provider_total_duration_nanos IS NULL
                AND provider_load_duration_nanos IS NULL)
            OR
            (input_processing_nanos IS NOT NULL
                AND output_processing_nanos IS NOT NULL
                AND provider_total_duration_nanos > 0
                AND provider_load_duration_nanos >= 0
                AND provider_total_duration_nanos
                    >= provider_load_duration_nanos
                    + input_processing_nanos
                    + output_processing_nanos)
        );

COMMENT ON COLUMN push_semantic_llm_exchanges.provider_total_duration_nanos IS
    'Exact provider total request duration in nanoseconds, including model loading.';

COMMENT ON COLUMN push_semantic_llm_exchanges.provider_load_duration_nanos IS
    'Exact provider model load duration for the request in nanoseconds.';
