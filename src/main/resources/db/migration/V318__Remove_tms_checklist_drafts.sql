DROP VIEW IF EXISTS test_case_workflow_summary;
DROP VIEW IF EXISTS test_cases_with_project;
DROP VIEW IF EXISTS pending_agent_approvals;

DO $$
DECLARE
    constraint_record RECORD;
BEGIN
    IF to_regclass('public.test_case_checklist_drafts') IS NOT NULL THEN
        FOR constraint_record IN
            SELECT conrelid::regclass::text AS table_name, conname
            FROM pg_constraint
            WHERE confrelid = 'public.test_case_checklist_drafts'::regclass
        LOOP
            EXECUTE format(
                    'ALTER TABLE %s DROP CONSTRAINT IF EXISTS %I',
                    constraint_record.table_name,
                    constraint_record.conname
                    );
        END LOOP;
    END IF;
END $$;

DROP INDEX IF EXISTS public.idx_checklist_drafts_status;
DROP INDEX IF EXISTS public.idx_checklist_drafts_project;
DROP INDEX IF EXISTS public.idx_test_cases_checklist;
DROP INDEX IF EXISTS public.idx_test_case_reviews_draft;
DROP INDEX IF EXISTS public.idx_agent_approval_draft;
DROP INDEX IF EXISTS public.idx_pa_draft;

ALTER TABLE test_cases
    DROP COLUMN IF EXISTS checklist_draft_id;

ALTER TABLE test_case_workflows
    DROP COLUMN IF EXISTS draft_id;

ALTER TABLE test_case_reviews
    DROP COLUMN IF EXISTS draft_id;

ALTER TABLE pending_approvals
    DROP COLUMN IF EXISTS draft_id;

ALTER TABLE agent_approval_workflow
    DROP COLUMN IF EXISTS draft_id;

DROP TABLE IF EXISTS test_case_checklist_drafts;

CREATE OR REPLACE VIEW test_cases_with_project AS
SELECT tc.*,
       p.name   AS project_name,
       p.status AS project_status,
       ts.title AS source_title,
       ts.source_type
FROM test_cases tc
         JOIN test_case_projects p ON tc.project_id = p.id
         LEFT JOIN test_case_sources ts ON tc.source_id = ts.id;

CREATE OR REPLACE VIEW test_case_workflow_summary AS
SELECT tw.id,
       tw.test_case_id,
       tw.pipeline_execution_id,
       tw.workflow_type,
       tw.current_stage,
       tw.stage_status,
       tw.context_data,
       tw.assigned_to,
       tw.started_at,
       tw.paused_at,
       tw.completed_at,
       tw.created_at,
       tw.updated_at,
       tc.title  AS test_case_title,
       tc.status AS test_case_status,
       p.name    AS project_name
FROM test_case_workflows tw
         LEFT JOIN test_cases tc ON tw.test_case_id = tc.id
         LEFT JOIN test_case_projects p ON tc.project_id = p.id;

CREATE OR REPLACE VIEW pending_agent_approvals AS
SELECT aaw.id,
       aaw.test_case_id,
       aaw.project_id,
       aaw.workflow_type,
       aaw.requesting_agent,
       aaw.approving_agent,
       aaw.approval_type,
       aaw.status,
       aaw.priority,
       aaw.context,
       aaw.approval_notes,
       aaw.rejection_reason,
       aaw.due_at,
       aaw.approved_at,
       aaw.rejected_at,
       aaw.created_at,
       aaw.updated_at,
       tc.title AS test_case_title,
       p.name   AS project_name
FROM agent_approval_workflow aaw
         LEFT JOIN test_cases tc ON aaw.test_case_id = tc.id
         LEFT JOIN test_case_projects p ON aaw.project_id = p.id
WHERE aaw.status::text = 'PENDING'::text;
