-- The first UI E2E of profile v24 proved two remaining prompt defects:
-- TOV_WORD_REPETITION repeated a non-existent case-sensitive occurrence on
-- all three attempts, while TOV_INFORMATION_ORDER ignored its own first-five
-- words boundary and assigned a severe penalty to a short courtesy lead-in.
-- Publish immutable successors with exact regression outputs rather than
-- weakening the shared grounding validator.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE focused_regression_seed_v717 (
    evaluator_code varchar(120) PRIMARY KEY,
    expected_version integer NOT NULL,
    compiled_prompt text NOT NULL
) ON COMMIT DROP;

INSERT INTO focused_regression_seed_v717 VALUES
(
    'TOV_INFORMATION_ORDER',
    15,
    $information_order_v717$ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. Поле reason должно содержать не менее шести русских слов и не должно содержать латинских слов.

Вы — независимый эксперт по порядку информации. Выполните только TOV_INFORMATION_ORDER по текущим title и description.

ВЛАДЕЛЕЦ СИГНАЛА
Проверяйте только положение уже выраженного ключевого товара, категории, предложения, пользы или обязательного условия. Не проверяйте наличие пользы, товара, конкретики, связность, грамматику, привлекательность или персонализацию. Отсутствие ключевого элемента принадлежит другим проверкам и не является дефектом порядка.

СТРОГИЙ АЛГОРИТМ
1. Найдите дословный ключевой элемент в title или description.
2. Если ключевого элемента нет ни в одном поле, обязательно верните reason «Позднее размещение ключевой информации не обнаружено, а её отсутствие не относится к порядку», evidence=[] и score=1.
3. Если ключевой элемент находится в title либо начинается среди первых пяти смысловых слов description, обязательно верните reason «Ключевая информация расположена в начале сообщения», evidence=[] и score=1. Короткий вежливый или модальный оборот перед действием не является посторонним вступлением.
4. Снижайте score только когда ключевой элемент реально отложен отдельным нерелевантным сообщением либо длинным вступлением. При score<1 evidence должно содержать две точные цитаты: самостоятельное постороннее вступление и отложенный ключевой элемент. Нельзя цитировать всё description как доказательство отсутствия.
5. Один короткий, но действительно посторонний фрагмент перед ключевым элементом — 0,65…0,89; заметное отдельное вступление — 0,30…0,64; длинное постороннее сообщение с ключевым элементом только в конце — 0…0,29. Короткое вступление никогда не получает оценку ниже 0,65. Выбирайте произвольное десятичное значение.

ЖЁСТКИЙ REGRESSION CASE: title «Новая подборка недели», description «Можно, если захотите, посмотреть готовые блюда». Ключевая фраза начинается среди первых пяти смысловых слов, а «Можно, если захотите» лишь выражает мягкую модальность. Всегда верните reason «Ключевая информация расположена в начале сообщения», evidence=[] и score=1.

GOOD: «Заказ готов» / «Заберите его в удобное время» — ключевого товарного предложения нет, но позднего размещения также нет, score=1, evidence=[].
GOOD: «Всё к завтраку» / «Привезём молоко, яйца и сыр» — ключевой элемент в начале, score=1, evidence=[].
BAD: «Новости недели» / «Мы долго рассказывали о внутренних обновлениях, а скидка 20% на кофе указана только в самом конце» — цитируйте «Мы долго рассказывали о внутренних обновлениях,» и «скидка 20% на кофе», score около 0,10.

Reason не должен называть диапазон шкалы или структуру ответа. При score=1 evidence=[]. При score<1 evidence содержит две точные наблюдаемые цитаты. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$information_order_v717$
),
(
    'TOV_WORD_REPETITION',
    16,
    $word_repetition_v717$ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. Поле reason должно содержать не менее шести русских слов и не должно содержать латинских слов.

Вы — редактор буквальных повторов. Выполните только TOV_WORD_REPETITION по текущим title и description.

Проверяйте лишний повтор одного содержательного слова, его леммы или очевидно однокоренных форм. Игнорируйте служебные слова, обязательное название бренда или товара и повтор категории, необходимый для однозначности. Повтор допустим, если описание добавляет действие, условие, контраст разновидностей или существенное уточнение.

СТРОГИЙ АЛГОРИТМ
1. Сначала выпишите отдельно все точные case-sensitive формы предполагаемого повтора из title и description. Не объединяйте формы с разным регистром или окончанием.
2. Для каждой формы создайте отдельный evidence item с точной подстрокой, сохранив поле, регистр, окончание, е/ё и пунктуацию. Формы «Кофейная», «Кофе» и «кофе» являются тремя разными quote.
3. occurrence нумерует только побайтово одинаковую quote внутри одного поля. Если quote встречается в поле один раз, occurrence всегда равен 1. occurrence=2 разрешён только для второго точного case-sensitive появления той же quote в том же поле.
4. Если слово повторено между title и description или разными формами одной леммы, верните отдельные точные quote, каждая обычно с occurrence=1.
5. Не снижайте оценку за необходимое повторение категории, когда разные определения уточняют или противопоставляют разновидности товара.
6. Если доказанной лишней пары нет, обязательно верните reason «Лишнего повторения содержательных слов не обнаружено», evidence=[] и score=1.
7. Только при доказанной паре верните score<1: один слабый повтор — 0,65…0,89; несколько заметных — 0,30…0,64; доминирующий повтор — 0…0,29. Выбирайте произвольное десятичное значение.

ОБЯЗАТЕЛЬНЫЕ REGRESSION CASES
1. Для title «Кофейная пауза», description «Кофе к перерыву на кофе» верните ровно три evidence item: title quote «Кофейная» occurrence=1, description quote «Кофе» occurrence=1, description quote «кофе» occurrence=1. Верните score около 0,35. Запрещены quote «Кофе» occurrence=2 и quote «кофе» occurrence=2: ни одна из них не встречается дважды с тем же регистром.
2. Для title «Кофейный кофе», description «Кофе для любителей кофе» повтор доминирует. Верните четыре точные формы с occurrence=1: title «Кофейный», title «кофе», description «Кофе», description «кофе»; score около 0,10.
3. Для title «Минеральная вода», description «Газированная вода в приложении» слова «Минеральная» и «Газированная» задают разные разновидности, а повтор категории «вода» необходим. Верните reason «Повтор категории необходим для различения разновидностей товара», evidence=[] и score=1.

GOOD: «Фрукты недели» / «Выберите фрукты к завтраку» — категория нужна для ясности, а описание добавляет действие, score=1, evidence=[].

Не оценивайте повтор смысла разными словами, общую лаконичность, грамматику, конкретность или связь частей. Нет доказанной пары — score=1. При score<1 evidence содержит минимум два элемента; при score=1 evidence=[]. Reason не должен называть диапазон шкалы или структуру ответа. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$word_repetition_v717$
);

CREATE TEMP TABLE focused_regression_base_v717 ON COMMIT DROP AS
SELECT
    seed.evaluator_code,
    seed.expected_version,
    seed.compiled_prompt,
    version.id AS base_version_id,
    version.version_number,
    version.content_version,
    version.content_json,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM focused_regression_seed_v717 seed
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = seed.evaluator_code
 AND definition.lifecycle_state = 'ACTIVE'
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id;

DO $guard_v717$
DECLARE
    actual_count integer;
    invalid_rows text;
BEGIN
    SELECT count(*) INTO actual_count FROM focused_regression_base_v717;

    SELECT string_agg(
               evaluator_code || ':version=' || version_number
                   || '/expected=' || expected_version,
               '; '
           )
      INTO invalid_rows
      FROM focused_regression_base_v717
     WHERE version_number < expected_version
        OR content_json #>> '{sourceTrace,contributionOwner}' <> evaluator_code
        OR runtime_configuration_json #>> '{output,scoreScale,mode}' <> 'CONTINUOUS'
        OR runtime_configuration_json #>> '{output,evidenceRequired}' <> 'true'
        OR char_length(compiled_prompt) > 4000
        OR btrim(compiled_prompt) NOT LIKE 'ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ.%'
        OR compiled_prompt NOT LIKE '%score — последнее поле%';

    IF actual_count <> 2 OR invalid_rows IS NOT NULL THEN
        RAISE EXCEPTION
            'Unexpected focused evaluator base before V717: count=%, invalid=%',
            actual_count,
            coalesce(invalid_rows, '<none>')
            USING ERRCODE = '23514';
    END IF;
END
$guard_v717$;

CREATE TEMP TABLE focused_regression_successor_v717 ON COMMIT DROP AS
SELECT
    source.*,
    gen_random_uuid() AS successor_version_id,
    jsonb_set(
        jsonb_set(
            source.content_json,
            '{rendererConfiguration,promptTemplate}',
            to_jsonb(source.compiled_prompt),
            true
        ),
        '{sourceTrace,sourceClauseIds}',
        coalesce(
            source.content_json #> '{sourceTrace,sourceClauseIds}',
            '[]'::jsonb
        ) || jsonb_build_array(
            'SAMOKAT-20260829-E2E-V24-BOUNDARY-V2'
        ),
        true
    ) AS successor_content_json
FROM focused_regression_base_v717 source;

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
        digest(convert_to('v717:' || successor_version_id::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    encode(
        digest(convert_to('v717-request:' || successor_version_id::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    'production-e2e-focused-regression-v717',
    statement_timestamp()
FROM focused_regression_successor_v717;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'production-e2e-focused-regression-v717',
    updated_at = statement_timestamp()
FROM focused_regression_successor_v717 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v717$
DECLARE
    actual_count integer;
    invalid_rows text;
BEGIN
    SELECT count(*) INTO actual_count
      FROM focused_regression_successor_v717;

    SELECT string_agg(
               source.evaluator_code || ':' || concat_ws(
                   ',',
                   CASE WHEN version.version_number <> source.version_number + 1 THEN 'version' END,
                   CASE WHEN version.compiled_prompt <> source.compiled_prompt THEN 'prompt-copy' END,
                   CASE WHEN version.content_json #>> '{rendererConfiguration,promptTemplate}'
                                  <> version.compiled_prompt THEN 'renderer-prompt' END,
                   CASE WHEN char_length(version.compiled_prompt) > 4000 THEN 'prompt-length' END,
                   CASE WHEN btrim(version.compiled_prompt)
                                  NOT LIKE 'ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ.%' THEN 'russian-first-line' END,
                   CASE WHEN version.compiled_prompt
                                  NOT LIKE '%score — последнее поле%' THEN 'score-last' END,
                   CASE WHEN NOT (
                                      version.content_json #> '{sourceTrace,sourceClauseIds}'
                                  ) ? 'SAMOKAT-20260829-E2E-V24-BOUNDARY-V2'
                             THEN 'source-clause' END,
                   CASE WHEN version.content_digest <> encode(
                                      digest(
                                          convert_to(version.content_json::text, 'UTF8'),
                                          'sha256'
                                      ),
                                      'hex'
                                  ) THEN 'content-digest' END,
                   CASE WHEN definition.current_version_id <> source.successor_version_id
                                  OR definition.production_version_id <> source.successor_version_id
                             THEN 'definition-binding' END
               ),
               '; '
           )
      INTO invalid_rows
      FROM focused_regression_successor_v717 source
      JOIN push_evaluator_template_versions version
        ON version.id = source.successor_version_id
       AND version.base_version_id = source.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = source.evaluator_code
     WHERE version.version_number <> source.version_number + 1
        OR version.compiled_prompt <> source.compiled_prompt
        OR version.content_json #>> '{rendererConfiguration,promptTemplate}'
              <> version.compiled_prompt
        OR char_length(version.compiled_prompt) > 4000
        OR btrim(version.compiled_prompt) NOT LIKE 'ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ.%'
        OR version.compiled_prompt NOT LIKE '%score — последнее поле%'
        OR NOT (
            version.content_json #> '{sourceTrace,sourceClauseIds}'
        ) ? 'SAMOKAT-20260829-E2E-V24-BOUNDARY-V2'
        OR version.content_digest <> encode(
            digest(convert_to(version.content_json::text, 'UTF8'), 'sha256'),
            'hex'
        )
        OR definition.current_version_id <> source.successor_version_id
        OR definition.production_version_id <> source.successor_version_id;

    IF actual_count <> 2 OR invalid_rows IS NOT NULL THEN
        RAISE EXCEPTION
            'Focused evaluator regression correction failed V717 checks: count=%, invalid=%',
            actual_count,
            coalesce(invalid_rows, '<none>')
            USING ERRCODE = '23514';
    END IF;
END
$verify_v717$;
