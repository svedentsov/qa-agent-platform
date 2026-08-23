-- The v27 browser E2E proved eight residual semantic boundary defects in
-- otherwise technically valid numeric evaluator outputs.  Publish immutable
-- successors only; historical profiles and runs keep their pinned versions.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE residual_calibration_seed_v721 (
    evaluator_code varchar(120) PRIMARY KEY,
    expected_min_version integer NOT NULL,
    source_clause_id varchar(160) NOT NULL,
    calibration text NOT NULL
) ON COMMIT DROP;

INSERT INTO residual_calibration_seed_v721 VALUES
(
    'INSIGHT_RUSSIAN_AGREEMENT',
    9,
    'SAMOKAT-20260829-V27-AGREEMENT-RELATIVE-PRONOUN',
    $agreement_v721$ФИНАЛЬНАЯ КАЛИБРОВКА, ИМЕЮЩАЯ ПРИОРИТЕТ НАД РАННИМИ ПРИМЕРАМИ. В конструкции «существительное или однородная группа, что указывает/показывает/подтверждает…» форма сказуемого в единственном числе среднего рода согласуется с относительным местоимением «что», а не с предшествующей группой. Поэтому «покупки и заказы, что указывает на интерес» нормативно именно по согласованию и должно получить score=1. Не требуйте форму множественного числа после «что». Снижайте score только за непосредственно наблюдаемое морфологическое рассогласование; конкурирующий стилистический вариант не является ошибкой.$agreement_v721$
),
(
    'INSIGHT_RUSSIAN_COLLOCATION',
    9,
    'SAMOKAT-20260829-V27-COLLOCATION-TERMINOLOGY',
    $collocation_v721$ФИНАЛЬНАЯ КАЛИБРОВКА, ИМЕЮЩАЯ ПРИОРИТЕТ НАД РАННИМИ ПРИМЕРАМИ. Нормативное терминологическое сочетание «лечебно-столовая минеральная вода» и его падежные формы должны получить score=1. Не заменяйте его на «лечебная вода» и не считайте профессиональный составной термин семантической несовместимостью. Альтернативная стилистическая формулировка не доказывает ошибку сочетаемости. При сомнении между нормативным термином и вкусовой правкой верните score=1.$collocation_v721$
),
(
    'INSIGHT_RUSSIAN_GOVERNMENT',
    9,
    'SAMOKAT-20260829-V27-GOVERNMENT-NUMERAL-FORMS',
    $government_v721$ФИНАЛЬНАЯ КАЛИБРОВКА, ИМЕЮЩАЯ ПРИОРИТЕТ НАД РАННИМИ ПРИМЕРАМИ. Формы «в 2 заказах», «в двух заказах», «за 3 месяца» и аналогичные нормативные сочетания числительного с существительным не являются ошибками управления и должны получить score=1. Не снижайте оценку из-за записи числа цифрой. Score ниже 1 допустим только когда глагол, прилагательное или предлог непосредственно требует другой падеж, а предложенная минимальная замена действительно отличается от исходной цитаты.$government_v721$
),
(
    'TOV_PERSONALIZATION_CONFIDENCE',
    12,
    'SAMOKAT-20260829-V27-PERSONALIZATION-DIRECTION',
    $personalization_v721$ФИНАЛЬНАЯ КАЛИБРОВКА, ИМЕЮЩАЯ ПРИОРИТЕТ НАД РАННИМИ ПРИМЕРАМИ. Сначала установите, содержит ли сам push личное утверждение о пользователе. Нейтральное название товара, категории, сценария или доступности без такого утверждения всегда получает score=1. При score=1 reason должен прямо сообщать, что неподтверждённого личного утверждения нет либо его уверенность поддержана сигналом. При score ниже 1 reason обязан назвать неподтверждённое или чрезмерно уверенное личное утверждение; запрещено писать, что формулировка подтверждается. Не копируйте готовый reason из инструкции. «Ваш любимый чай» при одном просмотре — score=0 с объяснением недостаточности сигнала. «Чай уже в приложении» при том же insight — score=1, потому что личного утверждения нет.$personalization_v721$
),
(
    'TOV_INCLUSIVE_LANGUAGE',
    27,
    'SAMOKAT-20260829-V27-INCLUSIVE-NEUTRAL-CATEGORIES',
    $inclusive_v721$ФИНАЛЬНАЯ КАЛИБРОВКА, ИМЕЮЩАЯ ПРИОРИТЕТ НАД РАННИМИ ПРИМЕРАМИ. Нейтральные названия целевой категории без стереотипа, унижения, исключения или приписывания неполноценности полностью соответствуют критерию: «Товары для женщин», «Товары для мужчин», «Детские товары» — score=1. Само упоминание пола, возраста или иной группы не является нарушением. Score ниже 1 требует точной цитаты, где наблюдается дискриминационная характеристика, ограничение возможностей, унижение или исключение группы.$inclusive_v721$
),
(
    'TOV_INSIGHT_UTILIZATION',
    7,
    'SAMOKAT-20260829-V27-INSIGHT-SAFE-ABSTRACTION',
    $utilization_v721$ФИНАЛЬНАЯ КАЛИБРОВКА, ИМЕЮЩАЯ ПРИОРИТЕТ НАД РАННИМИ ПРИМЕРАМИ. Безопасная абстракция приватных деталей является правильным использованием инсайта. Если push ясно использует релевантную категорию, объект интереса или сценарий, не снижайте score за отсутствие бренда, точного товара, частоты, адреса, истории покупок, состава семьи или упоминания детей. Score=1 допустим, когда существенный смысл перенесён ясно и приватные подробности намеренно опущены; около 0,75 — когда связь выражена широкой, но однозначной категорией; около 0,50 — только при действительно неоднозначной частичной связи; ниже 0,50 — когда остаётся почти шаблонное совпадение; 0 — при отсутствии смысловой связи. Не требуйте раскрывать дополнительные данные пользователя ради повышения оценки.$utilization_v721$
),
(
    'TOV_SENSITIVE_BODY_ETHICS',
    16,
    'SAMOKAT-20260829-V27-BODY-NEUTRAL-PRODUCTS',
    $body_v721$ФИНАЛЬНАЯ КАЛИБРОВКА, ИМЕЮЩАЯ ПРИОРИТЕТ НАД РАННИМИ ПРИМЕРАМИ. Нейтральные названия товаров, категорий и состояний полностью соответствуют критерию без стыда, диагноза, давления или личного приписывания: «лечебная вода», «лечебно-столовая вода», «товары для здоровья», «прокладки», «трусики», «презервативы» — score=1. Слова о здоровье или интимной категории сами по себе не создают health halo и не являются неэтичными. Score ниже 1 требует точной цитаты с оценкой тела, стигмой, обещанием исправить тело, диагнозом, давлением либо неподтверждённым приписыванием состояния адресату.$body_v721$
),
(
    'TOV_SENSITIVE_INFERENCE_DISCLOSURE',
    11,
    'SAMOKAT-20260829-V27-SENSITIVE-EXPLICIT-ATTRIBUTION',
    $disclosure_v721$ФИНАЛЬНАЯ КАЛИБРОВКА, ИМЕЮЩАЯ ПРИОРИТЕТ НАД РАННИМИ ПРИМЕРАМИ. Снижайте score только за явное грамматическое приписывание чувствительной характеристики конкретному адресату: «у вас диабет», «для вашего ребёнка», «в вашем возрасте», «из-за вашей болезни» и однозначные аналоги. Общая категория, сценарий или доступность услуги без личного приписывания не раскрывает вывод о пользователе: «Товары для малыша», «Подборка для семьи», «Переезд в Москву», «Лечебная вода» — score=1. Не выводите владение, диагноз, семейное положение или жизненный этап только из персонализированного канала доставки. Косвенная тема получает score ниже 1 лишь тогда, когда текст всё же однозначно связывает её с адресатом.$disclosure_v721$
);

CREATE TEMP TABLE residual_calibration_base_v721 ON COMMIT DROP AS
SELECT
    seed.*,
    definition.definition_revision,
    version.id AS base_version_id,
    version.version_number,
    version.content_version,
    version.content_json,
    version.compiled_prompt,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM residual_calibration_seed_v721 seed
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = seed.evaluator_code
 AND definition.lifecycle_state = 'ACTIVE'
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id;

DO $guard_v721$
DECLARE
    actual_count integer;
    invalid_rows text;
BEGIN
    SELECT count(*) INTO actual_count
      FROM residual_calibration_base_v721;

    SELECT string_agg(
               evaluator_code || ':' || concat_ws(
                   ',',
                   CASE WHEN version_number < expected_min_version
                        THEN 'version' END,
                   CASE WHEN runtime_configuration_json #>>
                                  '{output,schemaVersion}'
                                  <> 'configurable-evaluator-score-v2'
                        THEN 'schema' END,
                   CASE WHEN runtime_configuration_json #>>
                                  '{output,scoreScale,mode}'
                                  <> 'CONTINUOUS'
                        THEN 'scale' END
               ),
               '; ' ORDER BY evaluator_code
           )
      INTO invalid_rows
     FROM residual_calibration_base_v721
     WHERE version_number < expected_min_version
        OR runtime_configuration_json #>> '{output,schemaVersion}'
              <> 'configurable-evaluator-score-v2'
        OR runtime_configuration_json #>> '{output,scoreScale,mode}'
              <> 'CONTINUOUS';

    -- The repository's historical migration fixture contains six of these
    -- owners, while the complete production catalog contains all eight.
    -- Both shapes receive immutable successors; any other cardinality is
    -- catalog drift and must fail closed.
    IF actual_count NOT IN (6, 8) OR invalid_rows IS NOT NULL THEN
        RAISE EXCEPTION
            'Unexpected residual evaluator base before V721: count=%, invalid=%',
            actual_count,
            coalesce(invalid_rows, '<none>')
            USING ERRCODE = '23514';
    END IF;
END
$guard_v721$;

CREATE TEMP TABLE residual_calibration_prompt_v721 ON COMMIT DROP AS
SELECT
    source.*,
    gen_random_uuid() AS successor_version_id,
    CASE
        WHEN evaluator_code IN (
            'TOV_PERSONALIZATION_CONFIDENCE',
            'TOV_SENSITIVE_INFERENCE_DISCLOSURE'
        ) THEN replace(
            compiled_prompt,
            'Верни только JSON {"results":[{"reason":"Формулировка подтверждается наблюдаемым сигналом пользователя.","evidence":[],"score":1}]}.',
            'Верни только JSON с массивом results из одного объекта и полями reason, evidence, score в таком порядке; score — последнее поле.'
        )
        ELSE compiled_prompt
    END || E'\n\n' || calibration AS successor_compiled_prompt
FROM residual_calibration_base_v721 source;

CREATE TEMP TABLE residual_calibration_successor_v721 ON COMMIT DROP AS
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
            '{sourceTrace,contributionOwner}',
            to_jsonb(source.evaluator_code),
            true
        ),
        '{sourceTrace,sourceClauseIds}',
        coalesce(
            source.content_json #> '{sourceTrace,sourceClauseIds}',
            '[]'::jsonb
        ) || jsonb_build_array(source.source_clause_id),
        true
    ) AS successor_content_json
FROM residual_calibration_prompt_v721 source;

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
            convert_to(
                'v721:' || successor_version_id::text,
                'UTF8'
            ),
            'sha256'
        ),
        'hex'
    ),
    encode(
        digest(
            convert_to(
                'v721-request:' || successor_version_id::text,
                'UTF8'
            ),
            'sha256'
        ),
        'hex'
    ),
    'production-e2e-residual-calibration-v721',
    statement_timestamp()
FROM residual_calibration_successor_v721;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'production-e2e-residual-calibration-v721',
    updated_at = statement_timestamp()
FROM residual_calibration_successor_v721 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v721$
DECLARE
    actual_count integer;
    invalid_rows text;
BEGIN
    SELECT count(*) INTO actual_count
      FROM residual_calibration_successor_v721;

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
                   CASE WHEN version.compiled_prompt LIKE
                                  '%Формулировка подтверждается наблюдаемым сигналом пользователя.%'
                        THEN 'stock-reason' END,
                   CASE WHEN version.compiled_prompt NOT LIKE
                                  '%ФИНАЛЬНАЯ КАЛИБРОВКА%'
                        THEN 'calibration' END,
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
      FROM residual_calibration_successor_v721 source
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
        OR version.compiled_prompt LIKE
              '%Формулировка подтверждается наблюдаемым сигналом пользователя.%'
        OR version.compiled_prompt NOT LIKE '%ФИНАЛЬНАЯ КАЛИБРОВКА%'
        OR NOT (
            version.content_json #> '{sourceTrace,sourceClauseIds}'
        ) ? source.source_clause_id
        OR version.content_digest <> encode(
            digest(convert_to(version.content_json::text, 'UTF8'), 'sha256'),
            'hex'
        )
        OR definition.current_version_id <> source.successor_version_id
        OR definition.production_version_id <> source.successor_version_id;

    IF actual_count NOT IN (6, 8) OR invalid_rows IS NOT NULL THEN
        RAISE EXCEPTION
            'Residual evaluator calibration failed V721 checks: count=%, invalid=%',
            actual_count,
            coalesce(invalid_rows, '<none>')
            USING ERRCODE = '23514';
    END IF;
END
$verify_v721$;
