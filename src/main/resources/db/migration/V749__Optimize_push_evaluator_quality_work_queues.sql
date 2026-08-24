-- Keep comparison execution and blind-review claim queues bounded under
-- concurrent workers.  The predicates deliberately use only low-cardinality
-- workflow state; tenant and content identifiers remain inside the protected
-- tables and are not exposed as telemetry labels.

CREATE INDEX ix_push_evaluator_quality_run_slots_reserved_claim
    ON push_evaluator_quality_comparison_run_slots(updated_at, id)
    INCLUDE (
        comparison_id, project_id, evaluator_code, lease_expires_at,
        fencing_token
    )
    WHERE status = 'RESERVED';

CREATE INDEX ix_push_quality_annotation_units_claim_queue
    ON push_quality_annotation_units(project_id, batch_id, ordinal, id)
    INCLUDE (assignment_state, evaluator_code, source_run_id, source_row_id)
    WHERE assignment_state IN ('AVAILABLE', 'CLAIMED', 'DISAGREEMENT');

COMMENT ON INDEX ix_push_evaluator_quality_run_slots_reserved_claim IS
    'Bounded SKIP LOCKED lookup for durable evaluator-quality run slots.';
COMMENT ON INDEX ix_push_quality_annotation_units_claim_queue IS
    'Bounded SKIP LOCKED lookup for blind reviewer and adjudicator assignments.';
