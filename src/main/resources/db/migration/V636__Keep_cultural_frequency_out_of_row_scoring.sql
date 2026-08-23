-- TOV_CULTURAL_REFERENCE_FREQUENCY requires a seven-day campaign aggregate
-- that push-campaign-context-v2 deliberately does not expose. It is campaign
-- policy, not an independent row-level score. V616 retired it, but a later
-- administrative activation reintroduced provider calls with incomplete input.

ALTER TABLE push_evaluator_template_definitions
    DISABLE TRIGGER trg_push_evaluator_template_definitions_guarded;

UPDATE push_evaluator_template_definitions
   SET lifecycle_state = 'DRAFT',
       definition_revision = definition_revision + 1,
       updated_by = 'pcqg-cultural-frequency-row-scope-guard',
       updated_at = CURRENT_TIMESTAMP
 WHERE evaluator_code = 'TOV_CULTURAL_REFERENCE_FREQUENCY'
   AND lifecycle_state = 'ACTIVE';

ALTER TABLE push_evaluator_template_definitions
    ENABLE TRIGGER trg_push_evaluator_template_definitions_guarded;

ALTER TABLE push_evaluator_template_definitions
    ADD CONSTRAINT chk_push_evaluator_cultural_frequency_not_active
    CHECK (
        evaluator_code <> 'TOV_CULTURAL_REFERENCE_FREQUENCY'
        OR lifecycle_state <> 'ACTIVE'
    );

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_evaluator_template_definitions
         WHERE evaluator_code = 'TOV_CULTURAL_REFERENCE_FREQUENCY'
           AND lifecycle_state <> 'DRAFT'
    ) THEN
        RAISE EXCEPTION
            'Cultural-reference frequency remains selectable as a row score';
    END IF;
END
$$;
