-- Expired blind annotation leases must be reassignable without mutating or
-- deleting the abandoned attempt. A submitted role remains terminal.

ALTER TABLE push_quality_annotation_assignments
    ADD COLUMN attempt INTEGER NOT NULL DEFAULT 1;

ALTER TABLE push_quality_annotation_assignments
    DROP CONSTRAINT uq_push_quality_annotation_assignment_role;

ALTER TABLE push_quality_annotation_assignments
    ADD CONSTRAINT uq_push_quality_annotation_assignment_role_attempt
        UNIQUE (unit_id, assignment_role, attempt),
    ADD CONSTRAINT ck_push_quality_annotation_assignment_attempt
        CHECK (attempt > 0);

CREATE UNIQUE INDEX uq_push_quality_annotation_assignment_live_role
    ON push_quality_annotation_assignments(unit_id, assignment_role)
    WHERE status IN ('AVAILABLE', 'CLAIMED', 'SUBMITTED');

CREATE OR REPLACE FUNCTION guard_push_quality_annotation_assignment_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status = 'SUBMITTED' THEN
        RAISE EXCEPTION 'Submitted annotation assignment is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.unit_id IS DISTINCT FROM OLD.unit_id
       OR NEW.batch_id IS DISTINCT FROM OLD.batch_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.actor_id IS DISTINCT FROM OLD.actor_id
       OR NEW.assignment_role IS DISTINCT FROM OLD.assignment_role
       OR NEW.attempt IS DISTINCT FROM OLD.attempt
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Annotation assignment identity is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.aggregate_revision <> OLD.aggregate_revision + 1 THEN
        RAISE EXCEPTION 'Annotation assignment revision must advance once'
            USING ERRCODE = '23514';
    END IF;
    IF NOT (
        OLD.status = 'AVAILABLE' AND NEW.status = 'CLAIMED'
        OR OLD.status = 'CLAIMED' AND NEW.status IN ('SUBMITTED', 'EXPIRED')
        OR OLD.status = 'EXPIRED' AND NEW.status = 'CLAIMED'
    ) THEN
        RAISE EXCEPTION 'Invalid annotation assignment transition'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

COMMENT ON COLUMN push_quality_annotation_assignments.attempt IS
    'Monotonic immutable attempt within a unit and blind role; expired attempts remain audit evidence.';

