-- Three-corpus calibration proved that one prompt covering orthography,
-- agreement, government, syntax and collocation causes cross-task errors in
-- gpt-oss:20b. Replace the monolith with five single-owner evaluators. The
-- historical definition and versions remain readable but cannot become active.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE russian_language_split_seeds_v693 (
    evaluator_code varchar(100) NOT NULL,
    label varchar(255) NOT NULL,
    description text NOT NULL,
    compiled_prompt text NOT NULL,
    examples jsonb NOT NULL,
    procedure jsonb NOT NULL,
    overlap_exclusions jsonb NOT NULL,
    source_clause_id varchar(255) NOT NULL
) ON COMMIT DROP;

INSERT INTO russian_language_split_seeds_v693 VALUES
(
    'TOV_RUSSIAN_ORTHOGRAPHY',
    'Орфография и написание слов',
    'Проверяет только буквенный состав и нормативное написание русских слов.',
    $orthography_prompt_v693$
Вы — корректор орфографии. Выполните только TOV_RUSSIAN_ORTHOGRAPHY для title и description.

Найдите только наблюдаемые опечатки, пропущенные/лишние/переставленные буквы и ненормативное написание русского слова. Не оценивайте согласование, падежное управление, синтаксис, сочетаемость, пунктуацию, пробелы, дефисы/тире, длину, стиль, факты и редакционные предпочтения. Слово, которого нет в редакционном словаре, не является ошибкой само по себе.

Алгоритм: (1) скопируйте ошибочное слово посимвольно из входа; (2) дайте отличающееся нормативное написание; (3) если исходная цитата отсутствует или исправление совпадает с ней, дефекта нет. Прописная первая буква в начале title/description нормативна. «Томат», «томаты» и «Томаты» в начале поля — нормативные формы.

Шкала: 1 — ошибок нет; 0,80…0,94 — одна вероятная опечатка; 0,55…0,79 — одна явная ошибка; 0,20…0,54 — несколько ошибок; 0…0,19 — написание заметно мешает чтению. Интерполируйте внутри диапазона.

GOOD: «Свежие томаты» / «Добавьте овощи» — score=1.
BAD: «Свежие таматы» / «Добавьте овощи» — «таматы» → «томаты», score около 0,62.
GOOD: «Томаты к ужину» / «Добавьте зелень» — начальная прописная нормативна, score=1.

Reason — только по-русски. При score<1 укажите точную исходную цитату и отличающееся исправление; evidence содержит ту же цитату. При score=1 evidence=[]. Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score — последнее поле.
$orthography_prompt_v693$,
    '[
      {"kind":"GOOD","title":"Свежие томаты","description":"Добавьте овощи","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":1,"expectedReason":"Слова написаны нормативно."},
      {"kind":"BAD","title":"Свежие таматы","description":"Добавьте овощи","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"title","exactExcerpt":"таматы"}],"expectedScore":0.62,"expectedReason":"В слове допущена буквенная ошибка: нормативно «томаты»."},
      {"kind":"BOUNDARY","title":"Томаты к ужину","description":"Добавьте зелень","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":1,"expectedReason":"Прописная буква в начале поля нормативна."}
    ]'::jsonb,
    '["Найти только буквенные ошибки в словах.","Скопировать исходное слово и дать отличающееся нормативное написание.","Не оценивать иные языковые и редакционные признаки."]'::jsonb,
    '["Согласование — TOV_RUSSIAN_AGREEMENT; управление — TOV_RUSSIAN_GOVERNMENT; синтаксис — TOV_RUSSIAN_SYNTAX; сочетаемость — TOV_RUSSIAN_COLLOCATION; словарь — TOV_EDITORIAL_LEXICON."]'::jsonb,
    'SAMOKAT-20260825-RUSSIAN-ORTHOGRAPHY-OWNER'
),
(
    'TOV_RUSSIAN_AGREEMENT',
    'Согласование и морфология',
    'Проверяет согласование связанных слов по роду, числу, лицу и падежу.',
    $agreement_prompt_v693$
Вы — корректор морфологии. Выполните только TOV_RUSSIAN_AGREEMENT для title и description.

Проверяйте только согласование связанных слов: прилагательное–существительное, подлежащее–сказуемое, числительное–существительное, местоимение–опорное слово. Не проверяйте выбор предлога/управляемого падежа, орфографию, порядок слов, завершённость, сочетаемость, пунктуацию, стиль и факты.

Алгоритм: (1) скопируйте полную пару или короткую конструкцию из входа; (2) назовите несовпадающий грамматический признак; (3) дайте минимальную замену, отличающуюся от исходной; (4) перечитайте всю пару. Если цитаты нет во входе или замена совпадает, дефекта нет.

Шкала: 1 — согласование нормативно; 0,80…0,94 — пограничная шероховатость; 0,55…0,79 — одна явная ошибка; 0,20…0,54 — несколько ошибок; 0…0,19 — связи слов почти не читаются.

GOOD: «Два блюда готовы» / «Выберите подходящее» — score=1.
BAD: «Свежая овощи» / «Добавьте в корзину» — «Свежая овощи» → «Свежие овощи», score около 0,58.
BOUNDARY: «Кофе готов» / «Добавьте десерт» — слово «кофе» мужского рода, score=1.

Reason — только по-русски. При score<1 укажите точную конструкцию, грамматический признак и отличающуюся замену; evidence содержит исходную цитату. При score=1 evidence=[]. Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score — последнее поле.
$agreement_prompt_v693$,
    '[
      {"kind":"GOOD","title":"Два блюда готовы","description":"Выберите подходящее","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":1,"expectedReason":"Связанные слова согласованы нормативно."},
      {"kind":"BAD","title":"Свежая овощи","description":"Добавьте в корзину","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"title","exactExcerpt":"Свежая овощи"}],"expectedScore":0.58,"expectedReason":"Нарушено согласование числа: нормативно «Свежие овощи»."},
      {"kind":"BOUNDARY","title":"Кофе готов","description":"Добавьте десерт","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":1,"expectedReason":"Сказуемое согласовано с существительным мужского рода."}
    ]'::jsonb,
    '["Найти только грамматическую связь двух слов.","Назвать род, число, лицо или падеж, по которому нарушено согласование.","Дать точную отличающуюся замену."]'::jsonb,
    '["Выбор предлога и управляемого падежа — TOV_RUSSIAN_GOVERNMENT; орфография — TOV_RUSSIAN_ORTHOGRAPHY; синтаксис — TOV_RUSSIAN_SYNTAX; сочетаемость — TOV_RUSSIAN_COLLOCATION."]'::jsonb,
    'SAMOKAT-20260825-RUSSIAN-AGREEMENT-OWNER'
),
(
    'TOV_RUSSIAN_GOVERNMENT',
    'Падежное управление и предлоги',
    'Проверяет выбор предлога и падежа, требуемого управляющим словом.',
    $government_prompt_v693$
Вы — корректор падежного управления. Выполните только TOV_RUSSIAN_GOVERNMENT для title и description.

Проверяйте только выбор предлога и падежной формы после предлога, глагола или существительного. Не проверяйте орфографию, согласование рода/числа, порядок слов, завершённость, сочетаемость, пунктуацию, стиль и факты.

Алгоритм: (1) скопируйте конструкцию вместе с управляющим словом/предлогом; (2) назовите требуемое управление; (3) дайте отличающуюся нормативную замену; (4) проверьте окончания в исходной цитате. После «для» форма мужского рода «-ого/-его» с существительным «-а/-я» обычно уже является родительным падежом: «для свежего салата» правильно. Формула «от N минут» относится к фактам/редполитике и здесь не снижает score.

Шкала: 1 — управление нормативно; 0,80…0,94 — пограничная шероховатость; 0,55…0,79 — одна явная ошибка; 0,20…0,54 — несколько ошибок; 0…0,19 — управление мешает пониманию.

GOOD: «Продукты для свежего салата» / «Добавьте овощи» — score=1.
BAD: «Выбор для пикник» / «Добавьте продукты» — «для пикник» → «для пикника», score около 0,60.
GOOD: «Доставка от 20 минут» / «Выберите блюда» — это не языковая ошибка данной проверки, score=1.

Reason — только по-русски. При score<1 укажите полную точную конструкцию и отличающуюся замену; evidence содержит исходную конструкцию. При score=1 evidence=[]. Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score — последнее поле.
$government_prompt_v693$,
    '[
      {"kind":"GOOD","title":"Продукты для свежего салата","description":"Добавьте овощи","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":1,"expectedReason":"Родительный падеж после «для» нормативен."},
      {"kind":"BAD","title":"Выбор для пикник","description":"Добавьте продукты","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"title","exactExcerpt":"для пикник"}],"expectedScore":0.60,"expectedReason":"После «для» требуется родительный падеж: «для пикника»."},
      {"kind":"BOUNDARY","title":"Доставка от 20 минут","description":"Выберите блюда","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":1,"expectedReason":"Редакционная допустимость срока не относится к языковому управлению."}
    ]'::jsonb,
    '["Скопировать конструкцию с управляющим словом или предлогом.","Проверить требуемый падеж по фактическим окончаниям.","Дать отличающуюся нормативную замену только при доказанном дефекте."]'::jsonb,
    '["Согласование — TOV_RUSSIAN_AGREEMENT; орфография — TOV_RUSSIAN_ORTHOGRAPHY; синтаксис — TOV_RUSSIAN_SYNTAX; сроки и факты — fact owners."]'::jsonb,
    'SAMOKAT-20260825-RUSSIAN-GOVERNMENT-OWNER'
),
(
    'TOV_RUSSIAN_SYNTAX',
    'Синтаксис и завершённость',
    'Проверяет синтаксическую завершённость и понятный порядок частей фразы.',
    $syntax_prompt_v693$
Вы — корректор синтаксиса. Выполните только TOV_RUSSIAN_SYNTAX для title и description.

Проверяйте только разрушенную структуру фразы: отсутствующую обязательную часть, оборванную зависимость, несовместимое соединение частей или порядок слов, из-за которого нельзя однозначно прочитать связь. Назывный заголовок и обычный рекламный эллипсис допустимы. Не оценивайте орфографию, согласование отдельных слов, падежное управление, сочетаемость, пунктуацию, длину, конкретность и стилистическую красоту.

Алгоритм: (1) скопируйте минимальную полную проблемную конструкцию; (2) назовите отсутствующую/неверно связанную часть; (3) дайте минимальную отличающуюся перестройку без добавления фактов. Если исходный смысл понятен и правка только делает фразу красивее, score=1.

Шкала: 1 — структура ясна; 0,80…0,94 — небольшая шероховатость; 0,55…0,79 — одна явная синтаксическая ошибка; 0,20…0,54 — несколько ошибок; 0…0,19 — фраза почти не читается.

GOOD: «Ужин без готовки» / «Выберите готовые блюда» — допустимый назывный заголовок, score=1.
BAD: «Чтобы вкусный ужин» / «Добавьте блюда» — зависимая часть оборвана, score около 0,52.
GOOD: «Готовые блюда привезём быстро» / «Выберите подходящие» — порядок слов понятен, score=1.

Reason — только по-русски. При score<1 укажите точную конструкцию и отличающуюся перестройку; evidence содержит исходную цитату. При score=1 evidence=[]. Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score — последнее поле.
$syntax_prompt_v693$,
    '[
      {"kind":"GOOD","title":"Ужин без готовки","description":"Выберите готовые блюда","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":1,"expectedReason":"Назывный заголовок и описание образуют понятные конструкции."},
      {"kind":"BAD","title":"Чтобы вкусный ужин","description":"Добавьте блюда","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"title","exactExcerpt":"Чтобы вкусный ужин"}],"expectedScore":0.52,"expectedReason":"Зависимая конструкция с «чтобы» не завершена."},
      {"kind":"BOUNDARY","title":"Готовые блюда привезём быстро","description":"Выберите подходящие","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":1,"expectedReason":"Порядок слов сохраняет однозначную связь."}
    ]'::jsonb,
    '["Найти только разрушенную синтаксическую связь или обязательную отсутствующую часть.","Сохранить рекламный эллипсис и назывные заголовки.","Дать минимальную перестройку без новых фактов."]'::jsonb,
    '["Орфография — TOV_RUSSIAN_ORTHOGRAPHY; согласование — TOV_RUSSIAN_AGREEMENT; управление — TOV_RUSSIAN_GOVERNMENT; сочетаемость — TOV_RUSSIAN_COLLOCATION; стиль — отдельные TOV owners."]'::jsonb,
    'SAMOKAT-20260825-RUSSIAN-SYNTAX-OWNER'
),
(
    'TOV_RUSSIAN_COLLOCATION',
    'Лексическая сочетаемость',
    'Проверяет нормативную совместимость слов и устойчивость выражения.',
    $collocation_prompt_v693$
Вы — корректор лексической сочетаемости. Выполните только TOV_RUSSIAN_COLLOCATION для title и description.

Проверяйте только явно ненормативное соединение слов, которое обычный носитель языка не использует в данном буквальном значении, либо разрушенную идиому. Не оценивайте необычную, но понятную метафору, креативность, конкретность, пользу, факты, редакционный словарь, орфографию, согласование, управление, синтаксис и тон. Если правка выражает лишь вкус редактора, score=1.

Алгоритм: (1) скопируйте точное сочетание; (2) объясните, какие значения не соединяются нормативно; (3) дайте минимальную отличающуюся замену с тем же смыслом. Не объявляйте ошибкой отдельное слово без всей пары.

Шкала: 1 — сочетания нормативны; 0,80…0,94 — пограничная шероховатость; 0,55…0,79 — одна явная неидиоматичная пара; 0,20…0,54 — несколько нарушений; 0…0,19 — сочетания делают текст почти непонятным.

GOOD: «Насыщенный вкус» / «Кофе к завтраку» — score=1.
BAD: «Шумный вкус» / «Кофе к завтраку» — «Шумный вкус» ненормативно в буквальном значении, score около 0,68.
BOUNDARY: «Солнечный завтрак» / «Фрукты и йогурт» — понятный образ, не языковая ошибка, score=1.

Reason — только по-русски. При score<1 укажите точное сочетание и отличающуюся замену; evidence содержит исходную цитату. При score=1 evidence=[]. Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score — последнее поле.
$collocation_prompt_v693$,
    '[
      {"kind":"GOOD","title":"Насыщенный вкус","description":"Кофе к завтраку","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":1,"expectedReason":"Слова образуют нормативные сочетания."},
      {"kind":"BAD","title":"Шумный вкус","description":"Кофе к завтраку","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"title","exactExcerpt":"Шумный вкус"}],"expectedScore":0.68,"expectedReason":"Прилагательное не сочетается со словом «вкус» в буквальном значении."},
      {"kind":"BOUNDARY","title":"Солнечный завтрак","description":"Фрукты и йогурт","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":1,"expectedReason":"Понятный образ не является языковым дефектом."}
    ]'::jsonb,
    '["Найти только явно ненормативное сочетание или разрушенную идиому.","Оценивать всю пару слов, а не отдельное слово.","Не смешивать языковую норму с метафорой и редакторским вкусом."]'::jsonb,
    '["Метафоры — TOV_METAPHOR_NATURALNESS; словарь — TOV_EDITORIAL_LEXICON; конкретность — TOV_MESSAGE_SPECIFICITY; прочие языковые уровни — отдельные TOV_RUSSIAN owners."]'::jsonb,
    'SAMOKAT-20260825-RUSSIAN-COLLOCATION-OWNER'
);

DO $guard_v693$
BEGIN
    IF (SELECT count(*) FROM russian_language_split_seeds_v693) <> 5 THEN
        RAISE EXCEPTION 'Expected five Russian language split seeds'
            USING ERRCODE = '23514';
    END IF;
    IF EXISTS (
        SELECT 1
          FROM russian_language_split_seeds_v693 seed
          JOIN push_evaluator_template_definitions definition
            ON definition.evaluator_code = seed.evaluator_code
    ) THEN
        RAISE EXCEPTION 'Russian language split evaluator already exists'
            USING ERRCODE = '23514';
    END IF;
    IF NOT EXISTS (
        SELECT 1
          FROM push_evaluator_template_definitions
         WHERE evaluator_code = 'TOV_RUSSIAN_LANGUAGE_CORRECTNESS'
           AND lifecycle_state = 'ACTIVE'
    ) THEN
        RAISE EXCEPTION 'Russian language monolith is not active before V693'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v693$;

CREATE TEMP TABLE russian_language_split_payloads_v693 ON COMMIT DROP AS
SELECT
    seed.*,
    gen_random_uuid() AS version_id,
    jsonb_build_object(
        'contentVersion', 'push-evaluator-template-content-v4',
        'objective', seed.description,
        'applicability', jsonb_build_array(
            'Непустой title или description; дополнительный context не нужен.'
        ),
        'violationCriteria', '[]'::jsonb,
        'compliantCriteria', '[]'::jsonb,
        'exclusions', seed.overlap_exclusions,
        'exceptions', jsonb_build_array(
            'Снижение разрешено только при точной исходной цитате и '
            || 'отличающейся нормативной замене.'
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
                'noContextRequired', 'Оценить по title и description.',
                'notApplicable', 'NOT_APPLICABLE определяет платформа.',
                'review', 'Не применяется.',
                'blocked', 'Не применяется.'
            )
        ),
        'numericRubric', jsonb_build_object(
            'rubricVersion', 'push-evaluator-numeric-rubric-v1',
            'judgeRole', 'Вы — независимый эксперт по метрике «'
                || seed.label || '».',
            'metricDefinition', seed.description,
            'allowedInputs', jsonb_build_array('title', 'description'),
            'procedure', seed.procedure,
            'highScoreCriteria', jsonb_build_array(
                'Высокий score означает отсутствие дефекта этого owner.'
            ),
            'lowScoreCriteria', jsonb_build_array(
                'Score снижается только по тяжести доказанного дефекта.'
            ),
            'reasonPolicy',
                'Только русский язык; точная исходная цитата и замена.',
            'evidencePolicy',
                'score=1 требует evidence=[]; score<1 требует точную цитату.'
        ),
        'sourceTrace', jsonb_build_object(
            'traceVersion', 'push-evaluator-source-trace-v1',
            'sourceClauseIds', jsonb_build_array(seed.source_clause_id),
            'sourceDigests', jsonb_build_array(
                'cd11895c44ed0e79382e313a8ff1d956b98c0440a172a3994572894d9766d7a2',
                '9ef853f136b040283cf14d3a08dc0184a7d7ce71726a56180d7cb4ce35988b8c',
                '97d8717c90022ef483e67b6a987a508b065ffda1f02c400a5db8f3c4878f2144'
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
                        'description', 'Дефект максимально выражен.'
                    ),
                    jsonb_build_object(
                        'value', 1,
                        'label', 'Полностью соответствует',
                        'description', 'Дефект этого owner отсутствует.'
                    )
                )
            )
        ),
        'failureAction', 'MARK_FAILED'
    ) AS runtime_configuration_json
FROM russian_language_split_seeds_v693 seed;

INSERT INTO push_evaluator_template_definitions (
    evaluator_code, family_code, label, description, lifecycle_state,
    definition_revision, current_version_id, production_version_id,
    idempotency_key_hash, request_fingerprint,
    created_by, created_at, updated_by, updated_at
)
SELECT
    payload.evaluator_code,
    'STYLE',
    payload.label,
    payload.description,
    'ACTIVE',
    1,
    NULL,
    NULL,
    encode(digest(convert_to('v693-definition:' || payload.evaluator_code,
                             'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v693-definition-request:'
        || payload.evaluator_code, 'UTF8'), 'sha256'), 'hex'),
    'russian-language-split-v693',
    statement_timestamp(),
    'russian-language-split-v693',
    statement_timestamp()
FROM russian_language_split_payloads_v693 payload;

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
    payload.content_json ->> 'contentVersion',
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
    encode(digest(convert_to('v693-version:' || payload.evaluator_code,
                             'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v693-version-request:'
        || payload.evaluator_code, 'UTF8'), 'sha256'), 'hex'),
    'russian-language-split-v693',
    statement_timestamp()
FROM russian_language_split_payloads_v693 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.version_id,
    production_version_id = payload.version_id,
    definition_revision = 2,
    updated_by = 'russian-language-split-v693',
    updated_at = statement_timestamp()
FROM russian_language_split_payloads_v693 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id IS NULL
  AND definition.production_version_id IS NULL;

ALTER TABLE push_evaluator_template_definitions
    DISABLE TRIGGER trg_push_evaluator_template_definitions_guarded;

UPDATE push_evaluator_template_definitions
SET lifecycle_state = 'ARCHIVED',
    definition_revision = definition_revision + 1,
    updated_by = 'russian-language-split-v693',
    updated_at = statement_timestamp()
WHERE evaluator_code = 'TOV_RUSSIAN_LANGUAGE_CORRECTNESS'
  AND lifecycle_state = 'ACTIVE';

ALTER TABLE push_evaluator_template_definitions
    ENABLE TRIGGER trg_push_evaluator_template_definitions_guarded;

ALTER TABLE push_evaluator_template_definitions
    ADD CONSTRAINT chk_push_evaluator_russian_language_monolith_not_active_v693
    CHECK (
        evaluator_code <> 'TOV_RUSSIAN_LANGUAGE_CORRECTNESS'
        OR lifecycle_state <> 'ACTIVE'
    );

DO $verify_v693$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM russian_language_split_payloads_v693 payload
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = payload.evaluator_code
       AND definition.lifecycle_state = 'ACTIVE'
       AND definition.current_version_id = payload.version_id
       AND definition.production_version_id = payload.version_id
      JOIN push_evaluator_template_versions version
        ON version.id = payload.version_id
     WHERE version.version_number <> 1
        OR version.base_version_id IS NOT NULL
        OR version.compiled_prompt <> payload.compiled_prompt
        OR char_length(version.compiled_prompt) > 3000
        OR version.content_json #>> '{rendererConfiguration,promptTemplate}'
               <> version.compiled_prompt
        OR version.content_json #>> '{sourceTrace,contributionOwner}'
               <> payload.evaluator_code
        OR version.runtime_configuration_json #>>
               '{output,scoreScale,mode}' <> 'CONTINUOUS'
        OR version.runtime_configuration_json ->> 'mechanism' <> 'LLM'
        OR version.compiled_prompt NOT LIKE '%score — последнее поле%';

    IF invalid_count <> 0
       OR (SELECT count(*)
             FROM push_evaluator_template_definitions definition
             JOIN russian_language_split_seeds_v693 seed
               ON seed.evaluator_code = definition.evaluator_code
            WHERE definition.lifecycle_state = 'ACTIVE') <> 5
       OR NOT EXISTS (
            SELECT 1
              FROM push_evaluator_template_definitions
             WHERE evaluator_code = 'TOV_RUSSIAN_LANGUAGE_CORRECTNESS'
               AND lifecycle_state = 'ARCHIVED'
       ) THEN
        RAISE EXCEPTION 'Russian language split failed V693 checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v693$;
