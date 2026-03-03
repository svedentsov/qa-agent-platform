-- =====================================================
-- Исправление таблицы collaboration_timeline
-- V91: Make test_case_id nullable для событий уровня проекта
-- =====================================================

-- Удаляем NOT NULL ограничение с test_case_id
ALTER TABLE collaboration_timeline ALTER COLUMN test_case_id DROP NOT NULL;

-- Добавляем комментарий
COMMENT ON COLUMN collaboration_timeline.test_case_id IS 'ID тест-кейса (может быть null для событий уровня проекта)';