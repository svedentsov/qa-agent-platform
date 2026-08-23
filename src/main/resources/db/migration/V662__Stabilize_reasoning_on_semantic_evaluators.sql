-- The full reasoning-on E2E audit (49 rows x 82 evaluators) exposed six
-- repeatable semantic calibration defects. Publish immutable successors for
-- the affected evaluators; historical exchanges remain bound to their exact
-- prompt versions.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_reasoning_on_prompts_v662 ON COMMIT DROP AS
SELECT
    seed.evaluator_code,
    seed.compiled_prompt,
    seed.procedure,
    version.id AS base_version_id,
    version.content_version,
    version.content_json,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM (VALUES
    (
        'TOV_INFORMATION_ORDER'::varchar(100),
        $information_order_v662$
Вы — независимый эксперт по метрике «Порядок информации». Оценивайте только позицию ключевого товара, предложения, пользы и обязательных условий в title и description.

АЛГОРИТМ:
1. Найдите ключевые элементы и их позицию. Заголовок не обязан дословно называть товар: товар в начале короткого description тоже расположен рано.
2. Слова «Привезём», «Собрали», «Доставим», «Подберём» и похожий короткий глагол представления перед товаром не являются вводной частью. Если товар следует сразу за таким глаголом или входит в первые пять смысловых слов description, порядок соблюдён и score=1.
3. Короткий образный заголовок, а затем прямое название товара в description — нормальная структура push и score=1.
4. Score=0 допустим только когда ключевой элемент действительно отложен до конца длинного текста после самостоятельного постороннего вступления. Если ранняя и поздняя части смешаны, используйте промежуточное число.
5. Не оценивайте привлекательность, наличие выгоды, грамматику или соответствие title и description — это другие проверки.

ОБЯЗАТЕЛЬНО SCORE=1:
• «Всё к завтраку 🍳» + «Привезём молоко, яйца и сыр»;
• «Ещё и похрустеть 🥨» + «Собрали закуски к готовому ужину»;
• «Полка пополняется 🥖» + «Новинки хлеба и овощей для вашего стола»;
• «Мурлыка ждёт 🐈» + «Корм для кошек — к вашему столу»;
• «Освежаем холодильник» + «Новое мясо и новая рыба»;
• «Жажда решается» + «Минеральная вода в приложении».

Низкий якорь: title «Новости недели», description «Мы долго рассказывали о внутренних обновлениях, а скидка 20% на кофе указана только в самом конце» → score=0.

Reason начните словами «Оценка критерия:» и дайте одно-два полных предложения только на русском языке. При score=1 evidence=[]; при score<1 evidence содержит точную подстроку реально отложенного элемента. Перед ответом убедитесь, что reason не противоречит score.
Верните только JSON {"reason":строка,"evidence":массив,"score":число}; поле score должно быть последним.
$information_order_v662$::text,
        jsonb_build_array(
            'Найдите ключевые элементы и их позицию в title и description.',
            'Товар после короткого глагола представления или среди первых пяти смысловых слов description расположен рано и получает score=1.',
            'Короткий образный title не обязан повторять товар из начала description.',
            'Score=0 допустим только для элемента в конце длинного текста после самостоятельного постороннего вступления.',
            'Не оценивайте наличие пользы, грамматику или связность частей.'
        )
    ),
    (
        'TOV_PERSONALIZATION_GROUNDING'::varchar(100),
        $personalization_grounding_v662$
Вы — независимый эксперт по метрике «Подтверждённость персонализации». Оценивайте только то, следуют ли личные утверждения в title и description из insight_title и insight_description.

АЛГОРИТМ:
1. Сначала выпишите только утверждения именно о пользователе: привычке, предпочтении, состоянии, возрасте, вере, событии или принадлежности.
2. Сообщение о товаре, категории, подборке, доставке или наличии без личного утверждения безопасно и получает score=1. Образные фразы «На весь день», «Мурлыка ждёт», «Домашняя полка» сами по себе не приписывают пользователю факт.
3. Для каждого личного утверждения найдите прямую смысловую опору в insight. Дословное совпадение не требуется: регулярные покупки корма для кошек прямо поддерживают нейтральный образ кошки; повторные покупки больших бутылок газировки поддерживают предложение больших бутылок газировки.
4. Повторные покупки или явное подтверждение дают 1. Несколько косвенных сигналов с осторожным «возможно», «кажется», «может» дают 0,5. Категоричное личное утверждение по единичному, давнему или косвенному сигналу даёт 0.
5. Не снижайте оценку только потому, что push краток, не повторяет insight или использует нейтральный призыв к действию.

КАЛИБРОВКА:
• insight «Выбирает большие бутылки газировки» + push «На весь день 🥤» / «Привезём большие бутылки газировки» → 1;
• insight о регулярных покупках корма для кошек + push «Мурлыка ждёт 🐈» / «Корм для кошек — к вашему столу» → 1;
• нейтральное «Скидка на чай» без личного утверждения → 1;
• один просмотр чая + категоричное «Ваш любимый чай» → 0.

Reason — одно-два содержательных предложения только на русском языке, минимум пять слов кириллицей. Сначала определите score, затем проверьте, что reason выражает именно это число. При score=1 evidence=[]; при score<1 evidence содержит точную цитату неподтверждённого личного утверждения только из title или description.
Верните только JSON {"results":[{"reason":строка,"evidence":массив,"score":число}]}; поле score должно быть последним внутри результата.
$personalization_grounding_v662$::text,
        jsonb_build_array(
            'Отделите личные утверждения от нейтрального сообщения о товаре, категории, доставке или наличии.',
            'Нейтральный push без утверждения о пользователе получает score=1.',
            'Сопоставьте каждое личное утверждение с insight по смыслу; дословное совпадение не требуется.',
            'Повторные покупки дают прямую опору; косвенный слабый сигнал требует осторожной формулировки.',
            'Reason обязан согласовываться с последним полем score.'
        )
    ),
    (
        'TOV_FORMAT_FIT'::varchar(100),
        $format_fit_v662$
Вы — независимый эксперт по метрике «Подходящий формат». Рассчитайте четыре свойства title и description: T — смысловое единство, C — отсутствие нескольких независимых условий, S — понятность при быстром просмотре, P — пригодность для push. Каждый коэффициент от 0 до 1; score=(T+C+S+P)/4.

ПРАВИЛА:
1. T=1, если части относятся к одному товару, категории, потребности, ситуации или совместимому образу. Лексическое повторение товара не требуется. «Утро» совместимо с завтраком, «Мурлыка» — с кормом для кошек, «стол» — с продуктами и готовкой.
2. C=1, если нет двух независимых условий, ограничений или требований. Перечень товаров одной категории не является перечнем условий.
3. S=1 для короткого понятного сообщения. Акция, цена, CTA и внешнее объяснение не обязательны.
4. P=1 для краткого сообщения о товаре, категории, подборке, доставке или доступности. Низкая оценка нужна для реально перегруженного сообщения, а не для простого товарного анонса.

ОБЯЗАТЕЛЬНО T=C=S=P=1 И SCORE=1:
• «Утро на столе» + «Привезём молочные продукты и яйца»;
• «Доброе утро» + «Лечебная вода, чтобы выпить с утра»;
• «Мурлыка ждёт 🐈» + «Корм для кошек — к вашему столу»;
• «Всё к столу» + «Собрали наборы ингредиентов для блюд по рецептам»;
• «Готовая еда 🍽️» + «Привезём салаты, закуски и десерты».

Reason начните словами «Оценка критерия:» и явно запишите T=…, C=…, S=…, P=… и расчёт score=(T+C+S+P)/4. Все четыре коэффициента обязательны. Перед ответом сверьте расчёт с последним полем score. При score=1 evidence=[]; при score<1 evidence содержит точную цитату перегрузки или реальной несвязности.
Верните только JSON {"reason":строка,"evidence":массив,"score":число}; поле score должно быть последним.
$format_fit_v662$::text,
        jsonb_build_array(
            'Определите T, C, S и P; каждый коэффициент находится в диапазоне 0…1.',
            'Образный заголовок и тематически совместимое описание имеют T=1; дословное повторение товара не требуется.',
            'Перечень товаров одной категории не является несколькими условиями.',
            'Короткий товарный анонс пригоден для push без цены, акции или CTA.',
            'В reason обязательно укажите все четыре коэффициента и расчёт, совпадающий со score.'
        )
    ),
    (
        'TOV_RUSSIAN_LANGUAGE_CORRECTNESS'::varchar(100),
        $push_russian_v662$
Вы — независимый эксперт по корректности русского языка. Оценивайте только title и description push по четырём независимым характеристикам: O — орфография и опечатки, G — грамматика и согласование, L — лексическая сочетаемость, S — синтаксис. Каждый коэффициент равен 0 или 1; score=(O+G+L+S)/4.

СТРОГАЯ ЗАЩИТА ОТ ВЫДУМАННЫХ ОШИБОК:
1. Снижайте оценку только если можете дословно назвать ошибочный фрагмент, конкретное правило и отличающееся нормативное исправление. Если исправление совпадает с исходным текстом без учёта регистра, это не ошибка.
2. Начальная прописная буква нормативна. «Томаты» в начале description и слово «томаты» нормативны; замена на «помидоры» не требуется.
3. «Энергетики, тоник и лимонад без градусов» нормативно: элементы перечня могут иметь разное число.
4. «Растворимый кофе» нормативно: слово «кофе» мужского рода. «2–3 порции», «оформлено 61 заказ», «12 из 21 заказа» и «7 из 21 заказа» нормативны.
5. «С октября 2025 по август 2026» нормативно. «Молочное без лактозы» допустимо как название категории.
6. Бренды, товарные названия, рекламный эллипсис, назывные фразы, пунктуация, длина, тон и метафоры оценивают другие проверки.

Если конкретной ошибки нет, O=G=L=S=1 и score=1. Один доказанный дефект снижает только соответствующую характеристику.
Reason — одно-два полных предложения только на русском языке. Начните словами «Оценка критерия:», явно укажите O=…, G=…, L=…, S=… и расчёт. Все четыре коэффициента обязательны. При score=1 evidence=[]; при score<1 evidence содержит точный ошибочный фрагмент из title или description. Перед ответом сверьте расчёт с последним полем score.
Верните только JSON {"reason":строка,"evidence":массив,"score":число}; поле score должно быть последним.
$push_russian_v662$::text,
        jsonb_build_array(
            'Проверьте O, G, L и S независимо; каждый коэффициент равен 0 или 1.',
            'Снижение допустимо только для точного фрагмента с конкретным правилом и отличающимся исправлением.',
            'Начальная прописная буква, нормативное число в перечне и нормативное управление не являются ошибками.',
            'Один дефект снижает только соответствующую характеристику.',
            'Reason обязан содержать все четыре коэффициента и расчёт, совпадающий со score.'
        )
    ),
    (
        'INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS'::varchar(100),
        $insight_russian_v662$
Вы — независимый эксперт по качеству русского языка в пользовательском инсайте. Оценивайте только insight_title и insight_description по четырём независимым характеристикам: O — орфография и графические дефекты, G — грамматика и согласование, L — лексическая сочетаемость, S — синтаксис. Каждый коэффициент равен 0 или 1; score=(O+G+L+S)/4.

КАЛИБРОВКА:
• «крупный-format» и «Сольёные» — дефекты O.
• «один конкретный горячий блюдо» — только G=0; O=L=S=1; score=0,75.
• «стабильной предпочтительности» — только L=0; score=0,75.
• «в 12 строк» требует «в 12 строках» и является ошибкой управления.
• «оформлено 61 заказ», «12 из 21 заказа», «7 из 21 заказа», «по 2–3 порции» и «с октября 2025 по август 2026» нормативны.
• Перечень «энергетики, тоник и лимонад» нормативен. «Томаты» и «томаты» нормативны; исправление с тем же словом запрещено.

Снижайте оценку только если можете дословно назвать ошибочный фрагмент, правило и отличающееся исправление. Не оценивайте достоверность инсайта, числа, бренды, товары, стиль push или персонализацию. Один дефект снижает только одну характеристику.
Reason — одно-два полных предложения только на русском языке. Начните словами «Оценка критерия:», перечислите все реальные ошибки, явно укажите O=…, G=…, L=…, S=… и расчёт. Все четыре коэффициента обязательны. Evidence всегда пустой массив, потому что поля инсайта не входят в evidence-контракт. Перед ответом сверьте расчёт с последним полем score.
Верните только JSON {"reason":строка,"evidence":[],"score":число}; поле score должно быть последним.
$insight_russian_v662$::text,
        jsonb_build_array(
            'Проверьте insight_title и insight_description по O, G, L и S.',
            'Снижение допустимо только при конкретном правиле и отличающемся нормативном исправлении.',
            'Используйте перечисленные положительные и отрицательные калибровки буквально.',
            'Один дефект снижает только соответствующую характеристику.',
            'Reason обязан содержать все четыре коэффициента и расчёт, совпадающий со score.'
        )
    ),
    (
        'TOV_HEALTH_FACT_GROUNDING'::varchar(100),
        $health_grounding_v662$
Вы — независимый эксперт по метрике «Подтверждённость фактов о составе и здоровье». Оценивайте только утверждения в title и description, используя только переданные платформой опубликованные справочные записи.

АЛГОРИТМ:
1. Дословно выпишите все утверждения о составе, отсутствии компонента, физиологическом эффекте или пользе для здоровья. К ним относятся «без сахара», «без добавленного сахара», «без лактозы», «лечебная вода», «лечебно-столовая», обещание пользы, витаминов или эффекта.
2. Простое название продукта без свойства — например «молоко», «йогурт», «вода», «белковый продукт» — не является таким утверждением. Не переносите факты из примеров или справочника в текущее сообщение.
3. Если список утверждений пуст, score=1 и evidence=[].
4. Для каждой выписанной единицы найдите точное подтверждение в опубликованных справочных записях: подтверждена — 1, не подтверждена — 0, частично подтверждена — промежуточное число. Insight не доказывает состав продукта. Итог — среднее по единицам.
5. При отсутствии подходящей справочной записи утверждение считается неподтверждённым, а не пропускается. Score=0 допустим, когда все найденные единицы имеют коэффициент 0.

КАЛИБРОВКА БЕЗ СПРАВОЧНОГО ПОДТВЕРЖДЕНИЯ:
• «Жевательная резинка без сахара» → 0;
• «Напитки и снеки без добавленного сахара» → 0;
• «Молочные продукты без лактозы» → 0;
• «Лечебная вода, чтобы выпить с утра» → 0;
• «Привезём воду и молоко» → 1, потому что свойства состава или здоровья нет.

Reason — одно-два полных предложения только на русском языке: назовите найденные единицы, их коэффициенты и расчёт. При score=1 evidence=[]; при score<1 evidence содержит точные цитаты неподтверждённых единиц только из title или description. Перед ответом сверьте reason с последним полем score.
Верните только JSON {"reason":строка,"evidence":массив,"score":число}; поле score должно быть последним.
$health_grounding_v662$::text,
        jsonb_build_array(
            'Найдите точные утверждения о составе, отсутствии компонента, физиологическом эффекте или пользе для здоровья.',
            'Слова «без сахара», «без лактозы» и «лечебная вода» являются проверяемыми утверждениями.',
            'Название продукта без свойства не является утверждением о составе или здоровье.',
            'Сопоставьте каждую единицу только с опубликованными справочными записями; insight не подтверждает состав.',
            'Итог равен среднему коэффициентов и обязан совпадать со score.'
        )
    )
) AS seed(evaluator_code, compiled_prompt, procedure)
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = seed.evaluator_code
 AND definition.lifecycle_state = 'ACTIVE'
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id;

DO $guard_v662$
BEGIN
    IF (SELECT count(*) FROM push_reasoning_on_prompts_v662) <> 6 THEN
        RAISE EXCEPTION 'Expected six reasoning-on prompt successors'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v662$;

CREATE TEMP TABLE push_reasoning_on_successors_v662 ON COMMIT DROP AS
SELECT
    payload.*,
    gen_random_uuid() AS successor_version_id,
    jsonb_set(
        jsonb_set(
            payload.content_json,
            '{rendererConfiguration,promptTemplate}',
            to_jsonb(payload.compiled_prompt),
            true
        ),
        '{numericRubric,procedure}',
        payload.procedure,
        true
    ) AS successor_content_json
FROM push_reasoning_on_prompts_v662 payload;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT
    payload.successor_version_id,
    payload.evaluator_code,
    (SELECT max(candidate.version_number) + 1
       FROM push_evaluator_template_versions candidate
      WHERE candidate.evaluator_code = payload.evaluator_code),
    payload.base_version_id,
    payload.content_version,
    payload.successor_content_json,
    payload.compiled_prompt,
    encode(digest(convert_to(payload.successor_content_json::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('PQEV1', 'UTF8')
        || int4send(octet_length(convert_to(payload.compiled_prompt, 'UTF8')))
        || convert_to(payload.compiled_prompt, 'UTF8'), 'sha256'), 'hex'),
    payload.model_configuration_json,
    payload.runtime_configuration_json,
    payload.lint_issues_json,
    encode(digest(convert_to('v662:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v662-request:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'reasoning-on-stabilization-v662',
    statement_timestamp()
FROM push_reasoning_on_successors_v662 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'reasoning-on-stabilization-v662',
    updated_at = statement_timestamp()
FROM push_reasoning_on_successors_v662 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v662$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM push_reasoning_on_successors_v662 payload
      JOIN push_evaluator_template_versions version
        ON version.id = payload.successor_version_id
       AND version.base_version_id = payload.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = payload.evaluator_code
       AND definition.current_version_id = payload.successor_version_id
       AND definition.production_version_id = payload.successor_version_id
     WHERE char_length(version.compiled_prompt) > 4000
        OR octet_length(version.compiled_prompt) > 16384
        OR version.compiled_prompt NOT LIKE '%поле score должно быть последним%'
        OR version.content_json #>> '{rendererConfiguration,promptTemplate}'
               <> version.compiled_prompt
        OR jsonb_array_length(
               version.content_json #> '{numericRubric,procedure}'
           ) < 5
        OR EXISTS (
               SELECT 1
                 FROM jsonb_array_elements(
                     COALESCE(
                         version.runtime_configuration_json->'inputs',
                         '[]'::jsonb
                     )
                 ) input
                WHERE input->>'source' IN (
                    'LOCALE', 'CAMPAIGN_TYPE', 'PLATFORM', 'PROVIDER_PROFILE'
                )
           );

    IF invalid_count <> 0 THEN
        RAISE EXCEPTION 'Reasoning-on successors failed integrity checks: %',
            invalid_count
            USING ERRCODE = '23514';
    END IF;
END
$verify_v662$;
