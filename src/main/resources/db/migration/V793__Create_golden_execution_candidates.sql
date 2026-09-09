-- Execution-derived intake is not part of the independent Golden source corpus.
-- Private input, author rationale and observed output belong only in encrypted artifacts.
CREATE TABLE public.push_quality_golden_execution_candidates (
    id UUID PRIMARY KEY,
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
    artifact_hash CHAR(64) NOT NULL CHECK (artifact_hash ~ '^[a-f0-9]{64}$'),
    encrypted_artifact_locator TEXT NOT NULL,
    source_classification VARCHAR(32) NOT NULL DEFAULT 'EXECUTION_DERIVED'
        CHECK (source_classification = 'EXECUTION_DERIVED'),
    control_eligible BOOLEAN NOT NULL DEFAULT FALSE CHECK (control_eligible = FALSE),
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING_REVIEW'
        CHECK (status IN ('PENDING_REVIEW','IN_REVIEW','APPROVED','REJECTED','EXPIRED')),
    revision BIGINT NOT NULL DEFAULT 1 CHECK (revision > 0),
    created_by VARCHAR(255) NOT NULL CHECK (length(btrim(created_by)) > 0),
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL CHECK (expires_at > created_at),
    CONSTRAINT fk_golden_execution_candidate_target FOREIGN KEY (golden_dataset_id,project_id,evaluator_code)
        REFERENCES public.push_quality_golden_datasets(id,project_id,evaluator_code) ON DELETE RESTRICT,
    CONSTRAINT uq_golden_execution_candidate_lineage UNIQUE
        (golden_dataset_id,source_run_id,source_attempt_id,source_row_evaluation_id,source_member_id,evaluator_version_id),
    CONSTRAINT uq_golden_execution_candidate_content UNIQUE (golden_dataset_id,redacted_content_hash),
    CONSTRAINT ck_golden_execution_candidate_locator CHECK (encrypted_artifact_locator =
        'pushquality://projects/' || project_id::text || '/golden-datasets/' || golden_dataset_id::text || '/execution-candidates/' || id::text)
);

CREATE INDEX ix_golden_execution_candidate_review ON public.push_quality_golden_execution_candidates
    (project_id,golden_dataset_id,status,created_at,id);

CREATE FUNCTION public.guard_golden_execution_candidate_identity() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF (to_jsonb(NEW) - ARRAY['status','revision']) IS DISTINCT FROM (to_jsonb(OLD) - ARRAY['status','revision']) THEN
        RAISE EXCEPTION 'Golden execution candidate identity is immutable' USING ERRCODE = '23514';
    END IF;
    IF NEW.revision <> OLD.revision + 1 THEN
        RAISE EXCEPTION 'Golden execution candidate revision must advance exactly once' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER guard_golden_execution_candidate_identity BEFORE UPDATE ON public.push_quality_golden_execution_candidates
    FOR EACH ROW EXECUTE FUNCTION public.guard_golden_execution_candidate_identity();

COMMENT ON TABLE public.push_quality_golden_execution_candidates IS
    'Private execution-derived regression intake metadata. APPROVED is review status, never independent control eligibility. No direct link into released revisions.';
