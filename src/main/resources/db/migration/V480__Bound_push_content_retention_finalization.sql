-- The terminal run trigger resolves retention for every content revision in
-- the run.  The original lookup predicates were correct, but the supporting
-- indexes did not cover the two directions used by the trigger and its
-- canonical resolver.  At the 100,000-row contract limit that degraded into
-- repeated full scans during the final AGGREGATING -> COMPLETED transition.
--
-- Keep both directions explicit.  One serves target discovery by source run;
-- the other serves canonical deadline resolution by immutable revision
-- identity.  No private content or recipient identifier is added to an index.

CREATE INDEX idx_push_row_eval_retention_source_revision
    ON push_row_evaluations(
        project_id,
        source_run_id,
        content_revision_id
    );

CREATE INDEX idx_push_row_eval_retention_revision_root
    ON push_row_evaluations(
        project_id,
        content_revision_id,
        root_run_id
    );

CREATE INDEX idx_push_rows_retention_run_content
    ON push_evaluation_rows(
        project_id,
        run_id,
        origin_row_id,
        content_hash
    );

CREATE INDEX idx_push_rows_retention_content_run
    ON push_evaluation_rows(
        project_id,
        origin_row_id,
        content_hash,
        run_id
    );

COMMENT ON INDEX idx_push_row_eval_retention_source_revision IS
    'Bounds terminal Push Quality retention target discovery by source run.';
COMMENT ON INDEX idx_push_row_eval_retention_revision_root IS
    'Bounds canonical retention resolution by immutable content revision.';
COMMENT ON INDEX idx_push_rows_retention_run_content IS
    'Bounds crash-safe retention target discovery before row evaluation.';
COMMENT ON INDEX idx_push_rows_retention_content_run IS
    'Bounds crash-safe canonical root resolution by content lineage.';
