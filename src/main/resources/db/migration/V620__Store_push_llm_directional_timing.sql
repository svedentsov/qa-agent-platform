ALTER TABLE push_semantic_llm_exchanges
    ADD COLUMN input_processing_nanos BIGINT,
    ADD COLUMN output_processing_nanos BIGINT;

ALTER TABLE push_semantic_llm_exchanges
    ADD CONSTRAINT chk_push_semantic_llm_exchange_directional_timing
        CHECK (
            (input_processing_nanos IS NULL
                AND output_processing_nanos IS NULL)
            OR
            (input_processing_nanos > 0
                AND output_processing_nanos > 0)
        );

COMMENT ON COLUMN push_semantic_llm_exchanges.input_processing_nanos IS
    'Exact provider prompt-evaluation duration for the LLM request, in nanoseconds.';

COMMENT ON COLUMN push_semantic_llm_exchanges.output_processing_nanos IS
    'Exact provider generation duration for the LLM response, in nanoseconds.';
