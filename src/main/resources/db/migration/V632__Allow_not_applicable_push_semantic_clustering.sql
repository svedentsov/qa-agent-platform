-- Candidate-level enrichment is optional. A run without recipient ids cannot
-- produce per-user semantic clusters and terminates without a failure.

ALTER TABLE push_semantic_clustering_runs
    DROP CONSTRAINT chk_push_semantic_clustering_runs_status,
    ADD CONSTRAINT chk_push_semantic_clustering_runs_status
        CHECK (status IN (
            'RUNNING',
            'COMPLETED',
            'PARTIAL',
            'FAILED',
            'NOT_APPLICABLE',
            'NOT_CONFIGURED'
        ));
