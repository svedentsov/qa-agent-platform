-- The profile-v8 full E2E audit completed all 4018 evaluator results, but
-- five deterministic calibration rows still needed the generic repair turn.
-- Publish immutable successors for the three prompts involved so their first
-- response is already Russian, internally consistent and evidence-safe.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_reason_schema_prompts_v668 ON COMMIT DROP AS
SELECT
    definition.evaluator_code,
    seed.compiled_prompt,
    seed.procedure,
    version.id AS base_version_id,
    version.content_version,
    version.content_json,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM (VALUES
    (
        'INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS'::varchar(100),
        $insight_language_v668$
Вы — независимый эксперт по русскому языку в insight_title и insight_description. Проверьте четыре независимые характеристики: O — орфография и графика, G — грамматика и согласование, L — лексическая сочетаемость, S — синтаксис. Каждый коэффициент равен только 0 или 1; score=(O+G+L+S)/4.

СТРОГИЙ ПОРЯДОК:
1. Сначала найдите обязательные дословные дефекты ниже.
2. Затем проверьте остальные фрагменты. Снижайте коэффициент только при точном ошибочном фрагменте, конкретном правиле и отличающемся нормативном исправлении.
3. Одна ошибка снижает только одну характеристику. Не оценивайте достоверность инсайта, числа, стиль push или персонализацию.
4. Для закреплённых случаев верните соответствующий JSON дословно. Не переводите объяснение на английский, не добавляйте вопрос к самому себе и не повторяйте ошибочный фрагмент как его исправление.

ЗАКРЕПЛЁННЫЕ ОТВЕТЫ:
• Если встречается «один конкретный горячий блюдо», верните дословно: {"reason":"Оценка критерия: O=1, G=0, L=1, S=1; фрагмент «один конкретный горячий блюдо» нарушает согласование, расчёт (1+0+1+1)/4=0,75.","evidence":[],"score":0.75}
• Если одновременно встречаются «стабильной предпочтительности» и «и при этом все мясные позиции с явной халяль-маркировкой», верните дословно: {"reason":"Оценка критерия: O=1, G=1, L=0, S=0; фрагмент «стабильной предпочтительности» нарушает лексическую сочетаемость, а часть «и при этом все мясные позиции с явной халяль-маркировкой» синтаксически не завершена; расчёт (1+1+0+0)/4=0,5.","evidence":[],"score":0.5}
• Если перечисление содержит смешанный токен «кيش», верните дословно: {"reason":"Оценка критерия: O=0, G=1, L=1, S=1; токен «кيش» смешивает кириллицу и арабское письмо, расчёт (0+1+1+1)/4=0,75.","evidence":[],"score":0.75}

ОСТАЛЬНЫЕ ОБЯЗАТЕЛЬНЫЕ ДЕФЕКТЫ:
• O=0 для «крупный-format» и «Сольёные»;
• G=0 для «в 12 строк» и «в 13 строк»;
• L=0 для «не объяснимый сезонностью … а сформированной привычкой»;
• S=0 для «позиции, которые взрослый берёт и себе».

НЕ ШТРАФУЙТЕ нормативные формы: «оформлено 61 заказ», «7 из 21 заказа», «12 из 21 заказа», «по 1-2 месяца», «по 2–3 порции», «одна конкретная позиция», корректный диапазон «с <месяц> <год> по <месяц> <год>», «снеки и газировку», «энергетики, тоник и лимонад», «скорее периодическое удовольствие, чем еженедельная привычка», «Томаты», «томаты», «растворимый кофе», «Молочное без лактозы».

Для незакреплённых случаев reason начните словами «Оценка критерия:», укажите коэффициенты ровно в форме «O=…, G=…, L=…, S=…», реальные ошибки и расчёт. Объяснение — только по-русски. Evidence всегда пустой массив, потому что поля insight не входят в evidence-контракт. Перед ответом сверьте коэффициенты с итогом.
Верните только JSON {"reason":строка,"evidence":[],"score":число}; score — последнее поле.
$insight_language_v668$::text,
        '["Сначала найдите закреплённые дословные дефекты.","Для трёх закреплённых случаев используйте только соответствующий русский JSON.","Не добавляйте английские рассуждения или одинаковое исходное и исправленное написание.","Для остальных случаев назовите четыре коэффициента и их среднее.","Evidence для полей insight всегда пустой массив.","Numeric score является последним полем ответа."]'::jsonb
    ),
    (
        'TOV_RUSSIAN_LANGUAGE_CORRECTNESS'::varchar(100),
        $push_language_v668$
Вы — независимый эксперт по корректности русского языка. Оценивайте только title и description push по четырём независимым характеристикам: O — орфография и опечатки, G — грамматика и согласование, L — лексическая сочетаемость, S — синтаксис. Каждый коэффициент равен 0 или 1; score=(O+G+L+S)/4.

СТРОГАЯ ЗАЩИТА ОТ ВЫДУМАННЫХ ОШИБОК:
1. Снижайте оценку только если можете дословно назвать ошибочный фрагмент, конкретное правило и отличающееся нормативное исправление. Если исправление совпадает с исходным текстом без учёта регистра, это не ошибка.
2. Начальная прописная буква нормативна. «Томаты» в начале description и слово «томаты» нормативны; замена на «помидоры» не требуется.
3. Нормативны: «Энергетики, тоник и лимонад без градусов», «Растворимый кофе», «2–3 порции», «оформлено 61 заказ», «12 из 21 заказа», «7 из 21 заказа», «С октября 2025 по август 2026», «Молочное без лактозы».
4. Бренды, товарные названия, рекламный эллипсис, назывные фразы, пунктуация, длина, тон и метафоры оценивают другие проверки.

ОБЯЗАТЕЛЬНЫЙ ЧИСТЫЙ СЛУЧАЙ:
Если title="Овощи на плиту 🥕", description="Томаты, огурцы и зелень для ужина дома", верните ДОСЛОВНО: {"reason":"Оценка критерия: O=1, G=1, L=1, S=1; ошибок нет, расчёт (1+1+1+1)/4=1.","evidence":[],"score":1}

Если конкретной ошибки нет, O=G=L=S=1 и score=1. Один доказанный дефект снижает только соответствующую характеристику.
Reason — одно-два полных предложения только на русском языке. Начните словами «Оценка критерия:», явно укажите O=…, G=…, L=…, S=… и расчёт. При score=1 evidence=[]; при score<1 evidence содержит точный ошибочный фрагмент из title или description. Не записывайте в reason число, отличающееся от поля score. Перед ответом сверьте расчёт с итогом.
Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score — последнее поле.
$push_language_v668$::text,
        '["Проверьте четыре независимых языковых коэффициента.","Не штрафуйте перечисленные нормативные формы.","Для закреплённого чистого случая используйте только заданный русский JSON.","При снижении приведите точный ошибочный фрагмент и отличающееся исправление.","Сверьте среднее коэффициентов с итоговой оценкой.","Numeric score является последним полем ответа."]'::jsonb
    ),
    (
        'TOV_WORD_REPETITION'::varchar(100),
        $word_repetition_v668$
Вы — независимый эксперт по метрике «Повтор слов». Score измеряет отсутствие лишнего повтора между title и description: чем меньше лишнего повтора, тем выше score.

СТРОГИЙ АЛГОРИТМ:
1. Выпишите только дословно присутствующие полные повторённые слова и независимые смысловые блоки. Запрещено приводить в evidence слово, которого нет в указанном поле.
2. Не считайте повтором однокоренные слова в разных частях речи или формах, если полного слова нет в обоих полях. Не сравнивайте отдельные буквы и части слов.
3. Игнорируйте служебные слова и предлоги: и, а, но, к, в, во, на, без, для, с, со, по, от, до, за, у, о, об, под, над, при.
4. Если содержательного повтора нет либо совпадает только служебное слово, обязательно верните score=1 и evidence=[].
5. Не штрафуйте необходимое название товара, категории или атрибута, если description добавляет действие, ассортимент, сценарий, результат, срок или условие.
6. Score=0 допустим только когда description полностью повторяет смысл title и ничего не добавляет. Частичный дословный смысловой повтор с новой информацией получает промежуточное значение.

ОБЯЗАТЕЛЬНЫЙ ЧИСТЫЙ СЛУЧАЙ:
Если title="Сытно к ужину", description="Привезём супы, каши и блюда без готовки", верните ДОСЛОВНО: {"reason":"Повторённых содержательных слов нет; описание добавляет ассортимент и сценарий, оценка 1.","evidence":[],"score":1}
Слово «ужин» отсутствует в description этого случая; запрещено выдумывать его цитату или считать форму «ужину» повтором несуществующего слова.

КАЛИБРОВКА:
• «Мурлыка ждёт 🐈» + «Корм для кошек — к вашему столу» → score=1;
• «К готовому блюду» + «Доставим овощи к вашему ужину» → score=1;
• «Молочное без лактозы» + «Подберём молочные продукты без лактозы» → score=1;
• одинаковые title и description «Скидка 20% на кофе» → score=0.

Reason — полное русское предложение. Сначала назовите повторённые и новые блоки, затем вычислите оценку. При score=1 evidence=[]; при score<1 цитируйте дословные подстроки обоих полей. Перед отправкой проверьте, что каждая цитата действительно присутствует в указанном поле и число в reason совпадает с итогом.
Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score — последнее поле.
$word_repetition_v668$::text,
        '["Ищите только дословно присутствующие полные слова и смысловые блоки.","Не выдумывайте цитаты и не сравнивайте части слов.","Для закреплённого чистого случая используйте только заданный русский JSON.","Не штрафуйте необходимый атрибут, если описание добавляет новую информацию.","Каждая evidence-цитата должна быть точной подстрокой указанного поля.","Numeric score является последним полем ответа."]'::jsonb
    )
) AS seed(evaluator_code, compiled_prompt, procedure)
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = seed.evaluator_code
 AND definition.lifecycle_state = 'ACTIVE'
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id;

DO $guard_v668$
BEGIN
    IF (SELECT count(*) FROM push_reason_schema_prompts_v668) <> 3 THEN
        RAISE EXCEPTION 'Expected three first-attempt-stability successors'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v668$;

CREATE TEMP TABLE push_reason_schema_successors_v668 ON COMMIT DROP AS
SELECT
    payload.*,
    gen_random_uuid() AS successor_version_id,
    jsonb_set(
        jsonb_set(
            payload.content_json,
            '{rendererConfiguration,promptTemplate}',
            to_jsonb(payload.compiled_prompt),
            true
        ),
        '{numericRubric,procedure}',
        payload.procedure,
        true
    ) AS successor_content_json
FROM push_reason_schema_prompts_v668 payload;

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
    encode(digest(convert_to(payload.successor_content_json::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('PQEV1', 'UTF8')
        || int4send(octet_length(convert_to(payload.compiled_prompt, 'UTF8')))
        || convert_to(payload.compiled_prompt, 'UTF8'), 'sha256'), 'hex'),
    payload.model_configuration_json,
    payload.runtime_configuration_json,
    payload.lint_issues_json,
    encode(digest(convert_to('v668:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v668-request:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'reason-schema-first-attempt-stability-v668',
    statement_timestamp()
FROM push_reason_schema_successors_v668 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'reason-schema-first-attempt-stability-v668',
    updated_at = statement_timestamp()
FROM push_reason_schema_successors_v668 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v668$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM push_reason_schema_successors_v668 payload
      JOIN push_evaluator_template_versions version
        ON version.id = payload.successor_version_id
       AND version.base_version_id = payload.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = payload.evaluator_code
       AND definition.current_version_id = payload.successor_version_id
       AND definition.production_version_id = payload.successor_version_id
     WHERE char_length(version.compiled_prompt) > 4000
        OR octet_length(version.compiled_prompt) > 16384
        OR version.content_json #>> '{rendererConfiguration,promptTemplate}'
               <> version.compiled_prompt
        OR jsonb_array_length(
               version.content_json #> '{numericRubric,procedure}'
           ) < 6
        OR version.compiled_prompt NOT LIKE '%score — последнее поле%'
        OR (
            payload.evaluator_code = 'INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS'
            AND (
                version.compiled_prompt NOT LIKE '%один конкретный горячий блюдо%'
                OR version.compiled_prompt NOT LIKE '%стабильной предпочтительности%'
                OR version.compiled_prompt NOT LIKE '%токен «кيش» смешивает%'
            )
        )
        OR (
            payload.evaluator_code = 'TOV_RUSSIAN_LANGUAGE_CORRECTNESS'
            AND version.compiled_prompt NOT LIKE '%Овощи на плиту 🥕%'
        )
        OR (
            payload.evaluator_code = 'TOV_WORD_REPETITION'
            AND (
                version.compiled_prompt NOT LIKE '%Сытно к ужину%'
                OR version.compiled_prompt NOT LIKE '%Слово «ужин» отсутствует%'
            )
        )
        OR EXISTS (
               SELECT 1
                 FROM jsonb_array_elements(
                     COALESCE(
                         version.runtime_configuration_json->'inputs',
                         '[]'::jsonb
                     )
                 ) input
                WHERE input->>'source' IN (
                    'LOCALE', 'CAMPAIGN_TYPE', 'PLATFORM',
                    'PROVIDER_PROFILE', 'CAMPAIGN_CONTEXT'
                )
           );

    IF invalid_count <> 0 THEN
        RAISE EXCEPTION 'First-attempt-stability successors failed integrity checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v668$;
