-- =====================================================
-- Добавление колонки knowledge_page_id в test_case_sources
-- Связь с knowledge_pages для источников типа KNOWLEDGE_PAGE
-- =====================================================

ALTER TABLE test_case_sources
    ADD COLUMN IF NOT EXISTS knowledge_page_id VARCHAR(255);

-- Индекс для быстрого поиска по knowledge_page_id
CREATE INDEX IF NOT EXISTS idx_test_case_sources_knowledge_page
    ON test_case_sources (knowledge_page_id)
    WHERE knowledge_page_id IS NOT NULL;
