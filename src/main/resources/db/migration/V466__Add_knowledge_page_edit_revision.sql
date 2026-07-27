-- Keep the existing semantic document version independent from the persistence
-- revision used to reject stale editor writes.
ALTER TABLE public.knowledge_pages
    ADD COLUMN IF NOT EXISTS edit_revision BIGINT;

UPDATE public.knowledge_pages
SET edit_revision = 0
WHERE edit_revision IS NULL;

ALTER TABLE public.knowledge_pages
    ALTER COLUMN edit_revision SET DEFAULT 0;

ALTER TABLE public.knowledge_pages
    ALTER COLUMN edit_revision SET NOT NULL;
