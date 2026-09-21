-- Keep old rows with unknown ownership readable, but make every new audit or
-- feedback row carry a real project. No historical row is guessed or changed.

DO $$
BEGIN
    IF to_regclass('public.rag_audit_log') IS NOT NULL
       AND to_regclass('public.test_case_projects') IS NOT NULL
       AND NOT EXISTS (
           SELECT 1
             FROM pg_constraint
            WHERE conname = 'fk_rag_audit_log_project'
       ) THEN
        ALTER TABLE public.rag_audit_log
            ADD CONSTRAINT fk_rag_audit_log_project
            FOREIGN KEY (project_id)
            REFERENCES public.test_case_projects(id)
            ON DELETE RESTRICT
            NOT VALID;
    END IF;

    IF to_regclass('public.feedback_log') IS NOT NULL
       AND to_regclass('public.test_case_projects') IS NOT NULL
       AND NOT EXISTS (
           SELECT 1
             FROM pg_constraint
            WHERE conname = 'fk_feedback_log_project'
       ) THEN
        ALTER TABLE public.feedback_log
            ADD CONSTRAINT fk_feedback_log_project
            FOREIGN KEY (project_id)
            REFERENCES public.test_case_projects(id)
            ON DELETE RESTRICT
            NOT VALID;
    END IF;
END
$$;

CREATE OR REPLACE FUNCTION public.require_project_for_new_rag_audit_row()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.project_id IS NULL THEN
        RAISE EXCEPTION '% requires project_id for new rows', TG_TABLE_NAME
            USING ERRCODE = '23502';
    END IF;
    RETURN NEW;
END;
$$;

DO $$
BEGIN
    IF to_regclass('public.rag_audit_log') IS NOT NULL THEN
        DROP TRIGGER IF EXISTS trg_rag_audit_log_project_required
            ON public.rag_audit_log;
        CREATE TRIGGER trg_rag_audit_log_project_required
            BEFORE INSERT ON public.rag_audit_log
            FOR EACH ROW
            EXECUTE FUNCTION public.require_project_for_new_rag_audit_row();
    END IF;

    IF to_regclass('public.feedback_log') IS NOT NULL THEN
        DROP TRIGGER IF EXISTS trg_feedback_log_project_required
            ON public.feedback_log;
        CREATE TRIGGER trg_feedback_log_project_required
            BEFORE INSERT ON public.feedback_log
            FOR EACH ROW
            EXECUTE FUNCTION public.require_project_for_new_rag_audit_row();
    END IF;
END
$$;

COMMENT ON FUNCTION public.require_project_for_new_rag_audit_row() IS
    'Rejects new RAG audit and feedback rows without project ownership while preserving legacy NULL rows.';
