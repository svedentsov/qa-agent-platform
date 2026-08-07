-- A v4 default is an append-only selection event.  It intentionally does not
-- mutate v1-v3 defaults: the runtime cutover happens only after an explicitly
-- selected v4 publication exists and is verified.

CREATE TABLE push_evaluator_profile_v4_default_events
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    publication_id UUID NOT NULL,
    selected_by VARCHAR(255) NOT NULL,
    selected_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT fk_push_evaluator_profile_v4_default_event_project
        FOREIGN KEY (project_id)
        REFERENCES test_case_projects(id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_profile_v4_default_event_publication
        FOREIGN KEY (publication_id)
        REFERENCES push_evaluator_profile_v4_publications(id)
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_evaluator_profile_v4_default_event_actor
        CHECK (btrim(selected_by) <> '')
);

CREATE INDEX idx_push_evaluator_profile_v4_default_events_current
    ON push_evaluator_profile_v4_default_events(
        project_id, selected_at DESC, id DESC
    );

CREATE OR REPLACE FUNCTION guard_push_evaluator_profile_v4_default_event()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM push_evaluator_profile_v4_publications publication
        WHERE publication.id = NEW.publication_id
          AND publication.project_id = NEW.project_id
    ) THEN
        RAISE EXCEPTION 'v4 default publication does not belong to project'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_evaluator_profile_v4_default_events_append_only
    BEFORE UPDATE OR DELETE ON push_evaluator_profile_v4_default_events
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE TRIGGER trg_push_evaluator_profile_v4_default_events_project_scope
    BEFORE INSERT ON push_evaluator_profile_v4_default_events
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_evaluator_profile_v4_default_event();

REVOKE ALL ON TABLE push_evaluator_profile_v4_default_events FROM PUBLIC;

DO $push_evaluator_profile_v4_default_event_acl$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        RETURN;
    END IF;

    GRANT SELECT, INSERT ON TABLE push_evaluator_profile_v4_default_events
    TO qa_runtime;
END
$push_evaluator_profile_v4_default_event_acl$;

COMMENT ON TABLE push_evaluator_profile_v4_default_events IS
    'Append-only explicit v4 default selections. Legacy v1-v3 defaults are not changed by this table and stay audit-readable until a verified cutover retires them.';
