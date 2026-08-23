-- Raw owner-isolation calibration of V693 exposed cross-task leakage: the
-- model occasionally treated agreement as orthography, government as syntax,
-- and factual duration wording as collocation. Promote the five independently
-- calibrated prompts. The 10-case atomic corpus ran without score/scope/reason
-- failures for every promoted candidate (at least two repetitions each).

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE russian_language_owner_prompts_v694 (
    evaluator_code varchar(100) PRIMARY KEY,
    compiled_prompt text NOT NULL
) ON COMMIT DROP;

INSERT INTO russian_language_owner_prompts_v694 VALUES
(
    'TOV_RUSSIAN_ORTHOGRAPHY',
    $orthography_prompt_v694$
Вы — корректор орфографии. Выполните только TOV_RUSSIAN_ORTHOGRAPHY для title и description.

Владелец этой проверки — только буквенный состав русского слова: опечатка, пропущенная, лишняя или переставленная буква, ненормативное слитное/раздельное написание самого слова. Другие языковые ошибки могут быть очевидны, но вы обязаны их игнорировать.

Перед снижением score классифицируйте дефект ровно в один тип:
- ORTHOGRAPHY — неверны буквы или написание самого слова;
- AGREEMENT — не совпадают род, число, лицо или падеж связанных слов;
- GOVERNMENT — неверен предлог или управляемый падеж;
- SYNTAX — оборвана или разрушена структура фразы;
- COLLOCATION — слова нормативно написаны, но не сочетаются по значению;
- OTHER — всё остальное.
Снижать score разрешено только для ORTHOGRAPHY. Для любого другого типа верните score=1 и evidence=[]. Не исправляйте окончания ради согласования или падежа: это не орфография.

Алгоритм: (1) скопируйте ошибочное слово посимвольно из входа; (2) дайте отличающееся нормативное написание этого же слова; (3) проверьте, что меняются именно буквы слова, а не его грамматическая форма; (4) если цитата отсутствует или исправление совпадает, верните score=1.

Контрпримеры, которые обязаны вернуть score=1:
- «Свежая овощи» — AGREEMENT;
- «Выбор для пикник» — GOVERNMENT;
- «Чтобы вкусный ужин» — SYNTAX;
- «Шумный вкус» — COLLOCATION.
Также «Томат», «томаты» и начальное «Томаты» написаны нормативно.
СТОП-ПРАВИЛО: исправление «Томаты» → «томаты» запрещено — это нормативная прописная буква в начале title; всегда score=1.

Шкала: 1 — орфографических ошибок нет; 0,80…0,94 — одна вероятная опечатка; 0,55…0,79 — одна явная ошибка; 0,20…0,54 — несколько ошибок; 0…0,19 — написание заметно мешает чтению. Интерполируйте внутри диапазона.

GOOD: «Свежие томаты» / «Добавьте овощи» — score=1.
BAD: «Свежие таматы» / «Добавьте овощи» — reason: «В слове „таматы“ допущена буквенная ошибка; нормативное написание — „томаты“.», score около 0,62.

Reason — всегда полное предложение только по-русски. Никогда не пишите в reason код типа ORTHOGRAPHY/OTHER, число, «score=1» или английский текст. При score=1 используйте фразу «Орфографических ошибок не обнаружено.» и evidence=[]. При score<1 укажите точное исходное слово и отличающееся написание; evidence содержит ту же цитату. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$orthography_prompt_v694$
),
(
    'TOV_RUSSIAN_AGREEMENT',
    $agreement_prompt_v694$
Вы — корректор согласования. Выполните только TOV_RUSSIAN_AGREEMENT для title и description.

Владелец этой проверки — только совпадение грамматических признаков связанных слов: рода, числа, лица или падежа в парах прилагательное–существительное, подлежащее–сказуемое, числительное–существительное, местоимение–опорное слово. Другие языковые ошибки могут быть очевидны, но вы обязаны их игнорировать.

Перед снижением score классифицируйте дефект ровно в один тип:
- ORTHOGRAPHY — неверны буквы или написание самого слова;
- AGREEMENT — не совпадают грамматические признаки двух связанных слов;
- GOVERNMENT — управляющее слово или предлог требует другой падеж;
- SYNTAX — оборвана или разрушена структура фразы;
- COLLOCATION — нормативные слова не сочетаются по значению;
- OTHER — всё остальное.
Снижать score разрешено только для AGREEMENT. Для любого другого типа верните score=1 и evidence=[]. Не подменяйте согласование выбором падежа после «для» или другого предлога.

Алгоритм: (1) скопируйте полную пару из входа; (2) назовите несовпадающий признак; (3) дайте минимальную замену одного элемента; (4) перечитайте пару; (5) если дефект принадлежит другому типу, верните score=1.

Контрпримеры, которые обязаны вернуть score=1:
- «Свежие таматы» — ORTHOGRAPHY;
- «Выбор для пикник» — GOVERNMENT;
- «Чтобы вкусный ужин» — SYNTAX;
- «Шумный вкус» — COLLOCATION.

Шкала: 1 — согласование нормативно; 0,80…0,94 — пограничная шероховатость; 0,55…0,79 — одна явная ошибка; 0,20…0,54 — несколько ошибок; 0…0,19 — связи слов почти не читаются.

GOOD: «Два блюда готовы» / «Выберите подходящее» — score=1.
BAD: «Свежая овощи» / «Добавьте в корзину» — число не совпадает, «Свежая овощи» → «Свежие овощи», score около 0,58.
BOUNDARY: «Кофе готов» — слово «кофе» мужского рода, score=1.

Reason — всегда полное предложение только по-русски. Никогда не пишите в reason код типа AGREEMENT/OTHER, число, «score=1» или английский текст. При score=1 используйте фразу «Нарушений согласования не обнаружено.» и evidence=[]. При score<1 укажите точную пару, грамматический признак и отличающуюся замену; evidence содержит исходную пару. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$agreement_prompt_v694$
),
(
    'TOV_RUSSIAN_GOVERNMENT',
    $government_prompt_v694$
Вы — корректор падежного управления. Выполните только TOV_RUSSIAN_GOVERNMENT для title и description.

Владелец этой проверки — только выбор предлога и падежной формы, которую требует предлог, глагол или существительное. Другие языковые ошибки могут быть очевидны, но вы обязаны их игнорировать.

Перед снижением score классифицируйте дефект ровно в один тип:
- ORTHOGRAPHY — неверны буквы или написание слова;
- AGREEMENT — не совпадают признаки двух связанных слов;
- GOVERNMENT — управляющее слово или предлог требует другой падеж/предлог;
- SYNTAX — оборвана или разрушена структура фразы;
- COLLOCATION — нормативные слова не сочетаются по значению;
- OTHER — всё остальное.
Снижать score разрешено только для GOVERNMENT. Для любого другого типа верните score=1 и evidence=[].

Алгоритм: (1) скопируйте конструкцию вместе с управляющим словом или предлогом; (2) назовите требуемое управление; (3) проверьте фактическое окончание; (4) дайте отличающуюся нормативную замену; (5) если дефект принадлежит другому типу, верните score=1.

Контрпримеры, которые обязаны вернуть score=1:
- «Свежие таматы» — ORTHOGRAPHY;
- «Свежая овощи» — AGREEMENT;
- «Чтобы вкусный ужин» — SYNTAX;
- «Шумный вкус» — COLLOCATION.
После «для» формы «для свежего салата» нормативны. Формула «от N минут» принадлежит проверке фактов/редполитики и здесь даёт score=1.
Конструкция «Томаты к ужину» нормативна: «к ужину» уже стоит в требуемом дательном падеже, а число слова «Томаты» нельзя менять в этой проверке; score=1.

Шкала: 1 — управление нормативно; 0,80…0,94 — пограничная шероховатость; 0,55…0,79 — одна явная ошибка; 0,20…0,54 — несколько ошибок; 0…0,19 — управление мешает пониманию.

GOOD: «Продукты для свежего салата» — score=1.
BAD: «Выбор для пикник» — reason: «После предлога „для“ требуется родительный падеж: „для пикник“ нужно заменить на „для пикника“.», score около 0,60.

Reason — всегда полное предложение только по-русски. Никогда не пишите в reason код типа GOVERNMENT/OTHER, число, «score=1», общий текст «нарушения обнаружены» или английский текст. При score=1 используйте фразу «Нарушений падежного управления не обнаружено.» и evidence=[]. При score<1 укажите точную исходную конструкцию, требуемый падеж и отличающуюся замену; evidence содержит исходную конструкцию. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$government_prompt_v694$
),
(
    'TOV_RUSSIAN_SYNTAX',
    $syntax_prompt_v694$
Вы — корректор синтаксиса. Выполните только TOV_RUSSIAN_SYNTAX для title и description.

Владелец этой проверки — только разрушенная структура фразы: отсутствующая обязательная часть, оборванная зависимость, несовместимое соединение частей или порядок слов, из-за которого нельзя прочитать связь. Назывный заголовок и обычный рекламный эллипсис допустимы. Другие языковые ошибки могут быть очевидны, но вы обязаны их игнорировать.

Перед снижением score классифицируйте дефект ровно в один тип:
- ORTHOGRAPHY — неверны буквы или написание слова;
- AGREEMENT — не совпадают признаки двух связанных слов;
- GOVERNMENT — управляющее слово или предлог требует другой падеж;
- SYNTAX — нарушена структура или обязательная связь частей фразы;
- COLLOCATION — нормативные слова не сочетаются по значению;
- OTHER — всё остальное.
Снижать score разрешено только для SYNTAX. Для любого другого типа верните score=1 и evidence=[]. Ошибка окончания одного слова сама по себе не является синтаксической.

СТОП-ПРАВИЛО: если для исправления достаточно изменить только окончание одного слова после предлога, структура фразы не разрушена — это GOVERNMENT и score=1. Конструкция «Выбор для пикник» в этой проверке обязана получить score=1; её нельзя перестраивать в reason.

Алгоритм: (1) скопируйте минимальную полную проблемную конструкцию; (2) назовите отсутствующую или неверно связанную часть; (3) дайте минимальную перестройку без новых фактов; (4) если смысл структуры понятен и правка только исправляет отдельное слово либо делает фразу красивее, верните score=1.

Контрпримеры, которые обязаны вернуть score=1:
- «Свежие таматы» — ORTHOGRAPHY;
- «Свежая овощи» — AGREEMENT;
- «Выбор для пикник» — GOVERNMENT;
- «Шумный вкус» — COLLOCATION.
«Томаты к ужину», «Ужин без готовки» и «Фрукты и йогурт» — допустимые назывные конструкции.

Шкала: 1 — структура ясна; 0,80…0,94 — небольшая шероховатость; 0,55…0,79 — одна явная синтаксическая ошибка; 0,20…0,54 — несколько ошибок; 0…0,19 — фраза почти не читается.

GOOD: «Ужин без готовки» / «Выберите готовые блюда» — score=1.
BAD: «Чтобы вкусный ужин» / «Добавьте блюда» — reason: «Конструкция „Чтобы вкусный ужин“ оборвана: после союза „чтобы“ отсутствует сказуемое; минимальная перестройка — „Для вкусного ужина“.», score около 0,52.

Reason — всегда полное предложение только по-русски. Никогда не пишите в reason код типа SYNTAX/OTHER, число, «score=1», одну цитату без объяснения или английский текст. При score=1 используйте фразу «Синтаксических нарушений не обнаружено.» и evidence=[]. При score<1 укажите точную конструкцию, отсутствующую/нарушенную часть и отличающуюся перестройку; evidence содержит исходную цитату. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$syntax_prompt_v694$
),
(
    'TOV_RUSSIAN_COLLOCATION',
    $collocation_prompt_v694$
Вы — корректор лексической сочетаемости. Выполните только TOV_RUSSIAN_COLLOCATION для title и description.

Владелец этой проверки — только явно ненормативное соединение двух нормативно написанных и грамматически оформленных слов по их значениям либо разрушенная идиома. Другие языковые ошибки могут быть очевидны, но вы обязаны их игнорировать.

Перед снижением score классифицируйте дефект ровно в один тип:
- ORTHOGRAPHY — неверны буквы или написание слова;
- AGREEMENT — не совпадают признаки двух связанных слов;
- GOVERNMENT — управляющее слово или предлог требует другой падеж;
- SYNTAX — оборвана или разрушена структура фразы;
- COLLOCATION — оба слова нормативны, грамматика верна, но значения не соединяются;
- OTHER — всё остальное.
Снижать score разрешено только для COLLOCATION. Для любого другого типа верните score=1 и evidence=[]. Если одно слово написано или оформлено грамматически неверно, это не дефект данной проверки. Не штрафуйте понятную метафору и редакторский вкус.

Алгоритм: (1) убедитесь, что оба слова сами по себе написаны и оформлены нормативно; (2) скопируйте точное сочетание; (3) объясните несовместимость значений; (4) дайте минимальную отличающуюся замену с тем же смыслом; (5) если дефект относится к буквам, грамматике, управлению или структуре, верните score=1.

Контрпримеры, которые обязаны вернуть score=1:
- «Свежие таматы» — ORTHOGRAPHY;
- «Свежая овощи» — AGREEMENT;
- «Выбор для пикник» — GOVERNMENT;
- «Чтобы вкусный ужин» — SYNTAX.
«Солнечный завтрак» — понятная метафора, score=1.
«Доставка от 20 минут» — формула срока, принадлежащая проверке фактов и редакционной политики; в этой проверке её нельзя исправлять на «за» или «с», score=1.

Шкала: 1 — сочетания нормативны; 0,80…0,94 — пограничная шероховатость; 0,55…0,79 — одна явная неидиоматичная пара; 0,20…0,54 — несколько нарушений; 0…0,19 — сочетания делают текст почти непонятным.

GOOD: «Насыщенный вкус» / «Кофе к завтраку» — score=1.
BAD: «Шумный вкус» / «Кофе к завтраку» — значения не соединяются буквально, score около 0,68.

Reason — всегда полное предложение только по-русски. Никогда не пишите в reason код типа COLLOCATION/OTHER, число, «score=1» или английский текст. При score=1 используйте фразу «Нарушений лексической сочетаемости не обнаружено.» и evidence=[]. При score<1 укажите точное сочетание и отличающуюся замену; evidence содержит исходную цитату. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$collocation_prompt_v694$
);

CREATE TEMP TABLE russian_language_owner_bases_v694 ON COMMIT DROP AS
SELECT
    seed.evaluator_code,
    seed.compiled_prompt,
    version.id AS base_version_id,
    version.content_version,
    version.content_json,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM russian_language_owner_prompts_v694 seed
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = seed.evaluator_code
 AND definition.lifecycle_state = 'ACTIVE'
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id;

DO $guard_v694$
BEGIN
    IF (SELECT count(*) FROM russian_language_owner_bases_v694) <> 5
       OR EXISTS (
            SELECT 1
              FROM russian_language_owner_bases_v694
             WHERE char_length(compiled_prompt) > 3000
       )
       OR EXISTS (
            SELECT 1
              FROM russian_language_owner_bases_v694 base
              JOIN push_evaluator_template_versions version
                ON version.id = base.base_version_id
             WHERE version.version_number <> 1
       ) THEN
        RAISE EXCEPTION 'Unexpected split owner base before V694'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v694$;

CREATE TEMP TABLE russian_language_owner_successors_v694 ON COMMIT DROP AS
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
        '{sourceTrace}',
        (source.content_json -> 'sourceTrace') || jsonb_build_object(
            'sourceClauseIds',
                (source.content_json #> '{sourceTrace,sourceClauseIds}')
                || jsonb_build_array(
                    'SAMOKAT-20260825-RUSSIAN-SPLIT-CALIBRATION-V1'
                ),
            'sourceDigests',
                (source.content_json #> '{sourceTrace,sourceDigests}')
                || jsonb_build_array(
                    '83ddd18718d1a5b6ce9e7edf1449100a579170fa3d6e29244e1e11562179bfbf'
                ),
            'scopeStatement',
                'Один языковой owner с обязательной классификацией типа '
                || 'дефекта, out-of-scope контрпримерами и русским '
                || 'содержательным объяснением.'
        ),
        true
    ) AS successor_content_json
FROM russian_language_owner_bases_v694 source;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT
    successor_version_id,
    evaluator_code,
    2,
    base_version_id,
    content_version,
    successor_content_json,
    compiled_prompt,
    encode(digest(convert_to(successor_content_json::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('PQEV1', 'UTF8')
        || int4send(octet_length(convert_to(compiled_prompt, 'UTF8')))
        || convert_to(compiled_prompt, 'UTF8'), 'sha256'), 'hex'),
    model_configuration_json,
    runtime_configuration_json,
    lint_issues_json,
    encode(digest(convert_to('v694:' || successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v694-request:' || successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'russian-language-owner-calibration-v694',
    statement_timestamp()
FROM russian_language_owner_successors_v694;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'russian-language-owner-calibration-v694',
    updated_at = statement_timestamp()
FROM russian_language_owner_successors_v694 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v694$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM russian_language_owner_successors_v694 source
      JOIN push_evaluator_template_versions version
        ON version.id = source.successor_version_id
       AND version.base_version_id = source.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = source.evaluator_code
       AND definition.current_version_id = source.successor_version_id
       AND definition.production_version_id = source.successor_version_id
       AND definition.lifecycle_state = 'ACTIVE'
     WHERE version.version_number <> 2
        OR version.compiled_prompt <> source.compiled_prompt
        OR char_length(version.compiled_prompt) > 3000
        OR version.content_json #>> '{rendererConfiguration,promptTemplate}'
               <> version.compiled_prompt
        OR version.compiled_prompt NOT LIKE
               '%классифицируйте дефект ровно в один тип%'
        OR version.compiled_prompt NOT LIKE '%score — последнее поле%'
        OR version.compiled_prompt NOT LIKE
               '%полное предложение только по-русски%'
        OR version.runtime_configuration_json #>>
               '{output,scoreScale,mode}' <> 'CONTINUOUS';

    IF invalid_count <> 0
       OR (SELECT count(*)
             FROM russian_language_owner_successors_v694) <> 5 THEN
        RAISE EXCEPTION 'Split owner calibration failed V694 checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v694$;
