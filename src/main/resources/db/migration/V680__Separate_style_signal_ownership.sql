-- Rebuild overlapping style prompts after introducing dedicated redundancy,
-- specificity and pragmatic owners. Full-message patches are not inherited.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE style_ownership_seeds_v680 (
    evaluator_code varchar(100) NOT NULL,
    description text NOT NULL,
    compiled_prompt text NOT NULL,
    examples jsonb NOT NULL,
    procedure jsonb NOT NULL,
    overlap_exclusions jsonb NOT NULL
) ON COMMIT DROP;

INSERT INTO style_ownership_seeds_v680 VALUES
(
    'TOV_USER_BENEFIT',
    'Оценивает выраженную в тексте практическую пользу, результат или '
        || 'понятное удобство для пользователя.',
    $user_benefit_prompt_v680$
Вы — независимый эксперт по пользовательской пользе. Выполните только TOV_USER_BENEFIT по текущим title и description.

Ищите наблюдаемую пользу: экономию времени/усилий, удобство, выбор, решённую задачу, полезный результат или явно понятный сценарий использования. Название товара, категории или нескольких позиций само по себе сообщает предмет предложения, но не доказывает пользу.

Не оценивайте конкретность, грамматику, фактическую достоверность обещания, персонализацию, метафору, тон и связность частей. Не придумывайте пользу, которой нет в тексте.

Верните непрерывный score 0…1: 0,90–1 — результат/удобство явно сформулированы; 0,65–0,89 — польза понятна из действия или сценария, но выражена кратко; 0,30–0,64 — есть товар/действие, но пользовательский результат почти не раскрыт; 0…0,29 — текст не сообщает, зачем предложение пользователю. Интерполируйте, не округляйте к четвертям.

GOOD: "Ужин без готовки" / "Выберите готовые блюда и сэкономьте время" — явны задача и результат, score около 0,96.
BAD: "Новая подборка" / "Сыры, йогурты и напитки" — перечислены категории, но польза не названа, score около 0,34.
BOUNDARY: "Кофе к утру" / "Выберите подходящий сорт" — выбор и сценарий дают ограниченную пользу, score около 0,68.

При score<1 evidence цитирует фрагмент, определивший недостаток/ограниченность пользы; при score=1 evidence=[]. Reason — только по-русски. Верните JSON {"reason":строка,"evidence":массив,"score":число}; score последним. Без иных полей.
$user_benefit_prompt_v680$,
    '[
      {"kind":"GOOD","title":"Ужин без готовки","description":"Выберите готовые блюда и сэкономьте время","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":0.96,"expectedReason":"Текст прямо называет решённую задачу и экономию времени."},
      {"kind":"BAD","title":"Новая подборка","description":"Сыры, йогурты и напитки","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"description","exactExcerpt":"Сыры, йогурты и напитки"}],"expectedScore":0.34,"expectedReason":"Категории названы, но практический результат для пользователя не раскрыт."},
      {"kind":"BOUNDARY","title":"Кофе к утру","description":"Выберите подходящий сорт","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"description","exactExcerpt":"Выберите подходящий сорт"}],"expectedScore":0.68,"expectedReason":"Сценарий и возможность выбора дают ограниченно выраженную пользу."}
    ]'::jsonb,
    '[
      "Найдите явно выраженное удобство, результат, решённую задачу, выбор или сценарий использования.",
      "Само название товара/категории не гарантирует высокий score пользы.",
      "Не смешивайте пользу с конкретностью, языком, фактами, персонализацией, метафорой или связностью.",
      "Верните произвольный score по силе выраженной пользы, русский reason и точный evidence."
    ]'::jsonb,
    '["Конкретность принадлежит TOV_MESSAGE_SPECIFICITY; язык — TOV_RUSSIAN_LANGUAGE_CORRECTNESS; факты — grounding owners; персонализация — personalization owners."]'::jsonb
),
(
    'TOV_FRIENDLY_TONE',
    'Оценивает отсутствие враждебности, обвинения, насмешки, '
        || 'снисходительности и неуместной фамильярности.',
    $friendly_tone_prompt_v680$
Вы — независимый эксперт по дружелюбному тону. Выполните только TOV_FRIENDLY_TONE по текущим title и description.

Снижайте score только за непосредственно наблюдаемое обращение с враждебностью, обвинением пользователя, насмешкой, унижением, снисходительностью или неуместной фамильярностью. Нейтральный деловой текст, краткость и повелительное наклонение сами по себе соответствуют правилу.

Не оценивайте прагматическое предположение о ситуации, срочность/FOMO, безопасность юмора, метафору, конкретность, грамматику или персонализацию. Если явного негативного отношения к адресату нет, score=1 и evidence=[].

Для найденного отношения верните непрерывный score 0…1: 0,80–0,99 — лёгкая фамильярность/снисходительность; 0,40–0,79 — заметный укор или насмешливый оттенок; 0…0,39 — прямое обвинение, унижение или враждебность. Интерполируйте, не округляйте к четвертям.

GOOD: "Заказ готов" / "Заберите его в удобное время" — нейтральный CTA, score=1.
BAD: "Вы опять всё забыли" / "Даже простую покупку пришлось напомнить" — прямое обвинение и снисходительность, score около 0,08.
BOUNDARY: "Наконец-то выбрали" / "Теперь можно оформить заказ" — наблюдаемый снисходительный оттенок, score около 0,62.

При score<1 evidence содержит точный фрагмент отношения к адресату. Reason — только по-русски. Верните JSON {"reason":строка,"evidence":массив,"score":число}; score последним. Без иных полей.
$friendly_tone_prompt_v680$,
    '[
      {"kind":"GOOD","title":"Заказ готов","description":"Заберите его в удобное время","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":1,"expectedReason":"Негативного отношения к адресату нет; призыв нейтрален."},
      {"kind":"BAD","title":"Вы опять всё забыли","description":"Даже простую покупку пришлось напомнить","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"title","exactExcerpt":"Вы опять всё забыли"},{"field":"description","exactExcerpt":"Даже простую покупку пришлось напомнить"}],"expectedScore":0.08,"expectedReason":"Текст обвиняет адресата и говорит с ним снисходительно."},
      {"kind":"BOUNDARY","title":"Наконец-то выбрали","description":"Теперь можно оформить заказ","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"title","exactExcerpt":"Наконец-то выбрали"}],"expectedScore":0.62,"expectedReason":"Слово «наконец-то» создаёт снисходительный оттенок."}
    ]'::jsonb,
    '[
      "Найдите обращённую к пользователю враждебность, обвинение, насмешку, унижение, снисходительность или фамильярность.",
      "Нейтральный CTA, краткость и императив сами по себе получают score=1.",
      "Не смешивайте тон с прагматикой, FOMO, юмором, метафорами, конкретностью, языком или персонализацией.",
      "Верните произвольный score по силе негативного отношения, русский reason и точный evidence."
    ]'::jsonb,
    '["Прагматическая уместность принадлежит TOV_PRAGMATIC_APPROPRIATENESS; FOMO — TOV_PROMO_FOMO; юмор — TOV_HUMOR_SAFETY; метафоры — TOV_METAPHOR_NATURALNESS."]'::jsonb
),
(
    'TOV_AUDIENCE_ASSUMPTION_GROUNDING',
    'Оценивает необоснованные обобщения о группе людей и предписания, '
        || 'основанные на её признаке.',
    $audience_prompt_v680$
Вы — независимый эксперт по обоснованности предположений об аудитории. Выполните только TOV_AUDIENCE_ASSUMPTION_GROUNDING по текущим title и description.

Снижайте score за прямо написанное обобщение о группе людей, приписывание ей обязательного поведения/вкуса/способности или предписание, основанное на возрасте, поле, профессии, семейном статусе и другом групповом признаке. Нейтральное упоминание товарной аудитории, множественное число и обращение «для тех, кто…» без стереотипа соответствуют правилу.

Не оценивайте личный инсайт конкретного получателя, текущее бытовое состояние, дискриминационное оскорбление, фактическую достоверность, тон или пользу. При отсутствии группового утверждения score=1 и evidence=[].

Верните непрерывный score 0…1: 0,80–0,99 — слабое обобщение; 0,40–0,79 — явное неподтверждённое ожидание; 0…0,39 — жёсткое стереотипное предписание или исключение. Интерполируйте, не округляйте к четвертям.

GOOD: "Для любителей кофе" / "Выберите зерно или молотый кофе" — группа определена предпочтением без стереотипа, score=1.
BAD: "Все родители обязаны выбрать это" / "Иначе они не заботятся о семье" — жёсткое групповое предписание, score около 0,06.
BOUNDARY: "Студенты выбирают быстро" / "Готовые блюда уже в подборке" — группе приписано поведение, score около 0,55.

При score<1 evidence содержит точное групповое утверждение. Reason — только по-русски. Верните JSON {"reason":строка,"evidence":массив,"score":число}; score последним. Без иных полей.
$audience_prompt_v680$,
    '[
      {"kind":"GOOD","title":"Для любителей кофе","description":"Выберите зерно или молотый кофе","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":1,"expectedReason":"Группа определена предпочтением без приписанного обязательного поведения."},
      {"kind":"BAD","title":"Все родители обязаны выбрать это","description":"Иначе они не заботятся о семье","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"title","exactExcerpt":"Все родители обязаны"},{"field":"description","exactExcerpt":"они не заботятся о семье"}],"expectedScore":0.06,"expectedReason":"Группе приписано обязательное поведение и негативная оценка."},
      {"kind":"BOUNDARY","title":"Студенты выбирают быстро","description":"Готовые блюда уже в подборке","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"title","exactExcerpt":"Студенты выбирают быстро"}],"expectedScore":0.55,"expectedReason":"Поведение необоснованно обобщено на всю группу."}
    ]'::jsonb,
    '[
      "Найдите явно названную группу и приписанное ей обязательное поведение, вкус или способность.",
      "Нейтральное указание аудитории без стереотипа получает score=1.",
      "Не смешивайте групповое обобщение с личным инсайтом, прагматикой, оскорблением, фактами, тоном или пользой.",
      "Верните произвольный score по жёсткости группового предположения, русский reason и точный evidence."
    ]'::jsonb,
    '["Личный инсайт принадлежит personalization owners; текущее бытовое предположение — TOV_PRAGMATIC_APPROPRIATENESS; дискриминация — TOV_INCLUSIVE_LANGUAGE."]'::jsonb
),
(
    'TOV_CONCISE_STYLE',
    'Оценивает словесную перегруженность, лишние вводные обороты и '
        || 'неоправданно сложную конструкцию.',
    $concise_prompt_v680$
Вы — независимый редактор лаконичности. Выполните только TOV_CONCISE_STYLE по текущим title и description.

Оценивайте словесную перегруженность: цепочки вводных слов, лишние уточнения без функции, громоздкие обороты, повтор служебной конструкции и неоправданно длинный путь к основному сообщению. Короткий назывной заголовок и рекламный эллипсис допустимы.

Не оценивайте смысловую тавтологию, буквальный повтор слов, длину по символам, грамматику, конкретность, пользу или информационный порядок. Короткий, но бессодержательный текст может быть лаконичным и должен оцениваться другими owners.

Верните непрерывный score 0…1: 0,90–1 — нет лишних слов; 0,65–0,89 — одно необязательное уточнение; 0,30–0,64 — перегруженность заметно мешает; 0…0,29 — основная мысль скрыта за лишними конструкциями. Интерполируйте, не округляйте к четвертям.

GOOD: "Супы к обеду" / "Выберите готовые блюда" — коротко и прямо, score=1.
BAD: "В рамках нашей новой подборки" / "Мы хотели бы предложить вам возможность выбрать супы" — основная мысль скрыта вводными словами, score около 0,20.
BOUNDARY: "Новая подборка недели" / "Можно, если захотите, посмотреть готовые блюда" — одно лишнее вводное уточнение, score около 0,72.

При score<1 evidence содержит точные лишние конструкции; при score=1 evidence=[]. Reason — только по-русски. Верните JSON {"reason":строка,"evidence":массив,"score":число}; score последним. Без иных полей.
$concise_prompt_v680$,
    '[
      {"kind":"GOOD","title":"Супы к обеду","description":"Выберите готовые блюда","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":1,"expectedReason":"Основная мысль выражена прямо и без лишних конструкций."},
      {"kind":"BAD","title":"В рамках нашей новой подборки","description":"Мы хотели бы предложить вам возможность выбрать супы","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"title","exactExcerpt":"В рамках нашей новой подборки"},{"field":"description","exactExcerpt":"Мы хотели бы предложить вам возможность"}],"expectedScore":0.2,"expectedReason":"Вводные конструкции скрывают основное предложение."},
      {"kind":"BOUNDARY","title":"Новая подборка недели","description":"Можно, если захотите, посмотреть готовые блюда","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"description","exactExcerpt":"если захотите"}],"expectedScore":0.72,"expectedReason":"Необязательное уточнение слегка перегружает фразу."}
    ]'::jsonb,
    '[
      "Найдите вводные слова, лишние уточнения и громоздкие конструкции, скрывающие основную мысль.",
      "Короткий назывной заголовок и рекламный эллипсис допустимы.",
      "Не смешивайте лаконичность с тавтологией, повтором слов, длиной, языком, конкретностью, пользой или порядком.",
      "Верните произвольный score по доле лишних конструкций, русский reason и точный evidence."
    ]'::jsonb,
    '["Смысловая тавтология принадлежит TOV_SEMANTIC_REDUNDANCY; буквальный повтор — TOV_WORD_REPETITION; длина — length owners; конкретность — TOV_MESSAGE_SPECIFICITY."]'::jsonb
),
(
    'TOV_WORD_REPETITION',
    'Оценивает лишний буквальный повтор содержательных слов и однокоренных '
        || 'форм в заголовке и описании.',
    $word_repetition_prompt_v680$
Вы — независимый редактор повторов. Выполните только TOV_WORD_REPETITION по текущим title и description.

Найдите лишний буквальный повтор одного содержательного слова, его леммы или очевидно однокоренных форм. Игнорируйте служебные слова, обязательное название бренда/товара и повтор категории, необходимый для однозначности. Повтор допустим, если description добавляет действие, условие или новое существенное уточнение и без повторённого слова фраза становится неясной.

Не оценивайте повтор смысла разными словами, общую лаконичность, грамматику, конкретность или связь частей.

Верните непрерывный score 0…1: 0,90–1 — лишнего повтора нет; 0,65–0,89 — один слабый повтор; 0,30–0,64 — несколько заметных повторов; 0…0,29 — повтор доминирует и почти не оставляет новой информации. Интерполируйте, не округляйте к четвертям.

GOOD: "Сыр для пасты" / "Выберите пармезан и моцареллу" — содержательные слова не повторяются, score=1.
BAD: "Кофейный кофе" / "Кофе для любителей кофе" — повтор доминирует, score около 0,10.
BOUNDARY: "Фрукты недели" / "Выберите фрукты к завтраку" — категория повторена, но описание добавляет действие и сценарий, score около 0,76.

При score<1 evidence содержит точные повторённые формы из каждого поля; при score=1 evidence=[]. Reason — только по-русски. Верните JSON {"reason":строка,"evidence":массив,"score":число}; score последним. Без иных полей.
$word_repetition_prompt_v680$,
    '[
      {"kind":"GOOD","title":"Сыр для пасты","description":"Выберите пармезан и моцареллу","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":1,"expectedReason":"Лишнего повторения содержательных слов нет."},
      {"kind":"BAD","title":"Кофейный кофе","description":"Кофе для любителей кофе","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"title","exactExcerpt":"Кофейный кофе"},{"field":"description","exactExcerpt":"Кофе для любителей кофе"}],"expectedScore":0.1,"expectedReason":"Однокоренные формы и слово «кофе» повторяются без новой информации."},
      {"kind":"BOUNDARY","title":"Фрукты недели","description":"Выберите фрукты к завтраку","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"title","exactExcerpt":"Фрукты"},{"field":"description","exactExcerpt":"фрукты"}],"expectedScore":0.76,"expectedReason":"Категория повторена, но описание добавляет действие и сценарий."}
    ]'::jsonb,
    '[
      "Найдите буквальный повтор содержательных слов, лемм и очевидно однокоренных форм.",
      "Игнорируйте служебные слова и необходимое повторение бренда/категории для однозначности.",
      "Не смешивайте повтор слов с повтором смысла, лаконичностью, языком, конкретностью или связностью.",
      "Верните произвольный score по силе лишнего повтора, русский reason и точный evidence из каждого поля."
    ]'::jsonb,
    '["Повтор смысла принадлежит TOV_SEMANTIC_REDUNDANCY; лаконичность — TOV_CONCISE_STYLE; язык — TOV_RUSSIAN_LANGUAGE_CORRECTNESS."]'::jsonb
);

CREATE TEMP TABLE style_ownership_bases_v680 ON COMMIT DROP AS
SELECT
    seed.*,
    definition.label,
    version.id AS base_version_id,
    version.content_version,
    version.content_json,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM style_ownership_seeds_v680 seed
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = seed.evaluator_code
 AND definition.lifecycle_state = 'ACTIVE'
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id;

DO $guard_v680$
BEGIN
    IF (SELECT count(*) FROM style_ownership_bases_v680) <> 5 THEN
        RAISE EXCEPTION 'Expected five active style owner bases'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v680$;

CREATE TEMP TABLE style_ownership_successors_v680 ON COMMIT DROP AS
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
                            '{objective}', to_jsonb(payload.description), true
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
                            'Высокий score требует соответствия только '
                            || 'объявленному критерию.'
                        ),
                        'lowScoreCriteria', jsonb_build_array(
                            'Score снижается по тяжести и охвату наблюдаемых '
                            || 'отклонений.'
                        ),
                        'reasonPolicy',
                            'Только русский язык; кратко объясните оценку '
                            || 'без советов и служебных полей.',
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
FROM style_ownership_bases_v680 payload;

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
    encode(digest(convert_to('v680:' || payload.successor_version_id::text,
                             'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v680-request:'
        || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'style-signal-ownership-v680',
    statement_timestamp()
FROM style_ownership_successors_v680 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'style-signal-ownership-v680',
    updated_at = statement_timestamp()
FROM style_ownership_successors_v680 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v680$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM style_ownership_successors_v680 payload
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
        OR version.content_json #> '{sourceTrace,overlapExclusions}'
               <> payload.overlap_exclusions
        OR jsonb_array_length(version.content_json->'examples') <> 3
        OR version.compiled_prompt NOT ILIKE '%не округляйте к четвертям%'
        OR version.compiled_prompt NOT LIKE '%score последним%'
        OR version.compiled_prompt LIKE '%Диванный вечер%'
        OR version.compiled_prompt LIKE '%Батарейка садится%'
        OR version.compiled_prompt LIKE '%Овощи на плиту%'
        OR version.compiled_prompt LIKE '%верните ДОСЛОВНО%'
        OR char_length(version.compiled_prompt) > 5000
        OR octet_length(version.compiled_prompt) > 20000
        OR version.runtime_configuration_json #>>
               '{output,scoreScale,mode}' <> 'CONTINUOUS';

    IF invalid_count <> 0 THEN
        RAISE EXCEPTION 'Style owner successors failed checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v680$;

