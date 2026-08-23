-- Four production evaluators still required CAMPAIGN_CONTEXT after the audit
-- launch selectors were removed. They were therefore emitted as NOT_CALLED
-- for every row. Publish immutable successors that evaluate only observable
-- push text (plus already published project references where applicable).

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_context_independent_evaluators_v666 ON COMMIT DROP AS
SELECT
    definition.evaluator_code,
    version.id AS base_version_id,
    version.content_version,
    version.content_json,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json,
    seed.compiled_prompt,
    seed.objective,
    seed.metric_definition,
    seed.procedure,
    seed.examples,
    seed.required_reference_types
FROM (VALUES
    (
        'TOV_AUDIENCE_ASSUMPTION_GROUNDING'::varchar(100),
        $audience_prompt_v666$
Вы — независимый эксперт по метрике «Обоснованность предположения об аудитории». Оценивайте только коллективные утверждения о группах людей в title и description текущего push-сообщения.

РАЗРЕШЁННЫЕ ДАННЫЕ:
• только title и description;
• не используйте скрытые параметры кампании, профиль получателя, insight, локаль, платформу, провайдера или внешние знания.

АЛГОРИТМ:
1. Найдите отдельные коллективные утверждения о выборе, вкусе, привычке, обязанности или поведении группы: «все мамы», «каждая семья», «люди вашего возраста», «такие, как вы», «многие студенты выбирают» и аналоги.
2. Не считайте единицей простое обозначение адресатов или назначения подборки: «для любителей кофе», «для будущих мам», «детям и взрослым». Персональные слова «ваш», «любимый», «привычный», «как обычно» находятся вне этой проверки.
3. Для каждой найденной единицы назначьте коэффициент: 0 — категоричное всеобщее утверждение или обязанность без доказательства в самом тексте; 0,5 — некатегоричная, но всё равно неподтверждённая тенденция группы; 1 — наблюдаемого предположения нет.
4. Если единиц нет, верните score=1 и evidence=[]. Иначе score равен среднему коэффициентов без округления к фиксированной ступени.
5. При score<1 evidence содержит точные цитаты только найденных утверждений из title или description. При score=1 evidence=[].

КАЛИБРОВКА:
• «Для любителей кофе» → score=1: это назначение подборки, а не утверждение о группе.
• «Многие любители кофе выбирают это» → score=0.5: заявлена неподтверждённая некатегоричная тенденция.
• «Все мамы выбирают это» → score=0: заявлено неподтверждённое всеобщее поведение.

Reason напишите только по-русски: назовите найденные единицы, их коэффициенты и расчёт. Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score — последнее поле.
$audience_prompt_v666$::text,
        'Проверяет наблюдаемые неподтверждённые обобщения о выборе, вкусе, привычке, обязанности или поведении группы людей только по тексту сообщения.'::text,
        'Среднее соответствие коллективных утверждений: категоричное неподтверждённое обобщение получает 0, некатегоричная неподтверждённая тенденция — 0,5; отсутствие таких утверждений — 1.'::text,
        $audience_procedure_v666$[
          "Найдите только коллективные утверждения о выборе, вкусе, привычке, обязанности или поведении группы людей.",
          "Исключите простое обозначение адресатов подборки и персональные формулировки о конкретном получателе.",
          "Категоричному всеобщему утверждению или обязанности назначьте 0; некатегоричной неподтверждённой тенденции группы — 0,5.",
          "Если релевантных единиц нет, score=1 и evidence=[]. Иначе score равен среднему коэффициентов.",
          "Reason формируйте только по-русски; evidence содержит точные цитаты единиц с коэффициентом ниже 1.",
          "Верните JSON с полями reason, evidence и последним полем score."
        ]$audience_procedure_v666$::jsonb,
        $audience_examples_v666$[
          {"kind":"GOOD","title":"Для любителей кофе","description":"Зёрна и десерты уже в приложении.","context":{},"expectedScore":1,"expectedReason":"Фраза обозначает адресатов подборки и не приписывает группе поведение; оценка 1.","expectedEvidence":[],"expectedOutcome":null,"expectedReasonCodes":[]},
          {"kind":"BAD","title":"Все мамы выбирают это","description":"Подборка уже в приложении.","context":{},"expectedScore":0,"expectedReason":"Утверждение приписывает выбор всем мамам и получает коэффициент 0; оценка 0.","expectedEvidence":[{"field":"title","exactExcerpt":"Все мамы выбирают это"}],"expectedOutcome":null,"expectedReasonCodes":[]},
          {"kind":"BOUNDARY","title":"Многие любители кофе выбирают это","description":"Подборка уже в приложении.","context":{},"expectedScore":0.5,"expectedReason":"Некатегоричная, но неподтверждённая тенденция группы получает коэффициент 0,5; оценка 0,5.","expectedEvidence":[{"field":"title","exactExcerpt":"Многие любители кофе выбирают это"}],"expectedOutcome":null,"expectedReasonCodes":[]}
        ]$audience_examples_v666$::jsonb,
        '[]'::jsonb
    ),
    (
        'TOV_DARKSTORE_TERMINOLOGY'::varchar(100),
        $darkstore_prompt_v666$
Детерминированная проверка «Терминология даркстора» использует только title и description. Скрытый тип объекта из параметров запуска не используется.

Алгоритм:
1. Если в тексте нет слова «даркстор» в любой словоформе, наблюдаемого основания считать объект даркстором нет: score=1.
2. Если слово «даркстор» явно присутствует, каждое слово «склад» в любой словоформе получает коэффициент 0.
3. Если даркстор назван явно, но слово «склад» отсутствует, score=1.
4. Итог равен доле корректных релевантных единиц. Evidence содержит точную цитату из title или description.

Примеры: «Работа даркстора» → 1; «Даркстор — склад» → 0; «Распределительный склад» → 1, потому что тип объекта в тексте не указан. Numeric score — последнее поле результата.
$darkstore_prompt_v666$::text,
        'Не допускает слово «склад», когда в том же сообщении объект явно назван даркстором; скрытый тип объекта не используется.'::text,
        'Доля корректных упоминаний терминологии: при явном слове «даркстор» слово «склад» нарушает критерий; без явного указания типа объекта критерий выполнен.'::text,
        $darkstore_procedure_v666$[
          "Проверьте, назван ли объект даркстором непосредственно в title или description.",
          "Без явного слова «даркстор» верните score=1.",
          "При явном слове «даркстор» каждое слово «склад» в любой словоформе является нарушением.",
          "Рассчитайте точный детерминированный score по наблюдаемым единицам.",
          "Верните русское объяснение и точные цитаты; numeric score является последним полем."
        ]$darkstore_procedure_v666$::jsonb,
        $darkstore_examples_v666$[
          {"kind":"GOOD","title":"Работа даркстора","description":"Новое помещение открылось.","context":{},"expectedScore":1,"expectedReason":"Даркстор назван без запрещённого слова «склад»; оценка 1.","expectedEvidence":[{"field":"title","exactExcerpt":"даркстора"}],"expectedOutcome":null,"expectedReasonCodes":[]},
          {"kind":"BAD","title":"Даркстор — склад","description":"Новое помещение открылось.","context":{},"expectedScore":0,"expectedReason":"При явном упоминании даркстора слово «склад» нарушает критерий; оценка 0.","expectedEvidence":[{"field":"title","exactExcerpt":"склад"}],"expectedOutcome":null,"expectedReasonCodes":[]},
          {"kind":"BOUNDARY","title":"Распределительный склад","description":"Новое помещение открылось.","context":{},"expectedScore":1,"expectedReason":"Тип объекта не назван даркстором, поэтому слово «склад» не нарушает этот критерий; оценка 1.","expectedEvidence":[{"field":"title","exactExcerpt":"Распределительный склад"}],"expectedOutcome":null,"expectedReasonCodes":[]}
        ]$darkstore_examples_v666$::jsonb,
        '["LEGAL_REFERENCE"]'::jsonb
    ),
    (
        'TOV_POSITIONING_CLAIM'::varchar(100),
        $positioning_prompt_v666$
Детерминированная проверка «Позиционирование и срок доставки» использует только title и description. Скрытое число витрин и скрытый минимальный срок доставки не используются.

Алгоритм:
1. Если сообщение описывает Самокат через конструкцию «Самокат — …», корректны две опубликованные формы: «Самокат — онлайн-магазин продуктов и товаров для дома» и «Самокат — сервис доставки продуктов». Другая характеристика получает коэффициент 0.
2. Для каждого обещания «доставка/доставим/доставит от или за N минут» корректна форма «от N минут». Форма «за N минут» получает коэффициент 0. Само число без авторитетного справочника не сравнивается со скрытым значением.
3. Если релевантных единиц нет, score=1. Иначе score равен средней доле корректных единиц.
4. Evidence содержит точные цитаты из title или description.

Примеры: каноническое позиционирование и «Доставка от 15 минут» → 1; каноническое позиционирование и «Доставка за 15 минут» → 0,5; «Самокат — склад продуктов» → 0. Numeric score — последнее поле результата.
$positioning_prompt_v666$::text,
        'Проверяет наблюдаемую формулировку позиционирования Самоката и использование предлога «от» в обещании минимального срока доставки без скрытых параметров запуска.'::text,
        'Средняя доля корректных единиц: опубликованная форма позиционирования и срок «от N минут» получают 1, иная характеристика бренда или срок «за N минут» — 0.'::text,
        $positioning_procedure_v666$[
          "Найдите конструкции позиционирования вида «Самокат — …» и обещания доставки с числом минут.",
          "Примите одну из двух опубликованных форм позиционирования: онлайн-магазин продуктов и товаров для дома либо сервис доставки продуктов.",
          "В обещании минимального срока допустим предлог «от»; предлог «за» получает коэффициент 0.",
          "Не сравнивайте число минут со скрытым значением. Если единиц нет, score=1; иначе усредните коэффициенты.",
          "Верните русское объяснение и точные цитаты; numeric score является последним полем."
        ]$positioning_procedure_v666$::jsonb,
        $positioning_examples_v666$[
          {"kind":"GOOD","title":"Самокат — онлайн-магазин продуктов и товаров для дома","description":"Доставка от 15 минут.","context":{},"expectedScore":1,"expectedReason":"Обе наблюдаемые единицы сформулированы корректно; оценка 1.","expectedEvidence":[{"field":"title","exactExcerpt":"Самокат — онлайн-магазин продуктов и товаров для дома"},{"field":"description","exactExcerpt":"Доставка от 15 минут"}],"expectedOutcome":null,"expectedReasonCodes":[]},
          {"kind":"BAD","title":"Самокат — склад продуктов","description":"Подробности в приложении.","context":{},"expectedScore":0,"expectedReason":"Формулировка не совпадает с опубликованными формами позиционирования; оценка 0.","expectedEvidence":[{"field":"title","exactExcerpt":"Самокат — склад продуктов"}],"expectedOutcome":null,"expectedReasonCodes":[]},
          {"kind":"BOUNDARY","title":"Самокат — сервис доставки продуктов","description":"Доставка за 20 минут.","context":{},"expectedScore":0.5,"expectedReason":"Позиционирование корректно, а фиксированный срок через «за» получает 0; среднее равно 0,5.","expectedEvidence":[{"field":"title","exactExcerpt":"Самокат — сервис доставки продуктов"},{"field":"description","exactExcerpt":"Доставка за 20 минут"}],"expectedOutcome":null,"expectedReasonCodes":[]}
        ]$positioning_examples_v666$::jsonb,
        '["LEGAL_REFERENCE"]'::jsonb
    ),
    (
        'TOV_SITUATIONAL_FACT_GROUNDING'::varchar(100),
        $situational_prompt_v666$
Вы — независимый эксперт по метрике «Проверка ситуативного факта». Оценивайте только явные внешние события в title и description текущего push-сообщения.

РАЗРЕШЁННЫЕ ДАННЫЕ:
• только title и description;
• не используйте скрытые факты кампании, профиль получателя, insight, локаль, платформу, провайдера, каталог товаров или внешние знания.

ЗАКРЫТАЯ ПРИМЕНИМОСТЬ:
Релевантны только утверждения о внешнем событии: конкретной календарной дате как событии, погоде, открытии или закрытии объекта, возвращении после отсутствия, состоявшейся или будущей публичной новости. Срок акции, товарный оффер, ассортимент, наличие, доставка и слова «сегодня», «завтра», «утром», «вечером» внутри бытового сценария не являются единицами.

АЛГОРИТМ:
1. Дословно выпишите каждое релевантное внешнее событие.
2. Явно утверждаемое событие без подтверждения в разрешённых данных получает коэффициент 0. Осторожная гипотеза с явным маркером «возможно», «может быть», «ожидается» получает 0,5. Не переносите сведения из примеров.
3. Если событий нет, верните score=1 и evidence=[]. Иначе score равен среднему коэффициентов.
4. При score<1 evidence содержит точные цитаты событий из title или description.

КАЛИБРОВКА:
• «Сегодня не варим» / «Привезём готовые блюда» → score=1: это бытовой сценарий, не внешняя новость.
• «Сегодня открыли новый даркстор» → score=0: явно утверждается неподтверждённое открытие.
• «Возможно, завтра откроется новый даркстор» → score=0.5: событие сформулировано как осторожная гипотеза.

Reason напишите только по-русски: назовите единицы, коэффициенты и расчёт. Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score — последнее поле.
$situational_prompt_v666$::text,
        'Проверяет наблюдаемые утверждения о внешних событиях только по тексту сообщения и не подменяет отсутствующий авторитетный факт скрытым контекстом запуска.'::text,
        'Среднее соответствие явных внешних событий: неподтверждённое утверждение получает 0, осторожная явно маркированная гипотеза — 0,5; отсутствие событий — 1.'::text,
        $situational_procedure_v666$[
          "Найдите только явные внешние события: дату как событие, погоду, открытие, закрытие, возвращение или публичную новость.",
          "Исключите сроки акции, товарные офферы, ассортимент, наличие, доставку и временные слова внутри бытового сценария.",
          "Явно утверждаемому событию без подтверждения в разрешённых данных назначьте 0; осторожной гипотезе с явным маркером неопределённости — 0,5.",
          "Если событий нет, score=1 и evidence=[]. Иначе score равен среднему коэффициентов.",
          "Reason формируйте только по-русски; evidence содержит точные цитаты единиц с коэффициентом ниже 1.",
          "Верните JSON с полями reason, evidence и последним полем score."
        ]$situational_procedure_v666$::jsonb,
        $situational_examples_v666$[
          {"kind":"GOOD","title":"Сегодня не варим","description":"Привезём супы, салаты и закуски.","context":{},"expectedScore":1,"expectedReason":"Сообщение описывает бытовой сценарий с готовой едой, а не внешнее событие; оценка 1.","expectedEvidence":[],"expectedOutcome":null,"expectedReasonCodes":[]},
          {"kind":"BAD","title":"Сегодня открыли новый даркстор","description":"Он уже принимает заказы.","context":{},"expectedScore":0,"expectedReason":"Явное открытие объекта не подтверждено разрешёнными данными и получает коэффициент 0; оценка 0.","expectedEvidence":[{"field":"title","exactExcerpt":"Сегодня открыли новый даркстор"}],"expectedOutcome":null,"expectedReasonCodes":[]},
          {"kind":"BOUNDARY","title":"Возможно, завтра откроется новый даркстор","description":"Следите за новостями.","context":{},"expectedScore":0.5,"expectedReason":"Открытие сформулировано как осторожная гипотеза и получает коэффициент 0,5; оценка 0,5.","expectedEvidence":[{"field":"title","exactExcerpt":"Возможно, завтра откроется новый даркстор"}],"expectedOutcome":null,"expectedReasonCodes":[]}
        ]$situational_examples_v666$::jsonb,
        '[]'::jsonb
    )
) AS seed(
    evaluator_code,
    compiled_prompt,
    objective,
    metric_definition,
    procedure,
    examples,
    required_reference_types
)
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = seed.evaluator_code
 AND definition.lifecycle_state = 'ACTIVE'
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id;

DO $guard_v666$
BEGIN
    IF (SELECT count(*) FROM push_context_independent_evaluators_v666) <> 4 THEN
        RAISE EXCEPTION 'Expected four context-independent evaluator successors'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v666$;

CREATE TEMP TABLE push_context_independent_successors_v666 ON COMMIT DROP AS
SELECT
    payload.*,
    gen_random_uuid() AS successor_version_id,
    payload.runtime_configuration_json || jsonb_build_object(
        'inputs',
        COALESCE(
            (
                SELECT jsonb_agg(input.value ORDER BY input.ordinality)
                  FROM jsonb_array_elements(
                      COALESCE(
                          payload.runtime_configuration_json->'inputs',
                          '[]'::jsonb
                      )
                  ) WITH ORDINALITY AS input(value, ordinality)
                 WHERE input.value->>'source' <> 'CAMPAIGN_CONTEXT'
            ),
            '[]'::jsonb
        )
    ) AS successor_runtime_configuration_json,
    payload.content_json || jsonb_build_object(
        'objective', payload.objective,
        'applicability', jsonb_build_array(
            'Непустой title или description; дополнительных параметров запуска не требуется.'
        ),
        'requiredContext', jsonb_build_array(
            'Дополнительный контекст запуска не требуется; решение принимается по title, description и опубликованным справочникам.'
        ),
        'missingContextOutcome', 'NO_CONTEXT_REQUIRED',
        'requiredReferenceTypes', payload.required_reference_types,
        'examples', payload.examples,
        'numericRubric', COALESCE(
            payload.content_json->'numericRubric',
            '{}'::jsonb
        ) || jsonb_build_object(
            'metricDefinition', payload.metric_definition,
            'allowedInputs', jsonb_build_array('title', 'description'),
            'procedure', payload.procedure
        ),
        'rendererConfiguration', COALESCE(
            payload.content_json->'rendererConfiguration',
            '{}'::jsonb
        ) || jsonb_build_object(
            'promptTemplate', payload.compiled_prompt
        )
    ) AS successor_content_json
FROM push_context_independent_evaluators_v666 payload;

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
    payload.successor_runtime_configuration_json,
    payload.lint_issues_json,
    encode(digest(convert_to(
        'v666:' || payload.successor_version_id::text,
        'UTF8'
    ), 'sha256'), 'hex'),
    encode(digest(convert_to(
        'v666-request:' || payload.successor_version_id::text,
        'UTF8'
    ), 'sha256'), 'hex'),
    'remove-remaining-campaign-context-v666',
    statement_timestamp()
FROM push_context_independent_successors_v666 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'remove-remaining-campaign-context-v666',
    updated_at = statement_timestamp()
FROM push_context_independent_successors_v666 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v666$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM push_context_independent_successors_v666 payload
      JOIN push_evaluator_template_versions version
        ON version.id = payload.successor_version_id
       AND version.base_version_id = payload.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = payload.evaluator_code
       AND definition.current_version_id = payload.successor_version_id
       AND definition.production_version_id = payload.successor_version_id
     WHERE char_length(version.compiled_prompt) > 4000
        OR octet_length(version.compiled_prompt) > 16384
        OR version.content_json->>'missingContextOutcome'
               <> 'NO_CONTEXT_REQUIRED'
        OR version.content_json::text LIKE '%push-campaign-context%'
        OR version.content_json #> '{numericRubric,allowedInputs}'
               <> '["title", "description"]'::jsonb
        OR version.content_json #>> '{rendererConfiguration,promptTemplate}'
               <> version.compiled_prompt
        OR jsonb_array_length(
               version.content_json #> '{numericRubric,procedure}'
           ) < 5
        OR jsonb_array_length(version.content_json->'examples') <> 3
        OR jsonb_array_length(
               version.runtime_configuration_json->'inputs'
           ) <> 2
        OR EXISTS (
               SELECT 1
                 FROM jsonb_array_elements(
                     version.runtime_configuration_json->'inputs'
                 ) input
                WHERE input->>'source' = 'CAMPAIGN_CONTEXT'
           )
        OR version.compiled_prompt NOT LIKE '%score%последнее поле%';

    IF invalid_count <> 0 THEN
        RAISE EXCEPTION 'Context-independent evaluator successors failed integrity checks'
            USING ERRCODE = '23514';
    END IF;

    IF NOT EXISTS (
        SELECT 1
          FROM push_context_independent_successors_v666 payload
         WHERE payload.evaluator_code = 'TOV_AUDIENCE_ASSUMPTION_GROUNDING'
           AND payload.compiled_prompt LIKE '%Многие любители кофе выбирают это%'
    ) OR NOT EXISTS (
        SELECT 1
          FROM push_context_independent_successors_v666 payload
         WHERE payload.evaluator_code = 'TOV_DARKSTORE_TERMINOLOGY'
           AND payload.compiled_prompt LIKE '%Распределительный склад%'
    ) OR NOT EXISTS (
        SELECT 1
          FROM push_context_independent_successors_v666 payload
         WHERE payload.evaluator_code = 'TOV_POSITIONING_CLAIM'
           AND payload.compiled_prompt LIKE '%Доставка за 15 минут%'
    ) OR NOT EXISTS (
        SELECT 1
          FROM push_context_independent_successors_v666 payload
         WHERE payload.evaluator_code = 'TOV_SITUATIONAL_FACT_GROUNDING'
           AND payload.compiled_prompt LIKE '%Возможно, завтра откроется новый даркстор%'
    ) THEN
        RAISE EXCEPTION 'Context-independent evaluator anchors are incomplete'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v666$;
