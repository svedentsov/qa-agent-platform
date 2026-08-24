-- Bounded Matrix/history reads must stay index-backed at the representative
-- 100+ evaluator / 100+ run scale. These indexes match the exact snapshot
-- ordering used by the evaluator-quality read repositories.

CREATE INDEX ix_push_evaluation_runs_evaluator_matrix_window
    ON push_evaluation_runs(project_id, started_at DESC, id DESC)
    INCLUDE (status)
    WHERE deleted_at IS NULL AND started_at IS NOT NULL;

CREATE INDEX ix_push_evaluator_quality_comparisons_latest
    ON push_evaluator_quality_comparisons(
        project_id, evaluator_code, created_at DESC, id DESC
    )
    INCLUDE (status, recommendation, aggregate_revision, updated_at);

CREATE INDEX ix_push_evaluator_quality_decisions_latest
    ON push_evaluator_quality_decisions(
        comparison_id, project_id, aggregate_revision DESC, id DESC
    )
    INCLUDE (verdict, decided_at);

COMMENT ON INDEX ix_push_evaluation_runs_evaluator_matrix_window IS
    'Fixed snapshot column window for evaluator-quality Matrix bulk reads.';
COMMENT ON INDEX ix_push_evaluator_quality_comparisons_latest IS
    'Latest comparison marker per evaluator without a fleet-wide sort.';
COMMENT ON INDEX ix_push_evaluator_quality_decisions_latest IS
    'Latest human verdict lookup for a comparison marker.';
