-- Таблица коллекций базы знаний
CREATE TABLE IF NOT EXISTS knowledge_collections (
    id UUID PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    status VARCHAR(50) NOT NULL DEFAULT 'ACTIVE',
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Индекс для поиска по статусу
CREATE INDEX IF NOT EXISTS idx_knowledge_collections_status ON knowledge_collections(status);

-- Индекс для сортировки по имени
CREATE INDEX IF NOT EXISTS idx_knowledge_collections_name ON knowledge_collections(name);

-- Таблица связи страниц с коллекциями (множественная привязка)
CREATE TABLE IF NOT EXISTS knowledge_page_collections (
    id UUID PRIMARY KEY,
    page_id UUID NOT NULL,
    collection_id UUID NOT NULL,
    FOREIGN KEY (page_id) REFERENCES knowledge_pages(id) ON DELETE CASCADE,
    FOREIGN KEY (collection_id) REFERENCES knowledge_collections(id) ON DELETE CASCADE,
    UNIQUE(page_id, collection_id)
);

-- Индексы для связующей таблицы страниц
CREATE INDEX IF NOT EXISTS idx_knowledge_page_collections_page_id ON knowledge_page_collections(page_id);
CREATE INDEX IF NOT EXISTS idx_knowledge_page_collections_collection_id ON knowledge_page_collections(collection_id);

-- Таблица связи файлов с коллекциями (множественная привязка)
CREATE TABLE IF NOT EXISTS knowledge_file_collections (
    id UUID PRIMARY KEY,
    file_id UUID NOT NULL,
    collection_id UUID NOT NULL,
    FOREIGN KEY (file_id) REFERENCES file_metadata(id) ON DELETE CASCADE,
    FOREIGN KEY (collection_id) REFERENCES knowledge_collections(id) ON DELETE CASCADE,
    UNIQUE(file_id, collection_id)
);

-- Индексы для связующей таблицы файлов
CREATE INDEX IF NOT EXISTS idx_knowledge_file_collections_file_id ON knowledge_file_collections(file_id);
CREATE INDEX IF NOT EXISTS idx_knowledge_file_collections_collection_id ON knowledge_file_collections(collection_id);
