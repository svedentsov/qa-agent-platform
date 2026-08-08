-- Record the generic DRAFT -> ACTIVE transition after an exact evaluator
-- prompt version has been published and verified by the application.

ALTER TABLE push_evaluator_definition_events
    DROP CONSTRAINT IF EXISTS chk_push_evaluator_definition_event_type;

ALTER TABLE push_evaluator_definition_events
    ADD CONSTRAINT chk_push_evaluator_definition_event_type
        CHECK (event_type IN (
            'CREATED',
            'METADATA_UPDATED',
            'ACTIVATED',
            'ARCHIVED',
            'RESTORED',
            'DELETED',
            'DELETE_REJECTED'
        ));
