ALTER TABLE knowledge_spaces
    ALTER COLUMN created_by DROP DEFAULT;

UPDATE knowledge_spaces
SET created_by = 'platform-bootstrap'
WHERE name = 'Home'
  AND created_by = 'system';
