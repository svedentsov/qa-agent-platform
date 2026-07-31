-- PCQG-E1-18: align the persisted manual-review model with the approved API
-- taxonomy and make every completed row revision addressable through a
-- rebuildable optimistic-lock projection.

ALTER TABLE push_row_review_decisions
    ADD COLUMN manual_draft_hash VARCHAR(64),
    DROP CONSTRAINT chk_push_row_review_decisions_action,
    ADD CONSTRAINT chk_push_row_review_decisions_action
        CHECK (action IN (
            'ACCEPT_FINDING', 'DISMISS_FINDING',
            'APPROVE_ROW', 'BLOCK_ROW'
        )),
    ADD CONSTRAINT chk_push_row_review_decisions_manual_draft_hash
        CHECK (
            manual_draft_hash IS NULL
            OR manual_draft_hash ~ '^[0-9a-f]{64}$'
        );

INSERT INTO push_row_review_projections (
    row_evaluation_id,
    project_id,
    effective_verdict,
    review_state,
    review_version,
    updated_at
)
SELECT evaluation.id,
       evaluation.project_id,
       evaluation.system_verdict,
       CASE
           WHEN row.requires_human_review THEN 'PENDING'
           ELSE 'UNREVIEWED'
       END,
       0,
       evaluation.completed_at
  FROM push_row_evaluations evaluation
  JOIN push_evaluation_rows row
    ON row.id = evaluation.source_row_id
   AND row.project_id = evaluation.project_id
 WHERE evaluation.status = 'COMPLETED'
   AND evaluation.system_verdict IS NOT NULL
ON CONFLICT (row_evaluation_id) DO NOTHING;

CREATE INDEX idx_push_row_review_decisions_finding
    ON push_row_review_decisions(
        project_id,
        row_evaluation_id,
        finding_id,
        decision_version DESC
    )
    WHERE finding_id IS NOT NULL;
