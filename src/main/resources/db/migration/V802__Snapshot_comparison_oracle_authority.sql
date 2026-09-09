ALTER TABLE push_evaluator_quality_comparison_evidence_refs
    ADD COLUMN oracle_authority_model VARCHAR(24) NOT NULL DEFAULT 'UNKNOWN';

ALTER TABLE push_evaluator_quality_comparison_evidence_refs
    ALTER COLUMN oracle_authority_model DROP DEFAULT;

ALTER TABLE push_evaluator_quality_comparison_evidence_refs
    ADD CONSTRAINT ck_push_evaluator_quality_evidence_ref_oracle_authority
        CHECK (oracle_authority_model IN (
            'HUMAN_INDEPENDENT', 'AI_OPERATED', 'UNKNOWN'
        ));

COMMENT ON COLUMN push_evaluator_quality_comparison_evidence_refs.oracle_authority_model IS
    'Immutable oracle authority resolved at comparison admission. Historical rows are UNKNOWN rather than inferred from mutable current state.';
