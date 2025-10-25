-- Расширяем эмоциональную модель для поддержки внутренних мотиваций.
ALTER TABLE ai_emotion_state
ADD COLUMN IF NOT EXISTS boredom DOUBLE PRECISION NOT NULL DEFAULT 0.2,
ADD COLUMN IF NOT EXISTS growth DOUBLE PRECISION NOT NULL DEFAULT 0.0;

COMMENT ON COLUMN ai_emotion_state.boredom IS 'Скука: повышается от рутинных задач, мотивирует к исследованию.';
COMMENT ON COLUMN ai_emotion_state.growth IS 'Стремление к росту: накапливается от решения сложных задач, мотивирует к самосовершенствованию.';