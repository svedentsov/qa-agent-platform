-- Таблица для хранения потока событий, влияющих на состояние.
-- Это "эпизодическая память" системы.
CREATE TABLE IF NOT EXISTS emotion_event_log
(
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    personality_id    VARCHAR(50)              NOT NULL,
    event_type        VARCHAR(100)             NOT NULL,
    source_agent      VARCHAR(255),
    context           JSONB,                   -- Детали события (ошибка, фидбэк)
    impact            JSONB,                   -- Как это событие изменило эмоции (дельты)
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_emotion_event_log_created_at ON emotion_event_log (created_at DESC);
CREATE INDEX IF NOT EXISTS idx_emotion_event_log_event_type ON emotion_event_log (event_type);