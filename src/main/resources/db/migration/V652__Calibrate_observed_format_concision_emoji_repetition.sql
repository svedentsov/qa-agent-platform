-- Forward-only calibration of four existing evaluators whose real responses
-- contradicted their stated rubrics in the 2026-08-25 E2E audit.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_observed_calibrations_v652 ON COMMIT DROP AS
SELECT
    'TOV_FORMAT_FIT'::varchar(100) AS evaluator_code,
    'b5e50f00-9edd-481a-a000-b99588b56094'::uuid AS base_version_id,
    'd6035a19-c2de-43e3-aaf0-db91a7166534'::uuid AS successor_version_id,
    jsonb_set(
        version.content_json,
        '{numericRubric,procedure}',
        jsonb_build_array(
            'Рассчитайте T — одна тема, C — отсутствие двух независимых условий, S — понятность при быстром просмотре, P — пригодность деталей для push; каждый коэффициент от 0 до 1, итог=(T+C+S+P)/4.',
            'Заголовок-сценарий, время, настроение или бытовая ситуация и совместимый товар в описании образуют одну тему. Не требуйте буквального повтора товара или объяснения образа. Если описание короткое, конкретно называет товар и не содержит независимых условий, C=S=P=1.',
            'Калибровки с T=C=S=P=1: «Домашняя полка» + привычные продукты; «Хочется уюта» + пельмени и вареники; «Смотрим кино» + снеки и попкорн; «Диванный вечер» + чипсы и сухарики; «Батарейка садится» + энергетические напитки. «Чистый аккорд» + жевательная резинка может иметь косвенную тему, но короткий ясный текст нельзя оценивать в 0,25.',
            'Score=0 допустим только когда все четыре коэффициента равны 0 и каждый ноль отдельно доказан. Сначала назовите T, C, S, P и расчёт, затем запишите score.'
        ),
        true
    ) AS content_json,
    $format_fit_v652$
Вы — независимый эксперт по метрике «Подходящий формат». Оценивайте четыре свойства title и description:
• T — одна тема;
• C — отсутствие двух независимых условий;
• S — понятность при быстром просмотре;
• P — пригодность деталей для push.
Каждый коэффициент от 0 до 1, score=(T+C+S+P)/4.

Заголовок-сценарий, время, настроение или бытовая ситуация и совместимый товар в описании образуют одну тему. Буквальный повтор товара и прямое объяснение образа не требуются. Короткое описание с конкретным товаром без нескольких условий получает C=S=P=1.

Следующие пары имеют T=C=S=P=1 и score=1:
• «Домашняя полка» + «Пополняем её привычными продуктами»;
• «Хочется уюта» + «Доставим пельмени и вареники»;
• «Смотрим кино» + «Привезём солёные снеки и попкорн»;
• «Диванный вечер» + «Собрали чипсы и сухарики».
• «Батарейка садится» + «Энергетические напитки в приложении».
Пара «Чистый аккорд» + «Жевательная резинка без сахара» может иметь косвенную тему, но остаётся короткой, понятной и пригодной; оценка 0,25 запрещена.

Score=0 допустим только когда все четыре свойства равны 0 и каждый ноль отдельно доказан. Не оценивайте стилистическую красоту или полноту пользовательской пользы. Сначала укажите T, C, S, P и расчёт в полном русском reason, затем запишите score. При score=1 evidence=[]; при score<1 приведите точную проблемную подстроку.

Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score последним; без иных полей.
$format_fit_v652$::text AS compiled_prompt,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM push_evaluator_template_versions version
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = version.evaluator_code
 AND definition.current_version_id = version.id
 AND definition.production_version_id = version.id
WHERE version.id = 'b5e50f00-9edd-481a-a000-b99588b56094'::uuid

UNION ALL

SELECT
    'TOV_CONCISE_STYLE'::varchar(100),
    'c92886a7-523b-4ff3-911b-9534d0db2bc0'::uuid,
    'e5158f15-747b-418b-a5f7-5122f3fd9716'::uuid,
    jsonb_set(
        jsonb_set(
            jsonb_set(
                jsonb_set(
                    version.content_json,
                    '{numericRubric,procedure}',
                    jsonb_build_array(
                        'Раздельно оцените отсутствие вводных пустых слов, синтаксическую простоту, отсутствие реально наблюдаемого пассивного залога и отсутствие действительно необязательных деталей; итог — среднее четырёх коэффициентов.',
                        'Сценарий, назначение, пользовательский результат, время, наличие и условие использования добавляют полезный смысл и не являются лишними только потому, что предложение можно сократить. «чтобы выпить с утра», «когда хочется перекусить», «чтобы хватило на всех» и «которые можно заказать сегодня» не штрафуются.',
                        'Деталь является необязательной только если она тавтологична или служебна и её удаление не убирает товар, действие, сценарий, результат, срок, условие или иную пользовательскую информацию.',
                        'Сначала назовите четыре коэффициента и расчёт, затем запишите score.'
                    ),
                    true
                ),
                '{examples,2,expectedScore}',
                '1'::jsonb,
                false
            ),
            '{examples,2,expectedReason}',
            to_jsonb('Описание кратко сообщает ассортимент и доступность сегодня; вводных слов, сложного синтаксиса, пассивного залога и лишних деталей нет, оценка 1.'::text),
            false
        ),
        '{examples,2,expectedEvidence}',
        '[]'::jsonb,
        false
    ),
    $concise_v652$
Вы — независимый эксперт по метрике «Лаконичность». Раздельно оцените четыре свойства title и description: отсутствие вводных пустых слов, синтаксическую простоту, отсутствие реально наблюдаемого пассивного залога и отсутствие действительно необязательных деталей. Итог — среднее четырёх коэффициентов.

Сценарий, назначение, пользовательский результат, время, наличие и условие использования добавляют смысл. Они не становятся лишними только потому, что текст можно сделать короче. Следующие фрагменты полезны и не штрафуются:
• «чтобы выпить с утра» — сценарий;
• «когда хочется перекусить» — сценарий;
• «чтобы хватило на всех» — результат;
• «которые можно заказать сегодня» — доступность и время.

Деталь необязательна только если она тавтологична или служебна и её удаление не убирает товар, действие, сценарий, результат, срок, условие или иную пользовательскую информацию. Назывная фраза не является пассивным залогом; перечень товаров сам по себе не нарушает лаконичность.

Сначала укажите четыре коэффициента и расчёт в полном русском reason, затем запишите score. При score=1 evidence=[]; при score<1 приведите точную подстроку действительно лишнего фрагмента.

Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score последним; без иных полей.
$concise_v652$::text,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM push_evaluator_template_versions version
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = version.evaluator_code
 AND definition.current_version_id = version.id
 AND definition.production_version_id = version.id
WHERE version.id = 'c92886a7-523b-4ff3-911b-9534d0db2bc0'::uuid

UNION ALL

SELECT
    'TOV_EMOJI_WORD_REPLACEMENT'::varchar(100),
    '03e7d7db-f94c-44d3-8d87-b6082e1a17d5'::uuid,
    '97eec8ba-8c94-408d-bea1-ee15730eec17'::uuid,
    jsonb_set(
        version.content_json,
        '{numericRubric,procedure}',
        jsonb_build_array(
            'Для каждого эмодзи удалите только его символ и перечитайте поле. Если остаётся грамматически завершённая фраза, допустимый слоган или назывный заголовок, эмодзи декоративный и коэффициент равен 1.',
            'Не придумывайте отсутствующее слово и не требуйте, чтобы заголовок называл объект, уже названный в описании. «Мурлыка ждёт 🐈» после удаления эмодзи остаётся завершённой фразой «Мурлыка ждёт» и получает 1.',
            'Снижение допустимо только при наблюдаемой синтаксической пустоте: эмодзи является единственным содержимым поля либо стоит после предлога или союза вместо обязательного слова, например «Скидка на ☕».',
            'Если эмодзи нет, score=1. Сначала объясните результат буквального удаления, затем запишите score.'
        ),
        true
    ),
    $emoji_replacement_v652$
Вы — независимый эксперт по метрике «Эмодзи вместо слова».

Для каждого эмодзи буквально удалите только его символ и перечитайте исходное поле:
• если остаётся грамматически завершённая фраза, допустимый слоган или назывный заголовок, эмодзи декоративный и коэффициент равен 1;
• снижение допустимо только при наблюдаемой синтаксической пустоте: эмодзи является единственным содержимым поля либо стоит после предлога или союза вместо обязательного слова.

Не расшифровывайте эмодзи, не придумывайте отсутствующее слово и не требуйте, чтобы заголовок называл объект, уже названный в описании. «Мурлыка ждёт 🐈» после удаления эмодзи превращается в завершённую фразу «Мурлыка ждёт»; кошка дополнительно названа в описании, поэтому score=1. «Скидка на ☕» после удаления превращается в незаконченное «Скидка на», поэтому score=0 для этой единицы.

Если эмодзи нет, score=1. Сначала опишите результат буквального удаления в полном русском reason, затем запишите score. При score=1 evidence=[]; при score<1 процитируйте точный фрагмент с эмодзи.

Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score последним; без иных полей.
$emoji_replacement_v652$::text,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM push_evaluator_template_versions version
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = version.evaluator_code
 AND definition.current_version_id = version.id
 AND definition.production_version_id = version.id
WHERE version.id = '03e7d7db-f94c-44d3-8d87-b6082e1a17d5'::uuid

UNION ALL

SELECT
    'TOV_WORD_REPETITION'::varchar(100),
    'e93f6101-ee3a-478f-91d1-c66a78b579b9'::uuid,
    '8d19626b-fd53-453f-b9ec-01603bcd73d5'::uuid,
    jsonb_set(
        version.content_json,
        '{numericRubric,procedure}',
        jsonb_build_array(
            'Сравнивайте независимые содержательные блоки title и description. Полностью повторённый смысловой блок без новой информации получает 0, новый — 1, частично новый — промежуточное значение; итог — среднее.',
            'Не считайте повтором служебные слова и предлоги: и, а, но, к, в, во, на, без, для, с, со, по, от, до, за, у, о, об, под, над, при. Повтор только такого слова всегда даёт score=1.',
            'Не штрафуйте необходимое название товара, категории или ключевого атрибута, повторённое для ясности, если description добавляет действие, ассортимент, сценарий, результат, срок или условие. «Молочное без лактозы» + «Подберём молочные продукты без лактозы» получает 1.',
            'Score=0 возможен только при полном смысловом повторе без новой информации. Сначала выпишите точные содержательные повторы и новые блоки, затем вычислите оценку и запишите score.'
        ),
        true
    ),
    $word_repetition_v652$
Вы — независимый эксперт по метрике «Повтор слов». Ищите только повтор независимого содержательного блока между title и description.

ПРАВИЛА:
1. Не считайте повтором служебные слова и предлоги: и, а, но, к, в, во, на, без, для, с, со, по, от, до, за, у, о, об, под, над, при. Если совпадает только такое слово, score=1.
2. Не штрафуйте необходимое название товара, категории или ключевого атрибута, повторённое для ясности, если description добавляет действие, ассортимент, сценарий, результат, срок или условие.
3. Полностью повторённый смысловой блок без новой информации получает 0, новый блок — 1, частично новый — промежуточное значение; итог — среднее.
4. Score=0 возможен только когда description полностью повторяет смысл title и ничего не добавляет.

КАЛИБРОВКА:
• «К готовому блюду» + «Доставим овощи к вашему ужину» → совпадает только предлог «к», score=1.
• «Сладость без лишнего» + «Напитки и снеки без добавленного сахара» → совпадает только предлог «без», score=1.
• «Молочное без лактозы» + «Подберём молочные продукты без лактозы» → повторён необходимый атрибут, но добавлены действие и категория, score=1.
• одинаковые title и description «Скидка 20% на кофе» без новой информации → score=0.

Сначала назовите точные содержательные повторы и новые блоки в полном русском reason, затем вычислите оценку и запишите score. При score=1 evidence=[]; при score<1 цитируйте буквальные подстроки каждого поля без изменения словоформы.

Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score последним; без иных полей.
$word_repetition_v652$::text,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM push_evaluator_template_versions version
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = version.evaluator_code
 AND definition.current_version_id = version.id
 AND definition.production_version_id = version.id
WHERE version.id = 'e93f6101-ee3a-478f-91d1-c66a78b579b9'::uuid;

DO $guard_v652$
BEGIN
    IF (SELECT count(*) FROM push_observed_calibrations_v652) <> 4 THEN
        RAISE EXCEPTION 'One or more V652 base versions are not active production'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v652$;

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
    base.content_version,
    payload.content_json,
    payload.compiled_prompt,
    encode(digest(convert_to(payload.content_json::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('PQEV1', 'UTF8')
        || int4send(octet_length(convert_to(payload.compiled_prompt, 'UTF8')))
        || convert_to(payload.compiled_prompt, 'UTF8'), 'sha256'), 'hex'),
    payload.model_configuration_json,
    payload.runtime_configuration_json,
    payload.lint_issues_json,
    encode(digest(convert_to('v652:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v652-request:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'reasoning-on-e2e-v652',
    statement_timestamp()
FROM push_observed_calibrations_v652 payload
JOIN push_evaluator_template_versions base ON base.id = payload.base_version_id;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'reasoning-on-e2e-v652',
    updated_at = statement_timestamp()
FROM push_observed_calibrations_v652 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v652$
BEGIN
    IF (
        SELECT count(*)
        FROM push_observed_calibrations_v652 payload
        JOIN push_evaluator_template_versions version
          ON version.id = payload.successor_version_id
         AND version.base_version_id = payload.base_version_id
        JOIN push_evaluator_template_definitions definition
          ON definition.evaluator_code = payload.evaluator_code
         AND definition.current_version_id = payload.successor_version_id
         AND definition.production_version_id = payload.successor_version_id
        WHERE char_length(version.compiled_prompt) <= 4000
          AND octet_length(version.compiled_prompt) <= 16384
          AND version.compiled_prompt LIKE '%score%последн%'
    ) <> 4 THEN
        RAISE EXCEPTION 'V652 calibrated successors failed integrity checks'
            USING ERRCODE = '23514';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM push_evaluator_template_versions
        WHERE id = 'd6035a19-c2de-43e3-aaf0-db91a7166534'::uuid
          AND compiled_prompt LIKE '%Диванный вечер%Собрали чипсы и сухарики%'
    ) OR NOT EXISTS (
        SELECT 1 FROM push_evaluator_template_versions
        WHERE id = 'e5158f15-747b-418b-a5f7-5122f3fd9716'::uuid
          AND compiled_prompt LIKE '%не штрафуются:%когда хочется перекусить%'
    ) OR NOT EXISTS (
        SELECT 1 FROM push_evaluator_template_versions
        WHERE id = '97eec8ba-8c94-408d-bea1-ee15730eec17'::uuid
          AND compiled_prompt LIKE '%Мурлыка ждёт 🐈%score=1%'
    ) OR NOT EXISTS (
        SELECT 1 FROM push_evaluator_template_versions
        WHERE id = '8d19626b-fd53-453f-b9ec-01603bcd73d5'::uuid
          AND compiled_prompt LIKE '%совпадает только предлог «к»%score=1%'
    ) THEN
        RAISE EXCEPTION 'V652 observed calibration anchors are incomplete'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v652$;
