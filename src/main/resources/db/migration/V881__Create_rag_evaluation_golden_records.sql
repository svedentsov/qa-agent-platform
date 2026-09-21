-- No legacy file or historical row is imported here. Existing records do not
-- have a trusted project owner and therefore remain an explicit migration
-- blocker until a user assigns their project in PostgreSQL.
CREATE TABLE rag_evaluation_golden_records
(
    project_id             UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE CASCADE,
    query_id               TEXT NOT NULL,
    query_text             TEXT NOT NULL,
    expected_document_ids  TEXT[] NOT NULL DEFAULT '{}'::TEXT[],
    created_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    CONSTRAINT pk_rag_evaluation_golden_records PRIMARY KEY (project_id, query_id),
    CONSTRAINT chk_rag_evaluation_golden_records_query_id_not_blank
        CHECK (BTRIM(query_id) <> ''),
    CONSTRAINT chk_rag_evaluation_golden_records_query_text_not_blank
        CHECK (BTRIM(query_text) <> ''),
    CONSTRAINT chk_rag_evaluation_golden_records_document_ids_not_null
        CHECK (array_position(expected_document_ids, NULL) IS NULL)
);

CREATE INDEX IF NOT EXISTS idx_rag_evaluation_golden_records_created_at
    ON rag_evaluation_golden_records (project_id, created_at, query_id);

-- These columns stay nullable for historical rows whose ownership is unknown.
-- Application paths must reject such rows instead of guessing a project.
ALTER TABLE IF EXISTS rag_audit_log
    ADD COLUMN IF NOT EXISTS project_id UUID;

ALTER TABLE IF EXISTS feedback_log
    ADD COLUMN IF NOT EXISTS project_id UUID;

DO $$
BEGIN
    IF to_regclass('public.rag_audit_log') IS NOT NULL THEN
        CREATE INDEX IF NOT EXISTS idx_rag_audit_log_project_request
            ON rag_audit_log (project_id, request_id);
    END IF;
    IF to_regclass('public.feedback_log') IS NOT NULL THEN
        CREATE INDEX IF NOT EXISTS idx_feedback_log_project_id
            ON feedback_log (project_id, id);
    END IF;
END
$$;
