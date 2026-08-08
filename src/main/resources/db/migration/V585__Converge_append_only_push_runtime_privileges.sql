-- V413 installs broad default runtime privileges for databases migrated from
-- V1. Databases baselined at V466 do not inherit those defaults. Normalize
-- the two later append-only tables so both supported migration paths expose
-- the same least-privilege contract.

DO $converge_append_only_push_runtime_privileges$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE UPDATE, DELETE
            ON TABLE push_evaluator_profile_default_events
            FROM qa_runtime;
        REVOKE UPDATE, DELETE
            ON TABLE push_semantic_llm_exchanges
            FROM qa_runtime;
    END IF;
END
$converge_append_only_push_runtime_privileges$;

COMMENT ON TABLE push_evaluator_profile_default_events IS
    'Append-only V1 evaluator-profile default history; runtime may read and append but never mutate prior events.';
COMMENT ON TABLE push_semantic_llm_exchanges IS
    'Append-only visible LLM exchange evidence; runtime may read and append but never mutate prior exchanges.';
