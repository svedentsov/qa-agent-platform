-- =====================================================
-- Исправление: добавить ON DELETE CASCADE для draft_id в test_case_reviews
-- При удалении черновика или проекта каскадно удаляются записи ревью
-- =====================================================

-- Удаляем старый foreign key constraint
ALTER TABLE test_case_reviews
    DROP CONSTRAINT IF EXISTS test_case_reviews_draft_id_fkey;

-- Создаем новый с ON DELETE CASCADE
ALTER TABLE test_case_reviews
    ADD CONSTRAINT test_case_reviews_draft_id_fkey
        FOREIGN KEY (draft_id) REFERENCES test_case_checklist_drafts(id)
            ON DELETE CASCADE;

-- Также обновляем constraint для test_case_id если нужно каскадное удаление
ALTER TABLE test_case_reviews
    DROP CONSTRAINT IF EXISTS test_case_reviews_test_case_id_fkey;

ALTER TABLE test_case_reviews
    ADD CONSTRAINT test_case_reviews_test_case_id_fkey
        FOREIGN KEY (test_case_id) REFERENCES test_cases(id)
            ON DELETE CASCADE;
