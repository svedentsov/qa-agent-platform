-- Replace misleading score-formula examples in the number/noun agreement
-- constructor. The existing GOOD example uses 20%, although percentages are
-- explicitly outside this evaluator's scope, and teaches the model to repeat
-- a stock reason rejected by the platform reason-quality contract.

CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TEMP TABLE number_noun_definition_snapshot_v750 ON COMMIT DROP AS
SELECT definition.evaluator_code, to_jsonb(definition) AS definition_json
  FROM push_evaluator_template_definitions definition;

CREATE TEMP TABLE number_noun_base_v750 ON COMMIT DROP AS
SELECT definition.evaluator_code,
       definition.current_version_id AS base_version_id,
       definition.production_version_id AS base_production_version_id,
       definition.definition_revision AS base_definition_revision,
       version.version_number AS base_version_number,
       version.content_version,
       version.content_json AS base_content_json,
       version.compiled_prompt AS base_compiled_prompt,
       version.model_configuration_json,
       version.runtime_configuration_json,
       version.lint_issues_json,
       version.created_by AS base_created_by
  FROM push_evaluator_template_definitions definition
  JOIN push_evaluator_template_versions version
    ON version.id = definition.current_version_id
 WHERE definition.evaluator_code = 'TOV_NUMBER_NOUN_AGREEMENT';

DO $base_guard_v750$
DECLARE
    source number_noun_base_v750%ROWTYPE;
    source_count integer;
BEGIN
    SELECT count(*) INTO source_count FROM number_noun_base_v750;
    IF source_count = 0 THEN
        RETURN;
    END IF;
    IF source_count <> 1 THEN
        RAISE EXCEPTION
            'V750 requires exactly one TOV_NUMBER_NOUN_AGREEMENT head'
            USING ERRCODE = '23514';
    END IF;

    SELECT * INTO STRICT source FROM number_noun_base_v750;
    IF source.base_version_id IS DISTINCT FROM
           source.base_production_version_id
       OR source.base_created_by <> 'constructor-linked-prompt-v732'
       OR source.content_version <> 'push-evaluator-template-content-v4'
       OR source.base_content_json #>>
              '{rendererConfiguration,configurationVersion}' <>
              'push-evaluator-template-renderer-configuration-v3'
       OR source.base_content_json #>>
              '{examples,0,description}' <> 'Дарим скидку 20% на овощи.'
       OR source.base_content_json #>>
              '{examples,0,expectedReason}' <>
              '«20%»: все релевантные единицы проверки «Согласование числа и существительного» соответствуют критерию; оценка 1.'
       OR source.base_content_json #>>
              '{examples,1,expectedReason}' <>
              '«2 заказов»: ни одна релевантная единица проверки «Согласование числа и существительного» не соответствует критерию; оценка 0.'
       OR source.base_content_json #>>
              '{examples,2,expectedReason}' <>
              '«15 заказа»: часть релевантных единиц проверки «Согласование числа и существительного» соответствует критерию; расчётная оценка 0,6667.'
       OR EXISTS (
            SELECT 1
              FROM push_evaluator_template_versions collision
             WHERE collision.evaluator_code = source.evaluator_code
               AND collision.version_number = source.base_version_number + 1
       ) THEN
        RAISE EXCEPTION
            'V750 TOV_NUMBER_NOUN_AGREEMENT base drift or collision'
            USING ERRCODE = '23514';
    END IF;
END
$base_guard_v750$;

CREATE TEMP TABLE number_noun_successor_v750 ON COMMIT DROP AS
WITH prepared AS (
    SELECT source.*,
           gen_random_uuid() AS successor_version_id,
           jsonb_build_array(
               jsonb_build_object(
                   'kind', 'GOOD',
                   'title', 'Доставка за 15 минут',
                   'context', '{}'::jsonb,
                   'description', 'Продукты уже в приложении.',
                   'expectedScore', 1,
                   'expectedReason',
                       'Сочетание «15 минут» согласовано: после 15 существительное стоит в родительном падеже множественного числа.',
                   'expectedOutcome', NULL,
                   'expectedEvidence', '[]'::jsonb,
                   'expectedReasonCodes', '[]'::jsonb
               ),
               jsonb_build_object(
                   'kind', 'BAD',
                   'title', 'У вас 2 заказов',
                   'context', '{}'::jsonb,
                   'description', 'Используйте их до воскресенья.',
                   'expectedScore', 0,
                   'expectedReason',
                       'Сочетание «2 заказов» не согласовано: после 2 требуется форма «заказа».',
                   'expectedOutcome', NULL,
                   'expectedEvidence', jsonb_build_array(
                       jsonb_build_object(
                           'field', 'title',
                           'exactExcerpt', '2 заказов'
                       )
                   ),
                   'expectedReasonCodes', '[]'::jsonb
               ),
               jsonb_build_object(
                   'kind', 'BOUNDARY',
                   'title', '1 заказ и 2 заказа',
                   'context', '{}'::jsonb,
                   'description', 'А ещё 15 заказа.',
                   'expectedScore', 0.6667,
                   'expectedReason',
                       'Сочетания «1 заказ» и «2 заказа» согласованы, а после 15 требуется форма «заказов», поэтому «15 заказа» ошибочно.',
                   'expectedOutcome', NULL,
                   'expectedEvidence', jsonb_build_array(
                       jsonb_build_object(
                           'field', 'description',
                           'exactExcerpt', '15 заказа'
                       )
                   ),
                   'expectedReasonCodes', '[]'::jsonb
               )
           ) AS successor_examples
      FROM number_noun_base_v750 source
), rendered AS (
    SELECT prepared.*,
           jsonb_set(
               prepared.base_content_json,
               '{examples}',
               prepared.successor_examples,
               true
           ) AS successor_content_json,
           replace(
               replace(
                   replace(
                       prepared.base_compiled_prompt,
                       $old_good$GOOD: title="Лук и картошка"; description="Дарим скидку 20% на овощи." → score=1; reason="«20%»: все релевантные единицы проверки «Согласование числа и существительного» соответствуют критерию; оценка 1."$old_good$,
                       $new_good$GOOD: title="Доставка за 15 минут"; description="Продукты уже в приложении." → score=1; reason="Сочетание «15 минут» согласовано: после 15 существительное стоит в родительном падеже множественного числа."$new_good$
                   ),
                   $old_bad$BAD: title="У вас 2 заказов"; description="Используйте их до воскресенья." → score=0; reason="«2 заказов»: ни одна релевантная единица проверки «Согласование числа и существительного» не соответствует критерию; оценка 0."$old_bad$,
                   $new_bad$BAD: title="У вас 2 заказов"; description="Используйте их до воскресенья." → score=0; reason="Сочетание «2 заказов» не согласовано: после 2 требуется форма «заказа»."$new_bad$
               ),
               $old_boundary$BOUNDARY: title="1 заказ и 2 заказа"; description="А ещё 15 заказа." → score=0.6667; reason="«15 заказа»: часть релевантных единиц проверки «Согласование числа и существительного» соответствует критерию; расчётная оценка 0,6667."$old_boundary$,
               $new_boundary$BOUNDARY: title="1 заказ и 2 заказа"; description="А ещё 15 заказа." → score=0.6667; reason="Сочетания «1 заказ» и «2 заказа» согласованы, а после 15 требуется форма «заказов», поэтому «15 заказа» ошибочно."$new_boundary$
           ) AS successor_compiled_prompt
      FROM prepared
)
SELECT * FROM rendered;

DO $construction_guard_v750$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM number_noun_successor_v750 source
         WHERE source.successor_content_json #- '{examples}' IS DISTINCT FROM
                   source.base_content_json #- '{examples}'
            OR source.successor_content_json->'examples' IS DISTINCT FROM
                   source.successor_examples
            OR source.successor_compiled_prompt = source.base_compiled_prompt
            OR source.successor_compiled_prompt LIKE
                   '%все релевантные единицы проверки «Согласование числа и существительного»%'
            OR source.successor_compiled_prompt LIKE
                   '%ни одна релевантная единица проверки «Согласование числа и существительного»%'
            OR source.successor_compiled_prompt LIKE
                   '%часть релевантных единиц проверки «Согласование числа и существительного»%'
            OR source.successor_compiled_prompt NOT LIKE
                   '%Сочетание «15 минут» согласовано:%'
            OR source.successor_compiled_prompt NOT LIKE
                   '%после 2 требуется форма «заказа»%'
            OR source.successor_compiled_prompt NOT LIKE
                   '%после 15 требуется форма «заказов»%'
            OR octet_length(convert_to(
                   source.successor_compiled_prompt,
                   'UTF8'
               )) + 9 > 16384
    ) THEN
        RAISE EXCEPTION
            'V750 constructor example replacement is invalid'
            USING ERRCODE = '23514';
    END IF;
END
$construction_guard_v750$;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT source.successor_version_id,
       source.evaluator_code,
       source.base_version_number + 1,
       source.base_version_id,
       source.content_version,
       source.successor_content_json,
       source.successor_compiled_prompt,
       encode(digest(convert_to(
           source.successor_content_json::text,
           'UTF8'
       ), 'sha256'), 'hex'),
       encode(digest(
           convert_to('PQEV1', 'UTF8')
           || int4send(octet_length(convert_to(
               source.successor_compiled_prompt,
               'UTF8'
           )))
           || convert_to(source.successor_compiled_prompt, 'UTF8'),
           'sha256'
       ), 'hex'),
       source.model_configuration_json,
       source.runtime_configuration_json,
       source.lint_issues_json,
       encode(digest(convert_to(
           'v750:' || source.successor_version_id::text,
           'UTF8'
       ), 'sha256'), 'hex'),
       encode(digest(convert_to(
           'v750-request:' || source.successor_version_id::text,
           'UTF8'
       ), 'sha256'), 'hex'),
       'reason-output-hardening-v750',
       statement_timestamp()
  FROM number_noun_successor_v750 source;

UPDATE push_evaluator_template_definitions definition
   SET current_version_id = source.successor_version_id,
       production_version_id = source.successor_version_id,
       definition_revision = definition.definition_revision + 1,
       updated_by = 'reason-output-hardening-v750',
       updated_at = statement_timestamp()
  FROM number_noun_successor_v750 source
 WHERE definition.evaluator_code = source.evaluator_code
   AND definition.current_version_id = source.base_version_id
   AND definition.production_version_id = source.base_production_version_id
   AND definition.definition_revision = source.base_definition_revision;

DO $verify_v750$
DECLARE
    invalid_rows text;
BEGIN
    SELECT string_agg(
               source.evaluator_code || ':' || concat_ws(
                   ',',
                   CASE WHEN successor.version_number <>
                                  source.base_version_number + 1
                        THEN 'version' END,
                   CASE WHEN successor.base_version_id <>
                                  source.base_version_id
                        THEN 'lineage' END,
                   CASE WHEN successor.content_json IS DISTINCT FROM
                                  source.successor_content_json
                        THEN 'content' END,
                   CASE WHEN successor.compiled_prompt <>
                                  source.successor_compiled_prompt
                        THEN 'prompt' END,
                   CASE WHEN successor.model_configuration_json IS DISTINCT FROM
                                  source.model_configuration_json
                        THEN 'model' END,
                   CASE WHEN successor.runtime_configuration_json IS DISTINCT FROM
                                  source.runtime_configuration_json
                        THEN 'runtime' END,
                   CASE WHEN definition.current_version_id <>
                                  source.successor_version_id
                              OR definition.production_version_id <>
                                  source.successor_version_id
                        THEN 'definition-head' END
               ),
               '; '
           )
      INTO invalid_rows
      FROM number_noun_successor_v750 source
      JOIN push_evaluator_template_versions successor
        ON successor.id = source.successor_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = source.evaluator_code
     WHERE successor.version_number <> source.base_version_number + 1
        OR successor.base_version_id <> source.base_version_id
        OR successor.content_json IS DISTINCT FROM
              source.successor_content_json
        OR successor.compiled_prompt <> source.successor_compiled_prompt
        OR successor.model_configuration_json IS DISTINCT FROM
              source.model_configuration_json
        OR successor.runtime_configuration_json IS DISTINCT FROM
              source.runtime_configuration_json
        OR successor.lint_issues_json IS DISTINCT FROM
              source.lint_issues_json
        OR successor.content_digest <> encode(digest(convert_to(
              successor.content_json::text,
              'UTF8'
           ), 'sha256'), 'hex')
        OR successor.prompt_digest <> encode(digest(
              convert_to('PQEV1', 'UTF8')
              || int4send(octet_length(convert_to(
                  successor.compiled_prompt,
                  'UTF8'
              )))
              || convert_to(successor.compiled_prompt, 'UTF8'),
              'sha256'
           ), 'hex')
        OR definition.current_version_id <> source.successor_version_id
        OR definition.production_version_id <> source.successor_version_id
        OR definition.definition_revision <>
              source.base_definition_revision + 1;

    IF invalid_rows IS NOT NULL
       OR (SELECT count(*)
             FROM push_evaluator_template_versions
            WHERE created_by = 'reason-output-hardening-v750') <>
          (SELECT count(*) FROM number_noun_base_v750)
       OR EXISTS (
            SELECT 1
              FROM number_noun_definition_snapshot_v750 snapshot
              JOIN push_evaluator_template_definitions definition
                USING (evaluator_code)
             WHERE snapshot.evaluator_code <>
                       'TOV_NUMBER_NOUN_AGREEMENT'
               AND to_jsonb(definition) IS DISTINCT FROM
                   snapshot.definition_json
       ) THEN
        RAISE EXCEPTION
            'V750 verification failed: %',
            coalesce(invalid_rows, '<catalog isolation guard>')
            USING ERRCODE = '23514';
    END IF;
END
$verify_v750$;
