-- =====================================================
-- Разрешаем NULL значения в колонке source_id таблицы test_cases
-- для поддержки ручного создания тест-кейсов без источника
-- =====================================================

-- 1. Удаляем внешний ключ (чтобы можно было изменить колонку)
ALTER TABLE test_cases
    DROP CONSTRAINT IF EXISTS test_cases_source_id_fkey;

-- 2. Изменяем колонку source_id, разрешаем NULL
ALTER TABLE test_cases
    ALTER COLUMN source_id DROP NOT NULL;

-- 3. Восстанавливаем внешний ключ (с возможностью NULL)
ALTER TABLE test_cases
    ADD CONSTRAINT test_cases_source_id_fkey
        FOREIGN KEY (source_id) REFERENCES test_case_sources(id)
            ON DELETE SET NULL;

-- 4. Обновляем представление test_cases_with_project
-- (делаем LEFT JOIN вместо INNER JOIN для источников)
DROP VIEW IF EXISTS test_cases_with_project;

CREATE OR REPLACE VIEW test_cases_with_project AS
SELECT tc.*,
       p.name   as project_name,
       p.status as project_status,
       ts.title as source_title,
       ts.source_type
FROM test_cases tc
         JOIN test_case_projects p ON tc.project_id = p.id
         LEFT JOIN test_case_sources ts ON tc.source_id = ts.id;

-- 5. Обновляем представление test_case_workflow_summary
DROP VIEW IF EXISTS test_case_workflow_summary;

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
       tc.title  as test_case_title,
       tc.status as test_case_status,
       cd.id     as checklist_draft_id,
       p.name    as project_name
FROM test_case_workflows tw
         LEFT JOIN test_cases tc ON tw.test_case_id = tc.id
         LEFT JOIN test_case_checklist_drafts cd ON tw.draft_id = cd.id
         LEFT JOIN test_case_projects p ON COALESCE(tc.project_id, cd.project_id) = p.id;
