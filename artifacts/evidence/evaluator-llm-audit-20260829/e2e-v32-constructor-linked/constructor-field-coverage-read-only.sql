\set ON_ERROR_STOP on
\pset pager off

BEGIN TRANSACTION READ ONLY;

-- Semantic constructor values which must be materialized in the immutable
-- compiled prompt. Control-plane fields requiredReferenceTypes and
-- missingContextOutcome are deliberately excluded: they gate/prepare the call
-- before the LLM and are not model-facing prompt text.
WITH current_llm AS (
    SELECT definition.evaluator_code,
           version.id AS evaluator_version_id,
           version.version_number,
           version.content_json,
           version.runtime_configuration_json,
           version.compiled_prompt
      FROM push_evaluator_template_definitions definition
     JOIN push_evaluator_template_versions version
        ON version.id = definition.production_version_id
     WHERE definition.lifecycle_state = 'ACTIVE'
       AND version.runtime_configuration_json->>'mechanism' = 'LLM'
), semantic_values AS (
    SELECT evaluator_code,
           evaluator_version_id,
           version_number,
           compiled_prompt,
           item.field_path,
           item.field_value,
           false AS escaped
      FROM current_llm
      CROSS JOIN LATERAL (
          VALUES
            ('objective', content_json->>'objective'),
            ('numericRubric.judgeRole',
             content_json#>>'{numericRubric,judgeRole}'),
            ('numericRubric.metricDefinition',
             content_json#>>'{numericRubric,metricDefinition}'),
            ('numericRubric.reasonPolicy',
             content_json#>>'{numericRubric,reasonPolicy}'),
            ('numericRubric.evidencePolicy',
             content_json#>>'{numericRubric,evidencePolicy}'),
            ('rendererConfiguration.additionalInstructions',
             content_json#>>'{rendererConfiguration,additionalInstructions}')
      ) item(field_path, field_value)

    UNION ALL

    SELECT evaluator_code,
           evaluator_version_id,
           version_number,
           compiled_prompt,
           array_spec.field_path || '[' || (entry.ordinality - 1) || ']',
           entry.value,
           false
      FROM current_llm
      CROSS JOIN LATERAL (
          VALUES
            ('numericRubric.allowedInputs',
             content_json#>'{numericRubric,allowedInputs}'),
            ('applicability', content_json->'applicability'),
            ('numericRubric.procedure',
             content_json#>'{numericRubric,procedure}'),
            ('numericRubric.highScoreCriteria',
             content_json#>'{numericRubric,highScoreCriteria}'),
            ('numericRubric.lowScoreCriteria',
             content_json#>'{numericRubric,lowScoreCriteria}'),
            ('exclusions', content_json->'exclusions'),
            ('exceptions', content_json->'exceptions'),
            ('requiredContext', content_json->'requiredContext')
      ) array_spec(field_path, values_json)
      CROSS JOIN LATERAL jsonb_array_elements_text(
          coalesce(array_spec.values_json, '[]'::jsonb)
      ) WITH ORDINALITY entry(value, ordinality)

    UNION ALL

    SELECT evaluator_code,
           evaluator_version_id,
           version_number,
           compiled_prompt,
           'examples[' || (example.ordinality - 1) || '].' || scalar.field_name,
           scalar.field_value,
           scalar.escaped
      FROM current_llm
      CROSS JOIN LATERAL jsonb_array_elements(
          coalesce(content_json->'examples', '[]'::jsonb)
      ) WITH ORDINALITY example(value, ordinality)
      CROSS JOIN LATERAL (
          VALUES
            ('kind', example.value->>'kind', false),
            ('title', example.value->>'title', true),
            ('description', example.value->>'description', true),
            ('expectedScore',
             trim_scale((example.value->>'expectedScore')::numeric)::text,
             false),
            ('expectedReason', example.value->>'expectedReason', true)
      ) scalar(field_name, field_value, escaped)

    UNION ALL

    SELECT evaluator_code,
           evaluator_version_id,
           version_number,
           compiled_prompt,
           'examples[' || (example.ordinality - 1)
             || '].context.' || context_entry.key,
           context_value.field_value,
           true
      FROM current_llm
      CROSS JOIN LATERAL jsonb_array_elements(
          coalesce(content_json->'examples', '[]'::jsonb)
      ) WITH ORDINALITY example(value, ordinality)
      CROSS JOIN LATERAL jsonb_each_text(
          coalesce(example.value->'context', '{}'::jsonb)
      ) context_entry
      CROSS JOIN LATERAL (
          VALUES (context_entry.key), (context_entry.value)
      ) context_value(field_value)

    UNION ALL

    SELECT evaluator_code,
           evaluator_version_id,
           version_number,
           compiled_prompt,
           'examples[' || (example.ordinality - 1)
             || '].expectedEvidence[' || (evidence.ordinality - 1)
             || '].' || evidence_value.field_name,
           evidence_value.field_value,
           evidence_value.escaped
      FROM current_llm
      CROSS JOIN LATERAL jsonb_array_elements(
          coalesce(content_json->'examples', '[]'::jsonb)
      ) WITH ORDINALITY example(value, ordinality)
      CROSS JOIN LATERAL jsonb_array_elements(
          coalesce(example.value->'expectedEvidence', '[]'::jsonb)
      ) WITH ORDINALITY evidence(value, ordinality)
      CROSS JOIN LATERAL (
          VALUES
            ('field', evidence.value->>'field', false),
            ('exactExcerpt', evidence.value->>'exactExcerpt', true)
      ) evidence_value(field_name, field_value, escaped)

    UNION ALL

    SELECT evaluator_code,
           evaluator_version_id,
           version_number,
           compiled_prompt,
           'runtime.output.scoreScale.anchors[' || (anchor.ordinality - 1)
             || '].' || anchor_value.field_name,
           anchor_value.field_value,
           anchor_value.escaped
      FROM current_llm
      CROSS JOIN LATERAL jsonb_array_elements(
          coalesce(
              runtime_configuration_json#>'{output,scoreScale,anchors}',
              '[]'::jsonb
          )
      ) WITH ORDINALITY anchor(value, ordinality)
      CROSS JOIN LATERAL (
          VALUES
            ('value',
             trim_scale((anchor.value->>'value')::numeric)::text,
             false),
            ('label', anchor.value->>'label', true),
            ('description', anchor.value->>'description', true)
      ) anchor_value(field_name, field_value, escaped)
), expected AS (
    SELECT evaluator_code,
           evaluator_version_id,
           version_number,
           field_path,
           field_value,
           CASE
             WHEN escaped THEN replace(
                 replace(
                     replace(
                         replace(field_value, E'\\', E'\\\\'),
                         E'\r', E'\\r'
                     ),
                     E'\n', E'\\n'
                 ),
                 '"', E'\\"'
             )
             ELSE field_value
           END AS rendered_value,
           compiled_prompt
      FROM semantic_values
     WHERE nullif(btrim(field_value), '') IS NOT NULL
), coverage AS (
    SELECT *, position(rendered_value IN compiled_prompt) > 0 AS present
      FROM expected
)
SELECT count(DISTINCT evaluator_code) AS llm_heads,
       count(*) AS non_empty_semantic_values,
       count(*) FILTER (WHERE present) AS present_values,
       count(*) FILTER (WHERE NOT present) AS missing_values,
       count(DISTINCT evaluator_code) FILTER (WHERE NOT present)
         AS heads_with_missing_values,
       coalesce(
           jsonb_agg(DISTINCT evaluator_code)
             FILTER (WHERE NOT present),
           '[]'::jsonb
       ) AS heads_with_missing_value_codes,
       coalesce(
           jsonb_agg(
               jsonb_build_object(
                   'evaluatorCode', evaluator_code,
                   'evaluatorVersionId', evaluator_version_id,
                   'versionNumber', version_number,
                   'fieldPath', field_path,
                   'missingValue', left(field_value, 240)
               ) ORDER BY evaluator_code, field_path
           ) FILTER (WHERE NOT present),
           '[]'::jsonb
       ) AS missing_details
  FROM coverage;

COMMIT;
