-- Изменение таблицы knowledge_collections для авто-генерации UUID
-- Сначала удаляем FK constraints, которые ссылаются на knowledge_collections(id)
ALTER TABLE knowledge_page_collections DROP CONSTRAINT IF EXISTS knowledge_page_collections_collection_id_fkey;
ALTER TABLE knowledge_file_collections DROP CONSTRAINT IF EXISTS knowledge_file_collections_collection_id_fkey;

-- Удаляем старый PK constraint
ALTER TABLE knowledge_collections DROP CONSTRAINT IF EXISTS knowledge_collections_pkey;

-- Изменяем колонку id на авто-генерацию
ALTER TABLE knowledge_collections ALTER COLUMN id SET DEFAULT gen_random_uuid();

-- Восстанавливаем PK constraint
ALTER TABLE knowledge_collections ADD PRIMARY KEY (id);

-- Восстанавливаем FK constraints
ALTER TABLE knowledge_page_collections
    ADD CONSTRAINT knowledge_page_collections_collection_id_fkey
    FOREIGN KEY (collection_id) REFERENCES knowledge_collections(id) ON DELETE CASCADE;

ALTER TABLE knowledge_file_collections
    ADD CONSTRAINT knowledge_file_collections_collection_id_fkey
    FOREIGN KEY (collection_id) REFERENCES knowledge_collections(id) ON DELETE CASCADE;

-- То же самое для связующих таблиц (их PK не используется в FK других таблиц)
ALTER TABLE knowledge_page_collections DROP CONSTRAINT IF EXISTS knowledge_page_collections_pkey;
ALTER TABLE knowledge_page_collections ALTER COLUMN id SET DEFAULT gen_random_uuid();
ALTER TABLE knowledge_page_collections ADD PRIMARY KEY (id);

ALTER TABLE knowledge_file_collections DROP CONSTRAINT IF EXISTS knowledge_file_collections_pkey;
ALTER TABLE knowledge_file_collections ALTER COLUMN id SET DEFAULT gen_random_uuid();
ALTER TABLE knowledge_file_collections ADD PRIMARY KEY (id);
