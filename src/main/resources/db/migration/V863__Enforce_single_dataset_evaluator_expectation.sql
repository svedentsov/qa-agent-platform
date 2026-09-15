-- A dataset value may describe zero or one evaluator expectation.  Zero is
-- valid while an item is being prepared for a profile run; more than one is
-- ambiguous and must be represented by separate dataset items.
CREATE FUNCTION push_quality_validate_single_evaluator_expectation_v863()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
DECLARE
    expectation_count INTEGER;
BEGIN
    IF NEW.evaluator_expectations IS NULL
       OR jsonb_typeof(NEW.evaluator_expectations) <> 'object' THEN
        RAISE EXCEPTION 'Dataset item evaluator expectations must be a JSON object'
            USING ERRCODE = '23514';
    END IF;

    SELECT count(*)
      INTO expectation_count
      FROM jsonb_object_keys(NEW.evaluator_expectations);

    IF expectation_count > 1 THEN
        RAISE EXCEPTION 'PUSH_DATASET_EXPECTATION_CARDINALITY_INVALID: a dataset item may contain at most one evaluator expectation'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_dataset_item_single_evaluator_expectation_v863
BEFORE INSERT OR UPDATE OF evaluator_expectations ON push_quality_dataset_items
FOR EACH ROW
EXECUTE FUNCTION push_quality_validate_single_evaluator_expectation_v863();

COMMENT ON FUNCTION push_quality_validate_single_evaluator_expectation_v863() IS
    'Rejects ambiguous dataset items with multiple evaluator expectations; legacy rows require an explicit split migration.';
