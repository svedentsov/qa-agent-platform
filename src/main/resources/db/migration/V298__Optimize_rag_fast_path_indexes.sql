CREATE INDEX IF NOT EXISTS idx_semantic_cache_query_text
    ON semantic_cache(query_text);

CREATE INDEX IF NOT EXISTS idx_vector_store_doc_type_indexed
    ON vector_store ((metadata ->> 'doc_type'))
    WHERE COALESCE(metadata ->> 'index_status', 'INDEXED') = 'INDEXED';

CREATE INDEX IF NOT EXISTS idx_vector_store_document_id_indexed
    ON vector_store ((metadata ->> 'documentId'))
    WHERE COALESCE(metadata ->> 'index_status', 'INDEXED') = 'INDEXED';

CREATE INDEX IF NOT EXISTS idx_vector_store_source_indexed
    ON vector_store ((lower(metadata ->> 'source')))
    WHERE COALESCE(metadata ->> 'index_status', 'INDEXED') = 'INDEXED';

CREATE INDEX IF NOT EXISTS idx_vector_store_source_file_id_indexed
    ON vector_store ((metadata ->> 'source_file_id'))
    WHERE COALESCE(metadata ->> 'index_status', 'INDEXED') = 'INDEXED';

CREATE INDEX IF NOT EXISTS idx_vector_store_index_status
    ON vector_store ((COALESCE(metadata ->> 'index_status', 'INDEXED')));

CREATE INDEX IF NOT EXISTS idx_rag_fast_facts_attr_source_entity
    ON rag_fast_facts(attribute, source_type, entity_normalized);

CREATE INDEX IF NOT EXISTS idx_rag_fast_facts_source_name_lower
    ON rag_fast_facts ((lower(source_name)));
