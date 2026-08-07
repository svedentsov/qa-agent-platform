-- Profile-v2 stores immutable task bindings rather than evaluator bindings.
-- Bridge only a complete five-task set.  Draft task versions retain their
-- original UUID/version; built-ins get a deterministic identity derived from
-- all immutable prompt, rubric, schema and model-binding metadata.

WITH v2_task_bindings AS (
    SELECT
        binding.project_id,
        binding.profile_id,
        profile.version AS profile_version,
        binding.published_at,
        task.task_type AS evaluator_code,
        CASE task.task_type
            WHEN 'CLAIM_EXTRACT' THEN 'CONTENT_CLAIMS'
            WHEN 'LANGUAGE_RELATION_EVALUATE' THEN 'LANGUAGE'
            WHEN 'TONE_SAFETY_CLASSIFY' THEN 'SAFETY'
            WHEN 'FINDING_VERIFY' THEN 'VERIFICATION'
            WHEN 'REMEDIATION_PLAN' THEN 'REMEDIATION'
        END AS family_code,
        task.task_type,
        CASE task.source_type
            WHEN 'DRAFT_VERSION' THEN task.task_profile_version_id
            WHEN 'BUILT_IN' THEN (
                substr(md5(
                    'pcqg-e9-v2-built-in-task-binding|' || binding.project_id::text
                    || '|' || binding.profile_id::text || '|' || task.task_type
                    || '|' || task.built_in_prompt_version || '|' || task.prompt_digest
                    || '|' || task.rubric_digest || '|' || task.output_schema_digest
                    || '|' || task.model_binding_version
                ), 1, 8)
                || '-' || substr(md5(
                    'pcqg-e9-v2-built-in-task-binding|' || binding.project_id::text
                    || '|' || binding.profile_id::text || '|' || task.task_type
                    || '|' || task.built_in_prompt_version || '|' || task.prompt_digest
                    || '|' || task.rubric_digest || '|' || task.output_schema_digest
                    || '|' || task.model_binding_version
                ), 9, 4)
                || '-' || substr(md5(
                    'pcqg-e9-v2-built-in-task-binding|' || binding.project_id::text
                    || '|' || binding.profile_id::text || '|' || task.task_type
                    || '|' || task.built_in_prompt_version || '|' || task.prompt_digest
                    || '|' || task.rubric_digest || '|' || task.output_schema_digest
                    || '|' || task.model_binding_version
                ), 13, 4)
                || '-' || substr(md5(
                    'pcqg-e9-v2-built-in-task-binding|' || binding.project_id::text
                    || '|' || binding.profile_id::text || '|' || task.task_type
                    || '|' || task.built_in_prompt_version || '|' || task.prompt_digest
                    || '|' || task.rubric_digest || '|' || task.output_schema_digest
                    || '|' || task.model_binding_version
                ), 17, 4)
                || '-' || substr(md5(
                    'pcqg-e9-v2-built-in-task-binding|' || binding.project_id::text
                    || '|' || binding.profile_id::text || '|' || task.task_type
                    || '|' || task.built_in_prompt_version || '|' || task.prompt_digest
                    || '|' || task.rubric_digest || '|' || task.output_schema_digest
                    || '|' || task.model_binding_version
                ), 21, 12)
            )::uuid
        END AS evaluator_version_id,
        COALESCE(task.prompt_version_number, 1) AS evaluator_version,
        encode(digest(
            'pcqg-e9-v2-task-binding-definition-v1' || E'\n'
            || task.task_type || E'\n' || task.source_type || E'\n'
            || COALESCE(task.task_profile_version_id::text, '') || E'\n'
            || COALESCE(task.prompt_version_number::text, '') || E'\n'
            || COALESCE(task.built_in_prompt_version, '') || E'\n'
            || task.prompt_digest || E'\n' || task.safety_envelope_version || E'\n'
            || task.rubric_version || E'\n' || task.rubric_digest || E'\n'
            || task.output_schema_version || E'\n' || task.output_schema_digest || E'\n'
            || task.model_binding_version || E'\n'
            || task.quality_state_at_publication,
            'sha256'
        ), 'hex') AS definition_digest
    FROM push_evaluation_profile_version_bindings binding
    JOIN push_evaluation_profiles profile
      ON profile.id = binding.profile_id
     AND profile.project_id = binding.project_id
    JOIN push_evaluation_profile_version_task_bindings task
      ON task.profile_id = binding.profile_id
     AND task.project_id = binding.project_id
    WHERE binding.profile_schema_version = 'push-evaluation-profile-v2'
      AND task.task_type IN (
          'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
          'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY', 'REMEDIATION_PLAN'
      )
      AND (
          task.source_type = 'DRAFT_VERSION'
          AND task.task_profile_version_id IS NOT NULL
          AND task.prompt_version_number IS NOT NULL
          OR task.source_type = 'BUILT_IN'
          AND task.built_in_prompt_version IS NOT NULL
      )
), exact_profiles AS (
    SELECT
        project_id,
        profile_id,
        profile_version,
        MAX(published_at) AS published_at,
        jsonb_agg(
            jsonb_build_object(
                'evaluatorCode', evaluator_code,
                'familyCode', family_code,
                'taskType', task_type,
                'evaluatorVersionId', evaluator_version_id::text,
                'evaluatorVersion', evaluator_version,
                'definitionDigest', definition_digest
            ) ORDER BY evaluator_code
        ) AS evaluator_bindings_json,
        string_agg(
            evaluator_code || ':' || task_type,
            E'\n' ORDER BY evaluator_code
        ) AS plan_lines
    FROM v2_task_bindings
    GROUP BY project_id, profile_id, profile_version
    HAVING COUNT(*) = 5
       AND COUNT(DISTINCT evaluator_code) = 5
)
INSERT INTO push_evaluator_profile_v4_publications (
    id, project_id, profile_id, profile_version, publication_version,
    evaluator_bindings_json, execution_plan_digest, published_by, published_at
)
SELECT
    (
        substr(md5('pcqg-e9-v2-task-lineage-backfill|' || profile_id::text), 1, 8)
        || '-' || substr(md5('pcqg-e9-v2-task-lineage-backfill|' || profile_id::text), 9, 4)
        || '-' || substr(md5('pcqg-e9-v2-task-lineage-backfill|' || profile_id::text), 13, 4)
        || '-' || substr(md5('pcqg-e9-v2-task-lineage-backfill|' || profile_id::text), 17, 4)
        || '-' || substr(md5('pcqg-e9-v2-task-lineage-backfill|' || profile_id::text), 21, 12)
    )::uuid,
    project_id,
    profile_id,
    profile_version,
    'push-evaluator-profile-v4-publication-v1',
    evaluator_bindings_json,
    encode(digest(
        'push-packaged-evaluator-registry-v1' || E'\n' || plan_lines,
        'sha256'
    ), 'hex'),
    'pcqg-e9-v2-task-lineage-backfill',
    published_at
FROM exact_profiles
ON CONFLICT (project_id, profile_id, profile_version) DO NOTHING;

COMMENT ON TABLE push_evaluator_profile_v4_publications IS
    'Append-only v4 evaluator binding and execution-plan lineage; v2 bridge retains exact task lineage and derives built-in identities only from immutable publication metadata.';
