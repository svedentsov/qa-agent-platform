-- Retire the removed "Как улучшить" product contour at the storage boundary.
-- Historical migrations remain immutable; this forward-only cutover removes
-- advisory plans, remediation task execution and their database lineage.

SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

DO $assert_no_retired_remediation_runtime$
DECLARE
    remaining BIGINT;
BEGIN
    SELECT
        (SELECT count(*) FROM push_semantic_batches
          WHERE semantic_task_type = 'REMEDIATION_PLAN')
      + (SELECT count(*) FROM push_semantic_stage_attempts
          WHERE semantic_task_type = 'REMEDIATION_PLAN')
      + (SELECT count(*) FROM push_semantic_stage_results
          WHERE semantic_task_type = 'REMEDIATION_PLAN')
      + (SELECT count(*) FROM push_semantic_artifact_manifests
          WHERE semantic_task_type = 'REMEDIATION_PLAN')
      + (SELECT count(*) FROM push_semantic_budget_reservations
          WHERE semantic_task_type = 'REMEDIATION_PLAN')
      + (SELECT count(*) FROM push_evaluator_prompt_definitions
          WHERE task_type = 'REMEDIATION_PLAN')
      + (SELECT count(*) FROM push_semantic_finding_lineage)
      INTO remaining;

    IF remaining <> 0 THEN
        RAISE EXCEPTION
            'retired remediation runtime still contains % persisted rows',
            remaining
            USING ERRCODE = '23514';
    END IF;
END
$assert_no_retired_remediation_runtime$;

DO $rewrite_row_evaluation_guard_without_recommendation$
DECLARE
    source_definition TEXT;
    rewritten_definition TEXT;
BEGIN
    SELECT pg_get_functiondef(
        'guard_terminal_push_row_evaluation()'::REGPROCEDURE
    ) INTO source_definition;

    rewritten_definition := regexp_replace(
        source_definition,
        E'\\n[[:space:]]*OR NEW\\.recommendation_policy_version[[:space:]]+IS DISTINCT FROM OLD\\.recommendation_policy_version',
        '',
        'g'
    );
    IF rewritten_definition = source_definition
       OR lower(rewritten_definition) LIKE '%recommendation_policy_version%'
    THEN
        RAISE EXCEPTION
            'could not retire recommendation lineage from row guard';
    END IF;
    EXECUTE rewritten_definition;
END
$rewrite_row_evaluation_guard_without_recommendation$;

DO $rewrite_batch_promotion_without_improvement$
DECLARE
    source_definition TEXT;
    rewritten_definition TEXT;
BEGIN
    SELECT pg_get_functiondef(
        'promote_push_evaluation_batch(uuid)'::REGPROCEDURE
    ) INTO source_definition;

    rewritten_definition := replace(
        source_definition,
        E'        recommendation_policy_version,\n        improvement_plan_json, evaluation_fingerprint,',
        E'        evaluation_fingerprint,'
    );
    rewritten_definition := replace(
        rewritten_definition,
        E'           batch_payload #>> ''{context,recommendationPolicyVersion}'',\n           lineage.item -> ''improvementPlan'',\n',
        ''
    );
    rewritten_definition := replace(
        rewritten_definition,
        E'        rule_version, remediation_status,\n        remediation_reason_code, remediation_action_code,\n        remediation_target_fields, remediation_guidance,\n        remediation_constraints_json, requires_external_fact,\n        remediation_source, remediation_validation_status,\n        remediation_definition_version, created_at',
        E'        rule_version, created_at'
    );
    rewritten_definition := replace(
        rewritten_definition,
        E'           finding ->> ''ruleVersion'',\n           finding ->> ''remediationStatus'',\n           finding ->> ''remediationReasonCode'',\n           finding ->> ''remediationActionCode'',\n           finding -> ''remediationTargetFields'',\n           finding ->> ''remediationGuidance'',\n           finding -> ''remediationConstraints'',\n           (finding ->> ''requiresExternalFact'')::BOOLEAN,\n           finding ->> ''remediationSource'',\n           finding ->> ''remediationValidationStatus'',\n           finding ->> ''remediationDefinitionVersion'',',
        E'           finding ->> ''ruleVersion'','
    );

    IF rewritten_definition = source_definition
       OR lower(rewritten_definition) LIKE '%remediation%'
       OR lower(rewritten_definition) LIKE '%improvementplan%'
       OR lower(rewritten_definition) LIKE '%recommendationpolicy%'
       OR lower(rewritten_definition) LIKE '%requiresexternalfact%'
    THEN
        RAISE EXCEPTION
            'could not retire improvement fields from batch promotion';
    END IF;
    EXECUTE rewritten_definition;
END
$rewrite_batch_promotion_without_improvement$;

DO $rewrite_product_snapshot_without_improvement$
DECLARE
    source_definition TEXT;
    rewritten_definition TEXT;
BEGIN
    SELECT pg_get_functiondef(
        'push_quality_product_row_snapshots_v1(uuid,uuid,timestamp with time zone)'::REGPROCEDURE
    ) INTO source_definition;

    rewritten_definition := replace(
        source_definition,
        ', recommendation_policy_version text, improvement_plan_json jsonb',
        ''
    );
    rewritten_definition := replace(
        rewritten_definition,
        E'           evaluation.recommendation_policy_version::text,\n           evaluation.improvement_plan_json,\n',
        ''
    );
    IF rewritten_definition = source_definition
       OR lower(rewritten_definition) LIKE '%recommendation_policy_version%'
       OR lower(rewritten_definition) LIKE '%improvement_plan_json%'
    THEN
        RAISE EXCEPTION
            'could not retire improvement fields from product snapshot';
    END IF;

    DROP FUNCTION push_quality_product_row_snapshots_v1(
        UUID, UUID, TIMESTAMPTZ
    );
    EXECUTE rewritten_definition;
END
$rewrite_product_snapshot_without_improvement$;

DO $rewrite_semantic_budget_without_remediation$
DECLARE
    signature TEXT;
    source_definition TEXT;
    rewritten_definition TEXT;
BEGIN
    FOREACH signature IN ARRAY ARRAY[
        'public.reserve_push_semantic_budget_attempt(uuid,uuid,uuid,uuid,uuid,uuid,character varying,integer,integer)',
        'public.reserve_push_semantic_budget_attempt_schema_aware(uuid,uuid,uuid,uuid,uuid,uuid,character varying,integer,integer)'
    ] LOOP
        SELECT pg_get_functiondef(to_regprocedure(signature))
          INTO source_definition;
        rewritten_definition := replace(
            source_definition,
            ', row_remediation_calls integer',
            ''
        );
        rewritten_definition := regexp_replace(
            rewritten_definition,
            E',[[:space:]]*COUNT\\(reservation\\.attempt_id\\) FILTER \\(\\n[[:space:]]*WHERE reservation\\.row_evaluation_id = p_row_evaluation_id\\n[[:space:]]*AND reservation\\.semantic_task_type = ''REMEDIATION_PLAN''\\n[[:space:]]*\\)::INTEGER',
            '',
            'g'
        );
        rewritten_definition := regexp_replace(
            rewritten_definition,
            E'row_verifier_calls,[[:space:]]*row_remediation_calls,',
            'row_verifier_calls,',
            'g'
        );
        rewritten_definition := regexp_replace(
            rewritten_definition,
            E'[[:space:]]*WHEN p_semantic_task_type = ''REMEDIATION_PLAN''\\n[[:space:]]*AND row_remediation_calls >= 8\\n[[:space:]]*THEN ''REMEDIATION_CALL_BUDGET_EXHAUSTED''',
            '',
            'g'
        );
        rewritten_definition := regexp_replace(
            rewritten_definition,
            E'[[:space:]]*IF p_semantic_task_type = ''REMEDIATION_PLAN'' THEN\\n[[:space:]]*row_remediation_calls := row_remediation_calls \\+ 1;\\n[[:space:]]*END IF;',
            '',
            'g'
        );

        IF rewritten_definition = source_definition
           OR lower(rewritten_definition) LIKE '%remediation%'
        THEN
            RAISE EXCEPTION
                'could not retire remediation budget from %', signature;
        END IF;

        EXECUTE format('DROP FUNCTION %s', signature);
        EXECUTE rewritten_definition;
    END LOOP;

    PERFORM reconcile_application_security_definer_privileges();
END
$rewrite_semantic_budget_without_remediation$;

ALTER TABLE push_evaluation_findings
    DROP CONSTRAINT IF EXISTS chk_push_evaluation_findings_remediation_status,
    DROP CONSTRAINT IF EXISTS chk_push_evaluation_findings_remediation_contract,
    DROP COLUMN remediation_status,
    DROP COLUMN remediation_reason_code,
    DROP COLUMN remediation_action_code,
    DROP COLUMN remediation_target_fields,
    DROP COLUMN remediation_guidance,
    DROP COLUMN remediation_constraints_json,
    DROP COLUMN requires_external_fact,
    DROP COLUMN remediation_source,
    DROP COLUMN remediation_validation_status,
    DROP COLUMN remediation_definition_version;

ALTER TABLE push_row_evaluations
    DROP CONSTRAINT IF EXISTS chk_push_row_evaluations_remediation_plan,
    DROP COLUMN recommendation_policy_version,
    DROP COLUMN improvement_plan_json;

DROP TABLE push_semantic_finding_lineage;

ALTER TABLE push_semantic_stage_attempts
    DROP CONSTRAINT chk_push_semantic_stage_attempts_candidate,
    DROP CONSTRAINT chk_push_semantic_stage_attempts_task,
    ADD CONSTRAINT chk_push_semantic_stage_attempts_candidate
        CHECK (
            (semantic_task_type = 'FINDING_VERIFY' AND candidate_ref IS NOT NULL)
            OR (semantic_task_type <> 'FINDING_VERIFY' AND candidate_ref IS NULL)
        ),
    ADD CONSTRAINT chk_push_semantic_stage_attempts_task
        CHECK (semantic_task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY',
            'CONFIGURABLE_EVALUATOR_EXECUTE'
        ));

ALTER TABLE push_semantic_batches
    DROP CONSTRAINT chk_push_semantic_batches_task,
    ADD CONSTRAINT chk_push_semantic_batches_task
        CHECK (semantic_task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY',
            'CONFIGURABLE_EVALUATOR_EXECUTE'
        ));

ALTER TABLE push_semantic_stage_results
    DROP CONSTRAINT chk_push_semantic_stage_results_task,
    ADD CONSTRAINT chk_push_semantic_stage_results_task
        CHECK (semantic_task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY',
            'CONFIGURABLE_EVALUATOR_EXECUTE'
        ));

ALTER TABLE push_semantic_artifact_manifests
    DROP CONSTRAINT chk_push_semantic_artifact_manifest_task,
    ADD CONSTRAINT chk_push_semantic_artifact_manifest_task
        CHECK (
            semantic_task_type IS NULL
            OR semantic_task_type IN (
                'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
                'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY',
                'CONFIGURABLE_EVALUATOR_EXECUTE'
            )
        );

ALTER TABLE push_semantic_budget_reservations
    DROP CONSTRAINT chk_push_semantic_budget_task,
    ADD CONSTRAINT chk_push_semantic_budget_task
        CHECK (semantic_task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY',
            'CONFIGURABLE_EVALUATOR_EXECUTE'
        ));

ALTER TABLE push_evaluator_prompt_definitions
    DROP CONSTRAINT chk_push_evaluator_prompt_definition_task,
    ADD CONSTRAINT chk_push_evaluator_prompt_definition_task
        CHECK (task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY',
            'CONFIGURABLE_EVALUATOR_EXECUTE'
        ));

REVOKE ALL ON FUNCTION push_quality_product_row_snapshots_v1(
    UUID, UUID, TIMESTAMPTZ
) FROM PUBLIC;

DO $grant_retained_product_snapshot$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT EXECUTE ON FUNCTION push_quality_product_row_snapshots_v1(
            UUID, UUID, TIMESTAMPTZ
        ) TO qa_runtime;
    END IF;
END
$grant_retained_product_snapshot$;

DO $assert_improvement_and_remediation_retired$
BEGIN
    IF to_regclass('public.push_semantic_finding_lineage') IS NOT NULL
       OR EXISTS (
           SELECT 1
             FROM information_schema.columns
            WHERE table_schema = 'public'
              AND table_name IN (
                  'push_row_evaluations',
                  'push_evaluation_findings'
              )
              AND (
                  column_name IN (
                      'recommendation_policy_version',
                      'improvement_plan_json',
                      'requires_external_fact'
                  )
                  OR column_name LIKE 'remediation\_%' ESCAPE '\'
              )
       )
       OR EXISTS (
           SELECT 1
             FROM pg_constraint
            WHERE pg_get_constraintdef(oid) LIKE '%REMEDIATION_PLAN%'
       )
       OR EXISTS (
           SELECT 1
             FROM pg_proc
            WHERE pronamespace = 'public'::REGNAMESPACE
              AND proname IN (
                  'guard_terminal_push_row_evaluation',
                  'promote_push_evaluation_batch',
                  'push_quality_product_row_snapshots_v1',
                  'reserve_push_semantic_budget_attempt',
                  'reserve_push_semantic_budget_attempt_schema_aware'
              )
              AND lower(pg_get_functiondef(oid)) ~
                  '(remediation|improvement_plan|recommendation_policy)'
       )
    THEN
        RAISE EXCEPTION
            'push improvement and remediation storage remains after V589';
    END IF;
END
$assert_improvement_and_remediation_retired$;
