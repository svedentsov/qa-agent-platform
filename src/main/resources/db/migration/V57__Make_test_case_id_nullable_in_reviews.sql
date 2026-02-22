-- =====================================================
-- Исправление: сделать test_case_id nullable
-- Таблица test_case_reviews используется для ревью как черновиков (draft_id),
-- так и тест-кейсов (test_case_id), поэтому оба поля должны быть nullable
-- =====================================================

ALTER TABLE test_case_reviews
    ALTER COLUMN test_case_id DROP NOT NULL;

-- Добавляем CHECK constraint, чтобы хотя бы одно из полей (test_case_id или draft_id) было заполнено
ALTER TABLE test_case_reviews
    ADD CONSTRAINT chk_test_case_review_reference CHECK (
        (test_case_id IS NOT NULL) OR (draft_id IS NOT NULL)
    );
