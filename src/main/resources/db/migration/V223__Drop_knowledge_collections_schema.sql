-- V223__Drop_knowledge_collections_schema.sql
-- Удаляем legacy-архитектуру коллекций базы знаний.

DROP TABLE IF EXISTS knowledge_integration_collections;

DROP INDEX IF EXISTS idx_integrations_target_collection;
ALTER TABLE IF EXISTS integrations
    DROP COLUMN IF EXISTS target_collection_id;

DROP INDEX IF EXISTS idx_kca_collection;
ALTER TABLE IF EXISTS knowledge_coverage_analytics
    DROP COLUMN IF EXISTS collection_id;

ALTER TABLE IF EXISTS knowledge_page_versions
    DROP COLUMN IF EXISTS collection_id;

DROP INDEX IF EXISTS idx_knowledge_pages_collection;
ALTER TABLE IF EXISTS knowledge_pages
    DROP COLUMN IF EXISTS collection_id;

DROP TABLE IF EXISTS knowledge_file_collections;
DROP TABLE IF EXISTS knowledge_page_collections;

DROP TABLE IF EXISTS knowledge_collections;

