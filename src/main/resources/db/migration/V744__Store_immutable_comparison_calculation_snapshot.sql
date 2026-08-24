-- Persist the complete server-side recommendation calculation as immutable
-- evidence. The compact recommendation columns remain query-friendly while
-- this JSON snapshot makes every reason, effect and statistical version
-- reproducible without asking the browser to recalculate anything.

ALTER TABLE push_evaluator_quality_comparisons
    ADD COLUMN recommendation_snapshot JSONB NOT NULL DEFAULT '{}'::JSONB,
    ADD CONSTRAINT ck_push_evaluator_quality_recommendation_snapshot CHECK (
        jsonb_typeof(recommendation_snapshot) = 'object'
    );

CREATE FUNCTION guard_push_evaluator_quality_recommendation_snapshot()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status = 'READY'
       AND NEW.recommendation_snapshot IS DISTINCT
           FROM OLD.recommendation_snapshot THEN
        RAISE EXCEPTION 'Ready evaluator quality calculation is immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_evaluator_quality_recommendation_snapshot_guard
    BEFORE UPDATE ON push_evaluator_quality_comparisons
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_evaluator_quality_recommendation_snapshot();

COMMENT ON COLUMN
    push_evaluator_quality_comparisons.recommendation_snapshot IS
    'Canonical server-side recommendation inputs, effects, findings and version identifiers frozen at READY.';
