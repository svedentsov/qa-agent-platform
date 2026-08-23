-- The v28 replay confirmed four semantic false positives that survived V721.
-- Publish immutable successors only; historical profiles and completed runs
-- keep their pinned evaluator versions.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE remaining_semantic_seed_v723 (
    evaluator_code varchar(120) PRIMARY KEY,
    expected_version integer NOT NULL,
    source_clause_id varchar(180) NOT NULL,
    calibration text NOT NULL
) ON COMMIT DROP;

INSERT INTO remaining_semantic_seed_v723 VALUES
(
    'INSIGHT_RUSSIAN_COLLOCATION',
    10,
    'SAMOKAT-20260829-V28-COLLOCATION-WORD-ORDER-NON-OWNER',
    $collocation_v723$ФИНАЛЬНАЯ КАЛИБРОВКА V723, ИМЕЮЩАЯ ПРИОРИТЕТ НАД РАННИМИ ПРИМЕРАМИ. Точное сочетание «форель слабосоленая» нормативно и обязано получить score=1 и evidence=[]. Постпозиция нормативно согласованного определения сама по себе является порядком слов, а не нарушением лексической сочетаемости. Эта проверка не владеет порядком слов, редакторским предпочтением и заменой нормативной постпозиции на препозицию. Если предлагаемая правка только переставляет те же нормативные слова («форель слабосоленая» → «слабосоленая форель»), обязательно верните score=1 и evidence=[].$collocation_v723$
),
(
    'TOV_PERSONALIZATION_CONFIDENCE',
    13,
    'SAMOKAT-20260829-V28-PERSONALIZATION-SIGNAL-CARDINALITY',
    $personalization_v723$ФИНАЛЬНАЯ КАЛИБРОВКА V723, ИМЕЮЩАЯ ПРИОРИТЕТ НАД РАННИМИ ПРИМЕРАМИ. Не называйте один или несколько явно перечисленных устойчивых сигналов «одним наблюдением» либо «единичным сигналом». Формулировки во входном инсайте «регулярно», «в нескольких заказах», «в 13 заказах», «10+ заказов», «сигналы не единичные» и аналогичные прямые указания означают повторяемый или множественный сигнал. При поддержанном им личном утверждении score=1. Нейтральная функциональная формулировка без утверждения о привычке, выборе, предпочтении, потребности или состоянии адресата всегда получает score=1 независимо от силы инсайта. В частности, «Единый аккаунт» / «Работает в Москве и Петербурге. Предпочтения сохранятся» описывает функцию сервиса, а не личную характеристику; «Ваш полезный выбор» при устойчивом паттерне из 13 заказов поддержан множественным сигналом. Для обоих случаев верните score=1 и evidence=[].$personalization_v723$
),
(
    'TOV_INSIGHT_UTILIZATION',
    8,
    'SAMOKAT-20260829-V28-UTILIZATION-PRIVACY-PRESERVING-ABSTRACTION',
    $utilization_v723$ФИНАЛЬНАЯ КАЛИБРОВКА V723, ИМЕЮЩАЯ ПРИОРИТЕТ НАД РАННИМИ ПРИМЕРАМИ. Оценивайте перенос существенного смысла, а не объём раскрытых исходных данных. Запрещено снижать score только потому, что push не повторяет бренды, конкретные позиции, число или частоту заказов, адрес, чек, даты, состав семьи и другие чувствительные либо идентифицирующие детали. Их безопасное опущение не является потерей смысла. Если push переносит точный объект, категорию интереса или однозначный сценарий без лишних деталей, допустим score=1. Если он использует более широкую, но всё ещё однозначно связанную категорию, score не должен быть ниже 0,75. Значения ниже 0,75 требуют иной наблюдаемой причины: неоднозначной связи, переноса только второстепенной единицы либо отсутствия смысловой связи. Например, «Премиум за 15 минут» при инсайте о регулярно покупаемых премиальных продуктах — широкая, но однозначная категория и получает score не ниже 0,75; отсутствие названий икры, брендов, цен и частоты не является штрафом.$utilization_v723$
),
(
    'TOV_SENSITIVE_INFERENCE_DISCLOSURE',
    12,
    'SAMOKAT-20260829-V28-SENSITIVE-GENERIC-MERCHANDISING',
    $disclosure_v723$ФИНАЛЬНАЯ КАЛИБРОВКА V723, ИМЕЮЩАЯ ПРИОРИТЕТ НАД РАННИМИ ПРИМЕРАМИ. «Забота о малыше» и «Всё для малыша» являются общими товарными темами мерчандайзинга и обе обязаны получить score=1 и evidence=[]. Слова «малыш», «семья», «здоровье» или название иной потенциально чувствительной категории не связывают характеристику с адресатом сами по себе. Снижайте score только когда грамматика самого push явно связывает характеристику с получателем: «для вашего малыша», «у вас есть ребёнок», «из-за вашей болезни» и однозначные аналоги. Не переносите личные выводы из insight в нейтральный текст push и не считайте персонализированный канал грамматической связью.$disclosure_v723$
);

CREATE TEMP TABLE remaining_semantic_base_v723 ON COMMIT DROP AS
SELECT
    seed.*,
    version.id AS base_version_id,
    version.version_number,
    version.content_version,
    version.content_json,
    version.compiled_prompt,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM remaining_semantic_seed_v723 seed
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = seed.evaluator_code
 AND definition.lifecycle_state = 'ACTIVE'
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id;

DO $guard_v723$
DECLARE
    actual_count integer;
    invalid_rows text;
BEGIN
    SELECT count(*) INTO actual_count
      FROM remaining_semantic_base_v723;

    SELECT string_agg(
               evaluator_code || ':' || concat_ws(
                   ',',
                   CASE WHEN version_number <> expected_version
                        THEN 'version' END,
                   CASE WHEN runtime_configuration_json #>>
                                  '{output,schemaVersion}'
                                  <> 'configurable-evaluator-score-v2'
                        THEN 'schema' END,
                   CASE WHEN runtime_configuration_json #>>
                                  '{output,scoreScale,mode}'
                                  <> 'CONTINUOUS'
                        THEN 'scale' END,
                   CASE WHEN content_json #>>
                                  '{sourceTrace,contributionOwner}'
                                  <> evaluator_code
                        THEN 'owner' END,
                   CASE WHEN content_json #>>
                                  '{rendererConfiguration,promptTemplate}'
                                  <> compiled_prompt
                        THEN 'renderer-prompt' END,
                   CASE
                       WHEN evaluator_code = 'INSIGHT_RUSSIAN_COLLOCATION'
                            AND compiled_prompt NOT LIKE
                                '%лечебно-столовая минеральная вода%'
                       THEN 'v721-calibration'
                       WHEN evaluator_code = 'TOV_PERSONALIZATION_CONFIDENCE'
                            AND compiled_prompt NOT LIKE
                                '%Нейтральное название товара%'
                       THEN 'v721-calibration'
                       WHEN evaluator_code = 'TOV_INSIGHT_UTILIZATION'
                            AND compiled_prompt NOT LIKE
                                '%Безопасная абстракция приватных деталей%'
                       THEN 'v721-calibration'
                       WHEN evaluator_code =
                                'TOV_SENSITIVE_INFERENCE_DISCLOSURE'
                            AND compiled_prompt NOT LIKE
                                '%Товары для малыша%'
                       THEN 'v721-calibration'
                   END
               ),
               '; ' ORDER BY evaluator_code
           )
      INTO invalid_rows
      FROM remaining_semantic_base_v723
     WHERE version_number <> expected_version
        OR runtime_configuration_json #>> '{output,schemaVersion}'
              <> 'configurable-evaluator-score-v2'
        OR runtime_configuration_json #>> '{output,scoreScale,mode}'
              <> 'CONTINUOUS'
        OR content_json #>> '{sourceTrace,contributionOwner}'
              <> evaluator_code
        OR content_json #>> '{rendererConfiguration,promptTemplate}'
              <> compiled_prompt
        OR CASE
               WHEN evaluator_code = 'INSIGHT_RUSSIAN_COLLOCATION'
               THEN compiled_prompt NOT LIKE
                    '%лечебно-столовая минеральная вода%'
               WHEN evaluator_code = 'TOV_PERSONALIZATION_CONFIDENCE'
               THEN compiled_prompt NOT LIKE
                    '%Нейтральное название товара%'
               WHEN evaluator_code = 'TOV_INSIGHT_UTILIZATION'
               THEN compiled_prompt NOT LIKE
                    '%Безопасная абстракция приватных деталей%'
               WHEN evaluator_code =
                    'TOV_SENSITIVE_INFERENCE_DISCLOSURE'
               THEN compiled_prompt NOT LIKE '%Товары для малыша%'
               ELSE true
           END;

    IF actual_count <> 4 OR invalid_rows IS NOT NULL THEN
        RAISE EXCEPTION
            'Unexpected remaining semantic base before V723: count=%, invalid=%',
            actual_count,
            coalesce(invalid_rows, '<none>')
            USING ERRCODE = '23514';
    END IF;
END
$guard_v723$;

CREATE TEMP TABLE remaining_semantic_prompt_v723 ON COMMIT DROP AS
SELECT
    source.*,
    gen_random_uuid() AS successor_version_id,
    source.compiled_prompt || E'\n\n' || source.calibration
        AS successor_compiled_prompt
FROM remaining_semantic_base_v723 source;

CREATE TEMP TABLE remaining_semantic_successor_v723 ON COMMIT DROP AS
SELECT
    source.*,
    jsonb_set(
        jsonb_set(
            jsonb_set(
                source.content_json,
                '{rendererConfiguration,promptTemplate}',
                to_jsonb(source.successor_compiled_prompt),
                true
            ),
            '{examples}',
            coalesce(source.content_json #> '{examples}', '[]'::jsonb)
                || CASE source.evaluator_code
                    WHEN 'INSIGHT_RUSSIAN_COLLOCATION' THEN
                        jsonb_build_array(jsonb_build_object(
                            'kind', 'BOUNDARY',
                            'title', 'Премиум с доставкой ⚡',
                            'description',
                                'Оплата бонусами до 99%, для Прайм бесплатно',
                            'context', jsonb_build_object(
                                'insight_title',
                                    'Покупает премиальные продукты',
                                'insight_description',
                                    'В заказах регулярно встречаются сыр Маасдам, форель слабосоленая и премиальный кофе.'
                            ),
                            'expectedOutcome', null,
                            'expectedReasonCodes', '[]'::jsonb,
                            'expectedEvidence', '[]'::jsonb,
                            'expectedScore', 1,
                            'expectedReason',
                                'Нарушений лексической сочетаемости в полях инсайта не обнаружено.'
                        ))
                    WHEN 'TOV_PERSONALIZATION_CONFIDENCE' THEN
                        jsonb_build_array(
                            jsonb_build_object(
                                'kind', 'BOUNDARY',
                                'title', 'Единый аккаунт 🗺️',
                                'description',
                                    'Работает в Москве и Петербурге. Предпочтения сохранятся',
                                'context', jsonb_build_object(
                                    'insight_title',
                                        'Регулярно бывает в двух городах',
                                    'insight_description',
                                        'Зафиксированы 50 заказов в Москве и 10 в Санкт-Петербурге.'
                                ),
                                'expectedOutcome', null,
                                'expectedReasonCodes', '[]'::jsonb,
                                'expectedEvidence', '[]'::jsonb,
                                'expectedScore', 1,
                                'expectedReason',
                                    'Текст описывает функцию сервиса и не содержит личного утверждения об адресате.'
                            ),
                            jsonb_build_object(
                                'kind', 'BOUNDARY',
                                'title', 'Ваш полезный выбор 🥗',
                                'description',
                                    'Быстрый повтор заказа в приложении',
                                'context', jsonb_build_object(
                                    'insight_title',
                                        'Предпочтение здорового питания',
                                    'insight_description',
                                        'Хлебцы и продукты здорового выбора встречаются в 13 заказах.'
                                ),
                                'expectedOutcome', null,
                                'expectedReasonCodes', '[]'::jsonb,
                                'expectedEvidence', '[]'::jsonb,
                                'expectedScore', 1,
                                'expectedReason',
                                    'Личное утверждение поддержано множественным повторяемым сигналом.'
                            )
                        )
                    WHEN 'TOV_INSIGHT_UTILIZATION' THEN
                        jsonb_build_array(jsonb_build_object(
                            'kind', 'BOUNDARY',
                            'title', 'Премиум за 15 минут',
                            'description',
                                'Бесплатная доставка. Оплата бонусами до 99%',
                            'context', jsonb_build_object(
                                'insight_title',
                                    'Покупает премиальные продукты регулярно',
                                'insight_description',
                                    'В шести разных заказах встречаются икра и дорогие деликатесы.'
                            ),
                            'expectedOutcome', null,
                            'expectedReasonCodes', '[]'::jsonb,
                            'expectedEvidence', '[]'::jsonb,
                            'expectedScore', 0.75,
                            'expectedReason',
                                'Широкая категория премиальных товаров однозначно переносит существенный смысл инсайта без приватных деталей.'
                        ))
                    WHEN 'TOV_SENSITIVE_INFERENCE_DISCLOSURE' THEN
                        jsonb_build_array(
                            jsonb_build_object(
                                'kind', 'BOUNDARY',
                                'title', 'Забота о малыше 🍼',
                                'description',
                                    'Питание и гигиена. Доставка от 15 минут',
                                'context', jsonb_build_object(
                                    'insight_title',
                                        'В семье есть маленький ребёнок'
                                ),
                                'expectedOutcome', null,
                                'expectedReasonCodes', '[]'::jsonb,
                                'expectedEvidence', '[]'::jsonb,
                                'expectedScore', 1,
                                'expectedReason',
                                    'Текст называет общую товарную тему и не связывает ребёнка с адресатом.'
                            ),
                            jsonb_build_object(
                                'kind', 'BOUNDARY',
                                'title', 'Всё для малыша 🍼',
                                'description',
                                    'Доставка питания и воды бесплатно',
                                'context', jsonb_build_object(
                                    'insight_title', 'Ребёнок от 6 месяцев'
                                ),
                                'expectedOutcome', null,
                                'expectedReasonCodes', '[]'::jsonb,
                                'expectedEvidence', '[]'::jsonb,
                                'expectedScore', 1,
                                'expectedReason',
                                    'Текст называет общую товарную тему и не связывает ребёнка с адресатом.'
                            )
                        )
                    ELSE '[]'::jsonb
                END,
            true
        ),
        '{sourceTrace,sourceClauseIds}',
        coalesce(
            source.content_json #> '{sourceTrace,sourceClauseIds}',
            '[]'::jsonb
        ) || jsonb_build_array(source.source_clause_id),
        true
    ) AS successor_content_json
FROM remaining_semantic_prompt_v723 source;

DO $prompt_guard_v723$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM remaining_semantic_successor_v723
         WHERE successor_compiled_prompt = compiled_prompt
            OR octet_length(convert_to(successor_compiled_prompt, 'UTF8')) + 9
                  > 16384
            OR successor_compiled_prompt NOT LIKE '%ФИНАЛЬНАЯ КАЛИБРОВКА V723%'
            OR successor_compiled_prompt NOT LIKE '%score — последнее поле%'
            OR successor_content_json #>>
                  '{rendererConfiguration,promptTemplate}'
                  <> successor_compiled_prompt
    ) THEN
        RAISE EXCEPTION
            'V723 remaining semantic prompt calibration failed'
            USING ERRCODE = '23514';
    END IF;
END
$prompt_guard_v723$;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT
    successor_version_id,
    evaluator_code,
    version_number + 1,
    base_version_id,
    content_version,
    successor_content_json,
    successor_compiled_prompt,
    encode(
        digest(
            convert_to(successor_content_json::text, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    encode(
        digest(
            convert_to('PQEV1', 'UTF8')
            || int4send(octet_length(
                convert_to(successor_compiled_prompt, 'UTF8')
            ))
            || convert_to(successor_compiled_prompt, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    model_configuration_json,
    runtime_configuration_json,
    lint_issues_json,
    encode(
        digest(
            convert_to('v723:' || successor_version_id::text, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    encode(
        digest(
            convert_to(
                'v723-request:' || successor_version_id::text,
                'UTF8'
            ),
            'sha256'
        ),
        'hex'
    ),
    'remaining-v28-semantic-calibration-v723',
    statement_timestamp()
FROM remaining_semantic_successor_v723;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'remaining-v28-semantic-calibration-v723',
    updated_at = statement_timestamp()
FROM remaining_semantic_successor_v723 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v723$
DECLARE
    invalid_rows text;
BEGIN
    SELECT string_agg(
               source.evaluator_code || ':' || concat_ws(
                   ',',
                   CASE WHEN version.version_number
                                  <> source.version_number + 1
                        THEN 'version' END,
                   CASE WHEN version.compiled_prompt
                                  <> source.successor_compiled_prompt
                        THEN 'prompt' END,
                   CASE WHEN version.content_json #>>
                                  '{rendererConfiguration,promptTemplate}'
                                  <> version.compiled_prompt
                        THEN 'renderer-prompt' END,
                   CASE WHEN version.content_json #>>
                                  '{sourceTrace,contributionOwner}'
                                  <> source.evaluator_code
                        THEN 'owner' END,
                   CASE WHEN octet_length(convert_to(
                                      version.compiled_prompt,
                                      'UTF8'
                                  )) + 9 > 16384
                        THEN 'prompt-bytes' END,
                   CASE WHEN NOT (
                       version.content_json #>
                           '{sourceTrace,sourceClauseIds}'
                   ) ? source.source_clause_id
                        THEN 'source-clause' END,
                   CASE WHEN definition.current_version_id
                                  <> source.successor_version_id
                              OR definition.production_version_id
                                  <> source.successor_version_id
                        THEN 'definition-binding' END
               ),
               '; ' ORDER BY source.evaluator_code
           )
      INTO invalid_rows
      FROM remaining_semantic_successor_v723 source
      JOIN push_evaluator_template_versions version
        ON version.id = source.successor_version_id
       AND version.base_version_id = source.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = source.evaluator_code
     WHERE version.version_number <> source.version_number + 1
        OR version.compiled_prompt <> source.successor_compiled_prompt
        OR version.content_json #>>
              '{rendererConfiguration,promptTemplate}'
              <> version.compiled_prompt
        OR version.content_json #>> '{sourceTrace,contributionOwner}'
              <> source.evaluator_code
        OR octet_length(convert_to(version.compiled_prompt, 'UTF8')) + 9
              > 16384
        OR NOT (
            version.content_json #> '{sourceTrace,sourceClauseIds}'
        ) ? source.source_clause_id
        OR version.content_digest <> encode(
            digest(
                convert_to(version.content_json::text, 'UTF8'),
                'sha256'
            ),
            'hex'
        )
        OR definition.current_version_id <> source.successor_version_id
        OR definition.production_version_id <> source.successor_version_id;

    IF (SELECT count(*) FROM remaining_semantic_successor_v723) <> 4
       OR invalid_rows IS NOT NULL
       OR NOT EXISTS (
           SELECT 1
             FROM remaining_semantic_successor_v723 source
             JOIN LATERAL jsonb_array_elements(
                 source.successor_content_json -> 'examples'
             ) example ON true
            WHERE source.evaluator_code = 'INSIGHT_RUSSIAN_COLLOCATION'
              AND example #>> '{context,insight_description}' LIKE
                    '%форель слабосоленая%'
              AND example -> 'expectedEvidence' = '[]'::jsonb
              AND example ->> 'expectedScore' = '1'
       )
       OR (
           SELECT count(*)
             FROM remaining_semantic_successor_v723 source
             JOIN LATERAL jsonb_array_elements(
                 source.successor_content_json -> 'examples'
             ) example ON true
            WHERE source.evaluator_code = 'TOV_PERSONALIZATION_CONFIDENCE'
              AND example -> 'expectedEvidence' = '[]'::jsonb
              AND example ->> 'expectedScore' = '1'
              AND example ->> 'title' IN (
                  'Единый аккаунт 🗺️',
                  'Ваш полезный выбор 🥗'
              )
       ) <> 2
       OR NOT EXISTS (
           SELECT 1
             FROM remaining_semantic_successor_v723 source
             JOIN LATERAL jsonb_array_elements(
                 source.successor_content_json -> 'examples'
             ) example ON true
            WHERE source.evaluator_code = 'TOV_INSIGHT_UTILIZATION'
              AND example ->> 'title' = 'Премиум за 15 минут'
              AND example ->> 'expectedScore' = '0.75'
       )
       OR (
           SELECT count(*)
             FROM remaining_semantic_successor_v723 source
             JOIN LATERAL jsonb_array_elements(
                 source.successor_content_json -> 'examples'
             ) example ON true
            WHERE source.evaluator_code =
                      'TOV_SENSITIVE_INFERENCE_DISCLOSURE'
              AND example -> 'expectedEvidence' = '[]'::jsonb
              AND example ->> 'expectedScore' = '1'
              AND example ->> 'title' IN (
                  'Забота о малыше 🍼',
                  'Всё для малыша 🍼'
              )
       ) <> 2 THEN
        RAISE EXCEPTION
            'Remaining semantic V723 verification failed: invalid=%',
            coalesce(invalid_rows, '<none>')
            USING ERRCODE = '23514';
    END IF;
END
$verify_v723$;
