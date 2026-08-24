-- Keep privacy-safe categorical outcomes beside immutable item hashes so the
-- evidence API can page/filter FP, FN, transitions, abstains and execution
-- failures without loading every protected oracle row in application code.

ALTER TABLE push_evaluator_quality_comparison_items
    ADD COLUMN oracle_outcome VARCHAR(16) NOT NULL,
    ADD COLUMN baseline_outcome VARCHAR(16),
    ADD COLUMN candidate_outcome VARCHAR(16) NOT NULL,
    ADD COLUMN classification_code VARCHAR(32) NOT NULL,
    ADD CONSTRAINT ck_push_evaluator_quality_item_outcomes CHECK (
        oracle_outcome IN ('POSITIVE', 'NEGATIVE')
        AND candidate_outcome IN (
            'POSITIVE', 'NEGATIVE', 'ABSTAIN', 'MISSING', 'ERROR'
        )
        AND (
            baseline_outcome IS NULL
            OR baseline_outcome IN (
                'POSITIVE', 'NEGATIVE', 'ABSTAIN', 'MISSING', 'ERROR'
            )
        )
        AND classification_code IN (
            'TRUE_POSITIVE', 'FALSE_POSITIVE',
            'TRUE_NEGATIVE', 'FALSE_NEGATIVE',
            'ABSTAINED', 'MISSING', 'ERROR'
        )
        AND ((baseline_correct IS NULL) = (baseline_outcome IS NULL))
    );

CREATE INDEX ix_push_evaluator_quality_items_outcome_filter
    ON push_evaluator_quality_comparison_items(
        comparison_id, source_type, classification_code,
        transition_code, id
    );

COMMENT ON COLUMN
    push_evaluator_quality_comparison_items.classification_code IS
    'Privacy-safe candidate confusion/abstain/error category; raw truth and predictions remain protected evidence.';
