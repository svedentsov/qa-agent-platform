-- CRM provenance is not part of the row ingestion contract. A product
-- catalog snapshot cannot prove that a number was inserted by CRM, so this
-- signal must not produce an independent row-level quality score.
--
-- Historical evaluator versions and audit evidence remain immutable. Only
-- the mutable definition lifecycle is archived and guarded from reactivation.

ALTER TABLE push_evaluator_template_definitions
    DISABLE TRIGGER trg_push_evaluator_template_definitions_guarded;

UPDATE push_evaluator_template_definitions
   SET lifecycle_state = 'ARCHIVED',
       definition_revision = definition_revision + 1,
       updated_by = 'pcqg-crm-number-runtime-policy-archive',
       updated_at = CURRENT_TIMESTAMP
 WHERE evaluator_code = 'TOV_CRM_NUMBER_EXCEPTION'
   AND lifecycle_state <> 'ARCHIVED';

ALTER TABLE push_evaluator_template_definitions
    ENABLE TRIGGER trg_push_evaluator_template_definitions_guarded;

ALTER TABLE push_evaluator_template_definitions
    ADD CONSTRAINT chk_push_evaluator_crm_number_exception_not_active
    CHECK (
        evaluator_code <> 'TOV_CRM_NUMBER_EXCEPTION'
        OR lifecycle_state <> 'ACTIVE'
    );

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM push_evaluator_template_definitions
         WHERE evaluator_code = 'TOV_CRM_NUMBER_EXCEPTION'
           AND lifecycle_state = 'ARCHIVED'
           AND current_version_id IS NOT NULL
           AND production_version_id IS NOT NULL
    ) THEN
        RAISE EXCEPTION
            'CRM number exception was not archived with its history intact';
    END IF;
END
$$;
