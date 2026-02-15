-- 1. Удаляем зависимые представления, которые блокируют изменение типов колонок
DROP VIEW IF EXISTS test_case_workflow_summary;
DROP VIEW IF EXISTS test_cases_with_project;

-- 2. Добавляем колонку для FTS
ALTER TABLE test_cases ADD COLUMN IF NOT EXISTS search_vector tsvector;

-- 3. Преобразуем tags из TEXT[] в JSONB (безопасно)
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'test_cases' AND column_name = 'tags' AND data_type = 'ARRAY'
    ) THEN
ALTER TABLE test_cases ALTER COLUMN tags TYPE jsonb USING to_jsonb(tags);
END IF;
END $$;

-- 4. Создаем функцию обновления вектора поиска
CREATE OR REPLACE FUNCTION update_test_case_search_vector()
RETURNS TRIGGER AS $$
DECLARE
tags_text TEXT;
BEGIN
SELECT string_agg(value, ' ') INTO tags_text
FROM jsonb_array_elements_text(COALESCE(NEW.tags, '[]'::jsonb));

NEW.search_vector :=
        setweight(to_tsvector('public.russian_nostop', coalesce(NEW.title, '')), 'A') ||
        setweight(to_tsvector('public.russian_nostop', coalesce(NEW.description, '')), 'B') ||
        setweight(to_tsvector('public.russian_nostop', coalesce(NEW.expected_result, '')), 'B') ||
        setweight(to_tsvector('public.russian_nostop', coalesce(NEW.preconditions, '')), 'C') ||
        setweight(to_tsvector('public.russian_nostop', coalesce(tags_text, '')), 'D');
RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- 5. Создаем триггер
DROP TRIGGER IF EXISTS test_case_search_vector_update ON test_cases;
CREATE TRIGGER test_case_search_vector_update
    BEFORE INSERT OR UPDATE ON test_cases
                         FOR EACH ROW EXECUTE FUNCTION update_test_case_search_vector();

-- 6. Индексы
CREATE INDEX IF NOT EXISTS idx_test_cases_search_vector ON test_cases USING GIN(search_vector);
CREATE INDEX IF NOT EXISTS idx_test_cases_tags_jsonb ON test_cases USING GIN(tags);

-- 7. Принудительно обновляем данные для генерации векторов в существующих записях
UPDATE test_cases SET id = id;

-- 8. Восстанавливаем представления (копируем определения из V47)
CREATE OR REPLACE VIEW test_cases_with_project AS
SELECT tc.*,
       p.name   as project_name,
       p.status as project_status,
       ts.title as source_title,
       ts.source_type
FROM test_cases tc
         JOIN test_case_projects p ON tc.project_id = p.id
         JOIN test_case_sources ts ON tc.source_id = ts.id;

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