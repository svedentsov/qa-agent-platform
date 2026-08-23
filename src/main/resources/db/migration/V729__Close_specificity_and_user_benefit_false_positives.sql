-- The v31 content audit confirmed systematic false positives in two editorial
-- owners. Publish only immutable prompt successors; definition copy, model,
-- runtime and applicability contracts remain unchanged.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE editorial_false_positive_seed_v729 (
    evaluator_code varchar(120) PRIMARY KEY,
    minimum_base_version integer NOT NULL,
    audited_base_version integer NOT NULL,
    source_clause_id varchar(180) NOT NULL,
    compiled_prompt text NOT NULL
) ON COMMIT DROP;

INSERT INTO editorial_false_positive_seed_v729 VALUES
(
    'TOV_MESSAGE_SPECIFICITY',
    3,
    3,
    'SAMOKAT-20260829-MESSAGE-SPECIFICITY-DECISION-TABLE',
    $specificity_v729$ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. Выполните только TOV_MESSAGE_SPECIFICITY по текущим title и description. Не проверяйте правдивость, пользу, грамматику, тон, персонализацию или соответствие справочнику.

Цель: определить, содержит ли сообщение помимо темы хотя бы один конкретный содержательный признак. Призыв к действию не обязателен. Достаточен любой один явно названный признак: действие пользователя; действие сервиса или доставка; выбор; условие; отличительная деталь товара; заявленный результат; сценарий использования; конкретное состояние сервиса, включая «уже в приложении».

ОБЯЗАТЕЛЬНЫЙ ЧЕК-ЛИСТ ПЕРЕД ОЦЕНКОЙ
1. Выпишите дословно названный предмет или тему.
2. Отдельно проверьте и зафиксируйте ДА/НЕТ для каждого класса: действие; выбор или условие; результат; состояние сервиса; отличительная деталь; сценарий.
3. Формы существительных тоже считаются: «доставка от 15 минут» является доставкой и условием времени. Формы состояния тоже считаются: «уже в приложении» является конкретным состоянием сервиса.
4. «Поддерживает нормальную работу», «снижает риск» и «укрепляет» являются заявленными результатами. Здесь запрещено проверять их истинность.
5. «Нет добавленного сахара» и «без сахара» являются отличительными деталями. «Для жарки», «для гриля», «для завтрака» и «подходит для ...» являются сценариями.
6. Если класс отмечен ДА, reason обязан назвать найденный класс или его цитату. Запрещено утверждать, что этот класс отсутствует. Не заменяйте критерий требованием призыва к действию.

ЗАКРЫТАЯ ТАБЛИЦА РЕШЕНИЙ; примените первую подходящую строку:
А. Тема ясна и найден хотя бы один класс из чек-листа — сообщение конкретно. При отсутствии иной неоднозначности score=1 и evidence=[].
Б. Класс найден, но его предмет заметно неоднозначен — score от 0.75 до 0.89; evidence содержит точную неоднозначную цитату.
В. Названы только предмет, категория, перечень или повод, а все шесть классов получили НЕТ — score от 0.55 до 0.74; evidence содержит точную цитату, которой ограничивается сообщение.
Г. Неясны и тема, и содержательные признаки — score от 0 до 0.54; evidence содержит точную проблемную цитату.
Нельзя применять В или Г, если хотя бы один класс получил ДА.

ОБЯЗАТЕЛЬНЫЕ ЯКОРЯ ИЗ АУДИТА
• «Доставка от 15 минут» / «Продукты уже в приложении»: доставка, условие времени и состояние сервиса присутствуют; запрещено писать об отсутствии действия, условия, состояния или детали; score=1.
• «Поддержка иммунитета» / «Витамин Д поддерживает нормальную работу иммунной системы»: результат присутствует; score=1.
• «Йогурт от простуды» / «Йогурт снижает риск простуды»: результат присутствует; score=1.
• «Полезный йогурт» / «Йогурт укрепляет иммунитет и снижает риск простуды»: два результата присутствуют; score=1.
• «Йогурт без сахара» / «В этом йогурте нет добавленного сахара»: отличительная деталь присутствует; score=1.
• «Овощная смесь для жарки» / «Эта овощная смесь подходит для жарки»: сценарий присутствует; score=1.
• «Краковская колбаса» / «Краковская колбаса уже в приложении»: состояние сервиса присутствует; score=1.
• «Краковская колбаса для гриля» / «Краковская колбаса подходит для гриля»: сценарий присутствует; score=1.
• «Йогурт без сахара для завтрака» / «Йогурт без сахара подходит для завтрака»: отличительная деталь и сценарий присутствуют; score=1.

Reason — одно полное предложение минимум из шести русских слов, без латинских слов, кодов и технических названий полей. При score<1 evidence содержит одну или две неповторяющиеся точные непрерывные цитаты только из title или description. Копируйте quote посимвольно, сохраняя регистр, е/ё, пробелы и пунктуацию; occurrence=1, если эта точная цитата встречается в поле один раз. При score=1 evidence=[]. Верните только JSON с полями reason, evidence, score именно в этом порядке; score вычислите и запишите последним.$specificity_v729$
),
(
    'TOV_USER_BENEFIT',
    17,
    61,
    'SAMOKAT-20260829-USER-BENEFIT-DECISION-TABLE',
    $benefit_v729$ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. Выполните только TOV_USER_BENEFIT по текущим title и description. Оценивайте прямо названную пользовательскую пользу, не проверяя истинность фактов, медицинских утверждений или данных справочника.

ОБЯЗАТЕЛЬНЫЙ ЧЕК-ЛИСТ ПЕРЕД ОЦЕНКОЙ
1. Найдите и дословно зафиксируйте каждый канал: полезный результат; экономия или удобство; выбор; доставка или готовность; сценарий использования; только товар или категория; только внутренний факт компании.
2. «Укрепляет иммунитет» и «снижает риск простуды» являются явно заявленными полезными результатами независимо от их истинности.
3. «Нет добавленного сахара» является отличительной деталью, помогающей пользователю сделать выбор; это не просто название товара и не доказательство пользы здоровью.
4. «Подходит для жарки» и «для жарки» являются понятным сценарием использования; это не просто название товара.
5. Reason обязан назвать найденный канал. Запрещено говорить «товар без явного результата», если текст прямо называет результат, и запрещено сводить выбор или сценарий к одному товару.

ЗАКРЫТАЯ ТАБЛИЦА РЕШЕНИЙ; примените первую подходящую строку:
А. Есть явно названный полезный результат, экономия времени, денег или усилий либо прямо решённая задача — score от 0.90 до 1.
Б. Результата нет, но есть выбор, понятный сценарий, доставка, готовность или ограниченное удобство — score от 0.65 до 0.89.
В. Есть только товар, категория или перечень без результата и сценария — score от 0.30 до 0.64.
Г. Есть только внутренний факт компании либо непонятное предложение без пользовательской цели — score от 0 до 0.29.
Нельзя применять В или Г при найденном результате, выборе или сценарии. Не повышайте сценарий до строки А без отдельно названного результата.

ОБЯЗАТЕЛЬНЫЕ ЯКОРЯ ИЗ АУДИТА
• title="Полезный йогурт", description="Йогурт укрепляет иммунитет и снижает риск простуды" — два явных результата; reason="Сообщение прямо называет два полезных результата для пользователя.", evidence=[{"field":"description","quote":"Йогурт укрепляет иммунитет и снижает риск простуды","occurrence":1}], score=0.95. Допустимый диапазон только 0.90–1.
• title="Йогурт без сахара", description="В этом йогурте нет добавленного сахара" — деталь помогает выбору; reason="Отличительная деталь помогает пользователю выбрать подходящий товар.", evidence=[{"field":"description","quote":"нет добавленного сахара","occurrence":1}], score=0.75. Допустимый диапазон только 0.65–0.89.
• title="Овощная смесь для жарки", description="Эта овощная смесь подходит для жарки" — понятный сценарий; reason="Сообщение прямо называет понятный сценарий использования продукта.", evidence=[{"field":"description","quote":"подходит для жарки","occurrence":1}], score=0.78. Допустимый диапазон только 0.65–0.89.

Reason — одно полное предложение минимум из шести русских слов, без латинских слов, кодов, чисел и технических названий полей. При score<1 evidence обязательно непуст и содержит одну или две точные непрерывные цитаты только из title или description. Копируйте quote посимвольно, сохраняя регистр, е/ё, пробелы и пунктуацию; occurrence=1, если эта точная цитата встречается в поле один раз. При score=1 evidence=[]. Верните только JSON с полями reason, evidence, score именно в этом порядке; score вычислите и запишите последним.$benefit_v729$
);

CREATE TEMP TABLE editorial_false_positive_unaffected_v729 ON COMMIT DROP AS
SELECT evaluator_code, current_version_id, production_version_id,
       definition_revision
  FROM push_evaluator_template_definitions
 WHERE evaluator_code NOT IN (
     'TOV_MESSAGE_SPECIFICITY', 'TOV_USER_BENEFIT'
 );

CREATE TEMP TABLE editorial_false_positive_base_v729 ON COMMIT DROP AS
SELECT
    seed.*,
    definition.current_version_id AS base_version_id,
    definition.definition_revision AS base_definition_revision,
    definition.family_code AS base_family_code,
    definition.label AS base_label,
    definition.description AS base_description,
    definition.lifecycle_state AS base_lifecycle_state,
    definition.idempotency_key_hash AS base_definition_idempotency_key_hash,
    definition.request_fingerprint AS base_definition_request_fingerprint,
    definition.created_by AS base_definition_created_by,
    definition.created_at AS base_definition_created_at,
    version.content_version,
    version.version_number AS base_version_number,
    version.content_json,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM editorial_false_positive_seed_v729 seed
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = seed.evaluator_code
 AND definition.lifecycle_state = 'ACTIVE'
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id;

DO $base_guard_v729$
DECLARE
    actual_count integer;
    invalid_rows text;
    head_rows text;
BEGIN
    SELECT count(*) INTO actual_count
      FROM editorial_false_positive_base_v729;

    SELECT string_agg(
               source.evaluator_code || ':owner=' || coalesce(
                   source.content_json #>>
                       '{sourceTrace,contributionOwner}', '<null>'
               ) || ',renderer=' || coalesce(
                   (source.content_json #>>
                       '{rendererConfiguration,promptTemplate}' IS NOT NULL)::text,
                   '<null>'
               ) || ',mode=' || coalesce(
                   source.runtime_configuration_json #>>
                       '{output,scoreScale,mode}', '<null>'
               ),
               '; ' ORDER BY source.evaluator_code
           )
      INTO invalid_rows
     FROM editorial_false_positive_base_v729 source
     WHERE source.minimum_base_version > source.audited_base_version
        OR source.base_version_number < source.minimum_base_version
        OR source.content_json #>>
               '{sourceTrace,contributionOwner}' <>
               source.evaluator_code
        OR source.content_json #>>
               '{rendererConfiguration,promptTemplate}' IS NULL
        OR source.runtime_configuration_json #>>
               '{output,scoreScale,mode}' <> 'CONTINUOUS';

    SELECT string_agg(
               definition.evaluator_code || ':version=' ||
                   version.version_number,
               '; ' ORDER BY definition.evaluator_code
           )
      INTO head_rows
      FROM push_evaluator_template_definitions definition
      JOIN push_evaluator_template_versions version
        ON version.id = definition.current_version_id
       AND version.id = definition.production_version_id
     WHERE definition.evaluator_code IN (
         'TOV_MESSAGE_SPECIFICITY', 'TOV_USER_BENEFIT'
     );

    IF actual_count <> 2 OR invalid_rows IS NOT NULL THEN
        RAISE EXCEPTION
            'Unexpected specificity/benefit base before V729: count=%, heads=%, invalid=%',
            actual_count, coalesce(head_rows, '<none>'),
            coalesce(invalid_rows, '<none>')
            USING ERRCODE = '23514';
    END IF;
END
$base_guard_v729$;

CREATE TEMP TABLE editorial_false_positive_payload_v729 ON COMMIT DROP AS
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
        '{sourceTrace,sourceClauseIds}',
        coalesce(
            source.content_json #> '{sourceTrace,sourceClauseIds}',
            '[]'::jsonb
        ) || jsonb_build_array(source.source_clause_id),
        true
    ) AS successor_content_json
FROM editorial_false_positive_base_v729 source;

DO $payload_guard_v729$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM editorial_false_positive_payload_v729 source
         WHERE octet_length(convert_to(source.compiled_prompt, 'UTF8')) + 9 > 16384
            OR source.compiled_prompt NOT LIKE '%ОБЯЗАТЕЛЬНЫЙ ЧЕК-ЛИСТ%'
            OR source.compiled_prompt NOT LIKE '%ЗАКРЫТАЯ ТАБЛИЦА РЕШЕНИЙ%'
            OR source.compiled_prompt NOT LIKE
                  '%JSON с полями reason, evidence, score именно в этом порядке%score вычислите и запишите последним%'
            OR source.successor_content_json #>>
                  '{rendererConfiguration,promptTemplate}' <>
                  source.compiled_prompt
            OR source.successor_content_json #> '{applicability}' IS DISTINCT FROM
                  source.content_json #> '{applicability}'
            OR NOT (
                source.successor_content_json #> '{sourceTrace,sourceClauseIds}'
            ) ? source.source_clause_id
    ) THEN
        RAISE EXCEPTION 'V729 prompt successor construction failed'
            USING ERRCODE = '23514';
    END IF;
END
$payload_guard_v729$;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT
    source.successor_version_id,
    source.evaluator_code,
    source.base_version_number + 1,
    source.base_version_id,
    source.content_version,
    source.successor_content_json,
    source.compiled_prompt,
    encode(digest(convert_to(
        source.successor_content_json::text, 'UTF8'
    ), 'sha256'), 'hex'),
    encode(digest(
        convert_to('PQEV1', 'UTF8')
        || int4send(octet_length(convert_to(source.compiled_prompt, 'UTF8')))
        || convert_to(source.compiled_prompt, 'UTF8'),
        'sha256'
    ), 'hex'),
    source.model_configuration_json,
    source.runtime_configuration_json,
    source.lint_issues_json,
    encode(digest(convert_to(
        'v729:' || source.evaluator_code || ':'
            || source.successor_version_id::text,
        'UTF8'
    ), 'sha256'), 'hex'),
    encode(digest(convert_to(
        'v729-request:' || source.evaluator_code || ':'
            || source.successor_version_id::text,
        'UTF8'
    ), 'sha256'), 'hex'),
    'specificity-benefit-false-positive-v729',
    statement_timestamp()
FROM editorial_false_positive_payload_v729 source;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'specificity-benefit-false-positive-v729',
    updated_at = statement_timestamp()
FROM editorial_false_positive_payload_v729 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id
  AND definition.definition_revision = source.base_definition_revision;

DO $verify_v729$
BEGIN
    IF (SELECT count(*) FROM editorial_false_positive_payload_v729) <> 2
       OR EXISTS (
            SELECT 1
              FROM editorial_false_positive_payload_v729 source
              JOIN push_evaluator_template_versions version
                ON version.id = source.successor_version_id
               AND version.base_version_id = source.base_version_id
              JOIN push_evaluator_template_definitions definition
                ON definition.evaluator_code = source.evaluator_code
             WHERE version.version_number <> source.base_version_number + 1
                OR version.compiled_prompt <> source.compiled_prompt
                OR version.content_json #>>
                      '{rendererConfiguration,promptTemplate}' <>
                      version.compiled_prompt
                OR version.model_configuration_json IS DISTINCT FROM
                      source.model_configuration_json
                OR version.runtime_configuration_json IS DISTINCT FROM
                      source.runtime_configuration_json
                OR version.content_json #> '{applicability}' IS DISTINCT FROM
                      source.content_json #> '{applicability}'
                OR version.content_digest <> encode(digest(convert_to(
                      version.content_json::text, 'UTF8'
                   ), 'sha256'), 'hex')
                OR definition.current_version_id <> source.successor_version_id
                OR definition.production_version_id <> source.successor_version_id
                OR definition.family_code <> source.base_family_code
                OR definition.label <> source.base_label
                OR definition.description <> source.base_description
                OR definition.lifecycle_state <> source.base_lifecycle_state
                OR definition.idempotency_key_hash <>
                      source.base_definition_idempotency_key_hash
                OR definition.request_fingerprint <>
                      source.base_definition_request_fingerprint
                OR definition.created_by <> source.base_definition_created_by
                OR definition.created_at <> source.base_definition_created_at
       )
       OR EXISTS (
            SELECT 1
              FROM editorial_false_positive_unaffected_v729 snapshot
              JOIN push_evaluator_template_definitions definition
                USING (evaluator_code)
             WHERE definition.current_version_id <> snapshot.current_version_id
                OR definition.production_version_id <>
                      snapshot.production_version_id
                OR definition.definition_revision <> snapshot.definition_revision
       ) THEN
        RAISE EXCEPTION 'V729 specificity/benefit verification failed'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v729$;
