-- WARN is a first-class release-eligible-but-audited verdict in
-- push-release-thresholds-v1. Earlier bootstrap constraints accidentally omitted it.

ALTER TABLE push_evaluation_runs
    DROP CONSTRAINT chk_push_evaluation_runs_verdict,
    ADD CONSTRAINT chk_push_evaluation_runs_verdict
        CHECK (verdict IS NULL OR verdict IN ('PASS', 'WARN', 'REVIEW', 'BLOCK'));

ALTER TABLE push_evaluation_rows
    DROP CONSTRAINT chk_push_evaluation_rows_verdicts,
    ADD CONSTRAINT chk_push_evaluation_rows_verdicts
        CHECK (
            (system_verdict IS NULL OR system_verdict IN ('PASS', 'WARN', 'REVIEW', 'BLOCK'))
            AND (effective_verdict IS NULL OR effective_verdict IN ('PASS', 'WARN', 'REVIEW', 'BLOCK'))
        );

ALTER TABLE push_row_evaluations
    DROP CONSTRAINT chk_push_row_evaluations_verdict,
    ADD CONSTRAINT chk_push_row_evaluations_verdict
        CHECK (system_verdict IS NULL OR system_verdict IN ('PASS', 'WARN', 'REVIEW', 'BLOCK'));

ALTER TABLE push_row_review_decisions
    DROP CONSTRAINT chk_push_row_review_decisions_verdicts,
    ADD CONSTRAINT chk_push_row_review_decisions_verdicts
        CHECK (
            previous_effective_verdict IN ('PASS', 'WARN', 'REVIEW', 'BLOCK')
            AND new_effective_verdict IN ('PASS', 'WARN', 'REVIEW', 'BLOCK')
        );

ALTER TABLE push_row_review_projections
    DROP CONSTRAINT chk_push_row_review_projections_verdict,
    ADD CONSTRAINT chk_push_row_review_projections_verdict
        CHECK (effective_verdict IN ('PASS', 'WARN', 'REVIEW', 'BLOCK'));
