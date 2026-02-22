-- =====================================================
-- Таблицы для комментариев к тест-кейсам
-- Коллаборация и обсуждения
-- =====================================================

-- -----------------------------------------------------
-- Комментарии к тест-кейсам
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_case_comments
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    test_case_id UUID NOT NULL REFERENCES test_cases(id) ON DELETE CASCADE,
    parent_comment_id UUID REFERENCES test_case_comments(id) ON DELETE CASCADE,
    
    -- Содержимое
    content TEXT NOT NULL,
    content_type VARCHAR(50) NOT NULL DEFAULT 'TEXT', -- TEXT, MARKDOWN, HTML
    
    -- Тип комментария
    comment_type VARCHAR(50) NOT NULL DEFAULT 'COMMENT', -- COMMENT, QUESTION, ANSWER, FEEDBACK, DEFECT_REPORT
    
    -- Упоминания
    mentions TEXT[], -- список упомянутых пользователей
    
    -- Статус
    is_resolved BOOLEAN NOT NULL DEFAULT FALSE,
    resolved_by VARCHAR(255),
    resolved_at TIMESTAMP WITH TIME ZONE,
    
    -- Реакции
    reactions JSONB, -- {"👍": ["user1", "user2"], "❤️": ["user3"]}
    
    -- Вложения
    attachments JSONB, -- [{"name": "screenshot.png", "url": "...", "type": "image/png"}]
    
    -- Аудит
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_by VARCHAR(255),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    is_edited BOOLEAN NOT NULL DEFAULT FALSE,
    is_deleted BOOLEAN NOT NULL DEFAULT FALSE,
    deleted_by VARCHAR(255),
    deleted_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX IF NOT EXISTS idx_test_case_comments_case ON test_case_comments(test_case_id);
CREATE INDEX IF NOT EXISTS idx_test_case_comments_parent ON test_case_comments(parent_comment_id);
CREATE INDEX IF NOT EXISTS idx_test_case_comments_type ON test_case_comments(comment_type);
CREATE INDEX IF NOT EXISTS idx_test_case_comments_created ON test_case_comments(created_at DESC);
CREATE INDEX IF NOT EXISTS idx_test_case_comments_author ON test_case_comments(created_by);

-- -----------------------------------------------------
-- Упоминания пользователей (для уведомлений)
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_case_mentions
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    comment_id UUID NOT NULL REFERENCES test_case_comments(id) ON DELETE CASCADE,
    test_case_id UUID NOT NULL REFERENCES test_cases(id) ON DELETE CASCADE,
    
    -- Упомянутый пользователь
    mentioned_user VARCHAR(255) NOT NULL,
    
    -- Статус уведомления
    is_notified BOOLEAN NOT NULL DEFAULT FALSE,
    notified_at TIMESTAMP WITH TIME ZONE,
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    read_at TIMESTAMP WITH TIME ZONE,
    
    -- Аудит
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    
    UNIQUE(comment_id, mentioned_user)
);

CREATE INDEX IF NOT EXISTS idx_test_case_mentions_user ON test_case_mentions(mentioned_user);
CREATE INDEX IF NOT EXISTS idx_test_case_mentions_case ON test_case_mentions(test_case_id);
CREATE INDEX IF NOT EXISTS idx_test_case_mentions_unread ON test_case_mentions(mentioned_user, is_read) WHERE is_read = FALSE;

-- -----------------------------------------------------
-- Триггеры
-- -----------------------------------------------------
CREATE TRIGGER update_test_case_comments_updated_at
    BEFORE UPDATE ON test_case_comments
    FOR EACH ROW
    EXECUTE FUNCTION update_updated_at_column();

-- -----------------------------------------------------
-- Функция для извлечения упоминаний из текста
-- -----------------------------------------------------
CREATE OR REPLACE FUNCTION extract_mentions(text_content TEXT)
RETURNS TEXT[] AS $$
DECLARE
    mentions TEXT[];
BEGIN
    -- Извлекаем @username упоминания
    SELECT ARRAY(
        SELECT DISTINCT matches[1]
        FROM regexp_matches(text_content, '@([a-zA-Z0-9_-]+)', 'g') AS matches
    ) INTO mentions;
    
    RETURN COALESCE(mentions, ARRAY[]::TEXT[]);
END;
$$ LANGUAGE plpgsql;

-- -----------------------------------------------------
-- Триггер для автоматического создания упоминаний
-- -----------------------------------------------------
CREATE OR REPLACE FUNCTION auto_create_mentions()
RETURNS TRIGGER AS $$
DECLARE
    extracted_mentions TEXT[];
    mention TEXT;
BEGIN
    -- Извлекаем упоминания из контента
    extracted_mentions := extract_mentions(NEW.content);
    
    -- Создаем записи для каждого упоминания
    FOREACH mention IN ARRAY extracted_mentions
    LOOP
        INSERT INTO test_case_mentions (comment_id, test_case_id, mentioned_user)
        VALUES (NEW.id, NEW.test_case_id, mention)
        ON CONFLICT (comment_id, mentioned_user) DO NOTHING;
    END LOOP;
    
    -- Обновляем поле mentions
    NEW.mentions := extracted_mentions;
    
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER auto_create_mentions_on_comment
    BEFORE INSERT ON test_case_comments
    FOR EACH ROW
    EXECUTE FUNCTION auto_create_mentions();

-- -----------------------------------------------------
-- Представления
-- -----------------------------------------------------
CREATE OR REPLACE VIEW test_case_comments_with_replies AS
WITH RECURSIVE comment_tree AS (
    -- Базовые комментарии (без родителя)
    SELECT 
        c.*,
        0 as depth,
        ARRAY[c.id] as path
    FROM test_case_comments c
    WHERE c.parent_comment_id IS NULL AND c.is_deleted = FALSE
    
    UNION ALL
    
    -- Рекурсивно добавляем ответы
    SELECT 
        c.*,
        ct.depth + 1,
        ct.path || c.id
    FROM test_case_comments c
    JOIN comment_tree ct ON c.parent_comment_id = ct.id
    WHERE c.is_deleted = FALSE
)
SELECT 
    ct.*,
    tc.title as test_case_title,
    (SELECT COUNT(*) FROM test_case_comments WHERE parent_comment_id = ct.id AND is_deleted = FALSE) as reply_count
FROM comment_tree ct
JOIN test_cases tc ON ct.test_case_id = tc.id
ORDER BY ct.path;

-- -----------------------------------------------------
-- Статистика комментариев
-- -----------------------------------------------------
CREATE OR REPLACE VIEW test_case_comment_stats AS
SELECT 
    tc.id as test_case_id,
    tc.title as test_case_title,
    COUNT(c.id) as total_comments,
    COUNT(CASE WHEN c.comment_type = 'QUESTION' AND c.is_resolved = FALSE THEN 1 END) as open_questions,
    COUNT(CASE WHEN c.comment_type = 'DEFECT_REPORT' THEN 1 END) as defect_reports,
    MAX(c.created_at) as last_comment_at,
    array_agg(DISTINCT c.created_by) FILTER (WHERE c.created_by IS NOT NULL) as comment_authors
FROM test_cases tc
LEFT JOIN test_case_comments c ON tc.id = c.test_case_id AND c.is_deleted = FALSE
GROUP BY tc.id, tc.title;