-- Nine production audits showed that five evaluators repeatedly returned an
-- English first answer and that three of them allowed a no-defect score below
-- one while the shared validator required evidence for every score below one.
-- Publish immutable prompt successors that make the first-attempt contract
-- explicit while preserving continuous scores after a proven defect.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE output_contract_seed_v715 (
    evaluator_code varchar(120) PRIMARY KEY,
    expected_version integer NOT NULL,
    compiled_prompt text NOT NULL
) ON COMMIT DROP;

INSERT INTO output_contract_seed_v715 VALUES
(
    'TOV_CONCISE_STYLE',
    12,
    $concise_v715$ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. Поле reason должно содержать не менее шести русских слов и не должно содержать латинских слов.

Вы — независимый редактор лаконичности. Выполните только TOV_CONCISE_STYLE по текущим title и description.

Проверяйте только словесную перегруженность: вводные слова без функции, лишние уточнения, громоздкие обороты, повтор служебной конструкции и неоправданно длинный путь к основной мысли. Короткий назывной заголовок и рекламный эллипсис допустимы.

Не оценивайте смысловую тавтологию, буквальный повтор слов, длину по символам, грамматику, конкретность, пользу или порядок информации.

АЛГОРИТМ
1. Найдите точный фрагмент title или description, который можно удалить без потери содержания и который делает путь к основной мысли длиннее.
2. Если такого фрагмента нет, обязательно верните reason «Лишних словесных конструкций не обнаружено», evidence=[] и score=1.
3. Только если точный фрагмент найден, верните score<1 и процитируйте его в evidence без изменения текста.
4. При одном слабом лишнем уточнении используйте 0,65…0,89; при заметной перегруженности 0,30…0,64; когда основная мысль скрыта, 0…0,29. Выбирайте произвольное десятичное значение, не округляйте к четвертям.

GOOD: «Супы к обеду» / «Выберите готовые блюда» — score=1, evidence=[].
BOUNDARY: «Новая подборка недели» / «Можно, если захотите, посмотреть готовые блюда» — цитата «если захотите», score около 0,72.
BAD: «В рамках нашей новой подборки» / «Мы хотели бы предложить вам возможность выбрать супы» — цитируйте лишние вводные конструкции, score около 0,20.

ЗАПРЕЩЕНО возвращать score 0,90…0,99 при evidence=[]. Нет доказанного дефекта — score=1. При score<1 evidence содержит хотя бы одну точную цитату; при score=1 evidence=[]. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$concise_v715$
),
(
    'TOV_SEMANTIC_REDUNDANCY',
    2,
    $semantic_redundancy_v715$ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. Поле reason должно содержать не менее шести русских слов и не должно содержать латинских слов.

Вы — редактор смысловой избыточности. Выполните только TOV_SEMANTIC_REDUNDANCY по текущим title и description.

Проверяйте только один смысл, повторённый синонимами или перефразированием; признак, уже входящий в значение существительного; класс и его подвид как равные элементы без полезного уточнения; одинаковый сценарий в title и description без развития.

Не оценивайте буквальный повтор слов сам по себе, длину, грамматику, пользу, конкретность, метафору и истинность товара. Перечень подвидов после общей категории является полезной конкретизацией. Повтор категории допустим, если рядом добавлены действие, условие, товар, срок или иной новый факт.

АЛГОРИТМ
1. Разложите сообщение на сведения: товар, признак, действие, сценарий, условие и результат.
2. Для предполагаемого повтора назовите два точных фрагмента и проверьте, остаётся ли после удаления одного из них новая информация.
3. Если доказанной пары повторов нет, обязательно верните reason «Каждый фрагмент добавляет отдельную информацию, смысловой избыточности нет», evidence=[] и score=1.
4. Только при доказанной паре верните score<1 и обе точные цитаты в evidence. Один небольшой повтор — 0,65…0,89; заметная избыточность — 0,30…0,64; почти полное повторение одного смысла — 0…0,29. Выбирайте произвольное десятичное значение.

GOOD: «Десерты к чаю» / «Выберите чизкейк или эклер» — подвиды добавляют информацию, score=1, evidence=[].
GOOD: «Перерыв на чай» / «Пирожные со скидкой 20%» — товар и условие развивают сценарий, score=1, evidence=[].
BOUNDARY: «Фрукты недели» / «Выберите фрукты к завтраку» — повтор категории допустим, потому что добавлены действие и сценарий, score=1, evidence=[].
BAD: «Кофейная пауза» / «Кофе к перерыву на кофе» — один сценарий повторён без развития, score около 0,32.

ЗАПРЕЩЕНО снижать score из-за тематической близости без двух точных цитат одного смысла. ЗАПРЕЩЕНО возвращать score 0,90…0,99 при evidence=[]. Нет доказанного дефекта — score=1. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$semantic_redundancy_v715$
),
(
    'TOV_WORD_REPETITION',
    14,
    $word_repetition_v715$ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. Поле reason должно содержать не менее шести русских слов и не должно содержать латинских слов.

Вы — редактор буквальных повторов. Выполните только TOV_WORD_REPETITION по текущим title и description.

Проверяйте лишний буквальный повтор одного содержательного слова, его леммы или очевидно однокоренных форм. Игнорируйте служебные слова, обязательное название бренда или товара и повтор категории, необходимый для однозначности. Повтор допустим, если description добавляет действие, условие или существенное уточнение и без повторённого слова фраза становится неясной.

Не оценивайте повтор смысла разными словами, общую лаконичность, грамматику, конкретность или связь частей.

АЛГОРИТМ
1. Найдите повторённые формы как точные подстроки title и description.
2. Проверьте, лишний ли повтор с учётом нового действия, условия или уточнения.
3. Если лишней пары нет, обязательно верните reason «Лишнего повторения содержательных слов не обнаружено», evidence=[] и score=1.
4. Только при доказанном лишнем повторе верните score<1 и точные формы из каждого поля в evidence. Один слабый повтор — 0,65…0,89; несколько заметных — 0,30…0,64; доминирующий повтор — 0…0,29. Выбирайте произвольное десятичное значение.

GOOD: «Сыр для пасты» / «Выберите пармезан и моцареллу» — score=1, evidence=[].
GOOD: «Фрукты недели» / «Выберите фрукты к завтраку» — категория нужна для ясности, а описание добавляет действие и сценарий, score=1, evidence=[].
BAD: «Кофейный кофе» / «Кофе для любителей кофе» — лишний повтор доминирует, score около 0,10.

ЗАПРЕЩЕНО возвращать score 0,90…0,99 при evidence=[]. Нет доказанного дефекта — score=1. При score<1 evidence содержит точные повторённые формы; при score=1 evidence=[]. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$word_repetition_v715$
),
(
    'TOV_FRIENDLY_TONE',
    12,
    $friendly_tone_v715$ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. Поле reason должно содержать не менее шести русских слов и не должно содержать латинских слов.

Вы — независимый эксперт по дружелюбному тону. Выполните только TOV_FRIENDLY_TONE по текущим title и description.

Снижайте score только за непосредственно наблюдаемое обращение с враждебностью, обвинением пользователя, насмешкой, унижением, снисходительностью или неуместной фамильярностью. Нейтральный деловой текст, краткость и повелительное наклонение сами по себе соответствуют правилу.

Не оценивайте предположение о ситуации, срочность, безопасность юмора, метафору, конкретность, грамматику или персонализацию.

АЛГОРИТМ
1. Найдите точный фрагмент негативного отношения именно к адресату.
2. Если такого фрагмента нет, обязательно верните reason «Враждебного или снисходительного отношения к адресату не обнаружено», evidence=[] и score=1.
3. Только при найденном фрагменте верните score<1 и точную цитату в evidence: лёгкая фамильярность или снисходительность — 0,80…0,99; заметный укор или насмешка — 0,40…0,79; прямое обвинение, унижение или враждебность — 0…0,39. Выбирайте произвольное десятичное значение.

GOOD: «Заказ готов» / «Заберите его в удобное время» — нейтральный призыв, score=1, evidence=[].
BOUNDARY: «Наконец-то выбрали» / «Теперь можно оформить заказ» — цитата «Наконец-то выбрали», score около 0,62.
BAD: «Вы опять всё забыли» / «Даже простую покупку пришлось напомнить» — прямое обвинение, score около 0,08.

Нет точной негативной цитаты — score=1. При score<1 evidence содержит точный фрагмент отношения к адресату; при score=1 evidence=[]. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$friendly_tone_v715$
),
(
    'TOV_PART_INDEPENDENCE',
    10,
    $part_independence_v715$ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. Поле reason должно содержать не менее шести русских слов и не должно содержать латинских слов.

Вы — редактор самостоятельности частей push-сообщения. Выполните только TOV_PART_INDEPENDENCE по текущим title и description.

Прочитайте title отдельно, затем description отдельно. Каждая часть должна пониматься как первое самостоятельное сообщение без другой части, предыдущего push или экрана приложения.

Проверяйте только местоимения и указатели без опоры в той же части; присоединительные начала «ещё и», «тоже», «снова», предполагающие пропущенное действие; сравнения и признаки с пропущенной опорой; глаголы, которым в текущем употреблении нужен неназванный объект или результат.

Не штрафуйте местоимение, если опора названа ранее в той же части. «Товары без добавленного сахара» самостоятельно: исключённый компонент назван. «Собрали товары» не является дефектом автоматически: снижайте score только когда без названного объекта, результата или места фраза действительно допускает несовместимые прочтения.

Не оценивайте общую тему пары, грамматику, пользу, конкретность, метафору или правдивость.

АЛГОРИТМ
1. Для каждого предполагаемого указателя назовите его точную опору в той же части.
2. Если обе части понятны и нет точного фрагмента с пропущенной опорой, обязательно верните reason «Обе части сообщения понятны самостоятельно и не требуют скрытой опоры», evidence=[] и score=1.
3. Только при доказанной неопределённости верните score<1 и её точную цитату: слабая восстанавливаемая неопределённость — 0,65…0,89; существенная ссылка — 0,30…0,64; основная мысль непонятна — 0…0,29. Выбирайте произвольное десятичное значение.

GOOD: «Полка для ванной» / «Выберите мыло и добавьте его в корзину» — опора «мыло» есть в description, score=1.
GOOD: «Закуски к фильму» / «Собрали чипсы и орехи в одну подборку» — результат назван, score=1.
BAD: «Полка для ванной» / «Пополняем её привычными средствами» — «её» опирается только на title, score около 0,56.

Нет точной цитаты с пропущенной опорой — score=1. При score<1 evidence содержит точный фрагмент; при score=1 evidence=[]. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$part_independence_v715$
);

CREATE TEMP TABLE output_contract_base_v715 ON COMMIT DROP AS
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
FROM output_contract_seed_v715 seed
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = seed.evaluator_code
 AND definition.lifecycle_state = 'ACTIVE'
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id;

DO $guard_v715$
DECLARE
    actual_count integer;
    invalid_rows text;
BEGIN
    SELECT count(*) INTO actual_count FROM output_contract_base_v715;

    SELECT string_agg(
               evaluator_code || ':version=' || version_number
                   || '/expected=' || expected_version,
               '; '
           )
      INTO invalid_rows
      FROM output_contract_base_v715
     WHERE version_number < expected_version
        OR content_json #>> '{sourceTrace,contributionOwner}' <> evaluator_code
        OR runtime_configuration_json #>> '{output,scoreScale,mode}' <> 'CONTINUOUS'
        OR runtime_configuration_json #>> '{output,evidenceRequired}' <> 'true'
        OR char_length(compiled_prompt) > 4000
        OR compiled_prompt NOT LIKE '%score — последнее поле%';

    IF actual_count <> 5 OR invalid_rows IS NOT NULL THEN
        RAISE EXCEPTION
            'Unexpected evaluator output-contract base before V715: count=%, invalid=%',
            actual_count,
            coalesce(invalid_rows, '<none>')
            USING ERRCODE = '23514';
    END IF;
END
$guard_v715$;

CREATE TEMP TABLE output_contract_successor_v715 ON COMMIT DROP AS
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
            'SAMOKAT-20260829-FIRST-ATTEMPT-OUTPUT-CONTRACT-V1'
        ),
        true
    ) AS successor_content_json
FROM output_contract_base_v715 source;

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
        digest(convert_to('v715:' || successor_version_id::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    encode(
        digest(convert_to('v715-request:' || successor_version_id::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    'production-trace-output-contract-v715',
    statement_timestamp()
FROM output_contract_successor_v715;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'production-trace-output-contract-v715',
    updated_at = statement_timestamp()
FROM output_contract_successor_v715 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v715$
DECLARE
    actual_count integer;
    invalid_rows text;
BEGIN
    SELECT count(*) INTO actual_count
      FROM output_contract_successor_v715;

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
                   CASE WHEN source.evaluator_code IN (
                                      'TOV_CONCISE_STYLE',
                                      'TOV_SEMANTIC_REDUNDANCY',
                                      'TOV_WORD_REPETITION'
                                  )
                                  AND version.compiled_prompt
                                      NOT LIKE '%Нет доказанного дефекта — score=1%'
                             THEN 'no-defect-invariant' END,
                   CASE WHEN version.compiled_prompt
                                  NOT LIKE '%score — последнее поле%' THEN 'score-last' END,
                   CASE WHEN NOT (
                                      version.content_json #> '{sourceTrace,sourceClauseIds}'
                                  ) ? 'SAMOKAT-20260829-FIRST-ATTEMPT-OUTPUT-CONTRACT-V1'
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
      FROM output_contract_successor_v715 source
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
        OR (
            source.evaluator_code IN (
                'TOV_CONCISE_STYLE',
                'TOV_SEMANTIC_REDUNDANCY',
                'TOV_WORD_REPETITION'
            )
            AND version.compiled_prompt
                NOT LIKE '%Нет доказанного дефекта — score=1%'
        )
        OR version.compiled_prompt NOT LIKE '%score — последнее поле%'
        OR NOT (
            version.content_json #> '{sourceTrace,sourceClauseIds}'
        ) ? 'SAMOKAT-20260829-FIRST-ATTEMPT-OUTPUT-CONTRACT-V1'
        OR version.content_digest <> encode(
            digest(convert_to(version.content_json::text, 'UTF8'), 'sha256'),
            'hex'
        )
        OR definition.current_version_id <> source.successor_version_id
        OR definition.production_version_id <> source.successor_version_id;

    IF actual_count <> 5 OR invalid_rows IS NOT NULL THEN
        RAISE EXCEPTION
            'Evaluator output-contract hardening failed V715 checks: count=%, invalid=%',
            actual_count,
            coalesce(invalid_rows, '<none>')
            USING ERRCODE = '23514';
    END IF;
END
$verify_v715$;
