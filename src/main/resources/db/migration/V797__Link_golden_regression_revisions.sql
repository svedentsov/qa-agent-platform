CREATE TABLE public.push_quality_golden_regression_revisions (
    wave_id UUID PRIMARY KEY REFERENCES public.push_quality_golden_dataset_waves(id) ON DELETE RESTRICT,
    project_id UUID NOT NULL REFERENCES public.test_case_projects(id) ON DELETE RESTRICT,
    golden_dataset_id UUID NOT NULL REFERENCES public.push_quality_golden_datasets(id) ON DELETE RESTRICT,
    dataset_id UUID NOT NULL UNIQUE REFERENCES public.push_quality_datasets(id) ON DELETE RESTRICT,
    revision_id UUID NOT NULL UNIQUE REFERENCES public.push_quality_dataset_revisions(id) ON DELETE RESTRICT,
    content_hash CHAR(64) NOT NULL CHECK (content_hash ~ '^[a-f0-9]{64}$'),
    request_fingerprint CHAR(64) NOT NULL CHECK (request_fingerprint ~ '^[a-f0-9]{64}$'),
    idempotency_key_hash CHAR(64) NOT NULL CHECK (idempotency_key_hash ~ '^[a-f0-9]{64}$'),
    source_manifest JSONB NOT NULL CHECK (jsonb_typeof(source_manifest)='array'),
    created_at TIMESTAMPTZ NOT NULL,
    UNIQUE(project_id,golden_dataset_id,idempotency_key_hash)
);

CREATE FUNCTION public.guard_golden_regression_revision_v797() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP <> 'INSERT' THEN
        RAISE EXCEPTION 'Golden regression revision links are immutable' USING ERRCODE='23514';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM public.push_quality_golden_dataset_waves wave
        JOIN public.push_quality_dataset_revisions revision ON revision.id=NEW.revision_id
          AND revision.project_id=wave.project_id AND revision.dataset_id=NEW.dataset_id
        JOIN public.push_quality_datasets dataset ON dataset.id=revision.dataset_id
          AND dataset.project_id=revision.project_id
        WHERE wave.id=NEW.wave_id AND wave.project_id=NEW.project_id
          AND wave.golden_dataset_id=NEW.golden_dataset_id AND wave.source_purpose='EXECUTION_REGRESSION'
          AND dataset.purpose='REGRESSION' AND revision.purpose='REGRESSION'
          AND revision.content_sha256=NEW.content_hash AND revision.item_count=wave.selected_size
          AND jsonb_array_length(NEW.source_manifest)=wave.selected_size
    ) THEN
        RAISE EXCEPTION 'Golden regression revision scope or purpose mismatch' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER guard_golden_regression_revision_v797 BEFORE INSERT OR UPDATE OR DELETE
    ON public.push_quality_golden_regression_revisions FOR EACH ROW
    EXECUTE FUNCTION public.guard_golden_regression_revision_v797();
