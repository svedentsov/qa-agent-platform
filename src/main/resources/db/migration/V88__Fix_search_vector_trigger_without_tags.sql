-- V88: Fix search vector trigger after tags column removal
-- The update_test_case_search_vector function was referencing NEW.tags which no longer exists

-- Drop and recreate the trigger function without tags reference
DROP TRIGGER IF EXISTS test_case_search_vector_update ON test_cases;

CREATE OR REPLACE FUNCTION update_test_case_search_vector()
RETURNS TRIGGER AS $$
BEGIN
    NEW.search_vector :=
        setweight(to_tsvector('public.russian_nostop', coalesce(NEW.title, '')), 'A') ||
        setweight(to_tsvector('public.russian_nostop', coalesce(NEW.description, '')), 'B') ||
        setweight(to_tsvector('public.russian_nostop', coalesce(NEW.expected_result, '')), 'B') ||
        setweight(to_tsvector('public.russian_nostop', coalesce(NEW.preconditions, '')), 'C');
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER test_case_search_vector_update
    BEFORE INSERT OR UPDATE ON test_cases
    FOR EACH ROW EXECUTE FUNCTION update_test_case_search_vector();

-- Drop the old tags index if it still exists
DROP INDEX IF EXISTS idx_test_cases_tags_jsonb;