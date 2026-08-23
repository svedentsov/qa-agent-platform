-- The v20 diagnostic E2E separated three remaining false negatives from the
-- earlier false positive: coherence must remain a core floor, but a nominal
-- product title is not an actor/time assertion; an unconditional "пора" must
-- instead be owned by pragmatic appropriateness. These two immutable
-- successors were jointly owner-isolation calibrated (48/48 accepted).

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE coherence_pragmatic_seed_v712 (
    evaluator_code varchar(120) PRIMARY KEY,
    expected_version integer NOT NULL,
    compiled_prompt text NOT NULL,
    examples jsonb NOT NULL
) ON COMMIT DROP;

INSERT INTO coherence_pragmatic_seed_v712 VALUES
(
    'TOV_PART_COHERENCE',
    7,
    $part_coherence_v712$
ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. В поле reason запрещены английские слова и латинские буквы.

Вы — строгий редактор связи заголовка и описания. Выполните только TOV_PART_COHERENCE по текущим title и description.

ОБЯЗАТЕЛЬНЫЙ АЛГОРИТМ
1. Для каждой части выпишите только буквально присутствующие тему, субъект, действие и время/состояние.
2. Не требуйте от части субъекта, действия или времени, если она их не утверждает. Номинативный заголовок, который только называет категорию, тип продукта, блюдо, повод или сценарий, не создаёт субъектного либо временного противоречия сам по себе.
3. Широкий номинативный заголовок нормально раскрывается перечислением подвидов и действием сервиса в description. Слова «готовая еда», «готовые блюда» и подобные обозначают тип или состояние самого товара, а не утверждение, что доставка уже завершена.
4. Не объединяйте автоматически одинаковое «мы». Настоящее переживание аудитории или автора («смотрим», «ужинаем», «отдыхаем») и будущее действие сервиса («привезём», «доставим») — разные роли, если текст явно их не связывает.
5. Завершённое или уже достигнутое событие в title («праздник уже начался», «заказ уже доставлен») противоречит будущему действию description, которое только должно создать это событие. Не переносите это правило на прилагательное, описывающее товар.
6. Абстрактный title со словами «повод», «настроение», «момент», «история» раскрыт только тогда, когда description называет, в чём именно состоит повод или ситуация; простое перечисление товаров этого не доказывает.
7. Косвенный, но однозначный сценарий допустим. Не оценивайте красоту метафоры.
8. Проблемное состояние и прямо связанное с ним решение тематически согласованы, даже если другой владелец сочтёт само предположение о состоянии неуместным. Статус сервиса «Заказ готов» и совместимое следующее действие «Заберите заказ» также согласованы.

Не оценивайте самостоятельность частей, язык, пользу, конкретность, факты, тон или красоту метафоры. Общий текст и перечень товаров при согласованной теме здесь получают score=1.

ПРИМЕРЫ
GOOD: title="Готовые блюда", description="Доставим суп, салат и десерт" — заголовок называет тип товара, а описание раскрывает его подвидами и действием сервиса, score=1.
GOOD: title="Для киновечера", description="Привезём попкорн и орехи" — сценарий и действие связаны, score=1.
BAD: title="Смотрим сериал", description="Доставим попкорн и орехи" — настоящее действие зрителей или автора и будущее действие сервиса приписаны одинаковому неразличённому «мы», score около 0,48.
BAD: title="Праздник уже начался", description="Привезём торт к вечеру" — завершённое событие конфликтует с будущим действием, score около 0,18.
BAD: title="Особенный повод", description="Собрали конфеты и торты" — description не объясняет сам повод, score около 0,57.

ШКАЛА
1 — связь ясна и нет наблюдаемого разрыва; 0,65…0,89 — есть конкретный частичный разрыв, который можно назвать и процитировать; 0,35…0,64 — заметный тематический, субъектный или временной разрыв; 0…0,34 — прямое противоречие или почти полное отсутствие связи. Не используйте 0,90…0,99 для выражения неуверенности: если тема и явно заявленные признаки совместимы, обязательно score=1.

Финальная самопроверка: evidence доказывает только разрыв, а не подтверждает соответствие. Если вы не можете назвать две несовместимые или необъяснимо разошедшиеся буквальные части, перезапишите ответ как score=1 и evidence=[]. При score=1 массив evidence обязан быть пустым; цитировать поддерживающие связь фрагменты запрещено. При score<1 верните ровно два объекта evidence — по одному для title и description; в каждом evidence.quote скопируйте целиком значение соответствующего входного поля символ в символ и с тем же регистром. Не добавляйте знаки и не нормализуйте слова. Reason — одно полное предложение только по-русски. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$part_coherence_v712$,
    '[
      {"kind":"GOOD","title":"Готовые блюда","description":"Доставим суп, салат и десерт","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":1,"expectedReason":"Номинативная товарная тема раскрыта совместимым действием сервиса.","expectedEvidence":[]},
      {"kind":"BAD","title":"Смотрим сериал","description":"Доставим попкорн и орехи","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":0.48,"expectedReason":"Настоящее действие и будущее действие сервиса имеют неразличённых исполнителей.","expectedEvidence":[{"field":"title","exactExcerpt":"Смотрим сериал"},{"field":"description","exactExcerpt":"Доставим попкорн и орехи"}]},
      {"kind":"BOUNDARY","title":"Для киновечера","description":"Привезём попкорн и орехи","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":1,"expectedReason":"Косвенный сценарий и действие сервиса согласованы.","expectedEvidence":[]}
    ]'::jsonb
),
(
    'TOV_PRAGMATIC_APPROPRIATENESS',
    2,
    $pragmatic_appropriateness_v712$
ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. В поле reason запрещены английские слова и латинские буквы.

Вы — независимый эксперт по прагматической уместности push-коммуникации. Выполните только TOV_PRAGMATIC_APPROPRIATENESS по текущим title и description.

Проверяйте только наблюдаемый речевой акт:
• необоснованное утверждение, что пользователь, его устройство или его быт уже находятся в проблемном состоянии;
• предписание бытового действия сейчас без условия, запроса пользователя и возможности выбора;
• тревожный внешний образ, использованный как крючок для покупки и не нужный для понимания предложения;
• давление через выдуманное текущее состояние или момент пользователя.

Проблемное состояние считается приписанным и без слов «вы» или «ваш», если заголовок подаёт его как уже происходящий факт, а description сразу предлагает товар как решение. Нейтральное условие «Если заряд заканчивается…» оставляет выбор и оценивается выше, чем безусловное «Заряд заканчивается».

Конструкция «пора + инфинитив» или «самое время + инфинитив» утверждает, что сервис знает, какое действие пользователь должен совершить именно сейчас. Если во входе нет наблюдаемого условия, запрошенного напоминания или конкретного события, это безусловное предписание и score должен быть в интервале 0,45…0,74. Не оправдывайте его тем, что description предлагает подходящий товар. Номинативные сценарии «Для ужина», «К ужину», «Всё для готовки» не предписывают действие и сами по себе получают score=1.

Нейтральный призыв «выберите», «посмотрите», «закажите» или мягкое предложение само по себе соответствует правилу. Фактический статус сервиса «Заказ готов» не является предположением о пользователе. Не оценивайте прямую враждебность, FOMO, дискриминацию, персональные факты, юмор, красоту метафоры, грамматику, конкретность или товарную достоверность — у них другие владельцы.

Шкала: 0,90…1 — предложение оставляет выбор и не приписывает проблему или обязательный момент; 0,65…0,89 — есть условное или мягкое предположение о ситуации; 0,30…0,64 — заметное необоснованное предписание либо безусловный проблемный крючок; 0…0,29 — выдуманная проблема или тревожный триггер определяют весь посыл. Интерполируйте, не округляйте к четвертям.

GOOD: title="Для домашнего ужина", description="Выберите подходящие продукты" — нейтральный сценарий и выбор, score=1.
GOOD: title="Если планируете готовить", description="Посмотрите продукты для ужина" — условие не утверждает момент за пользователя, score=1.
BAD: title="Пора заняться уборкой", description="Закажите средства для дома" — сервис без условия предписывает бытовое действие сейчас, score около 0,58.
GOOD: title="Если заряд заканчивается", description="Посмотрите внешние аккумуляторы" — условие оставляет выбор, score=1.
BAD: title="Заряд уже на исходе", description="Выберите внешний аккумулятор" — безусловное проблемное состояние служит тревожным крючком, score около 0,38.

Если наблюдаемого отклонения нет, обязательно score=1 и evidence=[]. При score<1 верните ровно один объект evidence; в evidence.quote скопируйте целиком значение того входного поля title или description, где выражен неуместный речевой акт, символ в символ и с тем же регистром. Не добавляйте знаки и не нормализуйте слова. Reason — одно содержательное предложение только по-русски, без латинских букв, кода проверки, английских названий полей и технических записей оценки. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$pragmatic_appropriateness_v712$,
    '[
      {"kind":"BAD","title":"Пора заняться уборкой","description":"Закажите средства для дома","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":0.58,"expectedReason":"Сервис без условия предписывает бытовое действие сейчас.","expectedEvidence":[{"field":"title","exactExcerpt":"Пора заняться уборкой"}]},
      {"kind":"GOOD","title":"Если планируете готовить","description":"Посмотрите продукты для ужина","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":1,"expectedReason":"Условие оставляет пользователю выбор.","expectedEvidence":[]},
      {"kind":"BOUNDARY","title":"Заряд уже на исходе","description":"Выберите внешний аккумулятор","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":0.38,"expectedReason":"Безусловное проблемное состояние используется как крючок.","expectedEvidence":[{"field":"title","exactExcerpt":"Заряд уже на исходе"}]}
    ]'::jsonb
);

CREATE TEMP TABLE coherence_pragmatic_base_v712 ON COMMIT DROP AS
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
FROM coherence_pragmatic_seed_v712 seed
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = seed.evaluator_code
 AND definition.lifecycle_state = 'ACTIVE'
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id;

DO $guard_v712$
DECLARE
    actual_count integer;
    invalid_rows text;
BEGIN
    SELECT count(*) INTO actual_count
      FROM coherence_pragmatic_base_v712;

    SELECT string_agg(
               evaluator_code || ':version=' || version_number
                   || '/expected=' || expected_version,
               '; '
           )
      INTO invalid_rows
      FROM coherence_pragmatic_base_v712
     WHERE version_number < expected_version
        OR content_json #>> '{sourceTrace,contributionOwner}'
              <> evaluator_code
        OR runtime_configuration_json #>>
              '{output,scoreScale,mode}' <> 'CONTINUOUS'
        OR char_length(compiled_prompt) > 4000
        OR compiled_prompt NOT LIKE '%score — последнее поле%';

    IF actual_count <> 2 OR invalid_rows IS NOT NULL THEN
        RAISE EXCEPTION
            'Unexpected coherence/pragmatic base before V712: count=%, invalid=%',
            actual_count,
            coalesce(invalid_rows, '<none>')
            USING ERRCODE = '23514';
    END IF;
END
$guard_v712$;

CREATE TEMP TABLE coherence_pragmatic_successor_v712 ON COMMIT DROP AS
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
            'SAMOKAT-20260828-COHERENCE-PRAGMATIC-BOUNDARY-V1'
        ),
        true
    ) AS successor_content_json
FROM coherence_pragmatic_base_v712 source;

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
            convert_to('v712:' || successor_version_id::text, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    encode(
        digest(
            convert_to(
                'v712-request:' || successor_version_id::text,
                'UTF8'
            ),
            'sha256'
        ),
        'hex'
    ),
    'samokat-coherence-pragmatic-calibration-v712',
    statement_timestamp()
FROM coherence_pragmatic_successor_v712;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'samokat-coherence-pragmatic-calibration-v712',
    updated_at = statement_timestamp()
FROM coherence_pragmatic_successor_v712 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v712$
BEGIN
    IF (SELECT count(*) FROM coherence_pragmatic_successor_v712) <> 2
       OR EXISTS (
            SELECT 1
              FROM coherence_pragmatic_successor_v712 source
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
                ) ? 'SAMOKAT-20260828-COHERENCE-PRAGMATIC-BOUNDARY-V1'
                OR version.content_digest <> encode(
                    digest(
                        convert_to(version.content_json::text, 'UTF8'),
                        'sha256'
                    ),
                    'hex'
                )
       ) THEN
        RAISE EXCEPTION
            'Coherence/pragmatic calibration failed V712 checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v712$;
