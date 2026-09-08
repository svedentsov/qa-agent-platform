-- One read-only binding source for the existing single-attempt/member/usage
-- authorities. This view does not authorize a provider call or publish a check.
CREATE VIEW push_semantic_evaluator_bindings_v783 AS
SELECT run.project_id,run.id AS run_id,'PROFILE_PUBLICATION'::TEXT AS binding_source,
       publication.evaluator_bindings_json
  FROM push_evaluation_runs run
  JOIN push_evaluator_profile_publications publication ON publication.project_id=run.project_id
       AND publication.profile_id=run.profile_id AND publication.profile_version=run.profile_version
 WHERE run.evaluator_test_run_id IS NULL
UNION ALL
SELECT run.project_id,run.id,'EVALUATOR_VERSION_TEST'::TEXT,diagnostic.execution_material->'bindings'
  FROM push_evaluation_runs run
  JOIN push_evaluator_test_runs diagnostic ON diagnostic.project_id=run.project_id AND diagnostic.id=run.evaluator_test_run_id
 WHERE diagnostic.id=run.id AND run.profile_id IS NULL AND run.profile_version IS NULL
   AND diagnostic.item_count BETWEEN 1 AND 20
   AND jsonb_array_length(diagnostic.execution_material->'bindings')=1
   AND diagnostic.dependency_snapshot->>'mechanism'='LLM'
   AND diagnostic.dependency_fingerprint=run.config_fingerprint
   AND run.input_snapshot_json #> '{evaluatorTestRuntime,material}'=diagnostic.execution_material
   AND run.input_snapshot_json #> '{evaluatorTestRuntime,dependencies}'=diagnostic.dependency_snapshot;

-- Rebind only the existing single-evaluator authorities. Shared-call admission
-- remains publication-only; diagnostics cannot invent a multi-member call.
DO $diagnostic_semantic_membership$
DECLARE
    signature REGPROCEDURE;
    definition TEXT;
    old_join TEXT := 'JOIN push_evaluator_profile_publications publication[[:space:]]+ON publication.project_id = run.project_id[[:space:]]+AND publication.profile_id = run.profile_id[[:space:]]+AND publication.profile_version = run.profile_version';
    new_join TEXT := 'JOIN public.push_semantic_evaluator_bindings_v783 publication ON publication.project_id=run.project_id AND publication.run_id=run.id';
BEGIN
    FOREACH signature IN ARRAY ARRAY[
        'public.validate_push_semantic_attempt_evaluator_identity_v753()'::REGPROCEDURE,
        'public.validate_push_evaluator_quality_attempt_member()'::REGPROCEDURE
    ] LOOP
        SELECT pg_get_functiondef(signature) INTO definition;
        IF definition !~ old_join THEN RAISE EXCEPTION 'Single-evaluator binding authority is not at the expected pre-V783 definition'; END IF;
        definition := regexp_replace(definition,old_join,new_join,'g');
        IF signature='public.validate_push_semantic_attempt_evaluator_identity_v753()'::REGPROCEDURE THEN
            IF position('IF NEW.semantic_task_type = ''CONFIGURABLE_EVALUATOR_EXECUTE'' THEN' IN definition)=0 THEN
                RAISE EXCEPTION 'Semantic attempt task boundary is unavailable';
            END IF;
            definition := replace(definition,'IF NEW.semantic_task_type = ''CONFIGURABLE_EVALUATOR_EXECUTE'' THEN',$single_diagnostic$
    IF NEW.semantic_task_type = 'CONFIGURABLE_EVALUATOR_EXECUTE' THEN
        IF NEW.evaluator_version_id IS NULL AND EXISTS (
            SELECT 1 FROM public.push_evaluation_runs run WHERE run.id=NEW.run_id AND run.project_id=NEW.project_id
                AND run.evaluator_test_run_id IS NOT NULL
        ) THEN RAISE EXCEPTION 'Diagnostic attempt requires one exact evaluator identity' USING ERRCODE='23514'; END IF;
$single_diagnostic$);
        END IF;
        EXECUTE definition;
    END LOOP;
END
$diagnostic_semantic_membership$;

REVOKE ALL ON TABLE push_semantic_evaluator_bindings_v783 FROM PUBLIC;
DO $diagnostic_binding_acl$
DECLARE protected_role TEXT;
BEGIN
    FOREACH protected_role IN ARRAY ARRAY['qa_runtime','qa_audit_query','qa_audit_retention','qa_audit_retention_operator'] LOOP
        IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname=protected_role) THEN
            EXECUTE format('REVOKE ALL ON TABLE push_semantic_evaluator_bindings_v783 FROM %I',protected_role);
        END IF;
    END LOOP;
    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
        GRANT SELECT ON TABLE push_semantic_evaluator_bindings_v783 TO qa_runtime;
    END IF;
END
$diagnostic_binding_acl$;
