-- The runtime service performs the single controlled quality-state transition
-- only after an exact CALIBRATED_ADVISORY held-out job has been verified.
GRANT UPDATE (quality_state)
    ON TABLE push_evaluator_prompt_versions
    TO qa_runtime;
