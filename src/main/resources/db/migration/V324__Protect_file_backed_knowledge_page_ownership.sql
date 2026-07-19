ALTER TABLE knowledge_pages
    ADD COLUMN IF NOT EXISTS source_owner_id VARCHAR(255);

UPDATE knowledge_pages AS page
SET source_owner_id = file.user_name
FROM file_metadata AS file
WHERE page.source_file_id = file.id
  AND page.source_owner_id IS NULL;

CREATE INDEX IF NOT EXISTS idx_knowledge_pages_source_owner_id
    ON knowledge_pages (source_owner_id)
    WHERE source_owner_id IS NOT NULL;

COMMENT ON COLUMN knowledge_pages.source_owner_id IS
    'Immutable owner snapshot for pages created from a private uploaded file; NULL means a global standalone page.';

CREATE OR REPLACE FUNCTION enforce_knowledge_page_source_owner_snapshot()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    resolved_owner VARCHAR(255);
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.source_file_id IS NULL THEN
            NEW.source_owner_id := NULL;
            RETURN NEW;
        END IF;

        SELECT file.user_name
          INTO resolved_owner
          FROM file_metadata AS file
         WHERE file.id = NEW.source_file_id;

        IF resolved_owner IS NULL THEN
            RAISE EXCEPTION 'Cannot resolve source owner for knowledge page file %', NEW.source_file_id;
        END IF;

        NEW.source_owner_id := resolved_owner;
        RETURN NEW;
    END IF;

    IF OLD.source_owner_id IS NOT NULL THEN
        IF NEW.source_file_id IS NOT NULL THEN
            SELECT file.user_name
              INTO resolved_owner
              FROM file_metadata AS file
             WHERE file.id = NEW.source_file_id;

            IF resolved_owner IS NULL OR resolved_owner <> OLD.source_owner_id THEN
                RAISE EXCEPTION 'Knowledge page source ownership cannot be transferred';
            END IF;
        END IF;

        -- ON DELETE SET NULL must not turn private imported content into a global page.
        NEW.source_owner_id := OLD.source_owner_id;
        RETURN NEW;
    END IF;

    IF NEW.source_file_id IS NULL THEN
        NEW.source_owner_id := NULL;
        RETURN NEW;
    END IF;

    SELECT file.user_name
      INTO resolved_owner
      FROM file_metadata AS file
     WHERE file.id = NEW.source_file_id;

    IF resolved_owner IS NULL THEN
        RAISE EXCEPTION 'Cannot resolve source owner for knowledge page file %', NEW.source_file_id;
    END IF;

    NEW.source_owner_id := resolved_owner;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_knowledge_page_source_owner_snapshot ON knowledge_pages;

CREATE TRIGGER trg_knowledge_page_source_owner_snapshot
    BEFORE INSERT OR UPDATE OF source_file_id, source_owner_id
    ON knowledge_pages
    FOR EACH ROW
EXECUTE FUNCTION enforce_knowledge_page_source_owner_snapshot();
