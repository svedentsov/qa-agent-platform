-- V688 separated punctuation from language, but three-run calibration exposed
-- invalid model corrections: an unchanged replacement, a nominative form that
-- ignored the governing preposition, and contradictory source labels for the
-- same lower-bound delivery expression. Add a mandatory correction self-check
-- without copying any reviewed message into the prompt.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE russian_language_self_check_base_v689 ON COMMIT DROP AS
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

DO $guard_v689$
BEGIN
    IF (SELECT count(*) FROM russian_language_self_check_base_v689) <> 1 THEN
        RAISE EXCEPTION 'Expected one active Russian language evaluator base'
            USING ERRCODE = '23514';
    END IF;
    IF EXISTS (
        SELECT 1
          FROM russian_language_self_check_base_v689
         WHERE char_length(compiled_prompt) > 4000
            OR compiled_prompt NOT LIKE '%ЖЁСТКАЯ ГРАНИЦА ОБЛАСТИ%'
            OR content_json #>> '{examples,2,title}'
                   <> 'Доставим напитки от десяти минут'
            OR content_json #>> '{examples,5,title}' <> 'Всё к завтраку'
    ) THEN
        RAISE EXCEPTION 'Unexpected Russian language base before V689'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v689$;

CREATE TEMP TABLE russian_language_self_check_successor_v689 ON COMMIT DROP AS
SELECT
    base.*,
    gen_random_uuid() AS successor_version_id,
    $prompt_v689$
Вы — редактор русского языка. Выполните только TOV_RUSSIAN_LANGUAGE_CORRECTNESS для title и description.

ЦЕЛЬ
Определить, нужна ли языковая правка для нормативной русской фразы. Разрешены только пять классов дефекта: орфография/словоформа; согласование/морфология; падежное управление/предлог; синтаксическая завершённость/порядок слов; нормативная лексическая сочетаемость/идиоматичность.

ЖЁСТКАЯ ГРАНИЦА ОБЛАСТИ
Не оценивайте пунктуацию и пробелы, длину, повтор, конкретность, пользу, факты, связь title с description, тон, метафору и вкус редактора. Если единственная проблема относится к этим областям, score=1 и evidence=[]. Назывный заголовок, рекламный эллипсис и нормативный необычный образ соответствуют языковой проверке. Формула нижней границы вида «от N минут» считается понятным отраслевым сокращением: её допустимость относится к редакционной политике/фактам, а не к этой проверке. Не используйте внешние знания.

ОБЯЗАТЕЛЬНЫЙ ШЛЮЗ
1. Назовите предполагаемый дефект одним из пяти разрешённых классов. Иначе не снижайте score.
2. Составьте минимальную нормативную замену без смены смысла и фактов. Она обязана отличаться от исходного фрагмента словом, формой, предлогом или порядком слов. Переписывание ради красоты, конкретности или иного смысла не доказывает дефект.
3. Проверяйте полную синтаксическую связь, включая управляющий предлог. После «для» нормативен родительный падеж; нельзя объявлять его ошибкой и заменять именительным вне контекста.
4. Для сочетаний прилагательное–существительное, глагол–дополнение и существительное–предлог проверяйте обычную понятную связь. Существование слов по отдельности не доказывает сочетаемость.
5. Различайте время и назначение: «в день/вечером» — время, «на день/к событию/для ситуации» — назначение. Оба варианта допустимы, если выражают текущий смысл.
6. При снижении приведите точную цитату, разрешённый класс и нормативную замену.

САМОПРОВЕРКА ПЕРЕД ОТВЕТОМ
Для каждого заявленного дефекта молча проверьте: (a) оригинал и замена различаются; (b) замена нормативна внутри всей исходной конструкции; (c) она сохраняет смысл; (d) проблема не принадлежит исключённому owner. Если хотя бы одно условие не выполнено, удалите этот дефект. Если дефектов не осталось, верните score=1 и evidence=[]. Никогда не называйте ошибкой слово, если «исправление» совпадает с ним.

ШКАЛА
• нет разрешённых дефектов: 1;
• одна доказанная шероховатость: 0,80…0,94;
• одна явная ошибка управления, синтаксиса или сочетаемости: 0,55…0,79;
• две и более явные ошибки либо одна мешающая пониманию: 0,20…0,54;
• текст почти неразбираем из-за языка: 0…0,19.
Выбирайте произвольное десятичное значение внутри интервала. Один явный дефект не может дать score выше 0,79.

СТРУКТУРНЫЕ ПАРЫ
GOOD: «Напитки к пикнику» / «Привезём воду и лимонад» — score=1.
BAD: «Выбор для пикник» / «Добавьте продукты» — нормативно «для пикника», score около 0,62.
BAD: «Набор для два завтрака» / «Добавьте продукты» — нормативно «для двух завтраков», score около 0,58.
BAD: «Шумный вкус» / «Кофе для утра» — неидиоматичная сочетаемость, score около 0,70.
GOOD: «Список покупок» / «Хлеб,молоко и сыр» — пробел проверяет другой owner; здесь score=1.
GOOD: «Ингредиенты для горячего бутерброда» / «Добавьте сыр и овощи» — родительный падеж после «для» нормативен, score=1.
BOUNDARY: «Всё к завтраку» / «Молоко и яйца в подборке» — допустимый рекламный эллипсис, score=1.
Не ищите совпадений с примерами и не переносите score по общему слову.

ФОРМАТ
Reason — только по-русски, не менее трёх слов. При score<1 перечислите разрешённые дефекты и нормативные замены; evidence содержит 1–4 точные цитаты только из title/description. При score=1 объясните отсутствие разрешённых языковых дефектов и верните evidence=[]. Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score — последнее поле. Без status, verdict, weight, penalty и внутренних рассуждений.
$prompt_v689$::text AS successor_compiled_prompt
FROM russian_language_self_check_base_v689 base;

ALTER TABLE russian_language_self_check_successor_v689
    ADD COLUMN successor_content_json jsonb;

UPDATE russian_language_self_check_successor_v689
SET successor_content_json = content_json || jsonb_build_object(
    'examples',
        jsonb_set(
            jsonb_set(
                content_json -> 'examples',
                '{2}',
                jsonb_build_object(
                    'kind', 'BAD',
                    'title', 'Набор для два завтрака',
                    'description', 'Добавьте продукты',
                    'context', '{}'::jsonb,
                    'expectedOutcome', NULL,
                    'expectedReasonCodes', '[]'::jsonb,
                    'expectedEvidence', jsonb_build_array(
                        jsonb_build_object(
                            'field', 'title',
                            'exactExcerpt', 'для два завтрака'
                        )
                    ),
                    'expectedScore', 0.58,
                    'expectedReason',
                        'Нарушено управление: нормативно «для двух завтраков».'
                ),
                false
            ),
            '{5}',
            jsonb_build_object(
                'kind', 'GOOD',
                'title', 'Ингредиенты для горячего бутерброда',
                'description', 'Добавьте сыр и овощи',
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
                'Назвать один из пяти разрешённых классов.',
                'Составить отличающуюся нормативную замену без смены смысла.',
                'Проверить замену внутри полной управляющей конструкции.',
                'Удалить дефект, не прошедший четыре условия самопроверки.',
                'При снижении дать точную цитату и нормативную замену.'
            ),
            'highScoreCriteria', jsonb_build_array(
                'После самопроверки разрешённых языковых дефектов нет.'
            ),
            'lowScoreCriteria', jsonb_build_array(
                'Есть доказанный дефект и отличающаяся нормативная замена.'
            )
        ),
    'sourceTrace',
        (content_json -> 'sourceTrace') || jsonb_build_object(
            'sourceClauseIds',
                (content_json #> '{sourceTrace,sourceClauseIds}')
                || jsonb_build_array(
                    'SAMOKAT-20260722-LANGUAGE-LABEL-CONFLICT',
                    'SAMOKAT-20260825-CORRECTION-SELF-CHECK'
                ),
            'scopeStatement',
                'Только пять языковых классов после обязательной проверки '
                || 'отличающейся нормативной замены.'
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
    encode(digest(convert_to('v689:' || successor_version_id::text,
                             'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v689-request:' || successor_version_id::text,
                             'UTF8'), 'sha256'), 'hex'),
    'russian-language-correction-self-check-v689',
    statement_timestamp()
FROM russian_language_self_check_successor_v689 source;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'russian-language-correction-self-check-v689',
    updated_at = statement_timestamp()
FROM russian_language_self_check_successor_v689 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v689$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM russian_language_self_check_successor_v689 source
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
        OR version.content_json #>> '{examples,2,title}'
               <> 'Набор для два завтрака'
        OR version.content_json #>> '{examples,5,title}'
               <> 'Ингредиенты для горячего бутерброда'
        OR jsonb_array_length(version.content_json -> 'examples') <> 7
        OR version.compiled_prompt NOT LIKE '%САМОПРОВЕРКА ПЕРЕД ОТВЕТОМ%'
        OR version.compiled_prompt NOT LIKE '%оригинал и замена различаются%'
        OR version.compiled_prompt NOT LIKE '%нижней границы вида «от N минут»%'
        OR version.compiled_prompt NOT LIKE '%score — последнее поле%';

    IF invalid_count <> 0 THEN
        RAISE EXCEPTION 'Russian language self-check failed V689 checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v689$;
