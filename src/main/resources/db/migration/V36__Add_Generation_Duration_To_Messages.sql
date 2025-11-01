ALTER TABLE public.chat_messages
ADD COLUMN IF NOT EXISTS generation_duration_ms BIGINT;

COMMENT ON COLUMN public.chat_messages.generation_duration_ms IS 'Время генерации ответа ассистента в миллисекундах.'