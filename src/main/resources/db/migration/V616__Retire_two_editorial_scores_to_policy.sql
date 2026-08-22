-- E13 target catalog: these two signals are applicability/campaign policy,
-- not independent row-level score contributions.  Historical version rows
-- remain immutable; only the selectable definition lifecycle is changed.

-- The ordinary lifecycle guard intentionally permits only DRAFT -> ACTIVE.
-- This forward migration is the audited inverse transition for two exact
-- policy-only definitions, so suspend only that user trigger around the
-- bounded update and restore it before validating the result.
ALTER TABLE push_evaluator_template_definitions
    DISABLE TRIGGER trg_push_evaluator_template_definitions_guarded;

UPDATE push_evaluator_template_definitions
   SET lifecycle_state = 'DRAFT',
       definition_revision = definition_revision + 1,
       updated_by = 'pcqg-e13-policy-cutover',
       updated_at = CURRENT_TIMESTAMP
 WHERE evaluator_code IN (
       'TOV_CRM_NUMBER_EXCEPTION',
       'TOV_CULTURAL_REFERENCE_FREQUENCY'
   )
   AND lifecycle_state = 'ACTIVE';

ALTER TABLE push_evaluator_template_definitions
    ENABLE TRIGGER trg_push_evaluator_template_definitions_guarded;

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_evaluator_template_definitions
         WHERE evaluator_code IN (
             'TOV_CRM_NUMBER_EXCEPTION',
             'TOV_CULTURAL_REFERENCE_FREQUENCY'
         )
           AND lifecycle_state <> 'DRAFT'
    ) THEN
        RAISE EXCEPTION 'E13 policy-only codes remain selectable';
    END IF;
END
$$;
