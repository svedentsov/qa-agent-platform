-- Добавляем колонку для хранения финального промпта, отправленного в LLM.
-- Это критически важно для отладки, воспроизводимости и XAI.
ALTER TABLE public.chat_messages
ADD COLUMN IF NOT EXISTS final_prompt TEXT;

COMMENT ON COLUMN public.chat_messages.final_prompt IS 'Финальный промпт, который был отправлен в LLM для генерации этого сообщения.';


-- Приводим в соответствие с таблицей rag_audit_log, где это поле уже есть.
-- Ранее оно сохранялось только для RAG-ответов, теперь будет для всех.
ALTER TABLE public.rag_audit_log
ADD COLUMN IF NOT EXISTS generation_duration_ms BIGINT;

COMMENT ON COLUMN public.rag_audit_log.generation_duration_ms IS 'Полное время генерации ответа в миллисекундах.';