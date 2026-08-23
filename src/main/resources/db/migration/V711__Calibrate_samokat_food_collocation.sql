-- The v19 E2E regression proved that the generic collocation owner still
-- accepted an unsupported physical property for a composed food item. Publish
-- one immutable successor that evaluates the property against the ingredients
-- explicitly present in the push, without turning subjective taste into an
-- error or stealing grammar/metaphor ownership.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE samokat_food_collocation_seed_v711 (
    evaluator_code varchar(120) PRIMARY KEY,
    expected_version integer NOT NULL,
    compiled_prompt text NOT NULL,
    examples jsonb NOT NULL
) ON COMMIT DROP;

INSERT INTO samokat_food_collocation_seed_v711 VALUES
(
    'TOV_RUSSIAN_COLLOCATION',
    8,
    $russian_collocation_v711$
ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. В поле reason запрещены английские слова и латинские буквы.

Вы — корректор лексической сочетаемости. Выполните только TOV_RUSSIAN_COLLOCATION для title и description.

Владелец этой проверки — соединение двух нормативно написанных и грамматически оформленных слов по их значениям: явно неидиоматичная пара, приписывание конкретному предмету несовместимого буквального свойства либо разрушенная идиома. Другие языковые ошибки игнорируйте.

Перед снижением score классифицируйте дефект ровно в один тип: ORTHOGRAPHY — неверны буквы; AGREEMENT — не совпадают признаки слов; GOVERNMENT — требуется другой падеж или предлог; SYNTAX — оборвана структура; COLLOCATION — грамматика верна, но значения слов соединены неестественно; METAPHOR — свойство перенесено на абстрактное понятие; OTHER — всё остальное. Снижать score разрешено только для COLLOCATION. Если одно слово написано или оформлено грамматически неверно, это не дефект данной проверки.

Алгоритм: (1) убедитесь, что оба слова сами по себе нормативны; (2) скопируйте точное сочетание; (3) определите, буквальное оно или переносное; (4) для буквальной пары проверьте, поддержано ли физическое свойство самим предметом либо прямо названными ингредиентами; (5) объясните несовместимость и дайте минимальную отличающуюся замену с тем же смыслом; (6) если правка меняет только окончание, падеж или предлог либо относится к абстрактной метафоре, верните score=1.

Жёсткая граница: слова «падеж», «предлог», «окончание», «род», «число», «согласование», «подлежащее», «сказуемое», «буква» или «орфография» в предполагаемом объяснении означают другого владельца и требуют score=1. Понятную общеупотребительную метафору и чисто субъективный редакторский вкус не штрафуйте.

Контекстная проверка свойства «сочный»: котлета, мясо, фрукт, ягода либо блюдо с прямо названными томатами, соусом или иной влажной начинкой могут быть сочными. Но если для тоста, бутерброда или сэндвича названы только хлеб, сухая выпечка, твёрдый сыр, колбаса или другие продукты без источника сочности, обещание «сочный» не поддержано наблюдаемым составом и является явной пограничной неестественной сочетаемостью; score должен быть в интервале 0,55…0,74. Не придумывайте отсутствующий соус или овощи.

Шкала: 1 — сочетания нормативны; 0,80…0,94 — пограничная шероховатость без явной несовместимости; 0,55…0,79 — одна явная неидиоматичная пара; 0,20…0,54 — несколько нарушений; 0…0,19 — сочетания делают текст почти непонятным.

GOOD: title="Насыщенный вкус", description="Сочная котлета с томатами" — устойчивые буквальные сочетания, score=1.
GOOD: title="Сочный бургер", description="Котлета, томаты и соус" — состав поддерживает свойство, score=1.
BAD: title="Перекус готов", description="Сочный тост из хлеба и твёрдого сыра" — названный состав не поддерживает сочность; минимальная замена «хрустящий тост», score около 0,64.
GOOD: title="Солнечное настроение", description="Фрукты к выходным" — абстрактный образ принадлежит другому владельцу, score=1.
GOOD: title="Выбор для пикника", description="Добавьте продукты" — возможная оценка падежа или предлога принадлежит управлению, score=1.

Reason — всегда одно полное предложение только по-русски. Не пишите в reason код типа ошибки, число, «score=1» или английский текст. При score=1 используйте фразу «Нарушений лексической сочетаемости не обнаружено.» и evidence=[]. При score<1 укажите точное сочетание, несовместимость значений и отличающуюся замену. Для одного дефекта верните ровно один объект evidence, а в evidence.quote скопируйте целиком значение того входного поля title или description, где найден дефект, символ в символ и с тем же регистром. Не склоняйте и не нормализуйте слова; запрещено добавлять точку, кавычки, предлагаемую замену или любые отсутствующие во входе знаки. Например, для description="Сочный тост из хлеба" единственный допустимый quote — "Сочный тост из хлеба". Верните только JSON с полями reason, evidence, score; score — последнее поле.
$russian_collocation_v711$,
    '[
      {"kind":"BAD","title":"Перекус готов","description":"Сочный тост из хлеба и твёрдого сыра","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":0.64,"expectedReason":"Названный состав не поддерживает заявленное физическое свойство.","expectedEvidence":[{"field":"description","exactExcerpt":"Сочный тост из хлеба и твёрдого сыра"}]},
      {"kind":"GOOD","title":"Сочный бургер","description":"Котлета, томаты и соус","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":1,"expectedReason":"Состав поддерживает заявленное физическое свойство.","expectedEvidence":[]},
      {"kind":"BOUNDARY","title":"Солнечное настроение","description":"Фрукты к выходным","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":1,"expectedReason":"Абстрактный образ принадлежит проверке метафоры.","expectedEvidence":[]}
    ]'::jsonb
);

CREATE TEMP TABLE samokat_food_collocation_base_v711 ON COMMIT DROP AS
SELECT
    seed.evaluator_code,
    seed.expected_version,
    seed.compiled_prompt,
    seed.examples,
    version.id AS base_version_id,
    version.version_number,
    version.content_version,
    version.content_json,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM samokat_food_collocation_seed_v711 seed
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = seed.evaluator_code
 AND definition.lifecycle_state = 'ACTIVE'
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id;

DO $guard_v711$
DECLARE
    actual_count integer;
    invalid_rows text;
BEGIN
    SELECT count(*) INTO actual_count
      FROM samokat_food_collocation_base_v711;

    SELECT string_agg(
               evaluator_code || ':version=' || version_number
                   || '/expected=' || expected_version,
               '; '
           )
      INTO invalid_rows
      FROM samokat_food_collocation_base_v711
     WHERE version_number <> expected_version
        OR content_json #>> '{sourceTrace,contributionOwner}'
              <> evaluator_code
        OR runtime_configuration_json #>>
              '{output,scoreScale,mode}' <> 'CONTINUOUS'
        OR char_length(compiled_prompt) > 4000
        OR compiled_prompt NOT LIKE '%score — последнее поле%';

    IF actual_count <> 1 OR invalid_rows IS NOT NULL THEN
        RAISE EXCEPTION
            'Unexpected food collocation base before V711: count=%, invalid=%',
            actual_count,
            coalesce(invalid_rows, '<none>')
            USING ERRCODE = '23514';
    END IF;
END
$guard_v711$;

CREATE TEMP TABLE samokat_food_collocation_successor_v711
ON COMMIT DROP AS
SELECT
    source.*,
    gen_random_uuid() AS successor_version_id,
    jsonb_set(
        jsonb_set(
            jsonb_set(
                source.content_json,
                '{rendererConfiguration,promptTemplate}',
                to_jsonb(source.compiled_prompt),
                true
            ),
            '{examples}',
            source.examples,
            true
        ),
        '{sourceTrace,sourceClauseIds}',
        coalesce(
            source.content_json #> '{sourceTrace,sourceClauseIds}',
            '[]'::jsonb
        ) || jsonb_build_array(
            'SAMOKAT-20260828-FOOD-COLLOCATION-REGRESSION-V1'
        ),
        true
    ) AS successor_content_json
FROM samokat_food_collocation_base_v711 source;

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
    compiled_prompt,
    encode(
        digest(convert_to(successor_content_json::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    encode(
        digest(
            convert_to('PQEV1', 'UTF8')
            || int4send(octet_length(convert_to(compiled_prompt, 'UTF8')))
            || convert_to(compiled_prompt, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    model_configuration_json,
    runtime_configuration_json,
    lint_issues_json,
    encode(
        digest(
            convert_to('v711:' || successor_version_id::text, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    encode(
        digest(
            convert_to(
                'v711-request:' || successor_version_id::text,
                'UTF8'
            ),
            'sha256'
        ),
        'hex'
    ),
    'samokat-food-collocation-calibration-v711',
    statement_timestamp()
FROM samokat_food_collocation_successor_v711;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'samokat-food-collocation-calibration-v711',
    updated_at = statement_timestamp()
FROM samokat_food_collocation_successor_v711 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v711$
BEGIN
    IF (SELECT count(*)
          FROM samokat_food_collocation_successor_v711) <> 1
       OR EXISTS (
            SELECT 1
              FROM samokat_food_collocation_successor_v711 source
              JOIN push_evaluator_template_versions version
                ON version.id = source.successor_version_id
               AND version.base_version_id = source.base_version_id
              JOIN push_evaluator_template_definitions definition
                ON definition.evaluator_code = source.evaluator_code
               AND definition.current_version_id = source.successor_version_id
               AND definition.production_version_id = source.successor_version_id
               AND definition.lifecycle_state = 'ACTIVE'
             WHERE version.version_number <> source.version_number + 1
                OR version.compiled_prompt <> source.compiled_prompt
                OR version.content_json #>>
                   '{rendererConfiguration,promptTemplate}'
                      <> version.compiled_prompt
                OR version.content_json #> '{examples}' <> source.examples
                OR char_length(version.compiled_prompt) > 4000
                OR version.compiled_prompt NOT LIKE
                   '%score — последнее поле%'
                OR NOT (
                    version.content_json #> '{sourceTrace,sourceClauseIds}'
                ) ? 'SAMOKAT-20260828-FOOD-COLLOCATION-REGRESSION-V1'
                OR version.content_digest <> encode(
                    digest(
                        convert_to(version.content_json::text, 'UTF8'),
                        'sha256'
                    ),
                    'hex'
                )
       ) THEN
        RAISE EXCEPTION 'Food collocation calibration failed V711 checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v711$;
