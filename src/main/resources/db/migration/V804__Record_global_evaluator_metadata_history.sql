CREATE TABLE push_evaluator_metadata_history_epoch (
    singleton BOOLEAN PRIMARY KEY DEFAULT TRUE CHECK (singleton),
    started_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
INSERT INTO push_evaluator_metadata_history_epoch (singleton) VALUES (TRUE);

CREATE TABLE push_evaluator_metadata_history (
    evaluator_code VARCHAR(120) NOT NULL,
    definition_created_at TIMESTAMPTZ NOT NULL,
    definition_revision BIGINT NOT NULL CHECK (definition_revision > 0),
    previous_label TEXT NOT NULL,
    previous_description TEXT NOT NULL,
    label TEXT NOT NULL,
    description TEXT NOT NULL,
    changed_by TEXT NOT NULL,
    changed_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (evaluator_code, definition_created_at, definition_revision),
    CHECK (previous_label IS DISTINCT FROM label
        OR previous_description IS DISTINCT FROM description)
);

CREATE FUNCTION record_push_evaluator_metadata_history()
RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER
SET search_path = pg_catalog, public
AS $body$
BEGIN
    IF NEW.label IS DISTINCT FROM OLD.label
        OR NEW.description IS DISTINCT FROM OLD.description THEN
        INSERT INTO public.push_evaluator_metadata_history (
            evaluator_code, definition_created_at, definition_revision, previous_label,
            previous_description, label, description, changed_by, changed_at
        ) VALUES (
            NEW.evaluator_code, NEW.created_at, NEW.definition_revision, OLD.label,
            OLD.description, NEW.label, NEW.description, NEW.updated_by,
            NEW.updated_at
        );
    END IF;
    RETURN NEW;
END
$body$;

CREATE TRIGGER trg_push_evaluator_metadata_history
AFTER UPDATE OF label, description ON push_evaluator_template_definitions
FOR EACH ROW EXECUTE FUNCTION record_push_evaluator_metadata_history();

CREATE FUNCTION guard_push_evaluator_metadata_history()
RETURNS trigger LANGUAGE plpgsql AS $body$
BEGIN
    RAISE EXCEPTION 'evaluator metadata history is immutable' USING ERRCODE = '23514';
END
$body$;
CREATE TRIGGER trg_push_evaluator_metadata_history_immutable
BEFORE UPDATE OR DELETE ON push_evaluator_metadata_history
FOR EACH ROW EXECUTE FUNCTION guard_push_evaluator_metadata_history();
CREATE TRIGGER trg_push_evaluator_metadata_history_epoch_immutable
BEFORE UPDATE OR DELETE ON push_evaluator_metadata_history_epoch
FOR EACH ROW EXECUTE FUNCTION guard_push_evaluator_metadata_history();

REVOKE ALL ON push_evaluator_metadata_history, push_evaluator_metadata_history_epoch FROM PUBLIC;
REVOKE ALL ON FUNCTION record_push_evaluator_metadata_history() FROM PUBLIC;
DO $grant$ BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE ALL ON push_evaluator_metadata_history, push_evaluator_metadata_history_epoch FROM qa_runtime;
        GRANT SELECT ON push_evaluator_metadata_history, push_evaluator_metadata_history_epoch TO qa_runtime;
    END IF;
END $grant$;

COMMENT ON TABLE push_evaluator_metadata_history IS
    'Actual metadata changes captured atomically with definition updates. No reconstruction of past values; retained across empty-draft deletion.';
