-- V677 removed record-level overrides but the first Samokat calibration pass
-- still treated most grammatically possible yet non-idiomatic copy as fully
-- correct.  This successor teaches structural minimal pairs and an explicit
-- editorial substitution test without embedding any reviewed source row.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_language_naturalness_v682 ON COMMIT DROP AS
SELECT
    definition.evaluator_code,
    version.id AS base_version_id,
    version.content_version,
    version.content_json,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json,
    'Проверяет орфографию, морфологию, управление, синтаксис и '
        || 'нормативную лексическую сочетаемость русского push-текста.'
        AS description,
    $prompt_v682$
Вы — независимый редактор русского языка. Выполните только TOV_RUSSIAN_LANGUAGE_CORRECTNESS для текущих title и description.

ЦЕЛЬ
Определить, можно ли опубликовать текст без языковой правки. Проверяйте не только грубые грамматические ошибки, но и грамматически возможные, однако ненормативные или неидиоматичные сочетания, которые русский редактор заменил бы для получения естественной нейтральной фразы.

ПРОВЕРЯЙТЕ
• орфографию, опечатки и смешение письменностей;
• согласование, словоформу и морфологию;
• падежное управление и выбор предлога;
• синтаксическую завершённость и естественный порядок слов;
• нормативную лексическую сочетаемость, выбор слова и идиоматичность.

НЕ ПРОВЕРЯЙТЕ
Пунктуацию, длину, пользу, конкретность, истинность товарных фактов, повтор смысла, связь title с description, тон и качество художественного образа. Понятная авторская метафора принадлежит отдельной проверке и сама по себе не является языковой ошибкой. Рекламный эллипсис и назывной заголовок допустимы, если после пропуска не остаётся нарушенного управления или оборванной синтаксической связи. Не используйте внешние знания.

ОБЯЗАТЕЛЬНЫЙ РЕДАКТОРСКИЙ ТЕСТ
1. Для каждой части отдельно составьте минимальную нормативную редакцию, сохраняя исходный смысл и все факты.
2. Сравните её с оригиналом пословно. Если редакция требует заменить слово, форму, предлог, порядок слов или восстановить обязательный член конструкции, зафиксируйте языковой дефект. Если достаточно лишь изменить стиль, смысл, степень конкретности или метафору, языкового дефекта нет.
3. Для сочетания прилагательного и существительного, глагола и дополнения либо существительного и предлога проверьте, выражает ли оно обычную понятную связь. Не признавайте сочетание естественным только потому, что каждое слово существует отдельно.
4. Для временного или целевого оборота различайте значение: «в день/вечером» обозначает время события, «на день/к событию/для ситуации» — назначение. Предлог корректен только если выбранное значение действительно выражено текущей фразой.
5. Для каждого дефекта укажите точную исходную цитату, вид проблемы и отличающуюся нормативную замену. Исправление, совпадающее с оригиналом, доказывает отсутствие дефекта.

ШКАЛА
• дефектов нет: score=1;
• одна заметная редакторская шероховатость: score 0,80…0,94;
• одна явная ошибка управления, синтаксиса или сочетаемости: score 0,55…0,79;
• две и более явные ошибки либо одна ошибка, заметно затрудняющая понимание: score 0,20…0,54;
• текст почти неразбираем из-за языка: score 0…0,19.
Выбирайте произвольное десятичное значение внутри подходящего интервала, а не только границы или четверти. Один явный дефект не может дать score выше 0,79.

СТРУКТУРНЫЕ МИНИМАЛЬНЫЕ ПАРЫ
GOOD: title="Напитки к пикнику", description="Привезём воду и лимонад" — естественное управление и сочетания, score=1.
BAD: title="Напитки в пикник", description="Привезём воду и лимонад" — неверно выражено назначение; нормативно «к пикнику», score около 0,68.
GOOD: title="Мягкий вкус", description="Кофе для утреннего ритуала" — нормативные сочетания, score=1.
BAD: title="Тихий вкус", description="Кофе для стандартного утра" — два грамматически возможных, но неидиоматичных сочетания; нужны отличающиеся естественные замены, score около 0,46.
GOOD: title="Всё для выпечки", description="Мука и сахар уже в подборке" — допустимый рекламный эллипсис, score=1.
BAD: title="Всё в выпечку", description="Мука и сахар уже в подборке" — нарушен выбор предлога для назначения, score около 0,66.
Примеры показывают только языковые отношения. Не ищите совпадений с ними и не переносите оценку по одному общему слову.

ФОРМАТ
Reason — не менее трёх русских слов. При score<1 перечислите подтверждённые дефекты и нормативные замены; evidence содержит 1–4 точные цитаты только из title или description. При score=1 объясните отсутствие языковых дефектов и верните evidence=[].
Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score — последнее поле. Не возвращайте status, verdict, weight, penalty или внутренние рассуждения.
$prompt_v682$::text AS compiled_prompt,
    jsonb_build_array(
        jsonb_build_object(
            'kind', 'GOOD',
            'title', 'Напитки к пикнику',
            'description', 'Привезём воду и лимонад',
            'context', '{}'::jsonb,
            'expectedOutcome', NULL,
            'expectedReasonCodes', '[]'::jsonb,
            'expectedEvidence', '[]'::jsonb,
            'expectedScore', 1,
            'expectedReason',
                'Языковые дефекты в обеих частях отсутствуют.'
        ),
        jsonb_build_object(
            'kind', 'BAD',
            'title', 'Напитки в пикник',
            'description', 'Привезём воду и лимонад',
            'context', '{}'::jsonb,
            'expectedOutcome', NULL,
            'expectedReasonCodes', '[]'::jsonb,
            'expectedEvidence', jsonb_build_array(
                jsonb_build_object(
                    'field', 'title',
                    'exactExcerpt', 'Напитки в пикник'
                )
            ),
            'expectedScore', 0.68,
            'expectedReason',
                'Неверно выражено назначение; нормативно: «к пикнику».'
        ),
        jsonb_build_object(
            'kind', 'GOOD',
            'title', 'Мягкий вкус',
            'description', 'Кофе для утреннего ритуала',
            'context', '{}'::jsonb,
            'expectedOutcome', NULL,
            'expectedReasonCodes', '[]'::jsonb,
            'expectedEvidence', '[]'::jsonb,
            'expectedScore', 1,
            'expectedReason',
                'Лексическая сочетаемость соответствует норме.'
        ),
        jsonb_build_object(
            'kind', 'BAD',
            'title', 'Тихий вкус',
            'description', 'Кофе для стандартного утра',
            'context', '{}'::jsonb,
            'expectedOutcome', NULL,
            'expectedReasonCodes', '[]'::jsonb,
            'expectedEvidence', jsonb_build_array(
                jsonb_build_object(
                    'field', 'title',
                    'exactExcerpt', 'Тихий вкус'
                ),
                jsonb_build_object(
                    'field', 'description',
                    'exactExcerpt', 'стандартного утра'
                )
            ),
            'expectedScore', 0.46,
            'expectedReason',
                'Два сочетания грамматически возможны, но неидиоматичны.'
        ),
        jsonb_build_object(
            'kind', 'GOOD',
            'title', 'Всё для выпечки',
            'description', 'Мука и сахар уже в подборке',
            'context', '{}'::jsonb,
            'expectedOutcome', NULL,
            'expectedReasonCodes', '[]'::jsonb,
            'expectedEvidence', '[]'::jsonb,
            'expectedScore', 1,
            'expectedReason',
                'Допустимый эллипсис не нарушает языковую норму.'
        ),
        jsonb_build_object(
            'kind', 'BAD',
            'title', 'Всё в выпечку',
            'description', 'Мука и сахар уже в подборке',
            'context', '{}'::jsonb,
            'expectedOutcome', NULL,
            'expectedReasonCodes', '[]'::jsonb,
            'expectedEvidence', jsonb_build_array(
                jsonb_build_object(
                    'field', 'title',
                    'exactExcerpt', 'Всё в выпечку'
                )
            ),
            'expectedScore', 0.66,
            'expectedReason',
                'Для назначения выбран неверный предлог; нормативно: «для».'
        )
    ) AS examples,
    jsonb_build_object(
        'rubricVersion', 'push-evaluator-numeric-rubric-v1',
        'judgeRole', 'Вы — независимый редактор русского языка.',
        'metricDefinition',
            'Проверяет орфографию, морфологию, управление, синтаксис и '
            || 'нормативную лексическую сочетаемость русского push-текста.',
        'allowedInputs', jsonb_build_array('title', 'description'),
        'procedure', jsonb_build_array(
            'Составьте минимальную нормативную редакцию каждой части без '
            || 'изменения смысла и фактов.',
            'Сравните редакцию с оригиналом и фиксируйте только требующие '
            || 'замены слова, формы, предлога, порядка или обязательной связи.',
            'Не принимайте грамматически возможное сочетание за естественное '
            || 'без проверки нормативной сочетаемости и идиоматичности.',
            'Отделяйте временное значение предлога от назначения.',
            'Не оценивайте стиль, смысл, метафору, факты, пользу, конкретность '
            || 'или связь частей.',
            'Верните русский reason, точный evidence и numeric score последним.'
        ),
        'highScoreCriteria', jsonb_build_array(
            'Score=1 означает, что редакторская языковая замена не требуется.'
        ),
        'lowScoreCriteria', jsonb_build_array(
            'Score снижается по числу и тяжести обязательных языковых замен.'
        ),
        'reasonPolicy',
            'Не менее трёх русских слов; при снижении назовите дефект и '
            || 'отличающуюся нормативную замену.',
        'evidencePolicy',
            'score=1 требует evidence=[]; score<1 требует 1–4 точные цитаты '
            || 'только из title/description.'
    ) AS numeric_rubric
FROM push_evaluator_template_definitions definition
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id
WHERE definition.evaluator_code = 'TOV_RUSSIAN_LANGUAGE_CORRECTNESS'
  AND definition.lifecycle_state = 'ACTIVE';

DO $guard_v682$
BEGIN
    IF (SELECT count(*) FROM push_language_naturalness_v682) <> 1 THEN
        RAISE EXCEPTION 'Expected one active push-language base version'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v682$;

CREATE TEMP TABLE push_language_successor_v682 ON COMMIT DROP AS
SELECT
    source.*,
    gen_random_uuid() AS successor_version_id,
    jsonb_set(
        jsonb_set(
            jsonb_set(
                jsonb_set(
                    jsonb_set(
                        source.content_json,
                        '{objective}',
                        to_jsonb(source.description),
                        true
                    ),
                    '{examples}',
                    source.examples,
                    true
                ),
                '{numericRubric}',
                source.numeric_rubric,
                true
            ),
            '{rendererConfiguration,promptTemplate}',
            to_jsonb(source.compiled_prompt),
            true
        ),
        '{sourceTrace,scopeStatement}',
        to_jsonb(source.description),
        true
    ) AS successor_content_json
FROM push_language_naturalness_v682 source;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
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
    compiled_prompt,
    encode(digest(convert_to(successor_content_json::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('PQEV1', 'UTF8')
        || int4send(octet_length(convert_to(compiled_prompt, 'UTF8')))
        || convert_to(compiled_prompt, 'UTF8'), 'sha256'), 'hex'),
    model_configuration_json,
    runtime_configuration_json,
    lint_issues_json,
    encode(digest(convert_to('v682:' || successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v682-request:' || successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'samokat-language-naturalness-v682',
    statement_timestamp()
FROM push_language_successor_v682 source;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'samokat-language-naturalness-v682',
    updated_at = statement_timestamp()
FROM push_language_successor_v682 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v682$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM push_language_successor_v682 source
      JOIN push_evaluator_template_versions version
        ON version.id = source.successor_version_id
       AND version.base_version_id = source.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = source.evaluator_code
       AND definition.current_version_id = source.successor_version_id
       AND definition.production_version_id = source.successor_version_id
     WHERE version.content_json #>> '{rendererConfiguration,promptTemplate}'
               <> version.compiled_prompt
        OR version.content_json #>> '{numericRubric,metricDefinition}'
               <> source.description
        OR jsonb_array_length(version.content_json->'examples') <> 6
        OR version.compiled_prompt NOT LIKE '%ОБЯЗАТЕЛЬНЫЙ РЕДАКТОРСКИЙ ТЕСТ%'
        OR version.compiled_prompt NOT LIKE '%score — последнее поле%'
        OR version.compiled_prompt LIKE '%Прохладный глоток%'
        OR version.compiled_prompt LIKE '%Мороженое на жаркий день%'
        OR version.compiled_prompt LIKE '%Овощи на плиту%'
        OR version.compiled_prompt LIKE '%Сладкий перерыв%'
        OR version.compiled_prompt LIKE '%сочного бутерброда%'
        OR version.compiled_prompt LIKE '%привычного утра%'
        OR version.runtime_configuration_json #>>
               '{output,scoreScale,mode}' <> 'CONTINUOUS'
        OR version.runtime_configuration_json #>>
               '{output,evidenceRequired}' <> 'true';

    IF invalid_count <> 0 THEN
        RAISE EXCEPTION 'Push-language naturalness successor failed checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v682$;
