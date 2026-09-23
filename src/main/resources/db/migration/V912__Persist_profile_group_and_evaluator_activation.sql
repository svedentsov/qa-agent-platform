-- Upgrade mutable drafts to the explicit activation contract. Published
-- profile/audit evidence is deliberately left byte-for-byte unchanged.
DO $verify_profile_activation_source_v912$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_evaluation_profile_drafts draft
         WHERE draft.status = 'DRAFT'
           AND draft.form_json ->> 'schemaVersion'
               = 'push-evaluation-profile-v1'
           AND (
               jsonb_typeof(draft.form_json -> 'evaluatorBindings')
                   IS DISTINCT FROM 'array'
               OR EXISTS (
                   SELECT 1
                     FROM jsonb_array_elements(
                         CASE WHEN jsonb_typeof(
                             draft.form_json -> 'evaluatorBindings'
                         ) = 'array'
                         THEN draft.form_json -> 'evaluatorBindings'
                         ELSE '[]'::jsonb END
                     ) AS binding(value)
                    WHERE jsonb_typeof(binding.value) <> 'object'
                       OR binding.value ? 'enabled'
               )
               OR (
                   draft.form_json ? 'scoreFormula'
                   AND (
                       jsonb_typeof(draft.form_json -> 'scoreFormula')
                           IS DISTINCT FROM 'object'
                       OR draft.form_json #>> '{scoreFormula,schemaVersion}'
                           IS DISTINCT FROM 'push-profile-score-formula-v2'
                       OR jsonb_typeof(draft.form_json #> '{scoreFormula,groups}')
                           IS DISTINCT FROM 'array'
                       OR jsonb_typeof(draft.form_json #> '{scoreFormula,evaluatorWeights}')
                           IS DISTINCT FROM 'array'
                       OR EXISTS (
                           SELECT 1
                             FROM jsonb_array_elements(
                                 CASE WHEN jsonb_typeof(
                                     draft.form_json #> '{scoreFormula,groups}'
                                 ) = 'array'
                                 THEN draft.form_json #> '{scoreFormula,groups}'
                                 ELSE '[]'::jsonb END
                             ) AS group_item(value)
                            WHERE jsonb_typeof(group_item.value) <> 'object'
                               OR group_item.value ? 'enabled'
                       )
                       OR EXISTS (
                           SELECT 1
                             FROM jsonb_array_elements(
                                 CASE WHEN jsonb_typeof(
                                     draft.form_json #> '{scoreFormula,evaluatorWeights}'
                                 ) = 'array'
                                 THEN draft.form_json #> '{scoreFormula,evaluatorWeights}'
                                 ELSE '[]'::jsonb END
                             ) AS weight(value)
                            WHERE jsonb_typeof(weight.value) <> 'object'
                               OR weight.value ? 'enabled'
                       )
                   )
               )
           )
    ) THEN
        RAISE EXCEPTION 'profile activation migration found invalid mutable form'
            USING ERRCODE = '23514';
    END IF;
END
$verify_profile_activation_source_v912$;

WITH upgraded AS (
    SELECT draft.id,
           jsonb_set(
               jsonb_set(
                   draft.form_json,
                   '{schemaVersion}',
                   to_jsonb('push-evaluation-profile-v2'::text),
                   true
               ),
               '{evaluatorBindings}',
               COALESCE((
                   SELECT jsonb_agg(
                       binding.value || '{"enabled":true}'::jsonb
                       ORDER BY binding.ordinality
                   )
                     FROM jsonb_array_elements(
                         draft.form_json -> 'evaluatorBindings'
                     ) WITH ORDINALITY AS binding(value, ordinality)
               ), '[]'::jsonb),
               true
           ) AS form_json
      FROM push_evaluation_profile_drafts draft
     WHERE draft.status = 'DRAFT'
       AND draft.form_json ->> 'schemaVersion'
           = 'push-evaluation-profile-v1'
),
upgraded_formula AS (
    SELECT upgraded.id,
           CASE WHEN jsonb_typeof(upgraded.form_json -> 'scoreFormula')
                     = 'object'
                THEN jsonb_set(
                    jsonb_set(
                        jsonb_set(
                            upgraded.form_json,
                            '{scoreFormula,schemaVersion}',
                            to_jsonb('push-profile-score-formula-v3'::text),
                            true
                        ),
                        '{scoreFormula,groups}',
                        COALESCE((
                            SELECT jsonb_agg(
                                group_item.value || '{"enabled":true}'::jsonb
                                ORDER BY group_item.ordinality
                            )
                              FROM jsonb_array_elements(
                                  upgraded.form_json #> '{scoreFormula,groups}'
                              ) WITH ORDINALITY AS group_item(value, ordinality)
                        ), '[]'::jsonb),
                        true
                    ),
                    '{scoreFormula,evaluatorWeights}',
                    COALESCE((
                        SELECT jsonb_agg(
                            weight.value || '{"enabled":true}'::jsonb
                            ORDER BY weight.ordinality
                        )
                          FROM jsonb_array_elements(
                              upgraded.form_json #> '{scoreFormula,evaluatorWeights}'
                          ) WITH ORDINALITY AS weight(value, ordinality)
                    ), '[]'::jsonb),
                    true
                )
                ELSE upgraded.form_json
           END AS form_json
      FROM upgraded
)
UPDATE push_evaluation_profile_drafts draft
   SET form_json = upgraded_formula.form_json,
       revision = draft.revision + 1,
       validation_state = 'DIRTY',
       validation_issues_json = '[]'::jsonb,
       config_fingerprint = NULL,
       updated_by = 'profile-activation-v912',
       updated_at = GREATEST(CURRENT_TIMESTAMP, draft.updated_at)
  FROM upgraded_formula
 WHERE draft.id = upgraded_formula.id
   AND draft.status = 'DRAFT';

DO $verify_profile_activation_result_v912$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_evaluation_profile_drafts draft
         WHERE draft.status = 'DRAFT'
           AND draft.form_json ->> 'schemaVersion'
               = 'push-evaluation-profile-v1'
    ) THEN
        RAISE EXCEPTION 'mutable profile drafts were not fully upgraded'
            USING ERRCODE = '23514';
    END IF;
END
$verify_profile_activation_result_v912$;
