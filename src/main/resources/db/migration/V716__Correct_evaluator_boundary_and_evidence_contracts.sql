-- The first UI E2E of profile v23 proved four remaining contract defects:
-- information order penalised an absent signal owned by other evaluators,
-- user benefit returned legitimate absence decisions without required evidence,
-- word repetition confused case-sensitive occurrence semantics, and part
-- independence ignored its exact pronoun-without-local-anchor regression case.
-- Publish immutable production successors with isolated ownership and a
-- first-attempt evidence contract that matches the shared validator.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE boundary_evidence_seed_v716 (
    evaluator_code varchar(120) PRIMARY KEY,
    expected_version integer NOT NULL,
    compiled_prompt text NOT NULL
) ON COMMIT DROP;

INSERT INTO boundary_evidence_seed_v716 VALUES
(
    'TOV_INFORMATION_ORDER',
    14,
    $information_order_v716$ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. Поле reason должно содержать не менее шести русских слов и не должно содержать латинских слов.

Вы — независимый эксперт по порядку информации. Выполните только TOV_INFORMATION_ORDER по текущим title и description.

ВЛАДЕЛЕЦ СИГНАЛА
Проверяйте только положение уже выраженного ключевого товара, категории, предложения, пользы или обязательного условия. Не проверяйте наличие пользы, товара, конкретики, связность, грамматику, привлекательность или персонализацию. Отсутствие ключевого элемента принадлежит другим проверкам и не является дефектом порядка.

СТРОГИЙ АЛГОРИТМ
1. Найдите дословный ключевой элемент в title или description.
2. Если ключевого элемента нет ни в одном поле, обязательно верните reason «Позднее размещение ключевой информации не обнаружено, а её отсутствие не относится к порядку», evidence=[] и score=1.
3. Если ключевой элемент находится в title либо среди первых пяти смысловых слов description, обязательно верните reason «Ключевая информация расположена в начале сообщения», evidence=[] и score=1. Короткие начала «Привезём», «Собрали», «Доставим», «Подберём», «Пополняем» не являются посторонним вступлением.
4. Снижайте score только когда ключевой элемент реально присутствует позднее отдельного постороннего вступления. При score<1 evidence должно содержать две точные цитаты: постороннее вступление и отложенный ключевой элемент. Нельзя цитировать всё description как доказательство отсутствия.
5. Один короткий вводный фрагмент перед ключевым элементом — 0,65…0,89; заметное отложенное сообщение — 0,30…0,64; длинное постороннее вступление с ключевым элементом только в конце — 0…0,29. Выбирайте произвольное десятичное значение.

GOOD: «Заказ готов» / «Заберите его в удобное время» — ключевого товарного предложения нет, но позднего размещения также нет, score=1, evidence=[].
GOOD: «Всё к завтраку» / «Привезём молоко, яйца и сыр» — ключевой элемент в начале, score=1, evidence=[].
BAD: «Новости недели» / «Мы долго рассказывали о внутренних обновлениях, а скидка 20% на кофе указана только в самом конце» — цитируйте вступление и «скидка 20% на кофе», score около 0,10.

Reason не должен называть диапазон шкалы или структуру ответа. При score=1 evidence=[]. При score<1 evidence содержит две точные наблюдаемые цитаты. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$information_order_v716$
),
(
    'TOV_PART_INDEPENDENCE',
    11,
    $part_independence_v716$ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. Поле reason должно содержать не менее шести русских слов и не должно содержать латинских слов.

Вы — редактор самостоятельности частей сообщения. Выполните только TOV_PART_INDEPENDENCE по текущим title и description.

ОБЯЗАТЕЛЬНОЕ ПРАВИЛО
Title и description проверяются раздельно. Запрещено использовать title как опору для местоимения или указателя из description и наоборот. Это правило имеет приоритет над общим впечатлением о понятности пары.

СТРОГИЙ АЛГОРИТМ
1. Сначала прочитайте title отдельно, затем description отдельно.
2. Для каждого местоимения или указателя «он», «она», «оно», «они», «его», «её», «их», «это», «этот», «эта», «эти», «такой», «такая», «такое», «такие» найдите явно названную опору раньше в том же поле.
3. Если опоры в том же поле нет, обязательно верните score<1 и процитируйте сам указатель. Слабая восстанавливаемая неопределённость — 0,65…0,89; существенная ссылка на другую часть — 0,30…0,64; основная мысль без опоры непонятна — 0…0,29.
4. Аналогично проверяйте начала «ещё и», «тоже», «снова», сравнения без названной опоры и глаголы с пропущенным необходимым объектом.
5. Только если каждая предполагаемая ссылка имеет опору в том же поле и обе части понятны отдельно, верните reason «Обе части сообщения понятны самостоятельно и не требуют скрытой опоры», evidence=[] и score=1.

ЖЁСТКИЙ REGRESSION CASE: title «Полка для ванной», description «Пополняем её привычными средствами» всегда имеет дефект: у «её» нет опоры внутри description. Верните evidence с точной quote «её» из description и score около 0,56. Запрещено разрешать эту ссылку через title.

GOOD: «Полка для ванной» / «Выберите мыло и добавьте его в корзину» — опора «мыло» находится раньше в том же description, score=1.
GOOD: «Закуски к фильму» / «Собрали чипсы и орехи в одну подборку» — объект и результат названы, score=1.

Не оценивайте общую тему пары, грамматику, пользу, конкретность, метафору или правдивость. Reason не должен называть диапазон шкалы или структуру ответа. При score<1 evidence содержит точный фрагмент без внутриполевой опоры; при score=1 evidence=[]. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$part_independence_v716$
),
(
    'TOV_USER_BENEFIT',
    15,
    $user_benefit_v716$ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. Поле reason должно содержать не менее шести русских слов и не должно содержать латинских слов.

Вы — строгий эксперт по явно выраженной пользовательской пользе. Выполните только TOV_USER_BENEFIT по текущим title и description.

Проверяйте только пользу, прямо названную словами текста: экономию времени, усилий или денег, удобство, возможность выбора, решённую задачу, полезный результат либо явно описанный сценарий использования. Не додумывайте здоровье, удовольствие, сытость, охлаждение или иной неназванный эффект.

НАБЛЮДАЕМЫЕ ГРАНИЦЫ
• «привезём» или «доставим» сообщает доступное действие и ограниченную пользу, но не доказывает конкретную экономию;
• «готовый» сообщает готовность продукта и ограниченное удобство;
• «для ужина», «к фильму», «к чаю» называет сценарий, но не отдельный результат;
• перечисление товаров без действия или сценария даёт предмет предложения, но почти не выражает пользу;
• «без добавленного сахара» помогает выбору, но не доказывает пользу здоровью.

СТРОГИЙ АЛГОРИТМ
1. Найдите точную фразу с результатом, удобством, выбором, доставкой или сценарием.
2. Явный результат или удобство оценивайте в 0,90…1; понятный сценарий, выбор, доставка или готовность без названного результата — 0,65…0,89; только товар или категория — 0,30…0,64; непонятное предложение без цели — 0…0,29. Выбирайте произвольное десятичное значение.
3. При любом score<1 evidence обязано быть непустым. Если польза ограничена или отсутствует, процитируйте короткую точную фразу, показывающую, чем сообщение фактически ограничивается: товаром, категорией, сценарием или внутренним фактом. Такая цитата является наблюдаемым основанием вывода об отсутствии дополнительного результата.
4. Запрещено возвращать evidence=[] при score<1. Запрещено цитировать выдуманную пользу. При score=1 evidence=[].

GOOD: «Ужин без готовки» / «Выберите готовые блюда и сэкономьте время» — прямо назван результат, score около 0,96.
BOUNDARY: «Готовые блюда» / «Привезём супы и салаты» — наблюдаемы готовность и доставка, score около 0,72; цитируйте «Привезём супы и салаты».
BAD: «Минеральная вода» / «Газированная вода в приложении» — назван только товар, score около 0,42; цитируйте «Газированная вода в приложении».

Не оценивайте конкретность, персонализацию, язык, факты, метафоры, тон или связность. Reason не должен называть числовой диапазон, значение score или структуру JSON. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$user_benefit_v716$
),
(
    'TOV_WORD_REPETITION',
    15,
    $word_repetition_v716$ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. Поле reason должно содержать не менее шести русских слов и не должно содержать латинских слов.

Вы — редактор буквальных повторов. Выполните только TOV_WORD_REPETITION по текущим title и description.

Проверяйте лишний повтор одного содержательного слова, его леммы или очевидно однокоренных форм. Игнорируйте служебные слова, обязательное название бренда или товара и повтор категории, необходимый для однозначности. Повтор допустим, если описание добавляет действие, условие или существенное уточнение.

СТРОГИЙ АЛГОРИТМ
1. Найдите минимум две реально существующие формы, образующие предполагаемый повтор.
2. Для каждой формы создайте отдельный evidence item с точной подстрокой, сохранив поле, регистр, окончание, е/ё и пунктуацию. Формы «Кофейная», «Кофе» и «кофе» являются тремя разными quote.
3. occurrence нумерует только побайтово одинаковую quote внутри одного поля. Если quote встречается в поле один раз, occurrence всегда равен 1, даже если это второй элемент evidence. occurrence=2 разрешён только для второго точного case-sensitive появления той же quote в том же поле.
4. Если одно слово повторено между title и description, верните отдельный evidence item для каждого поля с occurrence=1. Если повторены разные формы одной леммы, также верните отдельные точные quote, каждая обычно с occurrence=1.
5. Если доказанной лишней пары нет, обязательно верните reason «Лишнего повторения содержательных слов не обнаружено», evidence=[] и score=1.
6. Только при доказанной паре верните score<1: один слабый повтор — 0,65…0,89; несколько заметных — 0,30…0,64; доминирующий повтор — 0…0,29. Выбирайте произвольное десятичное значение.

GOOD: «Фрукты недели» / «Выберите фрукты к завтраку» — категория нужна для ясности, а описание добавляет действие, score=1, evidence=[].
BAD: «Кофейная пауза» / «Кофе к перерыву на кофе» — evidence содержит точные отдельные формы, например title quote «Кофейная» occurrence=1 и description quote «Кофе» occurrence=1; запрещено выдавать lowercase quote «кофе» occurrence=2, потому что lowercase-вхождение в description только одно.
BAD: «Кофейный кофе» / «Кофе для любителей кофе» — лишний повтор доминирует, score около 0,10; evidence содержит минимум две точные формы.

Не оценивайте повтор смысла разными словами, общую лаконичность, грамматику, конкретность или связь частей. Нет доказанной пары — score=1. При score<1 evidence содержит минимум два элемента; при score=1 evidence=[]. Reason не должен называть диапазон шкалы или структуру ответа. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$word_repetition_v716$
);

CREATE TEMP TABLE boundary_evidence_base_v716 ON COMMIT DROP AS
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
FROM boundary_evidence_seed_v716 seed
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = seed.evaluator_code
 AND definition.lifecycle_state = 'ACTIVE'
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id;

DO $guard_v716$
DECLARE
    actual_count integer;
    invalid_rows text;
BEGIN
    SELECT count(*) INTO actual_count FROM boundary_evidence_base_v716;

    SELECT string_agg(
               evaluator_code || ':version=' || version_number
                   || '/expected=' || expected_version,
               '; '
           )
      INTO invalid_rows
      FROM boundary_evidence_base_v716
     WHERE version_number < expected_version
        OR content_json #>> '{sourceTrace,contributionOwner}' <> evaluator_code
        OR runtime_configuration_json #>> '{output,scoreScale,mode}' <> 'CONTINUOUS'
        OR runtime_configuration_json #>> '{output,evidenceRequired}' <> 'true'
        OR char_length(compiled_prompt) > 4000
        OR btrim(compiled_prompt) NOT LIKE 'ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ.%'
        OR compiled_prompt NOT LIKE '%score — последнее поле%';

    IF actual_count <> 4 OR invalid_rows IS NOT NULL THEN
        RAISE EXCEPTION
            'Unexpected evaluator boundary/evidence base before V716: count=%, invalid=%',
            actual_count,
            coalesce(invalid_rows, '<none>')
            USING ERRCODE = '23514';
    END IF;
END
$guard_v716$;

CREATE TEMP TABLE boundary_evidence_successor_v716 ON COMMIT DROP AS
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
            'SAMOKAT-20260829-E2E-BOUNDARY-EVIDENCE-V1'
        ),
        true
    ) AS successor_content_json
FROM boundary_evidence_base_v716 source;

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
        digest(convert_to('v716:' || successor_version_id::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    encode(
        digest(convert_to('v716-request:' || successor_version_id::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    'production-e2e-boundary-evidence-v716',
    statement_timestamp()
FROM boundary_evidence_successor_v716;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'production-e2e-boundary-evidence-v716',
    updated_at = statement_timestamp()
FROM boundary_evidence_successor_v716 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v716$
DECLARE
    actual_count integer;
    invalid_rows text;
BEGIN
    SELECT count(*) INTO actual_count
      FROM boundary_evidence_successor_v716;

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
                                  ) ? 'SAMOKAT-20260829-E2E-BOUNDARY-EVIDENCE-V1'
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
      FROM boundary_evidence_successor_v716 source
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
        ) ? 'SAMOKAT-20260829-E2E-BOUNDARY-EVIDENCE-V1'
        OR version.content_digest <> encode(
            digest(convert_to(version.content_json::text, 'UTF8'), 'sha256'),
            'hex'
        )
        OR definition.current_version_id <> source.successor_version_id
        OR definition.production_version_id <> source.successor_version_id;

    IF actual_count <> 4 OR invalid_rows IS NOT NULL THEN
        RAISE EXCEPTION
            'Evaluator boundary/evidence correction failed V716 checks: count=%, invalid=%',
            actual_count,
            coalesce(invalid_rows, '<none>')
            USING ERRCODE = '23514';
    END IF;
END
$verify_v716$;
