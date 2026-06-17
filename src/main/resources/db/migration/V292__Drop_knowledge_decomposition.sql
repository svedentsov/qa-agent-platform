DROP INDEX IF EXISTS idx_knowledge_pages_decomposition_run;
DROP INDEX IF EXISTS idx_knowledge_pages_source_page;
DROP INDEX IF EXISTS idx_knowledge_pages_page_fragment_type;
DROP INDEX IF EXISTS idx_knowledge_pages_page_content_hash;
DROP INDEX IF EXISTS uq_knowledge_pages_page_fragment_id;
DROP INDEX IF EXISTS idx_knowledge_pages_file_fragment_type;
DROP INDEX IF EXISTS idx_knowledge_pages_file_content_hash;
DROP INDEX IF EXISTS uq_knowledge_pages_file_fragment_id;
DROP INDEX IF EXISTS idx_knowledge_pages_requirement_type;
DROP INDEX IF EXISTS idx_knowledge_pages_requirement_priority;
DROP INDEX IF EXISTS idx_knowledge_pages_decomposition_category;

ALTER TABLE IF EXISTS knowledge_pages
    DROP CONSTRAINT IF EXISTS fk_knowledge_pages_decomposition_run,
    DROP CONSTRAINT IF EXISTS fk_knowledge_pages_source_page,
    DROP CONSTRAINT IF EXISTS chk_knowledge_pages_requirement_type,
    DROP CONSTRAINT IF EXISTS chk_knowledge_pages_requirement_priority,
    DROP CONSTRAINT IF EXISTS chk_knowledge_pages_classification_confidence,
    DROP COLUMN IF EXISTS decomposition_category_id,
    DROP COLUMN IF EXISTS decomposition_category_key,
    DROP COLUMN IF EXISTS source_page_id,
    DROP COLUMN IF EXISTS source_fragment_id,
    DROP COLUMN IF EXISTS source_fragment_type,
    DROP COLUMN IF EXISTS source_path,
    DROP COLUMN IF EXISTS source_order,
    DROP COLUMN IF EXISTS source_content_hash,
    DROP COLUMN IF EXISTS decomposition_run_id,
    DROP COLUMN IF EXISTS test_model_source,
    DROP COLUMN IF EXISTS requirement_type,
    DROP COLUMN IF EXISTS requirement_priority,
    DROP COLUMN IF EXISTS classification_confidence,
    DROP COLUMN IF EXISTS classification_reason;

DROP TABLE IF EXISTS artifact_decomposition_batch_runs CASCADE;
DROP TABLE IF EXISTS artifact_decomposition_batches CASCADE;
DROP TABLE IF EXISTS knowledge_decomposition_audit_logs CASCADE;
DROP TABLE IF EXISTS knowledge_decomposition_run_events CASCADE;
DROP TABLE IF EXISTS knowledge_analysis_fragment_relations CASCADE;
DROP TABLE IF EXISTS knowledge_analysis_fragments CASCADE;
DROP TABLE IF EXISTS knowledge_decomposition_profile_versions CASCADE;
DROP TABLE IF EXISTS knowledge_decomposition_profiles CASCADE;
DROP TABLE IF EXISTS knowledge_decomposition_categories CASCADE;
DROP TABLE IF EXISTS knowledge_decomposition_runs CASCADE;
