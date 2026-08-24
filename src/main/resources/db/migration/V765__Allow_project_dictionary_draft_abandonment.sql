-- Deleting a project dictionary in the UI abandons only its mutable draft.
-- Published versions remain immutable and the retained draft row preserves
-- its audit/event foreign keys.

ALTER TABLE push_project_dictionary_events
    DROP CONSTRAINT chk_push_project_dictionary_event_type,
    ADD CONSTRAINT chk_push_project_dictionary_event_type
        CHECK (event_type IN (
            'DRAFT_CREATED',
            'DRAFT_UPDATED',
            'DRAFT_ABANDONED',
            'VERSION_PUBLISHED'
        ));

