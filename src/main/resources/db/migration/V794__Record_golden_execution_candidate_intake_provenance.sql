-- Metadata only: author text and predictions must never enter the review audit.
ALTER TABLE public.push_quality_golden_execution_candidates
    ADD CONSTRAINT uq_golden_execution_candidate_scope UNIQUE (id,project_id,golden_dataset_id,evaluator_code);

CREATE TABLE public.push_quality_golden_execution_candidate_intakes (
    id UUID PRIMARY KEY,
    command_fingerprint CHAR(64) NOT NULL CHECK (command_fingerprint ~ '^[a-f0-9]{64}$'),
    candidate_id UUID NOT NULL,
    project_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    evaluator_version_id UUID NOT NULL,
    source_run_id UUID NOT NULL,
    source_attempt_id UUID NOT NULL,
    source_row_evaluation_id UUID NOT NULL,
    source_row_id UUID NOT NULL,
    source_row_number INTEGER NOT NULL CHECK (source_row_number > 0),
    source_member_id VARCHAR(160) NOT NULL CHECK (source_member_id ~ '^[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}$'),
    source_content_hash CHAR(64) NOT NULL CHECK (source_content_hash ~ '^[a-f0-9]{64}$'),
    redacted_content_hash CHAR(64) NOT NULL CHECK (redacted_content_hash ~ '^[a-f0-9]{64}$'),
    redaction_policy_hash CHAR(64) NOT NULL CHECK (redaction_policy_hash ~ '^[a-f0-9]{64}$'),
    created_by VARCHAR(255) NOT NULL CHECK (length(btrim(created_by)) > 0),
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_golden_execution_intake_candidate FOREIGN KEY (candidate_id,project_id,golden_dataset_id,evaluator_code)
        REFERENCES public.push_quality_golden_execution_candidates(id,project_id,golden_dataset_id,evaluator_code) ON DELETE RESTRICT
);
CREATE INDEX ix_golden_execution_intake_candidate ON public.push_quality_golden_execution_candidate_intakes(candidate_id,created_at,id);
CREATE FUNCTION public.guard_golden_execution_intake_immutable() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Golden execution intake provenance is immutable' USING ERRCODE = '23514';
END;
$$;
CREATE TRIGGER guard_golden_execution_intake_immutable BEFORE UPDATE OR DELETE
    ON public.push_quality_golden_execution_candidate_intakes FOR EACH ROW
    EXECUTE FUNCTION public.guard_golden_execution_intake_immutable();
