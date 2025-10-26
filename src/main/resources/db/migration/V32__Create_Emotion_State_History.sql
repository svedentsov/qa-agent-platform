-- Таблица для хранения исторических срезов "эмоционального" состояния.
-- Позволяет анализировать динамику и тренды в поведении AI.
CREATE TABLE IF NOT EXISTS ai_emotion_state_history
(
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    personality_id    VARCHAR(50)              NOT NULL,
    confidence        DOUBLE PRECISION         NOT NULL,
    curiosity         DOUBLE PRECISION         NOT NULL,
    fatigue           DOUBLE PRECISION         NOT NULL,
    satisfaction      DOUBLE PRECISION         NOT NULL,
    boredom           DOUBLE PRECISION         NOT NULL,
    growth            DOUBLE PRECISION         NOT NULL,
    updated_at        TIMESTAMP WITH TIME ZONE NOT NULL
);

-- Индекс для быстрого получения последних срезов состояния.
CREATE INDEX IF NOT EXISTS idx_emotion_history_updated_at ON ai_emotion_state_history (updated_at DESC);