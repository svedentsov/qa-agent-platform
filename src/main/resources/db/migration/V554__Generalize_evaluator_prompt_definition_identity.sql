-- The evaluator-owned prompt store must preserve the exact family/task of
-- every semantic or hybrid evaluator, not only Tone of Voice.

ALTER TABLE push_evaluator_prompt_definitions
    DROP CONSTRAINT chk_push_evaluator_prompt_definition_code,
    DROP CONSTRAINT chk_push_evaluator_prompt_definition_family,
    DROP CONSTRAINT chk_push_evaluator_prompt_definition_task,
    ADD CONSTRAINT chk_push_evaluator_prompt_definition_code
        CHECK (evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$'),
    ADD CONSTRAINT chk_push_evaluator_prompt_definition_family
        CHECK (family_code ~ '^[A-Z][A-Z0-9_]{1,79}$'),
    ADD CONSTRAINT chk_push_evaluator_prompt_definition_task
        CHECK (task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'TONE_OF_VOICE_EVALUATE',
            'FINDING_VERIFY', 'REMEDIATION_PLAN'
        ));

ALTER TABLE push_evaluator_prompt_legacy_mappings
    DROP CONSTRAINT chk_push_evaluator_legacy_mapping_code,
    ADD CONSTRAINT chk_push_evaluator_legacy_mapping_code
        CHECK (evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$');

COMMENT ON TABLE push_evaluator_prompt_legacy_mappings IS
    'Append-only exact bridge for all evaluator families; legacy snapshots remain immutable rollback authority.';
