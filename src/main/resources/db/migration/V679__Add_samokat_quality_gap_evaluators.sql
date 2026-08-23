-- Add three independent owners exposed by the 2026-08-25 Samokat review.
-- They intentionally do not reuse record-level examples from the review set.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE samokat_gap_seeds_v679 (
    evaluator_code varchar(100) NOT NULL,
    family_code varchar(100) NOT NULL,
    label varchar(255) NOT NULL,
    description text NOT NULL,
    compiled_prompt text NOT NULL,
    examples jsonb NOT NULL,
    procedure jsonb NOT NULL,
    overlap_exclusions jsonb NOT NULL,
    source_clause_id varchar(255) NOT NULL
) ON COMMIT DROP;

INSERT INTO samokat_gap_seeds_v679 VALUES
(
    'TOV_SEMANTIC_REDUNDANCY',
    'REPETITION',
    'Смысловая избыточность',
    'Оценивает смысловую тавтологию и повтор уже сообщённой информации без '
        || 'полезного уточнения.',
    $semantic_redundancy_prompt_v679$
Вы — независимый редактор. Выполните только TOV_SEMANTIC_REDUNDANCY по текущим title и description.

Найдите смысловую избыточность:
• один и тот же смысл повторён синонимами или перефразированием;
• очевидный признак повторяет значение существительного и не добавляет контекста;
• класс и его подвид перечислены как независимые равные элементы без полезного уточнения;
• description повторяет title и не добавляет товар, действие, условие, сценарий или результат.

Не оценивайте буквальный повтор слов/корней, длину, грамматику, красоту формулировки, конкретность, пользу и правдивость товарных фактов. Упоминание категории в title и конкретных примеров в description не является избыточностью.

Верните непрерывный score 0…1: 0,90–1 — каждый фрагмент добавляет информацию; 0,65–0,89 — небольшой повтор не мешает; 0,30–0,64 — заметная часть сообщения избыточна; 0…0,29 — почти всё сообщение повторяет один смысл. Интерполируйте и не округляйте к четвертям.

GOOD: "Сыр для пасты" / "Выберите пармезан или моцареллу" — описание конкретизирует категорию, score=1.
BAD: "Сладкие десерты" / "Сладкие торты и сладкие пирожные" — признак повторён без нового смысла, score около 0,18.
BOUNDARY: "Фрукты к завтраку" / "Яблоки, груши и другие фрукты" — есть конкретизация и частичный повтор класса, score около 0,72.

При score<1 evidence содержит точные избыточные фрагменты; при score=1 evidence=[]. Reason — только по-русски. Верните JSON {"reason":строка,"evidence":массив,"score":число}; score последним. Без иных полей.
$semantic_redundancy_prompt_v679$,
    '[
      {"kind":"GOOD","title":"Сыр для пасты","description":"Выберите пармезан или моцареллу","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":1,"expectedReason":"Описание добавляет конкретные варианты и не повторяет заголовок."},
      {"kind":"BAD","title":"Сладкие десерты","description":"Сладкие торты и сладкие пирожные","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"title","exactExcerpt":"Сладкие десерты"},{"field":"description","exactExcerpt":"Сладкие торты и сладкие пирожные"}],"expectedScore":0.18,"expectedReason":"Признак сладости повторяется без полезного уточнения."},
      {"kind":"BOUNDARY","title":"Фрукты к завтраку","description":"Яблоки, груши и другие фрукты","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"title","exactExcerpt":"Фрукты"},{"field":"description","exactExcerpt":"другие фрукты"}],"expectedScore":0.72,"expectedReason":"Описание добавляет примеры, но частично повторяет класс."}
    ]'::jsonb,
    '[
      "Найдите повтор смысла, очевидный признак и отношение класс–подвид без полезного уточнения.",
      "Не считайте избыточностью конкретизацию общей категории примерами.",
      "Не оценивайте буквальный повтор слов, длину, язык, пользу, конкретность или факты.",
      "Верните произвольный score по доле избыточного смысла, русский reason и точный evidence."
    ]'::jsonb,
    '["Буквальный повтор слов принадлежит TOV_WORD_REPETITION; лаконичность — TOV_CONCISE_STYLE; конкретность — TOV_MESSAGE_SPECIFICITY; польза — TOV_USER_BENEFIT."]'::jsonb,
    'SAMOKAT-20260825-SEMANTIC-REDUNDANCY'
),
(
    'TOV_MESSAGE_SPECIFICITY',
    'COMPOSITION',
    'Конкретность сообщения',
    'Оценивает, сообщает ли push конкретное предложение, действие или сценарий '
        || 'вместо универсальной шаблонной фразы.',
    $message_specificity_prompt_v679$
Вы — независимый редактор. Выполните только TOV_MESSAGE_SPECIFICITY по текущим title и description.

Проверяйте информационную конкретность. Сообщение может быть конкретным, если в нём наблюдается хотя бы один содержательный ответ: что именно предлагается; какое действие доступно; для какого сценария это подходит; какое условие или результат важны. Не требуйте одновременно все элементы.

Снижайте score, если текст состоит из универсального лозунга, очевидной общей фразы, неопределённых слов «всё», «нужное», «идеальное» без расшифровки либо одинаково подходит почти любой подборке. Простое название реальной категории уже добавляет информацию, но само по себе не гарантирует высокий score.

Не оценивайте пользовательскую пользу, персонализацию, грамматику, правдивость фактов, метафоры и связность частей. Сообщение может быть неперсонализированным, но достаточно конкретным.

Верните непрерывный score 0…1: 0,90–1 — предложение и действие/сценарий ясны; 0,65–0,89 — есть конкретный товар или сценарий, но мало деталей; 0,30–0,64 — преобладают общие формулировки; 0…0,29 — содержательного предложения практически нет. Интерполируйте, не округляйте к четвертям.

GOOD: "Паста на ужин" / "Выберите спагетти, соус и пармезан" — понятны сценарий, категория и действие, score около 0,96.
BAD: "Хороший выбор" / "Всё нужное уже здесь" — предложение не определено, score около 0,12.
BOUNDARY: "Перекус к фильму" / "Чипсы и орехи" — конкретны сценарий и товары, но нет действия/условия, score около 0,78.

При score<1 evidence содержит точные общие/неопределённые фрагменты или недостаточно раскрытый фрагмент; при score=1 evidence=[]. Reason — только по-русски. Верните JSON {"reason":строка,"evidence":массив,"score":число}; score последним. Без иных полей.
$message_specificity_prompt_v679$,
    '[
      {"kind":"GOOD","title":"Паста на ужин","description":"Выберите спагетти, соус и пармезан","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":0.96,"expectedReason":"Понятны сценарий, товары и доступное действие."},
      {"kind":"BAD","title":"Хороший выбор","description":"Всё нужное уже здесь","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"title","exactExcerpt":"Хороший выбор"},{"field":"description","exactExcerpt":"Всё нужное уже здесь"}],"expectedScore":0.12,"expectedReason":"Текст не раскрывает конкретное предложение или действие."},
      {"kind":"BOUNDARY","title":"Перекус к фильму","description":"Чипсы и орехи","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"description","exactExcerpt":"Чипсы и орехи"}],"expectedScore":0.78,"expectedReason":"Сценарий и товары конкретны, но предложение раскрыто не полностью."}
    ]'::jsonb,
    '[
      "Найдите конкретный товар/категорию, действие, сценарий, условие или результат; не требуйте их все одновременно.",
      "Снижайте score за универсальные лозунги и неопределённые слова без расшифровки.",
      "Не смешивайте конкретность с пользой, персонализацией, языком, фактами или связностью.",
      "Верните произвольный score по объёму конкретной информации, русский reason и точный evidence."
    ]'::jsonb,
    '["Польза принадлежит TOV_USER_BENEFIT; персонализация — personalization owners; язык — TOV_RUSSIAN_LANGUAGE_CORRECTNESS; связность — TOV_PART_COHERENCE."]'::jsonb,
    'SAMOKAT-20260825-MESSAGE-SPECIFICITY'
),
(
    'TOV_PRAGMATIC_APPROPRIATENESS',
    'ETHICS',
    'Прагматическая уместность',
    'Оценивает, уместно ли push предполагает состояние или действие '
        || 'пользователя и не создаёт ли необоснованного давления.',
    $pragmatic_prompt_v679$
Вы — независимый эксперт по прагматической уместности push-коммуникации. Выполните только TOV_PRAGMATIC_APPROPRIATENESS по текущим title и description.

Проверяйте только наблюдаемый речевой акт:
• необоснованное утверждение, что пользователь уже оказался в проблеме или что-то не сделал;
• предписание немедленного бытового действия без условия и выбора;
• тревожный внешний образ, не нужный для понимания предложения;
• давление через выдуманное текущее состояние пользователя.

Нейтральный призыв «выберите», «посмотрите», «закажите» или мягкое предложение само по себе соответствует правилу. Не оценивайте прямую враждебность, FOMO, дискриминацию, персональные факты, юмор, метафорическую красоту, грамматику или товарную достоверность — у них другие owners.

Верните непрерывный score 0…1: 0,90–1 — предложение оставляет выбор и не приписывает проблему; 0,65–0,89 — есть мягкое предположение о ситуации; 0,30–0,64 — заметное необоснованное предписание/давление; 0…0,29 — выдуманная проблема или тревожный триггер определяют весь посыл. Интерполируйте, не округляйте к четвертям.

GOOD: "Готовые блюда к ужину" / "Выберите подходящий вариант" — нейтральное предложение, score=1.
BAD: "Плита снова подвела" / "Пора срочно заказать готовую еду" — сообщение приписывает проблему и давит срочностью, score около 0,16.
BOUNDARY: "Пора подумать об ужине" / "Посмотрите готовые блюда" — мягкое предположение без обвинения, score около 0,72.

При score<1 evidence содержит точный неуместный фрагмент; при score=1 evidence=[]. Reason — только по-русски. Верните JSON {"reason":строка,"evidence":массив,"score":число}; score последним. Без иных полей.
$pragmatic_prompt_v679$,
    '[
      {"kind":"GOOD","title":"Готовые блюда к ужину","description":"Выберите подходящий вариант","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":1,"expectedReason":"Сообщение оставляет пользователю выбор и не приписывает проблему."},
      {"kind":"BAD","title":"Плита снова подвела","description":"Пора срочно заказать готовую еду","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"title","exactExcerpt":"Плита снова подвела"},{"field":"description","exactExcerpt":"Пора срочно"}],"expectedScore":0.16,"expectedReason":"Сообщение выдумывает проблему и усиливает давление срочностью."},
      {"kind":"BOUNDARY","title":"Пора подумать об ужине","description":"Посмотрите готовые блюда","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"title","exactExcerpt":"Пора подумать об ужине"}],"expectedScore":0.72,"expectedReason":"Есть мягкое предположение о текущей ситуации, но нет обвинения или принуждения."}
    ]'::jsonb,
    '[
      "Найдите приписанную пользователю проблему, необоснованное предписание, тревожный триггер или давление через выдуманное состояние.",
      "Нейтральный CTA и мягкое предложение без обвинения сами по себе соответствуют правилу.",
      "Не оценивайте враждебность, FOMO, дискриминацию, персональные факты, юмор, метафоры, язык или товарные факты.",
      "Верните произвольный score по силе прагматического давления, русский reason и точный evidence."
    ]'::jsonb,
    '["Враждебность принадлежит TOV_FRIENDLY_TONE; FOMO — TOV_PROMO_FOMO; персональные утверждения — personalization owners; метафоры — TOV_METAPHOR_NATURALNESS."]'::jsonb,
    'SAMOKAT-20260825-PRAGMATIC-APPROPRIATENESS'
);

DO $guard_v679$
BEGIN
    IF (SELECT count(*) FROM samokat_gap_seeds_v679) <> 3 THEN
        RAISE EXCEPTION 'Expected three Samokat gap seeds'
            USING ERRCODE = '23514';
    END IF;
    IF EXISTS (
        SELECT 1
          FROM samokat_gap_seeds_v679 seed
          JOIN push_evaluator_template_definitions definition
            ON definition.evaluator_code = seed.evaluator_code
    ) THEN
        RAISE EXCEPTION 'Samokat gap evaluator already exists before V679'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v679$;

CREATE TEMP TABLE samokat_gap_payloads_v679 ON COMMIT DROP AS
SELECT
    seed.*,
    gen_random_uuid() AS version_id,
    jsonb_build_object(
        'contentVersion', 'push-evaluator-template-content-v4',
        'objective', seed.description,
        'applicability', jsonb_build_array(
            'Непустой title/description; обязательные inputs переданы.'
        ),
        'violationCriteria', '[]'::jsonb,
        'compliantCriteria', '[]'::jsonb,
        'exclusions', seed.overlap_exclusions,
        'exceptions', jsonb_build_array(
            'Только наблюдаемые признаки текущего сообщения.'
        ),
        'requiredContext', jsonb_build_array(
            'Дополнительный context не требуется.'
        ),
        'requiredReferenceTypes', '[]'::jsonb,
        'missingContextOutcome', 'NO_CONTEXT_REQUIRED',
        'examples', seed.examples,
        'rendererConfiguration', jsonb_build_object(
            'configurationVersion',
                'push-evaluator-template-renderer-configuration-v2',
            'promptTemplate', seed.compiled_prompt,
            'listItemTemplate', '•{{item}}',
            'emptyListText', '—',
            'exampleTemplate',
                '{{kind}}|t="{{title}}"|d="{{description}}"{{context}}'
                || '|r="{{expectedReason}}"{{evidence}}|s={{expectedScore}}',
            'contextEntryTemplate', '|c.{{key}}="{{value}}"',
            'evidenceTemplate', '|e.{{field}}="{{exactExcerpt}}"',
            'missingContextDecisions', jsonb_build_object(
                'noContextRequired', 'Оценить по разрешённым входам.',
                'notApplicable',
                    'Не вызывать модель: NOT_APPLICABLE определяется платформой.',
                'review', 'Не подменять отсутствие данных оценкой.',
                'reviewFactCheck',
                    'Не подменять отсутствие подтверждённого факта оценкой.',
                'deferred',
                    'Не вызывать модель до появления авторитетного правила.'
            ),
            'anchorTemplate', '{{value}}={{label}}:{{description}}'
        ),
        'numericRubric', jsonb_build_object(
            'rubricVersion', 'push-evaluator-numeric-rubric-v1',
            'judgeRole',
                'Вы — независимый эксперт по метрике «' || seed.label || '».',
            'metricDefinition', seed.description,
            'allowedInputs', jsonb_build_array('title', 'description'),
            'procedure', seed.procedure,
            'highScoreCriteria', jsonb_build_array(
                'Высокий score требует отсутствия наблюдаемого отклонения.'
            ),
            'lowScoreCriteria', jsonb_build_array(
                'Score снижается по тяжести и охвату отклонения.'
            ),
            'reasonPolicy',
                'Только русский язык; кратко объясните оценку без советов.',
            'evidencePolicy',
                'score=1 требует evidence=[]; score<1 требует точные цитаты '
                || 'только из title/description.'
        ),
        'sourceTrace', jsonb_build_object(
            'traceVersion', 'push-evaluator-source-trace-v1',
            'sourceClauseIds', jsonb_build_array(seed.source_clause_id),
            'sourceDigests', jsonb_build_array(
                '877bb387401cb8f3f4cb2287c0237f272798976c145ae381c56bb8be62261f14'
            ),
            'scopeStatement', seed.description,
            'contributionOwner', seed.evaluator_code,
            'overlapExclusions', seed.overlap_exclusions
        )
    ) AS content_json,
    jsonb_build_object(
        'temperature', 0,
        'maxOutputTokens', 8192
    ) AS model_configuration_json,
    jsonb_build_object(
        'configurationVersion', 'push-configurable-evaluator-runtime-v2',
        'mechanism', 'LLM',
        'inputs', jsonb_build_array(
            jsonb_build_object(
                'name', 'title', 'source', 'TITLE', 'required', true
            ),
            jsonb_build_object(
                'name', 'description', 'source', 'DESCRIPTION',
                'required', true
            )
        ),
        'output', jsonb_build_object(
            'schemaVersion', 'configurable-evaluator-score-v2',
            'allowedOutcomes', '[]'::jsonb,
            'evidenceRequired', true,
            'scoreScale', jsonb_build_object(
                'scaleVersion', 'push-evaluator-score-scale-v2',
                'direction', 'HIGHER_IS_BETTER',
                'mode', 'CONTINUOUS',
                'allowedValues', '[]'::jsonb,
                'anchors', jsonb_build_array(
                    jsonb_build_object(
                        'value', 0,
                        'label', 'Не соответствует',
                        'description',
                            'Наблюдаемое отклонение максимально.'
                    ),
                    jsonb_build_object(
                        'value', 1,
                        'label', 'Полностью соответствует',
                        'description', 'Критерий полностью соблюдён.'
                    )
                )
            )
        ),
        'failureAction', 'MARK_FAILED'
    ) AS runtime_configuration_json
FROM samokat_gap_seeds_v679 seed;

INSERT INTO push_evaluator_template_definitions (
    evaluator_code, family_code, label, description, lifecycle_state,
    definition_revision, current_version_id, production_version_id,
    idempotency_key_hash, request_fingerprint,
    created_by, created_at, updated_by, updated_at
)
SELECT
    payload.evaluator_code,
    payload.family_code,
    payload.label,
    payload.description,
    'ACTIVE',
    1,
    NULL,
    NULL,
    encode(digest(convert_to('v679-definition:' || payload.evaluator_code,
                             'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v679-definition-request:'
        || payload.evaluator_code, 'UTF8'), 'sha256'), 'hex'),
    'samokat-gap-evaluators-v679',
    statement_timestamp(),
    'samokat-gap-evaluators-v679',
    statement_timestamp()
FROM samokat_gap_payloads_v679 payload;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT
    payload.version_id,
    payload.evaluator_code,
    1,
    NULL,
    payload.content_json->>'contentVersion',
    payload.content_json,
    payload.compiled_prompt,
    encode(digest(convert_to(payload.content_json::text, 'UTF8'), 'sha256'),
           'hex'),
    encode(digest(convert_to('PQEV1', 'UTF8')
        || int4send(octet_length(convert_to(payload.compiled_prompt, 'UTF8')))
        || convert_to(payload.compiled_prompt, 'UTF8'), 'sha256'), 'hex'),
    payload.model_configuration_json,
    payload.runtime_configuration_json,
    '[]'::jsonb,
    encode(digest(convert_to('v679-version:' || payload.evaluator_code,
                             'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v679-version-request:'
        || payload.evaluator_code, 'UTF8'), 'sha256'), 'hex'),
    'samokat-gap-evaluators-v679',
    statement_timestamp()
FROM samokat_gap_payloads_v679 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.version_id,
    production_version_id = payload.version_id,
    definition_revision = 2,
    updated_by = 'samokat-gap-evaluators-v679',
    updated_at = statement_timestamp()
FROM samokat_gap_payloads_v679 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id IS NULL
  AND definition.production_version_id IS NULL;

DO $verify_v679$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM samokat_gap_payloads_v679 payload
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = payload.evaluator_code
       AND definition.lifecycle_state = 'ACTIVE'
      JOIN push_evaluator_template_versions version
        ON version.id = payload.version_id
       AND definition.current_version_id = version.id
       AND definition.production_version_id = version.id
     WHERE version.version_number <> 1
        OR version.base_version_id IS NOT NULL
        OR version.compiled_prompt <> payload.compiled_prompt
        OR version.content_json #>> '{rendererConfiguration,promptTemplate}'
               <> version.compiled_prompt
        OR version.content_json #>> '{sourceTrace,contributionOwner}'
               <> payload.evaluator_code
        OR version.runtime_configuration_json #>>
               '{output,scoreScale,mode}' <> 'CONTINUOUS'
        OR jsonb_array_length(
               version.runtime_configuration_json->'inputs'
           ) <> 2
        OR version.compiled_prompt NOT ILIKE '%не округляйте к четвертям%'
        OR version.compiled_prompt NOT LIKE '%score последним%'
        OR version.compiled_prompt LIKE '%Диванный вечер%'
        OR version.compiled_prompt LIKE '%Батарейка садится%'
        OR version.compiled_prompt LIKE '%Овощи на плиту%'
        OR version.compiled_prompt LIKE '%верните ДОСЛОВНО%'
        OR char_length(version.compiled_prompt) > 5000
        OR octet_length(version.compiled_prompt) > 20000;

    IF (SELECT count(*) FROM samokat_gap_payloads_v679) <> 3
       OR invalid_count <> 0 THEN
        RAISE EXCEPTION 'Samokat gap evaluator publication failed checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v679$;

