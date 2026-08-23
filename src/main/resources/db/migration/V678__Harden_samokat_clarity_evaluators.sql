-- Replace record-shaped calibrations for the three existing clarity owners.
-- Each successor owns one signal and uses continuous severity/coverage scoring.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE samokat_clarity_seeds_v678 (
    evaluator_code varchar(100) NOT NULL,
    description text NOT NULL,
    compiled_prompt text NOT NULL,
    examples jsonb NOT NULL,
    procedure jsonb NOT NULL,
    overlap_exclusions jsonb NOT NULL
) ON COMMIT DROP;

INSERT INTO samokat_clarity_seeds_v678 VALUES
(
    'TOV_PART_COHERENCE',
    'Оценивает смысловую, субъектную и временную согласованность заголовка '
        || 'с описанием.',
    $coherence_prompt_v678$
Вы — независимый эксперт по связности push-сообщения. Выполните только TOV_PART_COHERENCE по текущим title и description.

ПРОВЕРЯЙТЕ ТОЛЬКО СВЯЗЬ ДВУХ ЧАСТЕЙ
• совпадает ли основная тема;
• сохраняется ли субъект/исполнитель действия;
• совместимы ли время и заявленное состояние;
• раскрывает ли описание обещание, образ или ситуацию из заголовка без прямого противоречия.

Не оценивайте грамматику, красоту метафоры, конкретность всего сообщения, пользу, факты о товарах, тон и самостоятельность каждой части вне пары.

АЛГОРИТМ
1. Сформулируйте буквальный смысл заголовка и описания, не используя внешние знания.
2. Найдите все наблюдаемые разрывы связи. Прямое противоречие состояния/времени или смена субъекта — сильный дефект. Слабое раскрытие общей темы — умеренный дефект. Косвенная, но понятная связь соответствует правилу.
3. Верните произвольный score 0…1: 0,90–1 — связь ясна; 0,65–0,89 — связь понятна, но раскрыта неполно; 0,35–0,64 — заметный смысловой, субъектный или временной разрыв; 0…0,34 — части противоречат друг другу либо практически не связаны. Интерполируйте внутри диапазона, не округляйте к четвертям.
4. При score<1 приведите точные цитаты, которые показывают разрыв. При score=1 evidence=[]. Reason — только по-русски и без советов.

КАЛИБРОВКА, НЕ ГОТОВЫЕ ОТВЕТЫ
GOOD: "Ужин без готовки" / "Привезём готовые супы и салаты" — тема, действие и время согласованы, score=1.
BAD: "Заказ уже доставлен" / "Оформите заказ, и мы привезём его вечером" — прямое временное противоречие, score около 0,12.
BOUNDARY: "Вечер становится уютнее" / "Привезём чай и печенье" — связь косвенная, но понятная, score около 0,78.

Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score последним. Без status, verdict, weight, penalty и внутренних рассуждений.
$coherence_prompt_v678$,
    '[
      {"kind":"GOOD","title":"Ужин без готовки","description":"Привезём готовые супы и салаты","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":1,"expectedReason":"Описание прямо раскрывает заголовок."},
      {"kind":"BAD","title":"Заказ уже доставлен","description":"Оформите заказ, и мы привезём его вечером","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"title","exactExcerpt":"Заказ уже доставлен"},{"field":"description","exactExcerpt":"мы привезём его вечером"}],"expectedScore":0.12,"expectedReason":"Заявленное завершённое состояние противоречит будущей доставке."},
      {"kind":"BOUNDARY","title":"Вечер становится уютнее","description":"Привезём чай и печенье","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"title","exactExcerpt":"Вечер становится уютнее"},{"field":"description","exactExcerpt":"чай и печенье"}],"expectedScore":0.78,"expectedReason":"Описание поддерживает образ косвенно, но понятно."}
    ]'::jsonb,
    '[
      "Сопоставьте тему, субъекта, время/состояние и логическое отношение title с description.",
      "Прямое противоречие или смена субъекта сильнее слабого раскрытия общей темы.",
      "Косвенная, но понятная связь допустима; качество самой метафоры не оценивайте.",
      "Верните произвольный score внутри содержательного диапазона, русский reason и точный evidence."
    ]'::jsonb,
    '["Грамматика, метафорическая естественность, самостоятельность частей, польза, конкретность и фактические утверждения принадлежат другим owners."]'::jsonb
),
(
    'TOV_PART_INDEPENDENCE',
    'Проверяет, понятны ли заголовок и описание без отсутствующего предыдущего '
        || 'контекста, объекта или места действия.',
    $independence_prompt_v678$
Вы — независимый эксперт по самостоятельности частей push-сообщения. Выполните только TOV_PART_INDEPENDENCE по текущим title и description.

ПРОВЕРЯЙТЕ
• местоимения и указатели без явно названного объекта: «он», «она», «это», «там», «такой» и аналогичные формы;
• присоединительные конструкции, предполагающие предыдущее сообщение: «ещё и», «тоже», «снова», «к тому же»;
• неопределённые сравнения и признаки без опоры: «без лишнего», «лучше», «так же»;
• глаголы с пропущенным обязательным объектом или местом, если из текущей части невозможно понять, о чём речь.

Не штрафуйте местоимение, если его объект дословно и однозначно назван в той же части. Не оценивайте общую связь заголовка и описания, грамматику, лаконичность, метафору или пользу.

АЛГОРИТМ
1. Отдельно прочитайте title и description как первое сообщение, которое видит пользователь.
2. Найдите каждую ссылку на отсутствующий контекст и оцените, насколько она мешает понять предложение.
3. Верните непрерывный score 0…1: 0,90–1 — обе части самостоятельны; 0,65–0,89 — есть слабая, но восстанавливаемая неопределённость; 0,30–0,64 — хотя бы одна существенная неразрешённая ссылка; 0…0,29 — основное сообщение невозможно понять без прошлого контекста. Не округляйте к четвертям.
4. При score<1 evidence цитирует только проблемный фрагмент; при score=1 evidence=[]. Reason — только по-русски.

КАЛИБРОВКА, НЕ ГОТОВЫЕ ОТВЕТЫ
GOOD: "Корзина для пикника" / "Добавили сыр и виноград — выберите набор" — объекты названы, score=1.
BAD: "Продолжим" / "Заберите её там же, как в прошлый раз" — несколько неразрешённых ссылок, score около 0,10.
BOUNDARY: "Десерт к вечеру" / "Собрали всё для него" — объект местоимения можно предположить, но он не назван однозначно, score около 0,58.

Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score последним. Без status, verdict, weight, penalty и внутренних рассуждений.
$independence_prompt_v678$,
    '[
      {"kind":"GOOD","title":"Корзина для пикника","description":"Добавили сыр и виноград — выберите набор","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":1,"expectedReason":"Обе части понятны без предыдущего сообщения."},
      {"kind":"BAD","title":"Продолжим","description":"Заберите её там же, как в прошлый раз","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"description","exactExcerpt":"её там же, как в прошлый раз"}],"expectedScore":0.1,"expectedReason":"Объект, место и прошлое действие не названы."},
      {"kind":"BOUNDARY","title":"Десерт к вечеру","description":"Собрали всё для него","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"description","exactExcerpt":"для него"}],"expectedScore":0.58,"expectedReason":"Объект местоимения восстанавливается лишь предположительно."}
    ]'::jsonb,
    '[
      "Прочитайте title и description отдельно как первое сообщение пользователя.",
      "Найдите местоименные, дейктические и присоединительные ссылки на отсутствующий контекст.",
      "Не снижайте score, если объект однозначно назван в той же части.",
      "Верните произвольный score по тяжести неопределённости, русский reason и точный evidence."
    ]'::jsonb,
    '["Общая связь title/description, грамматика, лаконичность, метафоры и польза принадлежат другим owners."]'::jsonb
),
(
    'TOV_METAPHOR_NATURALNESS',
    'Оценивает понятность и естественность образа без запрета творческих '
        || 'формулировок и общепринятых метафор.',
    $metaphor_prompt_v678$
Вы — независимый эксперт по естественности метафор в push-сообщении. Выполните только TOV_METAPHOR_NATURALNESS по текущим title и description.

Сначала найдите наблюдаемый образ: метафору, олицетворение, каламбур или намеренно переносное сочетание. Если образа нет, score=1 и evidence=[].

ОЦЕНИВАЙТЕ ТОЛЬКО
• понятен ли образ без скрытого контекста;
• совместимы ли его слова и роли;
• не создаёт ли он случайную, тревожную или нежелательную двусмысленность;
• помогает ли он понять предложение, а не заменяет его бессодержательным украшением.

Не оценивайте грамматику, правдивость фактов, связь двух частей, конкретность, пользу, юмор или тон. Не штрафуйте образ только за необычность. Общепринятая и прозрачная метафора соответствует правилу.

Верните непрерывный score 0…1: 0,90–1 — образ прозрачен и естественен либо отсутствует; 0,65–0,89 — образ понятен, но слегка натянут; 0,30–0,64 — образ заметно неестественен или двусмыслен; 0…0,29 — образ бессвязен, тревожен либо разрушает понимание. Интерполируйте, не округляйте к четвертям.

КАЛИБРОВКА, НЕ ГОТОВЫЕ ОТВЕТЫ
GOOD: "Тёплый вечер начинается здесь" / "Привезём чай и выпечку" — прозрачный образ, score около 0,95.
BAD: "Холодильник запел сиреневым вторником" / "Доставка макарон" — бессвязный образ, score около 0,08.
BOUNDARY: "Обед просится на тарелку" / "Привезём готовые блюда" — понятное, но слегка натянутое олицетворение, score около 0,72.

При score<1 evidence содержит точную цитату образа; при score=1 evidence=[]. Reason — только по-русски. Верните JSON {"reason":строка,"evidence":массив,"score":число}; score последним. Без иных полей.
$metaphor_prompt_v678$,
    '[
      {"kind":"GOOD","title":"Тёплый вечер начинается здесь","description":"Привезём чай и выпечку","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":0.95,"expectedReason":"Образ прозрачен и естественно связан с уютным сценарием."},
      {"kind":"BAD","title":"Холодильник запел сиреневым вторником","description":"Доставка макарон","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"title","exactExcerpt":"Холодильник запел сиреневым вторником"}],"expectedScore":0.08,"expectedReason":"Образ бессвязен и не помогает понять предложение."},
      {"kind":"BOUNDARY","title":"Обед просится на тарелку","description":"Привезём готовые блюда","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"title","exactExcerpt":"Обед просится на тарелку"}],"expectedScore":0.72,"expectedReason":"Олицетворение понятно, но слегка натянуто."}
    ]'::jsonb,
    '[
      "Найдите переносный образ; при его отсутствии верните score=1.",
      "Оцените понятность, совместимость слов, двусмысленность и полезность образа.",
      "Не штрафуйте общепринятую или прозрачную метафору только за необычность.",
      "Верните произвольный score, русский reason и точный evidence образа."
    ]'::jsonb,
    '["Грамматика, факты, связность частей, конкретность, польза, юмор и тон принадлежат другим owners."]'::jsonb
);

CREATE TEMP TABLE samokat_clarity_bases_v678 ON COMMIT DROP AS
SELECT
    seed.*,
    definition.label,
    version.id AS base_version_id,
    version.content_version,
    version.content_json,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM samokat_clarity_seeds_v678 seed
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = seed.evaluator_code
 AND definition.lifecycle_state = 'ACTIVE'
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id;

DO $guard_v678$
BEGIN
    IF (SELECT count(*) FROM samokat_clarity_bases_v678) <> 3 THEN
        RAISE EXCEPTION 'Expected three active clarity evaluator bases'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v678$;

CREATE TEMP TABLE samokat_clarity_successors_v678 ON COMMIT DROP AS
SELECT
    payload.*,
    gen_random_uuid() AS successor_version_id,
    jsonb_set(
        jsonb_set(
            jsonb_set(
                jsonb_set(
                    jsonb_set(
                        jsonb_set(
                            payload.content_json,
                            '{objective}',
                            to_jsonb(payload.description),
                            true
                        ),
                        '{examples}', payload.examples, true
                    ),
                    '{numericRubric}',
                    jsonb_build_object(
                        'rubricVersion', 'push-evaluator-numeric-rubric-v1',
                        'judgeRole',
                            'Вы — независимый эксперт по метрике «'
                            || payload.label || '».',
                        'metricDefinition', payload.description,
                        'allowedInputs', jsonb_build_array(
                            'title', 'description'
                        ),
                        'procedure', payload.procedure,
                        'highScoreCriteria', jsonb_build_array(
                            'Высокий score требует наблюдаемого соответствия '
                            || 'только объявленному критерию.'
                        ),
                        'lowScoreCriteria', jsonb_build_array(
                            'Score снижается по тяжести и охвату наблюдаемых '
                            || 'отклонений.'
                        ),
                        'reasonPolicy',
                            'Только русский язык; кратко назовите наблюдаемые '
                            || 'признаки без советов и служебных полей.',
                        'evidencePolicy',
                            'score=1 требует evidence=[]; score<1 требует '
                            || 'точные цитаты только из title/description.'
                    ),
                    true
                ),
                '{rendererConfiguration,promptTemplate}',
                to_jsonb(payload.compiled_prompt),
                true
            ),
            '{sourceTrace,scopeStatement}',
            to_jsonb(payload.description),
            true
        ),
        '{sourceTrace,overlapExclusions}',
        payload.overlap_exclusions,
        true
    ) AS successor_content_json
FROM samokat_clarity_bases_v678 payload;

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
    encode(digest(convert_to(payload.successor_content_json::text, 'UTF8'),
                  'sha256'), 'hex'),
    encode(digest(convert_to('PQEV1', 'UTF8')
        || int4send(octet_length(convert_to(payload.compiled_prompt, 'UTF8')))
        || convert_to(payload.compiled_prompt, 'UTF8'), 'sha256'), 'hex'),
    payload.model_configuration_json,
    payload.runtime_configuration_json,
    payload.lint_issues_json,
    encode(digest(convert_to('v678:' || payload.successor_version_id::text,
                             'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v678-request:'
        || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'samokat-clarity-hardening-v678',
    statement_timestamp()
FROM samokat_clarity_successors_v678 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'samokat-clarity-hardening-v678',
    updated_at = statement_timestamp()
FROM samokat_clarity_successors_v678 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v678$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM samokat_clarity_successors_v678 payload
      JOIN push_evaluator_template_versions version
        ON version.id = payload.successor_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = payload.evaluator_code
       AND definition.current_version_id = version.id
       AND definition.production_version_id = version.id
     WHERE version.base_version_id <> payload.base_version_id
        OR version.content_json #>> '{rendererConfiguration,promptTemplate}'
               <> version.compiled_prompt
        OR version.content_json #>> '{numericRubric,metricDefinition}'
               <> payload.description
        OR version.content_json #>> '{sourceTrace,scopeStatement}'
               <> payload.description
        OR version.content_json #> '{sourceTrace,overlapExclusions}'
               <> payload.overlap_exclusions
        OR jsonb_array_length(version.content_json->'examples') <> 3
        OR version.compiled_prompt NOT ILIKE '%не округляйте к четвертям%'
        OR version.compiled_prompt NOT LIKE '%score последним%'
        OR version.compiled_prompt LIKE '%Диванный вечер%'
        OR version.compiled_prompt LIKE '%Батарейка садится%'
        OR version.compiled_prompt LIKE '%верните ДОСЛОВНО%'
        OR char_length(version.compiled_prompt) > 5000
        OR octet_length(version.compiled_prompt) > 20000
        OR version.runtime_configuration_json #>>
               '{output,scoreScale,mode}' <> 'CONTINUOUS';

    IF invalid_count <> 0 THEN
        RAISE EXCEPTION 'Clarity evaluator successors failed checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v678$;
