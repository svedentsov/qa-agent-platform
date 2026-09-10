-- The unified dataset catalog projects live labeledCount from committed
-- oracle rows, including the recoverable interval between ANNOTATION and
-- READINESS.  Keep that projection bounded per project/dataset.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE INDEX ix_push_quality_golden_oracle_progress_v816
    ON push_quality_golden_dataset_oracles(
        project_id, golden_dataset_id
    );

COMMENT ON INDEX ix_push_quality_golden_oracle_progress_v816 IS
    'Supports live DB-authoritative Golden labeled-count projection.';
