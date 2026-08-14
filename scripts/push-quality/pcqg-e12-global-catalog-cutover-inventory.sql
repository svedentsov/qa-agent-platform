\set ON_ERROR_STOP on

-- PCQG-E12-01 authoritative, non-mutating inventory.
-- Run with:
--   psql -v ON_ERROR_STOP=1 -P pager=off -f scripts/push-quality/pcqg-e12-global-catalog-cutover-inventory.sql

BEGIN TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY;

\echo === E12_DATABASE_HEAD ===
SELECT version, description, success, installed_on
FROM flyway_schema_history
WHERE success
ORDER BY installed_rank DESC
LIMIT 1;

\echo === E12_GLOBAL_CATALOG ===
SELECT count(*) AS definitions,
       count(*) FILTER (WHERE lifecycle_state = 'ACTIVE') AS active,
       count(*) FILTER (WHERE current_version_id = production_version_id) AS labels_equal,
       count(*) FILTER (
           WHERE current_version_id IS NULL OR production_version_id IS NULL
       ) AS missing_labels
FROM push_evaluator_template_definitions;

SELECT count(*) AS versions,
       count(*) FILTER (
           WHERE runtime_configuration_json #>> '{output,schemaVersion}' =
                 'configurable-evaluator-score-v2'
       ) AS numeric_v2,
       count(*) FILTER (
           WHERE runtime_configuration_json #>> '{output,scoreScale,mode}' = 'BINARY'
       ) AS binary,
       count(*) FILTER (
           WHERE runtime_configuration_json #>> '{output,scoreScale,mode}' = 'CONTINUOUS'
       ) AS continuous
FROM push_evaluator_template_versions;

\echo === E12_PROJECT_STORAGE ===
SELECT ownership_kind, lifecycle_state, count(*)
FROM push_evaluator_definitions
GROUP BY ownership_kind, lifecycle_state
ORDER BY ownership_kind, lifecycle_state;

SELECT 'push_evaluator_definitions' AS object_name, count(*) AS row_count
FROM push_evaluator_definitions
UNION ALL
SELECT 'push_evaluator_definition_events', count(*)
FROM push_evaluator_definition_events
UNION ALL
SELECT 'push_evaluator_prompt_definitions', count(*)
FROM push_evaluator_prompt_definitions
UNION ALL
SELECT 'push_evaluator_prompt_versions', count(*)
FROM push_evaluator_prompt_versions
UNION ALL
SELECT 'push_evaluator_prompt_artifacts', count(*)
FROM push_evaluator_prompt_artifacts
ORDER BY object_name;

SELECT count(*) AS prompt_versions,
       count(*) FILTER (WHERE source_template_version_id IS NOT NULL) AS lineaged,
       count(*) FILTER (WHERE source_template_version_id IS NULL) AS unlineaged
FROM push_evaluator_prompt_versions;

\echo === E12_GLOBAL_TO_PROJECT_ALIGNMENT ===
WITH global_current AS (
    SELECT definition.evaluator_code,
           version.id AS global_version_id,
           version.prompt_digest AS global_prompt_digest,
           version.runtime_configuration_json AS global_runtime
    FROM push_evaluator_template_definitions definition
    JOIN push_evaluator_template_versions version
      ON version.id = definition.current_version_id
), project_current AS (
    SELECT definition.project_id,
           definition.evaluator_code,
           version.id AS project_version_id,
           version.source_template_version_id,
           version.prompt_digest,
           version.runtime_configuration_json
    FROM push_evaluator_prompt_definitions definition
    JOIN push_evaluator_prompt_versions version
      ON version.id = definition.current_version_id
)
SELECT count(*) FILTER (WHERE global.evaluator_code IS NOT NULL) AS global_code_rows,
       count(*) FILTER (
           WHERE project.prompt_digest = global.global_prompt_digest
       ) AS prompt_matches_global_current,
       count(*) FILTER (
           WHERE project.source_template_version_id = global.global_version_id
       ) AS source_is_global_current,
       count(*) FILTER (
           WHERE project.runtime_configuration_json #- '{inputs}' =
                 global.global_runtime #- '{inputs}'
       ) AS runtime_without_inputs_equal
FROM project_current project
LEFT JOIN global_current global USING (evaluator_code);

WITH global_current AS (
    SELECT definition.evaluator_code,
           version.id AS global_version_id,
           version.version_number AS global_version,
           version.prompt_digest AS global_prompt_digest
    FROM push_evaluator_template_definitions definition
    JOIN push_evaluator_template_versions version
      ON version.id = definition.current_version_id
), project_current AS (
    SELECT definition.project_id,
           definition.evaluator_code,
           version.id AS project_version_id,
           version.version_number AS project_version,
           version.source_template_version_id,
           version.prompt_digest,
           version.prompt_artifact_id
    FROM push_evaluator_prompt_definitions definition
    JOIN push_evaluator_prompt_versions version
      ON version.id = definition.current_version_id
)
SELECT project.project_id,
       project.evaluator_code,
       global.global_version_id,
       global.global_version,
       global.global_prompt_digest,
       project.project_version_id,
       project.project_version,
       project.prompt_digest AS project_prompt_digest,
       project.prompt_artifact_id
FROM project_current project
JOIN global_current global USING (evaluator_code)
WHERE project.prompt_digest <> global.global_prompt_digest
ORDER BY project.evaluator_code, project.project_id;

\echo === E12_CANONICAL_GLOBAL_SELECTION ===
SELECT definition.evaluator_code,
       definition.family_code,
       definition.current_version_id AS canonical_version_id,
       version.version_number AS canonical_version,
       version.content_digest,
       version.prompt_digest,
       version.runtime_configuration_json #>> '{output,scoreScale,mode}' AS score_mode,
       CASE
           WHEN definition.evaluator_code = 'TOV_HEALTH_FACT_GROUNDING'
               THEN 'CREATE_REVIEWED_GLOBAL_SUCCESSOR_FROM_ACTIVE_PROJECT_CORRECTION'
           ELSE 'KEEP_EXACT_GLOBAL_CURRENT_VERSION'
       END AS cutover_action
FROM push_evaluator_template_definitions definition
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
ORDER BY definition.evaluator_code;

\echo === E12_PROJECT_OWNED_DECISIONS ===
SELECT definition.project_id,
       definition.evaluator_code,
       definition.family_code,
       definition.lifecycle_state,
       prompt.current_version_id,
       version.version_number,
       version.prompt_digest,
       version.runtime_configuration_json #>> '{output,schemaVersion}' AS runtime_schema,
       version.runtime_configuration_json #>> '{output,scoreScale,mode}' AS score_mode,
       CASE
           WHEN definition.lifecycle_state = 'ACTIVE'
               THEN 'PROMOTE_CURRENT_AS_NEW_GLOBAL_DEFINITION'
           ELSE 'DELETE_UNUSED_DRAFT'
       END AS cutover_action
FROM push_evaluator_definitions definition
LEFT JOIN push_evaluator_prompt_definitions prompt
  USING (project_id, evaluator_code)
LEFT JOIN push_evaluator_prompt_versions version
  ON version.id = prompt.current_version_id
WHERE definition.ownership_kind = 'PROJECT'
ORDER BY definition.project_id, definition.evaluator_code;

\echo === E12_PROFILE_BINDING_REMAP ===
WITH binding AS (
    SELECT publication.id AS publication_id,
           publication.project_id,
           publication.profile_id,
           publication.profile_version,
           element ->> 'evaluatorCode' AS evaluator_code,
           (element ->> 'evaluatorVersionId')::uuid AS evaluator_version_id
    FROM push_evaluator_profile_publications publication
    CROSS JOIN LATERAL jsonb_array_elements(
        publication.evaluator_bindings_json
    ) element
), resolved AS (
    SELECT binding.*,
           version.source_template_version_id
    FROM binding
    JOIN push_evaluator_prompt_versions version
      ON version.id = binding.evaluator_version_id
)
SELECT count(DISTINCT publication_id) AS publications,
       count(*) AS bindings,
       count(DISTINCT evaluator_version_id) AS distinct_project_versions,
       count(*) FILTER (
           WHERE source_template_version_id IS NOT NULL
       ) AS exact_lineage_remaps,
       count(*) FILTER (
           WHERE source_template_version_id IS NULL
       ) AS explicit_code_decision_remaps,
       count(DISTINCT publication_id) FILTER (
           WHERE source_template_version_id IS NULL
       ) AS publications_with_explicit_decisions
FROM resolved;

SELECT availability_status, profile_schema_version, count(*)
FROM push_evaluation_profile_version_bindings
GROUP BY availability_status, profile_schema_version
ORDER BY availability_status, profile_schema_version;

\echo === E12_RUN_PURGE_SCOPE ===
SELECT count(*) AS runs,
       count(*) FILTER (WHERE input_snapshot_json IS NOT NULL) AS with_snapshot,
       count(*) FILTER (
           WHERE status IN ('COMPLETED', 'PARTIAL', 'FAILED', 'CANCELLED')
       ) AS terminal
FROM push_evaluation_runs;

SELECT count(*) AS attempts,
       count(DISTINCT prompt_version) AS prompt_version_tokens
FROM push_semantic_stage_attempts;

SELECT count(*) AS exchanges,
       count(*) FILTER (WHERE response_text IS NOT NULL) AS with_response,
       count(DISTINCT prompt_version) AS prompt_version_tokens
FROM push_semantic_llm_exchanges;

\echo === E12_FOREIGN_KEY_EDGES ===
SELECT constraint_data.conname,
       constraint_data.child_table,
       string_agg(child_attribute.attname, ',' ORDER BY child_key.ord) AS child_columns,
       constraint_data.parent_table,
       string_agg(parent_attribute.attname, ',' ORDER BY child_key.ord) AS parent_columns,
       constraint_data.on_delete
FROM (
    SELECT constraint_row.oid,
           constraint_row.conname,
           constraint_row.conrelid,
           constraint_row.confrelid,
           constraint_row.conrelid::regclass AS child_table,
           constraint_row.confrelid::regclass AS parent_table,
           CASE constraint_row.confdeltype
               WHEN 'a' THEN 'NO ACTION'
               WHEN 'r' THEN 'RESTRICT'
               WHEN 'c' THEN 'CASCADE'
               WHEN 'n' THEN 'SET NULL'
               WHEN 'd' THEN 'SET DEFAULT'
           END AS on_delete,
           constraint_row.conkey,
           constraint_row.confkey
    FROM pg_constraint constraint_row
    WHERE constraint_row.contype = 'f'
      AND constraint_row.confrelid IN (
          'push_evaluator_template_definitions'::regclass,
          'push_evaluator_template_versions'::regclass,
          'push_evaluator_definitions'::regclass,
          'push_evaluator_prompt_definitions'::regclass,
          'push_evaluator_prompt_versions'::regclass,
          'push_evaluator_prompt_artifacts'::regclass,
          'push_evaluation_profiles'::regclass,
          'push_evaluation_runs'::regclass
      )
) constraint_data
JOIN LATERAL unnest(constraint_data.conkey) WITH ORDINALITY
  child_key(attnum, ord) ON true
JOIN LATERAL unnest(constraint_data.confkey) WITH ORDINALITY
  parent_key(attnum, ord) ON parent_key.ord = child_key.ord
JOIN pg_attribute child_attribute
  ON child_attribute.attrelid = constraint_data.conrelid
 AND child_attribute.attnum = child_key.attnum
JOIN pg_attribute parent_attribute
  ON parent_attribute.attrelid = constraint_data.confrelid
 AND parent_attribute.attnum = parent_key.attnum
GROUP BY constraint_data.oid,
         constraint_data.conname,
         constraint_data.child_table,
         constraint_data.parent_table,
         constraint_data.on_delete
ORDER BY constraint_data.parent_table::text,
         constraint_data.child_table::text,
         constraint_data.conname;

ROLLBACK;
