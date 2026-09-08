-- Immutable safe output projection; no input, capability, hash, oracle or provider messages.
-- Historical attempts remain explicitly unavailable; never copy a mutable row verdict.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE FUNCTION public.valid_push_evaluator_attempt_value_v789(p_value JSONB)
RETURNS BOOLEAN LANGUAGE plpgsql IMMUTABLE SECURITY INVOKER SET search_path = pg_catalog, pg_temp AS $$
DECLARE evidence JSONB; expected_reason TEXT; negative BOOLEAN; numeric_result BOOLEAN;
BEGIN
    IF p_value IS NULL OR jsonb_typeof(p_value) IS DISTINCT FROM 'object'
        OR (SELECT array_agg(key ORDER BY key) FROM jsonb_object_keys(p_value) key) IS DISTINCT FROM
            ARRAY['abstainReason','evidence','outcome','outputSchemaVersion','rationaleCode','rawScore','reason','reasonCode']
        OR jsonb_typeof(p_value->'evidence') IS DISTINCT FROM 'array' THEN RETURN FALSE; END IF;
    numeric_result := p_value->>'outputSchemaVersion'='configurable-evaluator-score-v2';
    IF numeric_result THEN
        IF jsonb_typeof(p_value->'rawScore') IS DISTINCT FROM 'number'
            OR (p_value->>'rawScore')::numeric NOT BETWEEN 0 AND 1
            OR jsonb_typeof(p_value->'reason') IS DISTINCT FROM 'string'
            OR length(btrim(p_value->>'reason')) NOT BETWEEN 1 AND 1000
            OR length(p_value->>'reason')>1000
            OR p_value->'outcome' <> 'null'::jsonb OR p_value->'reasonCode' <> 'null'::jsonb
            OR p_value->'rationaleCode' <> 'null'::jsonb OR p_value->'abstainReason' <> 'null'::jsonb
            OR jsonb_array_length(p_value->'evidence')>4 THEN RETURN FALSE; END IF;
    ELSIF p_value->>'outputSchemaVersion'='configurable-evaluator-v1' THEN
        IF p_value->'rawScore' <> 'null'::jsonb OR p_value->'reason' <> 'null'::jsonb
            OR p_value->>'outcome' IS NULL
            OR p_value->>'outcome' NOT IN ('COMPLIANT','MINOR_DEVIATION','MAJOR_DEVIATION','VIOLATION','REVIEW','ABSTAIN')
            OR jsonb_array_length(p_value->'evidence')>1 THEN RETURN FALSE; END IF;
        expected_reason := CASE p_value->>'outcome'
            WHEN 'COMPLIANT' THEN 'RULE_COMPLIANT' WHEN 'MINOR_DEVIATION' THEN 'MINOR_DEVIATION_OBSERVED'
            WHEN 'MAJOR_DEVIATION' THEN 'MAJOR_DEVIATION_OBSERVED' WHEN 'VIOLATION' THEN 'RULE_VIOLATION_OBSERVED'
            WHEN 'REVIEW' THEN 'MANUAL_REVIEW_REQUIRED' END;
        IF p_value->>'reasonCode' IS DISTINCT FROM expected_reason THEN RETURN FALSE; END IF;
        negative := p_value->>'outcome' IN ('MINOR_DEVIATION','MAJOR_DEVIATION','VIOLATION');
        IF p_value->>'outcome'='ABSTAIN' THEN
            IF p_value->>'abstainReason' IS NULL
                OR p_value->>'abstainReason' NOT IN ('INSUFFICIENT_CONTEXT','AMBIGUOUS_INPUT','OUT_OF_DOMAIN')
                OR jsonb_array_length(p_value->'evidence')<>0 OR p_value->'rationaleCode'<>'null'::jsonb
                THEN RETURN FALSE; END IF;
        ELSE
            IF p_value->'abstainReason'<>'null'::jsonb THEN RETURN FALSE; END IF;
            IF NOT negative AND (jsonb_array_length(p_value->'evidence')<>0 OR p_value->'rationaleCode'<>'null'::jsonb)
                THEN RETURN FALSE; END IF;
            IF negative AND ((jsonb_array_length(p_value->'evidence')=0) IS DISTINCT FROM (p_value->'rationaleCode'='null'::jsonb))
                THEN RETURN FALSE; END IF;
        END IF;
        IF p_value->'rationaleCode'<>'null'::jsonb AND p_value->>'rationaleCode' NOT IN
            ('DIRECT_RULE_EVIDENCE','CROSS_FIELD_RULE_EVIDENCE','REFERENCE_BOUND_RULE_EVIDENCE','CONTEXT_BOUND_RULE_EVIDENCE')
            THEN RETURN FALSE; END IF;
    ELSE RETURN FALSE;
    END IF;
    IF (SELECT count(DISTINCT value) FROM jsonb_array_elements(p_value->'evidence'))
        <>jsonb_array_length(p_value->'evidence') THEN RETURN FALSE; END IF;
    FOR evidence IN SELECT value FROM jsonb_array_elements(p_value->'evidence') LOOP
        IF jsonb_typeof(evidence) IS DISTINCT FROM 'object'
            OR (SELECT array_agg(key ORDER BY key) FROM jsonb_object_keys(evidence) key) IS DISTINCT FROM
                ARRAY['endCodePoint','field','occurrence','quote','startCodePoint']
            OR evidence->>'field' IS NULL OR evidence->>'field' NOT IN ('title','description','insight_title','insight_description')
            OR jsonb_typeof(evidence->'quote') IS DISTINCT FROM 'string'
            OR length(btrim(evidence->>'quote'))<1 THEN RETURN FALSE; END IF;
        IF numeric_result THEN
            IF jsonb_typeof(evidence->'occurrence') IS DISTINCT FROM 'number'
                OR (evidence->>'occurrence') !~ '^[0-9]+$' OR (evidence->>'occurrence')::integer NOT BETWEEN 1 AND 32
                OR evidence->'startCodePoint'<>'null'::jsonb OR evidence->'endCodePoint'<>'null'::jsonb
                OR length(evidence->>'quote')>1024 THEN RETURN FALSE; END IF;
        ELSE
            IF evidence->'occurrence'<>'null'::jsonb
                OR jsonb_typeof(evidence->'startCodePoint') IS DISTINCT FROM 'number'
                OR jsonb_typeof(evidence->'endCodePoint') IS DISTINCT FROM 'number'
                OR (evidence->>'startCodePoint') !~ '^[0-9]+$' OR (evidence->>'endCodePoint') !~ '^[0-9]+$'
                OR (evidence->>'startCodePoint')::integer<0 OR (evidence->>'endCodePoint')::integer>32768
                OR (evidence->>'startCodePoint')::integer >= (evidence->>'endCodePoint')::integer
                OR length(evidence->>'quote')>512 THEN RETURN FALSE; END IF;
        END IF;
    END LOOP;
    RETURN TRUE;
EXCEPTION WHEN data_exception THEN RETURN FALSE;
END;
$$;

CREATE TABLE public.push_evaluator_quality_attempt_result_values (
    project_id UUID NOT NULL,
    run_id UUID NOT NULL,
    attempt_id UUID NOT NULL,
    stage_result_id UUID NOT NULL REFERENCES public.push_semantic_stage_results(id) ON DELETE RESTRICT,
    values_json JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY(project_id,run_id,attempt_id),
    FOREIGN KEY(project_id,run_id,attempt_id)
        REFERENCES public.push_evaluator_quality_attempt_results(project_id,run_id,attempt_id) ON DELETE RESTRICT,
    CHECK(jsonb_typeof(values_json)='array' AND jsonb_array_length(values_json) BETWEEN 1 AND 8)
);

CREATE FUNCTION public.guard_push_evaluator_attempt_values_v789()
RETURNS trigger LANGUAGE plpgsql SECURITY INVOKER SET search_path = pg_catalog, pg_temp AS $$
DECLARE expected JSONB; supplied JSONB; schema_version TEXT; item JSONB;
BEGIN
    SELECT jsonb_agg(jsonb_build_object('evaluatorCode',member->>'evaluatorCode','itemRef',member->>'itemRef')
               ORDER BY member->>'itemRef' COLLATE "C"), result.output_schema_version INTO expected,schema_version
    FROM public.push_evaluator_quality_attempt_results binding
    JOIN public.push_evaluator_quality_attempt_subjects subjects ON subjects.project_id=binding.project_id
        AND subjects.run_id=binding.run_id AND subjects.attempt_id=binding.attempt_id AND subjects.subjects_json=binding.members_json
    JOIN public.push_semantic_stage_results result ON result.id=binding.stage_result_id
        AND result.project_id=binding.project_id AND result.run_id=binding.run_id AND result.stage_attempt_id=binding.attempt_id
        AND result.semantic_batch_id=subjects.semantic_batch_id AND result.output_fingerprint=binding.output_fingerprint
    CROSS JOIN LATERAL jsonb_array_elements(binding.members_json) member
    WHERE binding.project_id=NEW.project_id AND binding.run_id=NEW.run_id AND binding.attempt_id=NEW.attempt_id
        AND binding.stage_result_id=NEW.stage_result_id
    GROUP BY result.output_schema_version;
    IF NOT FOUND OR expected IS NULL THEN
        RAISE EXCEPTION 'Attempt values lack exact stage-result authority' USING ERRCODE='23514'; END IF;
    FOR item IN SELECT value FROM jsonb_array_elements(NEW.values_json) LOOP
        IF jsonb_typeof(item) IS DISTINCT FROM 'object'
            OR (SELECT array_agg(key ORDER BY key) FROM jsonb_object_keys(item) key) IS DISTINCT FROM ARRAY['evaluatorCode','itemRef','value']
            OR jsonb_typeof(item->'evaluatorCode') IS DISTINCT FROM 'string' OR jsonb_typeof(item->'itemRef') IS DISTINCT FROM 'string'
            OR NOT public.valid_push_evaluator_attempt_value_v789(item->'value')
            OR item->'value'->>'outputSchemaVersion' IS DISTINCT FROM schema_version THEN
            RAISE EXCEPTION 'Attempt values violate safe output schema' USING ERRCODE='23514'; END IF;
    END LOOP;
    SELECT jsonb_agg(jsonb_build_object('evaluatorCode',value->>'evaluatorCode','itemRef',value->>'itemRef')
        ORDER BY value->>'itemRef' COLLATE "C") INTO supplied FROM jsonb_array_elements(NEW.values_json);
    IF supplied IS DISTINCT FROM expected THEN
        RAISE EXCEPTION 'Attempt values differ from exact result membership' USING ERRCODE='23514'; END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_evaluator_attempt_values_validate BEFORE INSERT
    ON public.push_evaluator_quality_attempt_result_values FOR EACH ROW
    EXECUTE FUNCTION public.guard_push_evaluator_attempt_values_v789();

CREATE FUNCTION public.record_push_evaluator_attempt_values_v789(
    p_project UUID,p_run UUID,p_attempt UUID,p_result UUID,p_values JSONB
) RETURNS INTEGER LANGUAGE plpgsql SECURITY INVOKER SET search_path = pg_catalog, pg_temp AS $$
DECLARE supplied JSONB; existing public.push_evaluator_quality_attempt_result_values%ROWTYPE;
BEGIN
    IF p_values IS NULL OR jsonb_typeof(p_values)<>'array' OR jsonb_array_length(p_values) NOT BETWEEN 1 AND 8 THEN
        RAISE EXCEPTION 'Attempt values count is invalid' USING ERRCODE='23514'; END IF;
    PERFORM 1 FROM public.push_evaluator_quality_attempt_subjects WHERE project_id=p_project AND run_id=p_run
        AND attempt_id=p_attempt FOR UPDATE;
    IF NOT FOUND THEN RAISE EXCEPTION 'Attempt values scope is unavailable' USING ERRCODE='23514'; END IF;
    SELECT jsonb_agg(value ORDER BY value->>'itemRef' COLLATE "C") INTO supplied FROM jsonb_array_elements(p_values);
    SELECT * INTO existing FROM public.push_evaluator_quality_attempt_result_values
        WHERE project_id=p_project AND run_id=p_run AND attempt_id=p_attempt;
    IF FOUND THEN
        IF existing.stage_result_id IS DISTINCT FROM p_result OR existing.values_json IS DISTINCT FROM supplied THEN
            RAISE EXCEPTION 'Attempt values replay mismatch' USING ERRCODE='23514'; END IF;
    ELSE
        INSERT INTO public.push_evaluator_quality_attempt_result_values(project_id,run_id,attempt_id,stage_result_id,values_json)
            VALUES(p_project,p_run,p_attempt,p_result,supplied);
    END IF;
    RETURN jsonb_array_length(supplied);
END;
$$;

CREATE TRIGGER trg_push_evaluator_attempt_values_append_only BEFORE UPDATE OR DELETE
    ON public.push_evaluator_quality_attempt_result_values FOR EACH ROW EXECUTE FUNCTION public.reject_pushquality_append_only_mutation();
CREATE TRIGGER trg_push_evaluator_attempt_values_no_truncate BEFORE TRUNCATE
    ON public.push_evaluator_quality_attempt_result_values FOR EACH STATEMENT EXECUTE FUNCTION public.reject_pushquality_append_only_mutation();
REVOKE ALL ON public.push_evaluator_quality_attempt_result_values FROM PUBLIC,qa_runtime;
GRANT SELECT,INSERT ON public.push_evaluator_quality_attempt_result_values TO qa_runtime;
REVOKE ALL ON FUNCTION public.valid_push_evaluator_attempt_value_v789(JSONB),public.guard_push_evaluator_attempt_values_v789(),
    public.record_push_evaluator_attempt_values_v789(UUID,UUID,UUID,UUID,JSONB) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.valid_push_evaluator_attempt_value_v789(JSONB),public.guard_push_evaluator_attempt_values_v789(),
    public.record_push_evaluator_attempt_values_v789(UUID,UUID,UUID,UUID,JSONB) TO qa_runtime;
