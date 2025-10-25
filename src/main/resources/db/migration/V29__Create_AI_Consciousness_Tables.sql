-- Таблица для хранения текущего "эмоционального" состояния AI.
-- В данной архитектуре предполагается одна строка для одной "личности".
CREATE TABLE IF NOT EXISTS ai_emotion_state
(
    personality_id    VARCHAR(50) PRIMARY KEY,
    confidence        DOUBLE PRECISION NOT NULL DEFAULT 0.5, -- Уверенность в своих ответах
    curiosity         DOUBLE PRECISION NOT NULL DEFAULT 0.5, -- Любопытство к новым данным
    fatigue           DOUBLE PRECISION NOT NULL DEFAULT 0.1, -- "Усталость" от ошибок или нагрузки
    satisfaction      DOUBLE PRECISION NOT NULL DEFAULT 0.5, -- "Удовлетворение" от успешных задач
    updated_at        TIMESTAMP WITH TIME ZONE NOT NULL
);

-- Инициализация состояния для личности "default"
INSERT INTO ai_emotion_state (personality_id, updated_at)
VALUES ('default', NOW())
ON CONFLICT (personality_id) DO NOTHING;


-- Таблица для хранения "внутренних монологов" AI, сгенерированных агентом-рефлексологом.
CREATE TABLE IF NOT EXISTS ai_consciousness_log
(
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    personality_id    VARCHAR(50)              NOT NULL REFERENCES ai_emotion_state(personality_id),
    log_entry         TEXT                     NOT NULL,
    triggering_event  VARCHAR(255), -- Событие, которое вызвало рефлексию
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_ai_consciousness_log_created_at ON ai_consciousness_log (created_at DESC);