-- Добавляем колонку sort_order в таблицу chat_sessions
ALTER TABLE chat_sessions ADD COLUMN sort_order INTEGER;

-- Заполняем существующие записи значениями на основе порядка updated_at
UPDATE chat_sessions cs
SET sort_order = sub.row_num
FROM (
    SELECT session_id, 
           ROW_NUMBER() OVER (ORDER BY updated_at DESC) - 1 as row_num
    FROM chat_sessions
) sub
WHERE cs.session_id = sub.session_id;

-- Создаем индекс для быстрой сортировки
CREATE INDEX idx_chat_sessions_sort_order ON chat_sessions(sort_order);