-- =====================================================
-- Исправление каскадного удаления для checklist_draft_id
-- При удалении test_case_checklist_drafts нужно установить NULL в test_cases.checklist_draft_id
-- =====================================================

-- 1. Удаляем существующий внешний ключ
ALTER TABLE test_cases
    DROP CONSTRAINT IF EXISTS test_cases_checklist_draft_id_fkey;

-- 2. Создаём новый внешний ключ с ON DELETE SET NULL
ALTER TABLE test_cases
    ADD CONSTRAINT test_cases_checklist_draft_id_fkey
        FOREIGN KEY (checklist_draft_id) REFERENCES test_case_checklist_drafts(id)
            ON DELETE SET NULL;