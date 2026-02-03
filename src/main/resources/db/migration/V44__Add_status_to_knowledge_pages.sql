ALTER TABLE knowledge_pages ADD COLUMN IF NOT EXISTS status VARCHAR(50) NOT NULL DEFAULT 'PENDING';
ALTER TABLE knowledge_pages ADD COLUMN IF NOT EXISTS error_message TEXT;

COMMENT ON COLUMN knowledge_pages.status IS 'Статус индексации страницы в векторном хранилище (PENDING, INDEXING, SUCCESS, FAILED)';