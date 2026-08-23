-- The first three-run Samokat calibration of v13 proved two independent
-- defects: clear language errors can be missed, while punctuation-only defects
-- can leak into this evaluator despite an explicit exclusion. Publish a new
-- immutable prompt with an allowed-defect gate and unrelated structural pairs.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE russian_language_scope_base_v688 ON COMMIT DROP AS
SELECT
    definition.evaluator_code,
    version.id AS base_version_id,
    version.content_version,
    version.content_json,
    version.compiled_prompt,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM push_evaluator_template_definitions definition
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id
WHERE definition.evaluator_code = 'TOV_RUSSIAN_LANGUAGE_CORRECTNESS'
  AND definition.lifecycle_state = 'ACTIVE';

DO $guard_v688$
BEGIN
    IF (SELECT count(*) FROM russian_language_scope_base_v688) <> 1 THEN
        RAISE EXCEPTION 'Expected one active Russian language evaluator base'
            USING ERRCODE = '23514';
    END IF;
    IF EXISTS (
        SELECT 1
          FROM russian_language_scope_base_v688
         WHERE char_length(compiled_prompt) <> 3991
            OR compiled_prompt NOT LIKE '%НЕ ПРОВЕРЯЙТЕ%Пунктуацию%'
            OR compiled_prompt NOT LIKE '%ОБЯЗАТЕЛЬНЫЙ РЕДАКТОРСКИЙ ТЕСТ%'
    ) THEN
        RAISE EXCEPTION 'Unexpected Russian language base before V688'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v688$;

CREATE TEMP TABLE russian_language_scope_successor_v688 ON COMMIT DROP AS
SELECT
    base.*,
    gen_random_uuid() AS successor_version_id,
    $prompt_v688$
Вы — редактор русского языка. Выполните только TOV_RUSSIAN_LANGUAGE_CORRECTNESS для title и description.

ЦЕЛЬ
Определить, нужна ли языковая правка для нормативной, естественной русской фразы. Проверяйте только пять классов: орфографию/словоформу; согласование/морфологию; падежное управление/предлог; синтаксическую завершённость/порядок слов; нормативную лексическую сочетаемость/идиоматичность.

ЖЁСТКАЯ ГРАНИЦА ОБЛАСТИ
Не оценивайте пунктуацию и пробелы, длину, повтор, конкретность, пользу, факты, связь title с description, тон, метафору и вкус редактора. Если единственная замеченная проблема относится к этим областям, score=1 и evidence=[]. Назывный заголовок, рекламный эллипсис и грамматически нормативный необычный образ соответствуют языковой проверке. Не используйте внешние знания.

ОБЯЗАТЕЛЬНЫЙ ШЛЮЗ ПЕРЕД SCORE
1. Назовите предполагаемый дефект одним из пяти разрешённых классов. Если класс не подходит — не снижайте score.
2. Составьте минимальную нормативную замену, не меняя смысл и факты. Замена обязана отличаться от исходного фрагмента словом, формой, предлогом или порядком слов. Переписывание ради большей конкретности, красоты или другого смысла не доказывает языковой дефект.
3. Для сочетаний прилагательное–существительное, глагол–дополнение и существительное–предлог проверьте обычную понятную связь. Существование каждого слова по отдельности не доказывает естественность сочетания.
4. Различайте время и назначение: «в день/вечером» обозначает время, «на день/к событию/для ситуации» — назначение. Допустимы оба варианта, если текущий смысл их поддерживает.
5. При снижении приведите точную исходную цитату, разрешённый класс и нормативную замену. Не снижайте за спорную рекомендацию, которая лишь предпочтительнее оригинала.

ШКАЛА
• нет разрешённых дефектов: 1;
• одна небольшая, но доказанная шероховатость: 0,80…0,94;
• одна явная ошибка управления, синтаксиса или сочетаемости: 0,55…0,79;
• две и более явные ошибки либо одна мешающая пониманию: 0,20…0,54;
• текст почти неразбираем из-за языка: 0…0,19.
Выбирайте произвольное десятичное значение внутри интервала. Один явный дефект не может дать score выше 0,79.

СТРУКТУРНЫЕ ПАРЫ
GOOD: «Напитки к пикнику» / «Привезём воду и лимонад» — score=1.
BAD: «Выбор для пикник» / «Добавьте продукты» — нарушена падежная форма; нормативно «для пикника», score около 0,62.
BAD: «Доставим напитки от десяти минут» / «Закажите в приложении» — неверно выражен срок; нормативно «за десять минут», score около 0,66.
BAD: «Шумный вкус» / «Кофе для утра» — неидиоматичная сочетаемость; нужна естественная замена, score около 0,70.
GOOD: «Список покупок» / «Хлеб,молоко и сыр» — отсутствие пробела является пунктуационным сигналом другого owner; здесь score=1.
GOOD: «Всё к завтраку» / «Молоко и яйца в подборке» — допустимый рекламный эллипсис, score=1.
BOUNDARY: «Кофе для спокойного утра» / «Выберите любимый вкус» — сочетания нормативны, score=1; стилистическая альтернатива не является дефектом.
Не ищите совпадений с примерами и не переносите score по общему слову.

ФОРМАТ
Reason — только по-русски, не менее трёх слов. При score<1 перечислите разрешённые дефекты и нормативные замены; evidence содержит 1–4 точные цитаты только из title/description. При score=1 объясните отсутствие разрешённых языковых дефектов и верните evidence=[]. Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score — последнее поле. Без status, verdict, weight, penalty и внутренних рассуждений.
$prompt_v688$::text AS successor_compiled_prompt
FROM russian_language_scope_base_v688 base;

ALTER TABLE russian_language_scope_successor_v688
    ADD COLUMN successor_content_json jsonb;

UPDATE russian_language_scope_successor_v688
SET successor_content_json = content_json || jsonb_build_object(
    'examples', jsonb_build_array(
        jsonb_build_object(
            'kind', 'GOOD',
            'title', 'Напитки к пикнику',
            'description', 'Привезём воду и лимонад',
            'context', '{}'::jsonb,
            'expectedOutcome', NULL,
            'expectedReasonCodes', '[]'::jsonb,
            'expectedEvidence', '[]'::jsonb,
            'expectedScore', 1,
            'expectedReason', 'Разрешённых языковых дефектов нет.'
        ),
        jsonb_build_object(
            'kind', 'BAD',
            'title', 'Выбор для пикник',
            'description', 'Добавьте продукты',
            'context', '{}'::jsonb,
            'expectedOutcome', NULL,
            'expectedReasonCodes', '[]'::jsonb,
            'expectedEvidence', jsonb_build_array(
                jsonb_build_object(
                    'field', 'title',
                    'exactExcerpt', 'для пикник'
                )
            ),
            'expectedScore', 0.62,
            'expectedReason',
                'Нарушена падежная форма: нормативно «для пикника».'
        ),
        jsonb_build_object(
            'kind', 'BAD',
            'title', 'Доставим напитки от десяти минут',
            'description', 'Закажите в приложении',
            'context', '{}'::jsonb,
            'expectedOutcome', NULL,
            'expectedReasonCodes', '[]'::jsonb,
            'expectedEvidence', jsonb_build_array(
                jsonb_build_object(
                    'field', 'title',
                    'exactExcerpt', 'от десяти минут'
                )
            ),
            'expectedScore', 0.66,
            'expectedReason',
                'Неверно выражен срок: нормативно «за десять минут».'
        ),
        jsonb_build_object(
            'kind', 'BAD',
            'title', 'Шумный вкус',
            'description', 'Кофе для утра',
            'context', '{}'::jsonb,
            'expectedOutcome', NULL,
            'expectedReasonCodes', '[]'::jsonb,
            'expectedEvidence', jsonb_build_array(
                jsonb_build_object(
                    'field', 'title',
                    'exactExcerpt', 'Шумный вкус'
                )
            ),
            'expectedScore', 0.70,
            'expectedReason',
                'Сочетание неидиоматично и требует естественной замены.'
        ),
        jsonb_build_object(
            'kind', 'GOOD',
            'title', 'Список покупок',
            'description', 'Хлеб,молоко и сыр',
            'context', '{}'::jsonb,
            'expectedOutcome', NULL,
            'expectedReasonCodes', '[]'::jsonb,
            'expectedEvidence', '[]'::jsonb,
            'expectedScore', 1,
            'expectedReason',
                'Пробел относится к пунктуационной проверке, а язык нормативен.'
        ),
        jsonb_build_object(
            'kind', 'GOOD',
            'title', 'Всё к завтраку',
            'description', 'Молоко и яйца в подборке',
            'context', '{}'::jsonb,
            'expectedOutcome', NULL,
            'expectedReasonCodes', '[]'::jsonb,
            'expectedEvidence', '[]'::jsonb,
            'expectedScore', 1,
            'expectedReason', 'Рекламный эллипсис нормативен.'
        ),
        jsonb_build_object(
            'kind', 'BOUNDARY',
            'title', 'Кофе для спокойного утра',
            'description', 'Выберите любимый вкус',
            'context', '{}'::jsonb,
            'expectedOutcome', NULL,
            'expectedReasonCodes', '[]'::jsonb,
            'expectedEvidence', '[]'::jsonb,
            'expectedScore', 1,
            'expectedReason',
                'Сочетания нормативны; стилистическая альтернатива не обязательна.'
        )
    ),
    'rendererConfiguration',
        (content_json -> 'rendererConfiguration') || jsonb_build_object(
            'promptTemplate', successor_compiled_prompt
        ),
    'numericRubric',
        (content_json -> 'numericRubric') || jsonb_build_object(
            'procedure', jsonb_build_array(
                'Назвать один из пяти разрешённых классов дефекта.',
                'Составить минимальную нормативную замену без смены смысла.',
                'Не снижать score за сигнал исключённого владельца.',
                'При снижении дать точную цитату и отличающуюся замену.'
            ),
            'highScoreCriteria', jsonb_build_array(
                'Разрешённых языковых дефектов нет.'
            ),
            'lowScoreCriteria', jsonb_build_array(
                'Есть доказанный разрешённый дефект и нормативная замена.'
            ),
            'reasonPolicy',
                'Только русский язык; класс дефекта и нормативная замена.',
            'evidencePolicy',
                'score=1 требует evidence=[]; score<1 требует точные цитаты '
                || 'только из title/description.'
        ),
    'sourceTrace',
        (content_json -> 'sourceTrace') || jsonb_build_object(
            'sourceClauseIds',
                (content_json #> '{sourceTrace,sourceClauseIds}')
                || jsonb_build_array(
                    'SAMOKAT-20260722-20260825-LANGUAGE-SCOPE-GATE'
                ),
            'sourceDigests',
                (content_json #> '{sourceTrace,sourceDigests}')
                || jsonb_build_array(
                    '97d8717c90022ef483e67b6a987a508b065ffda1f02c400a5db8f3c4878f2144',
                    '9ef853f136b040283cf14d3a08dc0184a7d7ce71726a56180d7cb4ce35988b8c',
                    'cd11895c44ed0e79382e313a8ff1d956b98c0440a172a3994572894d9766d7a2'
                ),
            'scopeStatement',
                'Только пять разрешённых языковых классов; пунктуация, '
                || 'семантика и редакторский вкус исключены.'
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
    encode(digest(convert_to('v688:' || successor_version_id::text,
                             'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v688-request:' || successor_version_id::text,
                             'UTF8'), 'sha256'), 'hex'),
    'russian-language-scope-gate-v688',
    statement_timestamp()
FROM russian_language_scope_successor_v688 source;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'russian-language-scope-gate-v688',
    updated_at = statement_timestamp()
FROM russian_language_scope_successor_v688 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v688$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM russian_language_scope_successor_v688 source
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
        OR jsonb_array_length(version.content_json -> 'examples') <> 7
        OR NOT jsonb_path_exists(
            version.content_json,
            '$.examples[*] ? (@.kind == "GOOD")'
        )
        OR NOT jsonb_path_exists(
            version.content_json,
            '$.examples[*] ? (@.kind == "BAD")'
        )
        OR NOT jsonb_path_exists(
            version.content_json,
            '$.examples[*] ? (@.kind == "BOUNDARY")'
        )
        OR version.compiled_prompt NOT LIKE '%ЖЁСТКАЯ ГРАНИЦА ОБЛАСТИ%'
        OR version.compiled_prompt NOT LIKE '%единственная замеченная проблема%score=1%'
        OR version.compiled_prompt NOT LIKE '%score — последнее поле%';

    IF invalid_count <> 0 THEN
        RAISE EXCEPTION 'Russian language scope successor failed V688 checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v688$;
