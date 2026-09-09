-- Source-free, append-only cache reuse links. No backfill or synthetic physical exchange.
CREATE TABLE public.push_semantic_cache_call_lineage (
    attempt_id UUID PRIMARY KEY REFERENCES public.push_semantic_stage_attempts(id) ON DELETE RESTRICT,
    project_id UUID NOT NULL,
    run_id UUID NOT NULL,
    semantic_batch_id UUID NOT NULL,
    source_attempt_id UUID NOT NULL REFERENCES public.push_semantic_llm_exchanges(attempt_id) ON DELETE RESTRICT,
    source_execution_id UUID NOT NULL,
    source_run_id UUID NOT NULL,
    source_batch_id UUID NOT NULL,
    evaluation_fingerprint CHAR(64) NOT NULL CHECK(evaluation_fingerprint ~ '^[a-f0-9]{64}$'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK(attempt_id<>source_attempt_id),
    FOREIGN KEY(project_id,run_id,attempt_id)
        REFERENCES public.push_semantic_stage_attempts(project_id,run_id,id) ON DELETE RESTRICT
);

CREATE FUNCTION public.guard_push_semantic_cache_call_lineage() RETURNS TRIGGER
LANGUAGE plpgsql SET search_path=pg_catalog,pg_temp AS $$
BEGIN
    IF TG_OP<>'INSERT' THEN
        RAISE EXCEPTION 'Semantic cache lineage is immutable' USING ERRCODE='23514';
    END IF;
    PERFORM 1 FROM public.push_semantic_stage_attempts WHERE id=NEW.attempt_id FOR UPDATE;
    IF NOT EXISTS (
        SELECT 1 FROM public.push_semantic_stage_attempts target
        JOIN public.push_semantic_stage_attempts source ON source.id=NEW.source_attempt_id
            AND source.project_id=target.project_id AND source.semantic_task_type=target.semantic_task_type
        JOIN public.push_semantic_llm_exchanges exchange ON exchange.attempt_id=source.id
            AND exchange.project_id=source.project_id AND exchange.run_id=source.run_id
            AND exchange.semantic_batch_id=source.semantic_batch_id
        WHERE target.id=NEW.attempt_id AND target.project_id=NEW.project_id AND target.run_id=NEW.run_id
            AND target.semantic_batch_id=NEW.semantic_batch_id AND target.semantic_execution_id=target.id
            AND source.semantic_execution_id=NEW.source_execution_id
            AND source.run_id=NEW.source_run_id AND source.semantic_batch_id=NEW.source_batch_id
            AND NOT EXISTS(SELECT 1 FROM public.push_semantic_llm_exchanges physical WHERE physical.attempt_id=target.id)
    ) THEN
        RAISE EXCEPTION 'Invalid semantic cache lineage scope' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_push_semantic_cache_call_lineage BEFORE INSERT OR UPDATE OR DELETE
    ON public.push_semantic_cache_call_lineage FOR EACH ROW
    EXECUTE FUNCTION public.guard_push_semantic_cache_call_lineage();

CREATE FUNCTION public.guard_push_semantic_physical_cache_exclusion() RETURNS TRIGGER
LANGUAGE plpgsql SET search_path=pg_catalog,pg_temp AS $$
BEGIN
    PERFORM 1 FROM public.push_semantic_stage_attempts WHERE id=NEW.attempt_id FOR UPDATE;
    IF EXISTS(SELECT 1 FROM public.push_semantic_cache_call_lineage WHERE attempt_id=NEW.attempt_id) THEN
        RAISE EXCEPTION 'Cached attempt cannot acquire a physical exchange' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_push_semantic_physical_cache_exclusion BEFORE INSERT ON public.push_semantic_llm_exchanges
    FOR EACH ROW EXECUTE FUNCTION public.guard_push_semantic_physical_cache_exclusion();
CREATE INDEX ix_push_semantic_cache_call_lineage_scope ON public.push_semantic_cache_call_lineage(project_id,run_id);
REVOKE ALL ON public.push_semantic_cache_call_lineage FROM PUBLIC;
DO $$ BEGIN
    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
        GRANT SELECT,INSERT ON public.push_semantic_cache_call_lineage TO qa_runtime;
    END IF;
END $$;
