-- Cultural-reference frequency is a seven-day campaign policy, not an
-- independent row-level evaluator. V636 quarantined it as DRAFT to stop
-- incomplete row executions. Archive the definition so the catalog no longer
-- presents it as unfinished work while immutable prompt history stays intact.

ALTER TABLE push_evaluator_template_definitions
    DISABLE TRIGGER trg_push_evaluator_template_definitions_guarded;

UPDATE push_evaluator_template_definitions
   SET lifecycle_state = 'ARCHIVED',
       definition_revision = definition_revision + 1,
       updated_by = 'pcqg-cultural-frequency-campaign-policy-archive',
       updated_at = CURRENT_TIMESTAMP
 WHERE evaluator_code = 'TOV_CULTURAL_REFERENCE_FREQUENCY'
   AND lifecycle_state = 'DRAFT';

ALTER TABLE push_evaluator_template_definitions
    ENABLE TRIGGER trg_push_evaluator_template_definitions_guarded;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM push_evaluator_template_definitions
         WHERE evaluator_code = 'TOV_CULTURAL_REFERENCE_FREQUENCY'
           AND lifecycle_state = 'ARCHIVED'
    ) THEN
        RAISE EXCEPTION
            'Campaign-level cultural-reference frequency was not archived';
    END IF;
END
$$;
