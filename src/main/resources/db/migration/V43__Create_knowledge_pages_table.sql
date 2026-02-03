CREATE TABLE IF NOT EXISTS knowledge_pages
(
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    title       VARCHAR(255)             NOT NULL,
    content     TEXT                     NOT NULL,
    created_by  VARCHAR(255)             NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
    );

CREATE INDEX IF NOT EXISTS idx_knowledge_pages_updated_at ON knowledge_pages (updated_at DESC);