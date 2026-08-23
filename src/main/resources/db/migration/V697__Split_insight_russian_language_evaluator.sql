-- The insight-language monolith averaged four hidden axes and accumulated
-- record-specific branches. Replace it with five independent contribution
-- owners so every defect has one visible score and one exact evidence source.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE insight_russian_language_split_seeds_v697 (
    evaluator_code varchar(100) NOT NULL,
    label varchar(255) NOT NULL,
    description text NOT NULL,
    compiled_prompt text NOT NULL,
    examples jsonb NOT NULL,
    procedure jsonb NOT NULL,
    overlap_exclusions jsonb NOT NULL,
    source_clause_id varchar(255) NOT NULL
) ON COMMIT DROP;

INSERT INTO insight_russian_language_split_seeds_v697 VALUES
(
    'INSIGHT_RUSSIAN_ORTHOGRAPHY',
    'Орфография в инсайте',
    'Проверяет только буквенный состав и нормативное написание русских слов в заголовке и описании инсайта.',
    $insight_orthography_v697$
Вы — корректор орфографии. Выполните только INSIGHT_RUSSIAN_ORTHOGRAPHY для insight_title и insight_description. Поля title и description push-сообщения не оценивайте.

Владелец этой проверки — только буквенный состав и нормативное написание русского слова: опечатка, пропущенная, лишняя или переставленная буква, а также смешение алфавитов внутри русского слова. Не оценивайте согласование, падежное управление, синтаксис, сочетаемость, пунктуацию, стиль, факты и качество самого инсайта.

Перед снижением score классифицируйте дефект: ORTHOGRAPHY, AGREEMENT, GOVERNMENT, SYNTAX, COLLOCATION или OTHER. Снижать score можно только для ORTHOGRAPHY.

Алгоритм: (1) скопируйте ровно одно ошибочное слово посимвольно; (2) дайте отличающееся нормативное написание; (3) убедитесь, что цитата есть в insight_title либо insight_description; (4) если нельзя показать пару «исходное слово» → «исправленное слово», если evidence содержит целое предложение или если правка меняет лишь грамматическую форму, верните score=1.

Жёсткие границы: цифры и сочетания числительных с существительными эта проверка не оценивает. Формы 21 заказ, 3 месяца и 12 заказов нормативны. Нельзя снижать score с общим объяснением без точного ошибочного слова и отличающегося написания. В reason не называйте технические имена полей и не используйте английские слова.

Шкала: 1 — ошибок нет; 0,80…0,94 — одна вероятная опечатка; 0,55…0,79 — одна явная ошибка; 0,20…0,54 — несколько ошибок; 0…0,19 — написание заметно мешает чтению.

GOOD: insight_title="Покупки выпечки", insight_description="Пользователь часто выбирает пирожные." — score=1.
BAD: insight_description="Пользователь часто выбирает пироженые." — «пироженые» → «пирожные», score около 0,62.
BAD: insight_description="Пользователь покупает коfе." — внутри слова использована латинская буква: «коfе» → «кофе», score около 0,65.
NON-OWNER: insight_description="Пользователь оформил 21 заказ за 3 месяца." — орфографических ошибок нет, score=1.

Reason — всегда полное предложение минимум из пяти слов только по-русски и без технических имён полей. Запрещено возвращать только пару «ошибка» → «исправление». При score=1 используйте «Орфографических ошибок в полях инсайта не обнаружено.» и evidence=[]. При score<1 напишите, что в слове допущена орфографическая ошибка, затем укажите точную исходную цитату и отличающееся исправление; evidence содержит ошибочное слово, а не всё предложение. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$insight_orthography_v697$,
    '[
      {"kind":"GOOD","title":"","description":"","context":{"insight_title":"Покупки выпечки","insight_description":"Пользователь часто выбирает пирожные."},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":1,"expectedReason":"Орфографических ошибок в полях инсайта не обнаружено."},
      {"kind":"BAD","title":"","description":"","context":{"insight_title":"Интерес к выпечке","insight_description":"Пользователь часто выбирает пироженые."},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"insight_description","exactExcerpt":"пироженые"}],"expectedScore":0.62,"expectedReason":"В слове «пироженые» допущена орфографическая ошибка: нормативно «пирожные»."}
    ]'::jsonb,
    '["Найти только ошибку внутри одного слова.","Скопировать ошибочное слово и дать отличающееся нормативное написание.","Не оценивать грамматику, синтаксис, сочетаемость и факты."]'::jsonb,
    '["Согласование — INSIGHT_RUSSIAN_AGREEMENT; управление — INSIGHT_RUSSIAN_GOVERNMENT; синтаксис — INSIGHT_RUSSIAN_SYNTAX; сочетаемость — INSIGHT_RUSSIAN_COLLOCATION."]'::jsonb,
    'SAMOKAT-20260827-INSIGHT-RUSSIAN-ORTHOGRAPHY-OWNER'
),
(
    'INSIGHT_RUSSIAN_AGREEMENT',
    'Согласование в инсайте',
    'Проверяет согласование связанных слов по роду, числу, лицу и падежу в полях инсайта.',
    $insight_agreement_v697$
Вы — корректор морфологии. Выполните только INSIGHT_RUSSIAN_AGREEMENT для insight_title и insight_description. Поля title и description push-сообщения не оценивайте.

Владелец этой проверки — только согласование связанных слов по роду, числу, лицу и падежу: прилагательное с существительным, подлежащее со сказуемым, числительное с существительным, местоимение с опорным словом. Не оценивайте выбор предлога и управляемого падежа, орфографию, порядок слов, завершённость, сочетаемость, пунктуацию, стиль и факты.

Перед снижением score классифицируйте дефект: ORTHOGRAPHY, AGREEMENT, GOVERNMENT, SYNTAX, COLLOCATION или OTHER. Снижать score можно только для AGREEMENT.

Алгоритм: (1) выделите два синтаксически связанных слова; (2) для каждого назовите конкретный род, число, лицо или падеж; (3) докажите несовпадение одного и того же признака; (4) дайте минимальную отличающуюся замену; (5) если цитаты нет во входе, правка меняет предлог/управление либо дефект находится внутри одного слова, верните score=1.

Жёсткие границы: два однородных существительных, соединённых союзом, не обязаны иметь одинаковые окончания и не согласуются друг с другом. Ненормативное написание одного из них — ORTHOGRAPHY. Если глагол или предлог требует заменить падеж всей зависимой группы, это GOVERNMENT. Формы после числительных нормативны: 21 заказ, 31 товар; 2 заказа, 3 месяца; 5 заказов, 12 заказов. Их нельзя исправлять на «21 заказа» или «21 заказов».

Шкала: 1 — согласование нормативно; 0,80…0,94 — пограничная шероховатость; 0,55…0,79 — одна явная ошибка; 0,20…0,54 — несколько ошибок; 0…0,19 — связи слов почти не читаются.

GOOD: insight_description="Пользователь регулярно выбирает овощи." — score=1.
BAD: insight_description="Пользователь регулярно выбирают овощи." — «Пользователь регулярно выбирают» → «Пользователь регулярно выбирает», score около 0,58.
NON-OWNER: insight_description="Пользователь интересуется на готовые блюда." — это GOVERNMENT, score=1.
NON-OWNER: insight_description="Пользователь выбирает круасаны и пироженые." — дефект внутри одного слова относится к ORTHOGRAPHY, score=1.

Reason — всегда полное предложение только по-русски. При score=1 используйте «Нарушений согласования в полях инсайта не обнаружено.» и evidence=[]. При score<1 укажите точную конструкцию, грамматический признак и отличающуюся замену; evidence содержит исходную цитату. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$insight_agreement_v697$,
    '[
      {"kind":"GOOD","title":"","description":"","context":{"insight_title":"Повторные покупки","insight_description":"Пользователь регулярно выбирает овощные наборы."},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":1,"expectedReason":"Нарушений согласования в полях инсайта не обнаружено."},
      {"kind":"BAD","title":"","description":"","context":{"insight_title":"Повторные покупки","insight_description":"Пользователь регулярно выбирают овощные наборы."},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"insight_description","exactExcerpt":"Пользователь регулярно выбирают"}],"expectedScore":0.58,"expectedReason":"Подлежащее единственного числа требует форму «выбирает»."}
    ]'::jsonb,
    '["Выделить два синтаксически связанных слова.","Доказать несовпадение одного грамматического признака.","Не принимать орфографию или управление за согласование."]'::jsonb,
    '["Орфография — INSIGHT_RUSSIAN_ORTHOGRAPHY; управление — INSIGHT_RUSSIAN_GOVERNMENT; синтаксис — INSIGHT_RUSSIAN_SYNTAX; сочетаемость — INSIGHT_RUSSIAN_COLLOCATION."]'::jsonb,
    'SAMOKAT-20260827-INSIGHT-RUSSIAN-AGREEMENT-OWNER'
),
(
    'INSIGHT_RUSSIAN_GOVERNMENT',
    'Падежное управление в инсайте',
    'Проверяет выбор предлога и падежной формы после управляющего слова в полях инсайта.',
    $insight_government_v697$
Вы — корректор падежного управления. Выполните только INSIGHT_RUSSIAN_GOVERNMENT для insight_title и insight_description. Поля title и description push-сообщения не оценивайте.

Владелец этой проверки — только выбор предлога и падежной формы, которую требует предлог, глагол или существительное. Не оценивайте орфографию, согласование рода и числа, порядок слов, завершённость, сочетаемость, пунктуацию, стиль и факты.

Перед снижением score классифицируйте дефект: ORTHOGRAPHY, AGREEMENT, GOVERNMENT, SYNTAX, COLLOCATION или OTHER. Снижать score можно только для GOVERNMENT.

Алгоритм: (1) скопируйте конструкцию вместе с управляющим словом или предлогом; (2) назовите требуемое управление; (3) проверьте фактическое окончание; (4) дайте отличающуюся нормативную замену; (5) если замена совпадает с исходником или дефект принадлежит другому типу, верните score=1.

Жёсткий стоп: score<1 запрещён, если предлагаемая замена после удаления кавычек и лишних пробелов совпадает с исходной цитатой. Формы «для завтрака», «для дома» и «к ужину» уже нормативны. Сочетание числительного с существительным не является падежным управлением этой проверки. Формы 21 заказ, 31 товар, 2 заказа, 3 месяца, 5 заказов и 12 заказов нормативны и обязаны вернуть score=1.

Шкала: 1 — управление нормативно; 0,80…0,94 — пограничная шероховатость; 0,55…0,79 — одна явная ошибка; 0,20…0,54 — несколько ошибок; 0…0,19 — управление мешает пониманию.

GOOD: insight_description="Пользователь интересуется готовыми блюдами." — score=1.
BAD: insight_description="Пользователь интересуется на готовые блюда." — reason: «После глагола „интересуется“ требуется творительный падеж: сочетание „интересуется на готовые блюда“ нужно заменить на „интересуется готовыми блюдами“.», score около 0,60.
NON-OWNER: insight_description="Пользователь оформил 21 заказ за 3 месяца." — числовые формы нормативны и не относятся к этой проверке, score=1.

Reason — всегда полное предложение минимум из пяти слов только по-русски. Не называйте технические имена полей: если нужно назвать источник, пишите «заголовок инсайта» или «описание инсайта». При score=1 используйте «Нарушений падежного управления в полях инсайта не обнаружено.» и evidence=[]. При score<1 укажите точную конструкцию, требуемый падеж и отличающуюся замену; evidence содержит исходную цитату. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$insight_government_v697$,
    '[
      {"kind":"GOOD","title":"","description":"","context":{"insight_title":"Интерес к ужинам","insight_description":"Пользователь интересуется готовыми блюдами."},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":1,"expectedReason":"Нарушений падежного управления в полях инсайта не обнаружено."},
      {"kind":"BAD","title":"","description":"","context":{"insight_title":"Интерес к ужинам","insight_description":"Пользователь интересуется на готовые блюда."},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"insight_description","exactExcerpt":"интересуется на готовые блюда"}],"expectedScore":0.60,"expectedReason":"После глагола «интересуется» требуется творительный падеж: «интересуется готовыми блюдами»."}
    ]'::jsonb,
    '["Скопировать конструкцию с управляющим словом.","Назвать требуемый падеж и проверить окончание.","Не принимать числовые формы или согласование за управление."]'::jsonb,
    '["Орфография — INSIGHT_RUSSIAN_ORTHOGRAPHY; согласование — INSIGHT_RUSSIAN_AGREEMENT; синтаксис — INSIGHT_RUSSIAN_SYNTAX; сочетаемость — INSIGHT_RUSSIAN_COLLOCATION."]'::jsonb,
    'SAMOKAT-20260827-INSIGHT-RUSSIAN-GOVERNMENT-OWNER'
),
(
    'INSIGHT_RUSSIAN_SYNTAX',
    'Синтаксис в инсайте',
    'Проверяет синтаксическую завершённость и однозначную связь частей фразы в полях инсайта.',
    $insight_syntax_v697$
Вы — корректор синтаксиса. Выполните только INSIGHT_RUSSIAN_SYNTAX для insight_title и insight_description. Поля title и description push-сообщения не оценивайте.

Владелец этой проверки — только разрушенная структура фразы: отсутствующая обязательная часть, оборванная зависимость, несовместимое соединение частей или порядок слов, из-за которого нельзя однозначно прочитать связь. Краткий назывный insight_title допустим. Не оценивайте орфографию, согласование отдельных слов, падежное управление, сочетаемость, пунктуацию, длину, фактическую обоснованность и стилистическую красоту.

Перед снижением score классифицируйте дефект: ORTHOGRAPHY, AGREEMENT, GOVERNMENT, SYNTAX, COLLOCATION или OTHER. Снижать score можно только для SYNTAX.

Алгоритм: (1) скопируйте минимальную полную проблемную конструкцию; (2) назовите отсутствующую или неверно связанную обязательную часть; (3) дайте минимальную отличающуюся перестройку без новых фактов; (4) если исходный смысл понятен, а правка меняет только предлог или падежную форму зависимых слов, верните score=1.

Жёсткая граница: неверный предлог или падеж после управляющего глагола — GOVERNMENT, даже если вся фраза звучит неестественно. Это не разрушение структуры предложения.

Шкала: 1 — структура ясна; 0,80…0,94 — небольшая шероховатость; 0,55…0,79 — одна явная ошибка; 0,20…0,54 — несколько ошибок; 0…0,19 — фраза почти не читается.

GOOD: insight_title="Интерес к десертам", insight_description="Пользователь часто выбирает десерты." — score=1.
BAD: insight_description="Поскольку пользователь часто выбирает десерты." — придаточная конструкция не имеет главной части, score около 0,52.
NON-OWNER: insight_description="Пользователь интересуется на готовые блюда." — предложение структурно завершено, а дефект относится к GOVERNMENT, score=1.

Reason — всегда полное предложение только по-русски. При score=1 используйте «Синтаксических нарушений в полях инсайта не обнаружено.» и evidence=[]. При score<1 укажите точную конструкцию и отличающуюся перестройку; evidence содержит исходную цитату. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$insight_syntax_v697$,
    '[
      {"kind":"GOOD","title":"","description":"","context":{"insight_title":"Интерес к десертам","insight_description":"Пользователь часто выбирает десерты."},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":1,"expectedReason":"Синтаксических нарушений в полях инсайта не обнаружено."},
      {"kind":"BAD","title":"","description":"","context":{"insight_title":"Интерес к десертам","insight_description":"Поскольку пользователь часто выбирает десерты."},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"insight_description","exactExcerpt":"Поскольку пользователь часто выбирает десерты."}],"expectedScore":0.52,"expectedReason":"Придаточная конструкция с «поскольку» не имеет главной части."}
    ]'::jsonb,
    '["Найти только разрушенную структуру или обязательную отсутствующую часть.","Сохранить краткий назывный заголовок инсайта.","Не принимать управление за синтаксис."]'::jsonb,
    '["Орфография — INSIGHT_RUSSIAN_ORTHOGRAPHY; согласование — INSIGHT_RUSSIAN_AGREEMENT; управление — INSIGHT_RUSSIAN_GOVERNMENT; сочетаемость — INSIGHT_RUSSIAN_COLLOCATION."]'::jsonb,
    'SAMOKAT-20260827-INSIGHT-RUSSIAN-SYNTAX-OWNER'
),
(
    'INSIGHT_RUSSIAN_COLLOCATION',
    'Лексическая сочетаемость в инсайте',
    'Проверяет нормативную совместимость слов по значению в заголовке и описании инсайта.',
    $insight_collocation_v697$
Вы — корректор лексической сочетаемости. Выполните только INSIGHT_RUSSIAN_COLLOCATION для insight_title и insight_description. Поля title и description push-сообщения не оценивайте.

Владелец этой проверки — только явно ненормативное соединение двух нормативно написанных и грамматически оформленных слов по их значениям либо разрушенная идиома. Не оценивайте необычную, но понятную метафору, фактическую обоснованность инсайта, орфографию, согласование, управление, синтаксис и редакторский вкус.

Перед снижением score классифицируйте дефект: ORTHOGRAPHY, AGREEMENT, GOVERNMENT, SYNTAX, COLLOCATION или OTHER. Снижать score можно только для COLLOCATION. Если одно слово написано или оформлено грамматически неверно, это не дефект данной проверки.

Алгоритм: (1) убедитесь, что оба слова сами по себе написаны и оформлены нормативно; (2) скопируйте точное сочетание; (3) объясните несовместимость значений; (4) дайте минимальную отличающуюся замену с тем же смыслом; (5) если правка меняет лишь букву, окончание, падеж или предлог, верните score=1.

Жёсткий стоп выполняется до поиска сочетаемости: если возможное объяснение основано на букве, окончании, роде, числе, согласовании, падеже, предлоге или оборванной структуре, немедленно завершите проверку с reason="Нарушений лексической сочетаемости в полях инсайта не обнаружено.", evidence=[] и score=1. Если нормативная замена убирает/меняет предлог либо одновременно изменяет падежные окончания зависимых слов, запрещено называть это лексической сочетаемостью, даже если исходная фраза звучит неестественно.

Шкала: 1 — сочетания нормативны; 0,80…0,94 — пограничная шероховатость; 0,55…0,79 — одна явная неидиоматичная пара; 0,20…0,54 — несколько нарушений; 0…0,19 — сочетания делают текст почти непонятным.

GOOD: insight_description="Пользователь совершает покупку каждую неделю." — score=1.
BAD: insight_description="Пользователь принимает покупку каждую неделю." — «принимает покупку» → «совершает покупку», score около 0,68.
NON-OWNER: insight_description="Пользователь интересуется на готовые блюда." — эта фраза обязана вернуть score=1: исправление требует убрать предлог и изменить падеж, поэтому владелец — GOVERNMENT.

Reason — всегда полное предложение только по-русски. При score=1 используйте «Нарушений лексической сочетаемости в полях инсайта не обнаружено.» и evidence=[]. При score<1 укажите точное сочетание и отличающуюся замену; evidence содержит исходную цитату. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$insight_collocation_v697$,
    '[
      {"kind":"GOOD","title":"","description":"","context":{"insight_title":"Регулярные заказы","insight_description":"Пользователь совершает покупку каждую неделю."},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[],"expectedScore":1,"expectedReason":"Нарушений лексической сочетаемости в полях инсайта не обнаружено."},
      {"kind":"BAD","title":"","description":"","context":{"insight_title":"Регулярные заказы","insight_description":"Пользователь принимает покупку каждую неделю."},"expectedOutcome":null,"expectedReasonCodes":[],"expectedEvidence":[{"field":"insight_description","exactExcerpt":"принимает покупку"}],"expectedScore":0.68,"expectedReason":"Глагол «принимает» не сочетается с существительным «покупка» в значении совершения заказа."}
    ]'::jsonb,
    '["Проверить, что оба слова нормативны сами по себе.","Доказать несовместимость значений.","Не принимать букву, окончание, падеж, предлог или структуру за сочетаемость."]'::jsonb,
    '["Орфография — INSIGHT_RUSSIAN_ORTHOGRAPHY; согласование — INSIGHT_RUSSIAN_AGREEMENT; управление — INSIGHT_RUSSIAN_GOVERNMENT; синтаксис — INSIGHT_RUSSIAN_SYNTAX."]'::jsonb,
    'SAMOKAT-20260827-INSIGHT-RUSSIAN-COLLOCATION-OWNER'
);

DO $guard_v697$
BEGIN
    IF (SELECT count(*) FROM insight_russian_language_split_seeds_v697) <> 5 THEN
        RAISE EXCEPTION 'Expected five insight Russian language split seeds'
            USING ERRCODE = '23514';
    END IF;
    IF EXISTS (
        SELECT 1
          FROM insight_russian_language_split_seeds_v697 seed
          JOIN push_evaluator_template_definitions definition
            ON definition.evaluator_code = seed.evaluator_code
    ) THEN
        RAISE EXCEPTION 'Insight Russian language split evaluator already exists'
            USING ERRCODE = '23514';
    END IF;
    IF NOT EXISTS (
        SELECT 1
          FROM push_evaluator_template_definitions
         WHERE evaluator_code = 'INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS'
           AND lifecycle_state = 'ACTIVE'
    ) THEN
        RAISE EXCEPTION 'Insight Russian language monolith is not active before V697'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v697$;

CREATE TEMP TABLE insight_russian_language_split_payloads_v697 ON COMMIT DROP AS
SELECT
    seed.*,
    gen_random_uuid() AS version_id,
    jsonb_build_object(
        'contentVersion', 'push-evaluator-template-content-v4',
        'objective', seed.description,
        'applicability', jsonb_build_array(
            'Непустые insight_title и insight_description; поля push не оцениваются.'
        ),
        'violationCriteria', '[]'::jsonb,
        'compliantCriteria', '[]'::jsonb,
        'exclusions', seed.overlap_exclusions,
        'exceptions', jsonb_build_array(
            'Снижение разрешено только при точной цитате из полей инсайта и отличающейся нормативной замене.'
        ),
        'requiredContext', jsonb_build_array(
            'Требуются insight_title и insight_description.'
        ),
        'requiredReferenceTypes', '[]'::jsonb,
        'missingContextOutcome', 'NOT_APPLICABLE',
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
                'noContextRequired', 'Не применяется.',
                'notApplicable', 'NOT_APPLICABLE при отсутствии полей инсайта определяет платформа.',
                'review', 'Не применяется.',
                'blocked', 'Не применяется.'
            )
        ),
        'numericRubric', jsonb_build_object(
            'rubricVersion', 'push-evaluator-numeric-rubric-v1',
            'judgeRole', 'Вы — независимый эксперт по метрике «'
                || seed.label || '».',
            'metricDefinition', seed.description,
            'allowedInputs', jsonb_build_array(
                'insight_title', 'insight_description'
            ),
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
                'score=1 требует evidence=[]; score<1 требует точную цитату из полей инсайта.'
        ),
        'sourceTrace', jsonb_build_object(
            'traceVersion', 'push-evaluator-source-trace-v1',
            'sourceClauseIds', jsonb_build_array(seed.source_clause_id),
            'sourceDigests', jsonb_build_array(
                '82f3c6cf55eb96de4958e46fe5d55f125c24939f86cf3291135cc9f3cd45edab',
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
                'name', 'insight_title', 'source', 'INSIGHT_TITLE',
                'required', true
            ),
            jsonb_build_object(
                'name', 'insight_description',
                'source', 'INSIGHT_DESCRIPTION', 'required', true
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
FROM insight_russian_language_split_seeds_v697 seed;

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
    encode(digest(convert_to('v697-definition:' || payload.evaluator_code,
                             'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v697-definition-request:'
        || payload.evaluator_code, 'UTF8'), 'sha256'), 'hex'),
    'insight-russian-language-split-v697',
    statement_timestamp(),
    'insight-russian-language-split-v697',
    statement_timestamp()
FROM insight_russian_language_split_payloads_v697 payload;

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
    encode(digest(convert_to('v697-version:' || payload.evaluator_code,
                             'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v697-version-request:'
        || payload.evaluator_code, 'UTF8'), 'sha256'), 'hex'),
    'insight-russian-language-split-v697',
    statement_timestamp()
FROM insight_russian_language_split_payloads_v697 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.version_id,
    production_version_id = payload.version_id,
    definition_revision = 2,
    updated_by = 'insight-russian-language-split-v697',
    updated_at = statement_timestamp()
FROM insight_russian_language_split_payloads_v697 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id IS NULL
  AND definition.production_version_id IS NULL;

ALTER TABLE push_evaluator_template_definitions
    DISABLE TRIGGER trg_push_evaluator_template_definitions_guarded;

UPDATE push_evaluator_template_definitions
SET lifecycle_state = 'ARCHIVED',
    definition_revision = definition_revision + 1,
    updated_by = 'insight-russian-language-split-v697',
    updated_at = statement_timestamp()
WHERE evaluator_code = 'INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS'
  AND lifecycle_state = 'ACTIVE';

ALTER TABLE push_evaluator_template_definitions
    ENABLE TRIGGER trg_push_evaluator_template_definitions_guarded;

ALTER TABLE push_evaluator_template_definitions
    ADD CONSTRAINT chk_push_evaluator_insight_russian_monolith_not_active_v697
    CHECK (
        evaluator_code <> 'INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS'
        OR lifecycle_state <> 'ACTIVE'
    );

DO $verify_v697$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM insight_russian_language_split_payloads_v697 payload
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
        OR jsonb_array_length(
             version.content_json #> '{sourceTrace,sourceDigests}'
           ) <> 4
        OR version.runtime_configuration_json #>>
               '{output,scoreScale,mode}' <> 'CONTINUOUS'
        OR version.runtime_configuration_json ->> 'mechanism' <> 'LLM'
        OR version.runtime_configuration_json #>>
               '{inputs,0,source}' <> 'INSIGHT_TITLE'
        OR version.runtime_configuration_json #>>
               '{inputs,1,source}' <> 'INSIGHT_DESCRIPTION'
        OR version.compiled_prompt NOT LIKE '%score — последнее поле%';

    IF invalid_count <> 0
       OR (SELECT count(*)
             FROM push_evaluator_template_definitions definition
             JOIN insight_russian_language_split_seeds_v697 seed
               ON seed.evaluator_code = definition.evaluator_code
            WHERE definition.lifecycle_state = 'ACTIVE') <> 5
       OR NOT EXISTS (
            SELECT 1
              FROM push_evaluator_template_definitions
             WHERE evaluator_code = 'INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS'
               AND lifecycle_state = 'ARCHIVED'
       ) THEN
        RAISE EXCEPTION 'Insight Russian language split failed V697 checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v697$;
