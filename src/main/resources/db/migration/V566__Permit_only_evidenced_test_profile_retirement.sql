-- Published profiles remain immutable.  The sole exception is a physical
-- retirement after an append-only TEST_ONLY deletion decision has been saved.

CREATE OR REPLACE FUNCTION guard_push_evaluation_profile_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' AND OLD.status IN ('PUBLISHED', 'RETIRED')
       AND EXISTS (
           SELECT 1
             FROM push_legacy_profile_retirement_evidence evidence
            WHERE evidence.project_id = OLD.project_id
              AND evidence.legacy_profile_id = OLD.id
              AND evidence.legacy_profile_version = OLD.version
              AND evidence.legacy_profile_schema_version = OLD.profile_schema_version
              AND evidence.disposition = 'DELETE_TEST_ONLY'
              AND evidence.data_classification = 'TEST_ONLY'
       ) THEN
        RETURN OLD;
    END IF;
    IF OLD.status IN ('PUBLISHED', 'RETIRED') THEN
        RAISE EXCEPTION 'published push evaluation profiles are immutable';
    END IF;
    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END
$$;

COMMENT ON FUNCTION guard_push_evaluation_profile_mutation() IS
    'Preserves profile immutability; DELETE is permitted only for a matching append-only DELETE_TEST_ONLY evidence record.';
