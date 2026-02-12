-- =====================================================
-- Добавление optimistic locking для test_case_workflows
-- =====================================================

-- Добавляем поле version для optimistic locking
ALTER TABLE test_case_workflows
    ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

-- Создаем индекс для поля version (опционально, для производительности)
CREATE INDEX IF NOT EXISTS idx_test_case_workflows_version ON test_case_workflows (version);
