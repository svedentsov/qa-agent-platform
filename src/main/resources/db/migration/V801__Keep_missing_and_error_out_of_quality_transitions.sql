ALTER TABLE push_evaluator_quality_comparison_items
    DROP CONSTRAINT ck_push_evaluator_quality_comparison_item_values;

ALTER TABLE push_evaluator_quality_comparison_items
    ADD CONSTRAINT ck_push_evaluator_quality_comparison_item_values CHECK (
        source_type IN ('GOLDEN', 'PRODUCTION')
        AND evidence_item_digest ~ '^[0-9a-f]{64}$'
        AND (transition_code IS NULL OR transition_code IN (
            'STAYED_CORRECT', 'REGRESSED', 'IMPROVED', 'STAYED_INCORRECT',
            'MISSING', 'ERROR'
        ))
        AND jsonb_typeof(evidence_refs) = 'object'
        AND sample_weight > 0
        AND ((baseline_correct IS NULL) = (transition_code IS NULL))
    );

COMMENT ON COLUMN push_evaluator_quality_comparison_items.transition_code IS
    'Paired outcome; MISSING/ERROR are excluded technical outcomes, never zero-score regressions.';
