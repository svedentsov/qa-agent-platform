-- Таблица для семантического кеширования RAG-ответов.
-- Хранит вектор запроса и готовый ответ с метаданными.

CREATE TABLE IF NOT EXISTS semantic_cache
(
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    query_text          TEXT                     NOT NULL,
    embedding           vector(1024), -- Размерность должна совпадать с моделью (mxbai-embed-large)
    answer_text         TEXT                     NOT NULL,
    source_citations    JSONB,                   -- Сохраняем источники, чтобы кешированный ответ был обоснованным
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    last_accessed_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    hit_count           INTEGER                  NOT NULL DEFAULT 1
);

-- Индекс для быстрого векторного поиска (IVFFlat или HNSW)
-- Используем HNSW для производительности
CREATE INDEX IF NOT EXISTS idx_semantic_cache_embedding ON semantic_cache USING HNSW (embedding vector_cosine_ops);