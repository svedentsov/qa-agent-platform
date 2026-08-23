-- V689 required correction self-checks, but direct three-run calibration still
-- produced two self-contradictory negatives: a correction identical to the
-- input and a case claim based on a fragment that was not present in the
-- message. Make exact source binding an explicit gate and pin a few general
-- morphology safeguards without copying reviewed messages into the prompt.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE russian_language_source_gate_base_v690 ON COMMIT DROP AS
SELECT
    definition.evaluator_code,
    version.id AS base_version_id,
    version.content_version,
    version.content_json,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM push_evaluator_template_definitions definition
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id
WHERE definition.evaluator_code = 'TOV_RUSSIAN_LANGUAGE_CORRECTNESS'
  AND definition.lifecycle_state = 'ACTIVE';

DO $guard_v690$
BEGIN
    IF (SELECT count(*) FROM russian_language_source_gate_base_v690) <> 1 THEN
        RAISE EXCEPTION 'Expected one active Russian language evaluator base'
            USING ERRCODE = '23514';
    END IF;
    IF EXISTS (
        SELECT 1
          FROM russian_language_source_gate_base_v690 base
          JOIN push_evaluator_template_versions version
            ON version.id = base.base_version_id
         WHERE version.version_number <> 15
            OR version.compiled_prompt NOT LIKE
                   '%САМОПРОВЕРКА ПЕРЕД ОТВЕТОМ%'
    ) THEN
        RAISE EXCEPTION 'Unexpected Russian language base before V690'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v690$;

CREATE TEMP TABLE russian_language_source_gate_successor_v690
    ON COMMIT DROP AS
SELECT
    base.*,
    gen_random_uuid() AS successor_version_id,
    $prompt_v690$
Вы — редактор русского языка. Выполните только TOV_RUSSIAN_LANGUAGE_CORRECTNESS для title и description.

ЦЕЛЬ
Найдите только доказанные дефекты нормативного русского языка пяти классов: орфография/словоформа; согласование/морфология; падежное управление/предлог; синтаксическая завершённость/порядок слов; нормативная лексическая сочетаемость/идиоматичность.

ГРАНИЦА ОБЛАСТИ
Не оценивайте пунктуацию и пробелы, длину, повтор, конкретность, пользу, факты, связь title с description, тон, метафору и редакторский вкус. Назывный заголовок, рекламный эллипсис и понятный необычный образ допустимы. Формула нижней границы «от N минут» относится к редакционной политике/фактам, а не к этой проверке. Если наблюдение принадлежит другому owner, score=1 и evidence=[]. Не используйте внешние знания.

ОБЯЗАТЕЛЬНЫЙ ШЛЮЗ ИСТОЧНИКА
1. Сначала посимвольно скопируйте предполагаемо ошибочное слово или фразу из title либо description. Цитата обязана быть непрерывной подстрокой входа с теми же буквами и окончаниями. Если её нет во входе, дефект выдуман: удалите его.
2. Назовите один из пяти разрешённых классов. Иначе удалите дефект.
3. Дайте минимальную нормативную замену. Оригинал и замена обязаны различаться хотя бы одним символом и сохранять смысл и факты. Если замена уже дословно стоит на месте заявленной ошибки, дефект выдуман: удалите его.
4. Проверьте замену внутри полной управляющей конструкции, а не по лемме отдельного слова.
5. При снижении reason обязан содержать точную исходную цитату, класс и отличающуюся нормативную замену. Evidence копирует ту же исходную цитату.

МОРФОЛОГИЧЕСКИЕ ПРЕДОХРАНИТЕЛИ
• После «для» форма мужского рода на «-ого/-его» вместе с существительным на «-а/-я» обычно уже является родительным падежом: «для свежего салата» нормативно. Не заменяйте её именительным.
• «На» с винительным обозначает направление («поставить продукты на противень»), а с предложным — место («продукты на противне»). Не меняйте падеж без сохранения этого смысла.
• «Томат» и множественное «томаты» — нормативные русские слова; одинаковое написание не является исправлением.
• Различайте время и назначение: «вечером» и «на вечер» могут быть нормативны при разных смыслах.

САМОПРОВЕРКА
Для каждого дефекта молча подтвердите четыре факта: исходная цитата существует; замена отличается; замена нормативна во всей конструкции; owner разрешён. Если хотя бы один факт не подтверждён, удалите дефект. Если дефектов не осталось, score=1 и evidence=[].

ШКАЛА
• нет разрешённых дефектов: 1;
• одна доказанная шероховатость: 0,80…0,94;
• одна явная ошибка управления, синтаксиса или сочетаемости: 0,55…0,79;
• две и более явные ошибки либо одна мешающая пониманию: 0,20…0,54;
• текст почти неразбираем из-за языка: 0…0,19.
Выбирайте произвольное десятичное значение внутри интервала. Один явный дефект не может дать score выше 0,79.

КАЛИБРОВОЧНЫЕ ПАРЫ
GOOD: «Продукты для свежего салата» / «Добавьте овощи» — родительный падеж нормативен, score=1.
GOOD: «Овощи на противень» / «Поставьте их запекаться» — направление нормативно, score=1.
BAD: «Набор для два завтрака» / «Добавьте продукты» — точная ошибка «для два завтрака», нормативно «для двух завтраков», score около 0,58.
BAD: «Шумный вкус» / «Кофе для утра» — неидиоматичная сочетаемость, score около 0,70.
GOOD: «Список покупок» / «Хлеб,молоко и сыр» — пробел проверяет другой owner, здесь score=1.
Не ищите совпадений с примерами и не переносите score по отдельному слову.

ФОРМАТ
Reason — только по-русски, не менее трёх слов. При score<1 перечислите разрешённые дефекты и отличающиеся нормативные замены; evidence содержит 1–4 точные исходные цитаты. При score=1 объясните отсутствие разрешённых дефектов и верните evidence=[]. Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score — последнее поле. Без status, verdict, weight, penalty и внутренних рассуждений.
$prompt_v690$::text AS successor_compiled_prompt
FROM russian_language_source_gate_base_v690 base;

ALTER TABLE russian_language_source_gate_successor_v690
    ADD COLUMN successor_content_json jsonb;

UPDATE russian_language_source_gate_successor_v690
SET successor_content_json = content_json || jsonb_build_object(
    'examples',
        jsonb_set(
            content_json -> 'examples',
            '{5}',
            jsonb_build_object(
                'kind', 'GOOD',
                'title', 'Продукты для свежего салата',
                'description', 'Добавьте овощи',
                'context', '{}'::jsonb,
                'expectedOutcome', NULL,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', '[]'::jsonb,
                'expectedScore', 1,
                'expectedReason',
                    'Родительный падеж после «для» нормативен.'
            ),
            false
        ),
    'rendererConfiguration',
        (content_json -> 'rendererConfiguration') || jsonb_build_object(
            'promptTemplate', successor_compiled_prompt
        ),
    'numericRubric',
        (content_json -> 'numericRubric') || jsonb_build_object(
            'procedure', jsonb_build_array(
                'Скопировать точную исходную цитату.',
                'Назвать один из пяти разрешённых классов.',
                'Составить отличающуюся нормативную замену.',
                'Проверить полную управляющую конструкцию.',
                'Удалить дефект, не прошедший шлюз источника.'
            ),
            'highScoreCriteria', jsonb_build_array(
                'После шлюза источника разрешённых языковых дефектов нет.'
            ),
            'lowScoreCriteria', jsonb_build_array(
                'Есть точная исходная цитата и отличающаяся замена.'
            )
        ),
    'sourceTrace',
        (content_json -> 'sourceTrace') || jsonb_build_object(
            'sourceClauseIds',
                (content_json #> '{sourceTrace,sourceClauseIds}')
                || jsonb_build_array(
                    'SAMOKAT-20260825-SOURCE-FRAGMENT-GATE',
                    'SAMOKAT-20260825-GENITIVE-DIRECTION-GUARDS'
                ),
            'scopeStatement',
                'Только пять языковых классов после точной привязки '
                || 'исходной цитаты и отличающейся нормативной замены.'
        )
);

INSERT INTO push_evaluator_template_versions (
    id,
    evaluator_code,
    version_number,
    base_version_id,
    content_version,
    content_json,
    compiled_prompt,
    content_digest,
    prompt_digest,
    model_configuration_json,
    runtime_configuration_json,
    lint_issues_json,
    idempotency_key_hash,
    request_fingerprint,
    created_by,
    created_at
)
SELECT
    successor_version_id,
    evaluator_code,
    (SELECT max(candidate.version_number) + 1
       FROM push_evaluator_template_versions candidate
      WHERE candidate.evaluator_code = source.evaluator_code),
    base_version_id,
    content_version,
    successor_content_json,
    successor_compiled_prompt,
    encode(
        digest(convert_to(successor_content_json::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    encode(digest(convert_to('PQEV1', 'UTF8')
        || int4send(octet_length(convert_to(successor_compiled_prompt, 'UTF8')))
        || convert_to(successor_compiled_prompt, 'UTF8'), 'sha256'), 'hex'),
    model_configuration_json,
    runtime_configuration_json,
    lint_issues_json,
    encode(digest(convert_to('v690:' || successor_version_id::text,
                             'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v690-request:' || successor_version_id::text,
                             'UTF8'), 'sha256'), 'hex'),
    'russian-language-source-fragment-gate-v690',
    statement_timestamp()
FROM russian_language_source_gate_successor_v690 source;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'russian-language-source-fragment-gate-v690',
    updated_at = statement_timestamp()
FROM russian_language_source_gate_successor_v690 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v690$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM russian_language_source_gate_successor_v690 source
      JOIN push_evaluator_template_versions version
        ON version.id = source.successor_version_id
       AND version.base_version_id = source.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = source.evaluator_code
       AND definition.current_version_id = source.successor_version_id
       AND definition.production_version_id = source.successor_version_id
     WHERE char_length(version.compiled_prompt) > 4000
        OR char_length(version.compiled_prompt) < 3000
        OR version.content_json #>> '{rendererConfiguration,promptTemplate}'
               <> version.compiled_prompt
        OR version.content_json #>> '{examples,5,title}'
               <> 'Продукты для свежего салата'
        OR jsonb_array_length(version.content_json -> 'examples') <> 7
        OR version.compiled_prompt NOT LIKE '%ОБЯЗАТЕЛЬНЫЙ ШЛЮЗ ИСТОЧНИКА%'
        OR version.compiled_prompt NOT LIKE '%непрерывной подстрокой входа%'
        OR version.compiled_prompt NOT LIKE '%для свежего салата%'
        OR version.compiled_prompt NOT LIKE '%Овощи на противень%'
        OR version.compiled_prompt NOT LIKE '%«Томат» и множественное «томаты»%'
        OR version.compiled_prompt NOT LIKE '%score — последнее поле%';

    IF invalid_count <> 0 THEN
        RAISE EXCEPTION 'Russian language source gate failed V690 checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v690$;
