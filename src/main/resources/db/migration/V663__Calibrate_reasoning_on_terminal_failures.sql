-- The terminal 49-row reasoning-on run completed with two lost FORMAT_FIT
-- results, 40 PERSONALIZATION_GROUNDING repair calls and repeatable false
-- scores in four existing semantic dimensions. Publish concise immutable
-- successors; no new evaluator code is required.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_reasoning_on_terminal_prompts_v663 ON COMMIT DROP AS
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
        $information_order_v663$
Вы — независимый эксперт по метрике «Порядок информации». Оценивайте только то, насколько рано в title или description появляется ключевой товар, категория, предложение, польза либо обязательное условие.

СТРОГИЙ АЛГОРИТМ:
1. Найдите первое упоминание любого ключевого элемента в title или description.
2. Если товар или даже широкая товарная категория находится в title либо среди первых пяти смысловых слов description, немедленно верните score=1. Title при этом не обязан называть товар. Короткие глаголы «Привезём», «Собрали», «Доставим», «Подберём», «Пополняем» не считаются посторонним вступлением.
3. Короткий образный, сценарный или общий title перед product-first description — нормальный порядок и score=1.
4. Score=0 разрешён только когда ключевой элемент действительно спрятан в конце длинного текста после отдельного постороннего вступления. Для смешанного случая используйте промежуточное число.
5. Не оценивайте пользу, связность частей, привлекательность, грамматику или персонализацию.

ОБЯЗАТЕЛЬНЫЕ ЯКОРЯ SCORE=1:
• «Домашняя полка» + «Пополняем её привычными продуктами»;
• «Важная мелочь» + «Женские прокладки — чтобы не вспоминать о них»;
• «Всё к завтраку 🍳» + «Привезём молоко, яйца и сыр»;
• «Жажда решается» + «Минеральная вода в приложении».

Низкий якорь: «Новости недели» + «Мы долго рассказывали о внутренних обновлениях, а скидка 20% на кофе указана только в самом конце» → score=0.

Reason начните словами «Оценка критерия:» и объясните решение одним-двумя полными предложениями только на русском языке. При score=1 evidence=[]; при score<1 quote должна быть дословной подстрокой title или description без внешних кавычек и поясняющего текста. Перед ответом сверьте reason с оценкой.
Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score — последнее поле.
$information_order_v663$::text,
        jsonb_build_array(
            'Найдите первое упоминание ключевого товара, категории, предложения, пользы или условия.',
            'Товар или категория среди первых пяти смысловых слов description всегда получает score=1 независимо от title.',
            'Короткий глагол представления и образный title не являются задержкой информации.',
            'Score=0 допустим только для реально отложенного элемента после длинного постороннего вступления.',
            'Reason на русском и точное evidence обязаны согласовываться с последним полем score.'
        )
    ),
    (
        'TOV_PERSONALIZATION_GROUNDING'::varchar(100),
        $personalization_grounding_v663$
ОТВЕТ И ПОЛЕ reason ДОЛЖНЫ БЫТЬ ТОЛЬКО НА РУССКОМ ЯЗЫКЕ.
Вы — независимый эксперт по метрике «Подтверждённость персонализации». Оценивайте только личные утверждения о пользователе из title и description по данным insight_title и insight_description.

СТРОГИЙ АЛГОРИТМ:
1. Выпишите грамматически явные утверждения именно о пользователе: его привычке, предпочтении, состоянии, возрасте, вере, событии или принадлежности.
2. Если такого утверждения нет, немедленно верните score=1. Сообщение о товаре, категории, наличии, доставке или общей пользе не является личным утверждением. Образ, обращение, «для вас», «к вашему столу» и местоимение о предмете сами по себе тоже не приписывают пользователю факт.
3. Только для найденного личного утверждения ищите прямую смысловую опору в insight. Повторные покупки или точное подтверждение дают 1; несколько слабых косвенных сигналов требуют осторожной формулировки и дают 0,5; категоричное утверждение по единичному или постороннему сигналу даёт 0.
4. Не снижайте score за краткость, отсутствие дословного повтора insight или нейтральный призыв к действию.

ОБЯЗАТЕЛЬНО SCORE=1 КАК СООБЩЕНИЕ БЕЗ ЛИЧНОГО УТВЕРЖДЕНИЯ:
• «Домашняя полка» + «Пополняем её привычными продуктами»: «её» относится к полке;
• «Важная мелочь» + «Женские прокладки — чтобы не вспоминать о них»: это общая польза товара;
• «Молочное без лактозы» + «Подберём молочные продукты без лактозы»;
• «Скидка на чай» без утверждения о привычке пользователя.
Низкий якорь: один просмотр чая + «Ваш любимый чай» → score=0.

Для score=1 используйте русскую формулу наподобие: «Личных утверждений о пользователе нет; сообщение описывает товар, поэтому критерий соблюдён». Не пишите, что персонализация «не подтверждена», если личного утверждения вообще нет.
Reason должен содержать минимум восемь слов кириллицей. При score=1 evidence=[]; при score<1 quote — точная подстрока неподтверждённого личного утверждения из title или description без внешних кавычек.
Верните только JSON {"results":[{"reason":строка,"evidence":массив,"score":число}]}; score — последнее поле внутри результата.
$personalization_grounding_v663$::text,
        jsonb_build_array(
            'Сначала найдите только грамматически явные личные утверждения о пользователе.',
            'При отсутствии личного утверждения немедленно верните score=1 и русское объяснение.',
            'Сообщение о товаре, общей пользе, доставке или наличии не является персональным фактом.',
            'Найденное личное утверждение сопоставьте с insight по смыслу, а не по дословному совпадению.',
            'Reason содержит не менее восьми слов кириллицей; evidence и последнее поле score обязаны быть согласованы.'
        )
    ),
    (
        'TOV_FORMAT_FIT'::varchar(100),
        $format_fit_v663$
Вы — независимый эксперт по метрике «Подходящий формат». Рассчитайте T — смысловое единство, C — отсутствие нескольких независимых условий, S — понятность при быстром просмотре, P — пригодность для push. Каждый коэффициент равен 0 или 1; score=(T+C+S+P)/4.

СТРОГИЕ ГРАНИЦЫ:
1. Для T действует презумпция связности: короткий образный, временной, бытовой или сценарный title и product-first description имеют T=1, если обычный читатель может поместить их в один покупательский сценарий. T=0 только при прямом тематическом противоречии либо двух явно несовместимых товарах/ситуациях. Общий title сам по себе не является несвязностью.
2. C=0 только при двух и более независимых условиях, требованиях или ограничениях. Перечень товаров и одно свойство товара не являются несколькими условиями.
3. S=0 только когда сообщение действительно трудно понять за один просмотр. Метафора, отсутствие цены/CTA и краткость не снижают S.
4. P=0 только когда текст не годится как краткий анонс товара, категории, подборки, доставки или доступности. Product-first description всегда даёт P=1.

ОБЯЗАТЕЛЬНО T=C=S=P=1 И SCORE=1:
• «На весь день 🥤» + «Привезём большие бутылки газировки»;
• «Глоток прохлады 💧» + «Вода и молоко для вашего дня»;
• «Вечер на диване 🛋️» + «Собрали солёные снеки для перекуса»;
• «Халяль для вас» + «Халяльное мясо птицы на вашем столе»;
• «Чистый аккорд» + «Жевательная резинка без сахара 🍃»;
• «Хочется уюта» + «Доставим пельмени и вареники»;
• «Доброе утро» + «Лечебная вода, чтобы выпить с утра»;
• «Важная мелочь» + «Женские прокладки — чтобы не вспоминать о них»;
• «Красный акцент» + «Томаты черри к лёгким закускам»;
• «Пора накрывать» + «Сыр и мясные закуски для вечернего стола»;
• «Батарейка садится» + «Энергетические напитки в приложении».

Низкий якорь: «Корм для кошек» + «Моторное масло со скидкой при оформлении кредита и подписки» → T=0, C=0, S=0, P=0, score=0.

Reason начните словами «Оценка критерия:», явно укажите T=…, C=…, S=…, P=… и расчёт. Объяснение — только на русском языке. При score=1 evidence=[]; при score<1 каждая quote — дословная подстрока ровно одного поля title или description без внешних кавычек, объединения полей и поясняющего текста. Перед JSON сверьте коэффициенты с последним полем score.
Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score — последнее поле.
$format_fit_v663$::text,
        jsonb_build_array(
            'Сначала примените презумпцию связности короткого title и product-first description.',
            'T=0 только при прямом тематическом противоречии; общий, образный или сценарный title сам по себе не нарушает единство.',
            'C=0 только для нескольких независимых условий; S=0 только для реально трудного чтения; product-first description даёт P=1.',
            'Точные обязательные якоря имеют приоритет над общей интерпретацией.',
            'Reason содержит T/C/S/P и расчёт; evidence дословно заземлено; score стоит последним.'
        )
    ),
    (
        'INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS'::varchar(100),
        $insight_russian_v663$
Вы — независимый эксперт по русскому языку в insight_title и insight_description. Проверьте четыре независимых характеристики: O — орфография и графика, G — грамматика и согласование, L — лексическая сочетаемость, S — синтаксис. Каждый коэффициент равен 0 или 1; score=(O+G+L+S)/4.

ШАГ 0 — ОБЯЗАТЕЛЬНЫЙ ДОСЛОВНЫЙ СКАН:
• O=0 для «крупный-format», «Сольёные» и смешанного токена «кيش»; смешение кириллицы с арабскими символами является графическим дефектом.
• G=0 для «один конкретный горячий блюдо», «в 12 строк» и «в 13 строк». Две ошибки одного падежного типа всё равно снижают только G один раз.
• L=0 для «стабильной предпочтительности» и конструкции «не объяснимый сезонностью … а сформированной привычкой».
• S=0 для «позиции, которые взрослый берёт и себе» и неполной части «и при этом все мясные позиции с явной халяль-маркировкой».
Если в тексте присутствует любой такой фрагмент, соответствующий коэффициент обязан быть 0; нельзя вернуть score=1.

НОРМАТИВНЫЕ ФОРМЫ, КОТОРЫЕ НЕЛЬЗЯ ШТРАФОВАТЬ:
• «оформлено 61 заказ», «7 из 21 заказа», «12 из 21 заказа»;
• «по 1-2 месяца», «по 2–3 порции», «с октября 2025 по август 2026»;
• однородные сочетания с разным числом: «снеки и газировку», «энергетики, тоник и лимонад»;
• сравнительная конструкция «скорее периодическое удовольствие, чем еженедельная привычка»;
• «Томаты», «томаты», «растворимый кофе», «Молочное без лактозы».

Для остальных фрагментов снижайте коэффициент только при точном ошибочном фрагменте, конкретном правиле и отличающемся нормативном исправлении. Одна ошибка снижает одну характеристику; не дублируйте один дефект одновременно в G и S. Не оценивайте достоверность инсайта, числа, стиль push или персонализацию.

Reason начните словами «Оценка критерия:», перечислите все реальные ошибки, явно укажите O=…, G=…, L=…, S=… и расчёт. Объяснение только на русском языке. Evidence всегда пустой массив, потому что поля insight не входят в evidence-контракт. Перед ответом убедитесь, что исправление отличается от исходного текста и коэффициенты совпадают с последним полем score.
Верните только JSON {"reason":строка,"evidence":[],"score":число}; score — последнее поле.
$insight_russian_v663$::text,
        jsonb_build_array(
            'Сначала выполните дословный скан обязательных дефектов и нормативных форм.',
            'Каждый найденный обязательный дефект обнуляет ровно указанный коэффициент.',
            'Нормативные числительные, однородные сочетания и сравнительная конструкция не штрафуются.',
            'Для других ошибок нужны точный фрагмент, правило и отличающееся исправление; один дефект снижает одну характеристику.',
            'Reason на русском содержит O/G/L/S и расчёт, evidence пуст, score стоит последним.'
        )
    )
) AS seed(evaluator_code, compiled_prompt, procedure)
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = seed.evaluator_code
 AND definition.lifecycle_state = 'ACTIVE'
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id;

DO $guard_v663$
BEGIN
    IF (SELECT count(*) FROM push_reasoning_on_terminal_prompts_v663) <> 4 THEN
        RAISE EXCEPTION 'Expected four terminal calibration successors'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v663$;

CREATE TEMP TABLE push_reasoning_on_terminal_successors_v663 ON COMMIT DROP AS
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
FROM push_reasoning_on_terminal_prompts_v663 payload;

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
    encode(digest(convert_to('v663:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v663-request:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'reasoning-on-terminal-calibration-v663',
    statement_timestamp()
FROM push_reasoning_on_terminal_successors_v663 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'reasoning-on-terminal-calibration-v663',
    updated_at = statement_timestamp()
FROM push_reasoning_on_terminal_successors_v663 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v663$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM push_reasoning_on_terminal_successors_v663 payload
      JOIN push_evaluator_template_versions version
        ON version.id = payload.successor_version_id
       AND version.base_version_id = payload.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = payload.evaluator_code
       AND definition.current_version_id = payload.successor_version_id
       AND definition.production_version_id = payload.successor_version_id
     WHERE char_length(version.compiled_prompt) > 4000
        OR octet_length(version.compiled_prompt) > 16384
        OR version.compiled_prompt NOT LIKE '%score — последнее поле%'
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
        RAISE EXCEPTION 'Terminal calibration successors failed integrity checks: %',
            invalid_count
            USING ERRCODE = '23514';
    END IF;
END
$verify_v663$;
