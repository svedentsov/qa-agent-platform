-- Additive provenance. No legacy backfill and no changes to physical usage or allocations.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE TABLE public.push_evaluator_quality_attempt_subjects (
    project_id UUID NOT NULL,
    run_id UUID NOT NULL,
    attempt_id UUID NOT NULL,
    semantic_batch_id UUID NOT NULL,
    subjects_json JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY(project_id, run_id, attempt_id),
    FOREIGN KEY(project_id, run_id, attempt_id)
        REFERENCES public.push_semantic_stage_attempts(project_id, run_id, id) ON DELETE RESTRICT,
    CHECK(jsonb_typeof(subjects_json) = 'array' AND jsonb_array_length(subjects_json) BETWEEN 1 AND 8)
);

CREATE TABLE public.push_evaluator_quality_attempt_results (
    project_id UUID NOT NULL,
    run_id UUID NOT NULL,
    attempt_id UUID NOT NULL,
    stage_result_id UUID NOT NULL REFERENCES public.push_semantic_stage_results(id) ON DELETE RESTRICT,
    output_fingerprint VARCHAR(64) NOT NULL CHECK(output_fingerprint ~ '^[0-9a-f]{64}$'),
    members_json JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY(project_id, run_id, attempt_id),
    FOREIGN KEY(project_id, run_id, attempt_id)
        REFERENCES public.push_evaluator_quality_attempt_subjects(project_id, run_id, attempt_id) ON DELETE RESTRICT,
    CHECK(jsonb_typeof(members_json) = 'array' AND jsonb_array_length(members_json) BETWEEN 1 AND 8)
);

-- The caller supplies the explicit private-batch subject composition, never an anchor-row guess.
-- SQL resolves and freezes the exact member version and row navigation coordinates.
CREATE FUNCTION public.resolve_push_evaluator_attempt_subjects_v788(
    p_project UUID, p_run UUID, p_batch UUID, p_attempt UUID, p_subjects JSONB
) RETURNS JSONB LANGUAGE sql STABLE SECURITY INVOKER SET search_path = pg_catalog, pg_temp AS $$
    WITH requested AS (
        SELECT * FROM jsonb_to_recordset(p_subjects)
            AS item("rowEvaluationId" UUID, "evaluatorCode" TEXT, "itemRef" TEXT, "contentHash" TEXT)
    ), resolved AS (
        SELECT jsonb_build_object(
            'rowEvaluationId', evaluation.id, 'rowId', source.id, 'rowNumber', source.row_number,
            'evaluatorCode', version.evaluator_code, 'evaluatorVersionId', member.evaluator_version_id,
            'itemRef', item."itemRef", 'contentHash', item."contentHash") AS subject,
            item."itemRef" AS item_ref, evaluation.id AS evaluation_id, member.evaluator_version_id AS version_id
        FROM requested item
        JOIN public.push_semantic_stage_attempts attempt
            ON attempt.project_id=p_project AND attempt.run_id=p_run AND attempt.id=p_attempt
            AND attempt.semantic_batch_id=p_batch AND attempt.semantic_task_type='CONFIGURABLE_EVALUATOR_EXECUTE'
        JOIN public.push_semantic_batches batch ON batch.id=p_batch
            AND batch.project_id=p_project AND batch.run_id=p_run
            AND batch.semantic_task_type=attempt.semantic_task_type
        JOIN public.push_evaluator_quality_attempt_members member ON member.project_id=p_project
            AND member.run_id=p_run AND member.attempt_id=p_attempt
        JOIN public.push_evaluator_template_versions version ON version.id=member.evaluator_version_id
            AND version.evaluator_code=item."evaluatorCode"
        JOIN public.push_row_evaluations evaluation ON evaluation.project_id=p_project
            AND evaluation.source_run_id=p_run AND evaluation.id=item."rowEvaluationId"
            AND (batch.evaluation_subject_type='BATCH_RUN' AND batch.evaluation_subject_id=p_run
                OR batch.evaluation_subject_type='ROW_REVISION' AND batch.evaluation_subject_id=evaluation.id)
        JOIN public.push_evaluation_rows source ON source.id=evaluation.source_row_id
            AND source.project_id=p_project AND source.run_id=p_run
        WHERE item."evaluatorCode" ~ '^[A-Z][A-Z0-9_]{2,159}$'
            AND item."itemRef" ~ '^[A-Za-z0-9][A-Za-z0-9._:-]{0,159}$'
            AND item."contentHash" ~ '^[0-9a-f]{64}$'
    )
    SELECT CASE WHEN count(*)=jsonb_array_length(p_subjects)
        AND count(DISTINCT item_ref)=count(*) AND count(DISTINCT (evaluation_id,version_id))=count(*)
        AND count(DISTINCT version_id)=(SELECT count(*) FROM public.push_evaluator_quality_attempt_members
            WHERE project_id=p_project AND run_id=p_run AND attempt_id=p_attempt)
        THEN jsonb_agg(subject ORDER BY item_ref COLLATE "C") ELSE NULL END FROM resolved;
$$;

CREATE FUNCTION public.guard_push_evaluator_attempt_subjects_v788()
RETURNS trigger LANGUAGE plpgsql SECURITY INVOKER SET search_path = pg_catalog, pg_temp AS $$
DECLARE resolved JSONB;
BEGIN
    PERFORM 1 FROM public.push_semantic_stage_attempts attempt
        JOIN public.push_evaluation_runs run ON run.project_id=attempt.project_id AND run.id=attempt.run_id
        WHERE attempt.id=NEW.attempt_id AND attempt.project_id=NEW.project_id AND attempt.run_id=NEW.run_id
            AND attempt.semantic_batch_id=NEW.semantic_batch_id AND attempt.status IN ('QUEUED','RUNNING')
            AND run.deleted_at IS NULL FOR UPDATE OF attempt;
    IF NOT FOUND OR EXISTS(SELECT 1 FROM public.push_semantic_llm_exchanges WHERE attempt_id=NEW.attempt_id)
        OR EXISTS(SELECT 1 FROM public.push_semantic_stage_results WHERE stage_attempt_id=NEW.attempt_id) THEN
        RAISE EXCEPTION 'Attempt subjects must be captured before execution' USING ERRCODE='23514';
    END IF;
    resolved := public.resolve_push_evaluator_attempt_subjects_v788(
        NEW.project_id,NEW.run_id,NEW.semantic_batch_id,NEW.attempt_id,NEW.subjects_json);
    IF resolved IS NULL OR resolved IS DISTINCT FROM NEW.subjects_json THEN
        RAISE EXCEPTION 'Attempt subject identity is inconsistent' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_evaluator_attempt_subjects_validate BEFORE INSERT
    ON public.push_evaluator_quality_attempt_subjects FOR EACH ROW
    EXECUTE FUNCTION public.guard_push_evaluator_attempt_subjects_v788();

CREATE FUNCTION public.reserve_push_evaluator_attempt_subjects_v788(
    p_project UUID,p_run UUID,p_batch UUID,p_attempt UUID,p_subjects JSONB
) RETURNS INTEGER LANGUAGE plpgsql SECURITY INVOKER SET search_path = pg_catalog, pg_temp AS $$
DECLARE resolved JSONB; existing public.push_evaluator_quality_attempt_subjects%ROWTYPE;
BEGIN
    IF p_subjects IS NULL OR jsonb_typeof(p_subjects)<>'array'
        OR jsonb_array_length(p_subjects) NOT BETWEEN 1 AND 8 THEN
        RAISE EXCEPTION 'Invalid attempt subject count' USING ERRCODE='23514';
    END IF;
    -- A lock on the physical attempt serializes competing reservations. Exact replay is read-only.
    PERFORM 1 FROM public.push_semantic_stage_attempts WHERE project_id=p_project AND run_id=p_run
        AND id=p_attempt AND semantic_batch_id=p_batch FOR UPDATE;
    IF NOT FOUND THEN RAISE EXCEPTION 'Attempt scope is unavailable' USING ERRCODE='23514'; END IF;
    resolved := public.resolve_push_evaluator_attempt_subjects_v788(p_project,p_run,p_batch,p_attempt,p_subjects);
    IF resolved IS NULL THEN RAISE EXCEPTION 'Attempt subjects differ from authority' USING ERRCODE='23514'; END IF;
    SELECT * INTO existing FROM public.push_evaluator_quality_attempt_subjects
        WHERE project_id=p_project AND run_id=p_run AND attempt_id=p_attempt;
    IF FOUND THEN
        IF existing.semantic_batch_id IS DISTINCT FROM p_batch OR existing.subjects_json IS DISTINCT FROM resolved THEN
            RAISE EXCEPTION 'Attempt subject replay mismatch' USING ERRCODE='23514';
        END IF;
    ELSE
        INSERT INTO public.push_evaluator_quality_attempt_subjects(project_id,run_id,attempt_id,semantic_batch_id,subjects_json)
            VALUES(p_project,p_run,p_attempt,p_batch,resolved);
    END IF;
    RETURN jsonb_array_length(resolved);
END;
$$;

CREATE FUNCTION public.guard_push_evaluator_attempt_results_v788()
RETURNS trigger LANGUAGE plpgsql SECURITY INVOKER SET search_path = pg_catalog, pg_temp AS $$
DECLARE expected JSONB; expected_count INTEGER;
BEGIN
    SELECT subjects.subjects_json,result.result_count INTO expected,expected_count
    FROM public.push_evaluator_quality_attempt_subjects subjects
    JOIN public.push_semantic_stage_results result ON result.id=NEW.stage_result_id
        AND result.project_id=subjects.project_id AND result.run_id=subjects.run_id
        AND result.stage_attempt_id=subjects.attempt_id AND result.semantic_batch_id=subjects.semantic_batch_id
        AND result.semantic_task_type='CONFIGURABLE_EVALUATOR_EXECUTE'
        AND result.output_fingerprint=NEW.output_fingerprint
    WHERE subjects.project_id=NEW.project_id AND subjects.run_id=NEW.run_id AND subjects.attempt_id=NEW.attempt_id;
    IF NOT FOUND OR expected IS DISTINCT FROM NEW.members_json
        OR expected_count IS DISTINCT FROM jsonb_array_length(NEW.members_json) THEN
        RAISE EXCEPTION 'Result membership lacks exact stage and subject authority' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_evaluator_attempt_results_validate BEFORE INSERT
    ON public.push_evaluator_quality_attempt_results FOR EACH ROW
    EXECUTE FUNCTION public.guard_push_evaluator_attempt_results_v788();

CREATE FUNCTION public.record_push_evaluator_attempt_results_v788(
    p_project UUID,p_run UUID,p_batch UUID,p_attempt UUID,p_result UUID,p_fingerprint TEXT,p_members JSONB
) RETURNS INTEGER LANGUAGE plpgsql SECURITY INVOKER SET search_path = pg_catalog, pg_temp AS $$
DECLARE subjects JSONB; supplied JSONB; expected JSONB; existing public.push_evaluator_quality_attempt_results%ROWTYPE;
BEGIN
    IF p_members IS NULL OR jsonb_typeof(p_members)<>'array'
        OR jsonb_array_length(p_members) NOT BETWEEN 1 AND 8 THEN
        RAISE EXCEPTION 'Invalid result membership count' USING ERRCODE='23514';
    END IF;
    SELECT subjects_json INTO subjects FROM public.push_evaluator_quality_attempt_subjects
        WHERE project_id=p_project AND run_id=p_run AND attempt_id=p_attempt AND semantic_batch_id=p_batch FOR UPDATE;
    IF NOT FOUND THEN RAISE EXCEPTION 'Exact attempt subjects are unavailable' USING ERRCODE='23514'; END IF;
    SELECT jsonb_agg(jsonb_build_object('evaluatorCode',value->>'evaluatorCode',
        'itemRef',value->>'itemRef','contentHash',value->>'contentHash') ORDER BY value->>'itemRef' COLLATE "C")
        INTO expected FROM jsonb_array_elements(subjects);
    SELECT jsonb_agg(value ORDER BY value->>'itemRef' COLLATE "C") INTO supplied FROM jsonb_array_elements(p_members);
    IF supplied IS DISTINCT FROM expected THEN
        RAISE EXCEPTION 'Validated result references differ from reserved subjects' USING ERRCODE='23514';
    END IF;
    SELECT * INTO existing FROM public.push_evaluator_quality_attempt_results
        WHERE project_id=p_project AND run_id=p_run AND attempt_id=p_attempt;
    IF FOUND THEN
        IF existing.stage_result_id IS DISTINCT FROM p_result OR existing.output_fingerprint IS DISTINCT FROM p_fingerprint
            OR existing.members_json IS DISTINCT FROM subjects THEN
            RAISE EXCEPTION 'Result membership replay mismatch' USING ERRCODE='23514';
        END IF;
    ELSE
        INSERT INTO public.push_evaluator_quality_attempt_results(project_id,run_id,attempt_id,stage_result_id,output_fingerprint,members_json)
            VALUES(p_project,p_run,p_attempt,p_result,p_fingerprint,subjects);
    END IF;
    RETURN jsonb_array_length(subjects);
END;
$$;

CREATE TRIGGER trg_push_evaluator_attempt_subjects_append_only BEFORE UPDATE OR DELETE
    ON public.push_evaluator_quality_attempt_subjects FOR EACH ROW EXECUTE FUNCTION public.reject_pushquality_append_only_mutation();
CREATE TRIGGER trg_push_evaluator_attempt_subjects_no_truncate BEFORE TRUNCATE
    ON public.push_evaluator_quality_attempt_subjects FOR EACH STATEMENT EXECUTE FUNCTION public.reject_pushquality_append_only_mutation();
CREATE TRIGGER trg_push_evaluator_attempt_results_append_only BEFORE UPDATE OR DELETE
    ON public.push_evaluator_quality_attempt_results FOR EACH ROW EXECUTE FUNCTION public.reject_pushquality_append_only_mutation();
CREATE TRIGGER trg_push_evaluator_attempt_results_no_truncate BEFORE TRUNCATE
    ON public.push_evaluator_quality_attempt_results FOR EACH STATEMENT EXECUTE FUNCTION public.reject_pushquality_append_only_mutation();

REVOKE ALL ON public.push_evaluator_quality_attempt_subjects,public.push_evaluator_quality_attempt_results FROM PUBLIC,qa_runtime;
GRANT SELECT,INSERT ON public.push_evaluator_quality_attempt_subjects,public.push_evaluator_quality_attempt_results TO qa_runtime;
-- FOR UPDATE in invoker functions requires UPDATE privilege, but immutable triggers reject mutation.
GRANT UPDATE ON public.push_evaluator_quality_attempt_subjects TO qa_runtime;
REVOKE ALL ON FUNCTION public.resolve_push_evaluator_attempt_subjects_v788(UUID,UUID,UUID,UUID,JSONB),
    public.reserve_push_evaluator_attempt_subjects_v788(UUID,UUID,UUID,UUID,JSONB),
    public.record_push_evaluator_attempt_results_v788(UUID,UUID,UUID,UUID,UUID,TEXT,JSONB),
    public.guard_push_evaluator_attempt_subjects_v788(),public.guard_push_evaluator_attempt_results_v788() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.resolve_push_evaluator_attempt_subjects_v788(UUID,UUID,UUID,UUID,JSONB),
    public.reserve_push_evaluator_attempt_subjects_v788(UUID,UUID,UUID,UUID,JSONB),
    public.record_push_evaluator_attempt_results_v788(UUID,UUID,UUID,UUID,UUID,TEXT,JSONB) TO qa_runtime;

COMMENT ON TABLE public.push_evaluator_quality_attempt_subjects IS
    'Exact pre-dispatch private-batch subjects; metadata only, immutable, no inferred legacy backfill or physical usage duplication';
COMMENT ON TABLE public.push_evaluator_quality_attempt_results IS
    'Validated stage-result membership over an exact reserved subject manifest; metadata only, not a copy of output or source';
