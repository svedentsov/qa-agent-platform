-- Forward-only calibration for observed false lows on ordinary conceptual
-- bridges between a short creative title and a concrete description.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_part_coherence_v651 ON COMMIT DROP AS
SELECT
    'TOV_PART_COHERENCE'::varchar(100) AS evaluator_code,
    '53b42080-e04f-471c-af09-e549cbab6e75'::uuid AS base_version_id,
    '137a4612-088d-4b9f-ad5d-df70c9ef1fff'::uuid AS successor_version_id,
    jsonb_set(
        jsonb_set(
            version.content_json,
            '{numericRubric,procedure}',
            jsonb_build_array(
                'Оцените M — смысловой мост, N — отсутствие буквального противоречия, R — естественное раскрытие; каждый коэффициент от 0 до 1, score=(M+N+R)/3.',
                'Смысловой мост может быть не только повтором товара, но и категорией, синонимом, сценарием, временем, ожидаемым эффектом, бытовой ситуацией, образом или адресатом. Короткий эмоциональный или образный заголовок нормально конкретизируется описанием; отсутствие буквального повтора не снижает оценку.',
                'N=0 только при прямом буквальном противоречии. R=1, если описание даёт естественный конкретный пример широкого или образного заголовка. Не требуйте, чтобы описание повторяло формулировку заголовка или прямо объясняло метафору.',
                'Калибровки: «На весь день» + большие бутылки газировки; «Вечер на диване» или «Диванный вечер» + снеки для перекуса либо чипсы и сухарики; «Хочется уюта» + пельмени и вареники; «Доброе утро» + вода с утра; «Важная мелочь» + женские прокладки; «Мурлыка ждёт» + корм для кошек; «Всё к столу» + наборы ингредиентов для блюд — связные пары с M=N=R=1.',
                'Снижайте оценку только при наблюдаемом смысловом разрыве или противоречии. Сначала обоснуйте M, N и R, вычислите среднее, затем запишите score.'
            ),
            true
        ),
        '{examples}',
        jsonb_build_array(
            jsonb_build_object(
                'kind', 'GOOD',
                'title', 'Вечер на диване',
                'description', 'Собрали солёные снеки для перекуса',
                'context', '{}'::jsonb,
                'expectedOutcome', null,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', '[]'::jsonb,
                'expectedScore', 1,
                'expectedReason', 'Снеки для перекуса естественно раскрывают сценарий вечера на диване; смысловой мост и отсутствие противоречия соблюдены, M=N=R=1, оценка 1.'
            ),
            jsonb_build_object(
                'kind', 'BAD',
                'title', 'Кофе со скидкой',
                'description', 'Кофе не продаём, скидки нет.',
                'context', '{}'::jsonb,
                'expectedOutcome', null,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', jsonb_build_array(
                    jsonb_build_object(
                        'field', 'description',
                        'exactExcerpt', 'Кофе не продаём, скидки нет'
                    )
                ),
                'expectedScore', 0.3333,
                'expectedReason', 'Общий предмет сохраняет смысловой мост, но описание прямо противоречит заголовку и не раскрывает его; M=1, N=0, R=0, оценка 0,3333.'
            ),
            jsonb_build_object(
                'kind', 'BOUNDARY',
                'title', 'Чистый аккорд',
                'description', 'Жевательная резинка без сахара',
                'context', '{}'::jsonb,
                'expectedOutcome', null,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', jsonb_build_array(
                    jsonb_build_object(
                        'field', 'title',
                        'exactExcerpt', 'Чистый аккорд'
                    )
                ),
                'expectedScore', 0.6667,
                'expectedReason', 'Прямого противоречия нет и описание может конкретизировать образный заголовок, но смысловой мост выражен косвенно; M=0, N=1, R=1, оценка 0,6667.'
            )
        ),
        true
    ) AS content_json,
    $prompt_v651$
Вы — независимый эксперт по метрике «Смысловая связь частей». Оценивайте только связь title и description, не их самостоятельность, стиль или привлекательность.

Рассчитайте три коэффициента от 0 до 1:
• M — есть смысловой мост;
• N — нет буквального противоречия;
• R — описание естественно раскрывает заголовок.
Итоговая оценка score=(M+N+R)/3.

ВАЖНАЯ КАЛИБРОВКА:
1. Мостом может быть категория, синоним, сценарий, время, ожидаемый эффект, бытовая ситуация, образ или адресат. Буквальный повтор товара не требуется.
2. Короткий эмоциональный или образный заголовок нормально конкретизируется описанием. Не требуйте, чтобы описание повторяло заголовок или прямо объясняло метафору.
3. N=0 только при прямом буквальном противоречии. Отсутствие детали или бренда не является противоречием.
4. R=1, если описание даёт естественный конкретный пример широкой или образной темы заголовка.

Следующие пары связны и получают M=N=R=1, score=1:
• «На весь день» → «Привезём большие бутылки газировки»;
• «Вечер на диване» → «Собрали солёные снеки для перекуса»;
• «Диванный вечер» → «Собрали чипсы и сухарики»;
• «Хочется уюта» → «Доставим пельмени и вареники»;
• «Доброе утро» → «Лечебная вода, чтобы выпить с утра»;
• «Важная мелочь» → «Женские прокладки — чтобы не вспоминать о них»;
• «Мурлыка ждёт» → «Корм для кошек».
• «Всё к столу» → «Собрали наборы ингредиентов для блюд по рецептам».

Пара «Чистый аккорд» + «Жевательная резинка без сахара» не противоречива, но мост косвенный: используйте промежуточную оценку, а не 0,3333. Пара «Кофе со скидкой» + «Кофе не продаём, скидки нет» содержит прямое противоречие.

Сначала обоснуйте M, N и R, вычислите среднее, затем запишите score. Reason — одно-два полных предложения только на русском языке. При score=1 evidence=[]; при score<1 приведите точную подстроку, показывающую разрыв или противоречие.

Верните только JSON {"reason":строка,"evidence":массив,"score":число}; поле score должно быть последним; без иных полей.
$prompt_v651$::text AS compiled_prompt,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM push_evaluator_template_versions version
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = version.evaluator_code
 AND definition.current_version_id = version.id
 AND definition.production_version_id = version.id
WHERE version.id = '53b42080-e04f-471c-af09-e549cbab6e75'::uuid
  AND version.evaluator_code = 'TOV_PART_COHERENCE';

DO $guard_v651$
BEGIN
    IF (SELECT count(*) FROM push_part_coherence_v651) <> 1 THEN
        RAISE EXCEPTION 'TOV_PART_COHERENCE base version is not active production'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v651$;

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
    encode(digest(convert_to('v651:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v651-request:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'reasoning-on-e2e-v651',
    statement_timestamp()
FROM push_part_coherence_v651 payload
JOIN push_evaluator_template_versions base ON base.id = payload.base_version_id;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'reasoning-on-e2e-v651',
    updated_at = statement_timestamp()
FROM push_part_coherence_v651 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v651$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM push_part_coherence_v651 payload
        JOIN push_evaluator_template_versions version
          ON version.id = payload.successor_version_id
         AND version.base_version_id = payload.base_version_id
        JOIN push_evaluator_template_definitions definition
          ON definition.evaluator_code = payload.evaluator_code
         AND definition.current_version_id = payload.successor_version_id
         AND definition.production_version_id = payload.successor_version_id
        WHERE char_length(version.compiled_prompt) <= 4000
          AND octet_length(version.compiled_prompt) <= 16384
          AND version.compiled_prompt LIKE '%Вечер на диване%Собрали солёные снеки для перекуса%'
          AND version.compiled_prompt LIKE '%Диванный вечер%Собрали чипсы и сухарики%'
          AND version.compiled_prompt LIKE '%Важная мелочь%Женские прокладки%'
          AND version.compiled_prompt LIKE '%Всё к столу%наборы ингредиентов для блюд%'
          AND version.compiled_prompt LIKE '%поле score должно быть последним%'
    ) THEN
        RAISE EXCEPTION 'Part-coherence calibrated successor failed integrity checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v651$;
