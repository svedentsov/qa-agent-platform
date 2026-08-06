CREATE TABLE push_semantic_llm_exchanges
(
    attempt_id UUID PRIMARY KEY
        REFERENCES push_semantic_stage_attempts(id) ON DELETE RESTRICT,
    project_id UUID NOT NULL
        REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    run_id UUID NOT NULL
        REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    semantic_batch_id UUID NOT NULL,
    semantic_task_type VARCHAR(40) NOT NULL,
    model_name VARCHAR(160) NOT NULL,
    prompt_version VARCHAR(160) NOT NULL,
    request_text TEXT NOT NULL,
    response_text TEXT,
    unavailable_reason VARCHAR(80),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT chk_push_semantic_llm_exchange_request
        CHECK (char_length(request_text) BETWEEN 1 AND 1048576),
    CONSTRAINT chk_push_semantic_llm_exchange_response
        CHECK (response_text IS NULL OR char_length(response_text) BETWEEN 1 AND 1048576),
    CONSTRAINT chk_push_semantic_llm_exchange_availability
        CHECK ((response_text IS NOT NULL) <> (unavailable_reason IS NOT NULL)),
    CONSTRAINT chk_push_semantic_llm_exchange_reason
        CHECK (unavailable_reason IS NULL
            OR unavailable_reason ~ '^[A-Z][A-Z0-9_]{0,79}$')
);

CREATE INDEX idx_push_semantic_llm_exchanges_project_run
    ON push_semantic_llm_exchanges(project_id, run_id, created_at, attempt_id);

REVOKE ALL ON TABLE push_semantic_llm_exchanges FROM PUBLIC;

DO $push_semantic_llm_exchange_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT ON TABLE push_semantic_llm_exchanges TO qa_runtime;
    END IF;
END
$push_semantic_llm_exchange_acl$;

COMMENT ON TABLE push_semantic_llm_exchanges IS
    'Exact visible LLM request messages and final assistant response for an authorized Push Quality execution view; provider reasoning and credentials are never stored.';
