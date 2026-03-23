-- =====================================================
-- Удаление неиспользуемой таблицы agent_comments
-- =====================================================
-- Таблица agent_comments была создана в V79, но никогда не использовалась.
-- Функционал комментариев реализован через test_case_comments (V72).

-- Удаляем триггер
DROP TRIGGER IF EXISTS trg_agent_comment_updated ON agent_comments;

-- Удаляем индексы
DROP INDEX IF EXISTS idx_agent_comments_testcase;
DROP INDEX IF EXISTS idx_agent_comments_author;
DROP INDEX IF EXISTS idx_agent_comments_mentions;
DROP INDEX IF EXISTS idx_agent_comments_type;

-- Удаляем таблицу
DROP TABLE IF EXISTS agent_comments;

-- Комментарий
COMMENT ON SCHEMA public IS 'Таблица agent_comments удалена - используйте test_case_comments';