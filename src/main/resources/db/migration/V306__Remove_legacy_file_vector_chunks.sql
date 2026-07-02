-- Удаляет старые file-level chunks из vector_store.
-- Актуальный путь индексации файлов идет через KnowledgePage, где source_file_id
-- хранит связь с исходным файлом, а documentId принадлежит странице знаний.
DELETE FROM vector_store AS vs
USING file_metadata AS fm
WHERE vs.metadata ->> 'documentId' = fm.id::text
  AND COALESCE(vs.metadata ->> 'source_file_id', '') = '';
