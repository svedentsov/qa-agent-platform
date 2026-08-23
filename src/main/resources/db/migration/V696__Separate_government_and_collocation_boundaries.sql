-- Extended owner-isolation calibration found two remaining overlaps in the
-- split Russian-language evaluators:
--   1. COLLOCATION could claim a pure case-government defect;
--   2. GOVERNMENT could invent a correction identical to the source form.
-- Publish immutable successors only for those two owners. The other three
-- split evaluators remain byte-for-byte unchanged.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE russian_language_boundary_prompts_v696 (
    evaluator_code varchar(100) PRIMARY KEY,
    compiled_prompt text NOT NULL
) ON COMMIT DROP;

INSERT INTO russian_language_boundary_prompts_v696 VALUES
(
    'TOV_RUSSIAN_GOVERNMENT',
    $government_prompt_v696$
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

Алгоритм: (1) скопируйте конструкцию вместе с управляющим словом или предлогом; (2) назовите требуемое управление; (3) проверьте фактическое окончание; (4) дайте отличающуюся нормативную замену; (5) посимвольно сравните исходную конструкцию и замену; (6) если замена совпадает с исходником либо дефект принадлежит другому типу, обязательно верните score=1.

ЖЁСТКИЙ СТОП: score<1 запрещён, если предложенная нормативная замена после удаления кавычек и лишних пробелов совпадает с исходной цитатой. Нельзя утверждать, что уже существующую форму нужно заменить на неё же. Сначала докажите, какая конкретно буква окончания или какой предлог изменится.

Контрпримеры, которые обязаны вернуть score=1:
- «Свежие таматы» — ORTHOGRAPHY;
- «Свежая овощи» — AGREEMENT;
- «Чтобы вкусный ужин» — SYNTAX;
- «Шумный вкус» — COLLOCATION.
После «для» формы родительного падежа «для ужина», «для завтрака», «для отдыха» и «для свежего салата» нормативны. Окончания -а/-я у существительного мужского рода после «для» часто уже выражают требуемый родительный падеж: их нельзя исправлять на ту же форму. Формула «от N минут» принадлежит проверке фактов/редполитики и здесь даёт score=1.
Конструкция «Томаты к ужину» нормативна: «к ужину» уже стоит в требуемом дательном падеже, а число слова «Томаты» нельзя менять в этой проверке; score=1.

Шкала: 1 — управление нормативно; 0,80…0,94 — пограничная шероховатость; 0,55…0,79 — одна явная ошибка; 0,20…0,54 — несколько ошибок; 0…0,19 — управление мешает пониманию.

GOOD: «Продукты для свежего салата» — score=1.
BAD: «Выбор для пикник» — reason: «После предлога „для“ требуется родительный падеж: „для пикник“ нужно заменить на „для пикника“.», score около 0,60.

Reason — всегда полное предложение только по-русски. Никогда не пишите в reason код типа GOVERNMENT/OTHER, число, «score=1», общий текст «нарушения обнаружены» или английский текст. При score=1 используйте фразу «Нарушений падежного управления не обнаружено.» и evidence=[]. При score<1 укажите точную исходную конструкцию, требуемый падеж и отличающуюся замену; evidence содержит исходную конструкцию. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$government_prompt_v696$
),
(
    'TOV_RUSSIAN_COLLOCATION',
    $collocation_prompt_v696$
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

Алгоритм: (1) убедитесь, что оба слова сами по себе написаны и оформлены нормативно; (2) скопируйте точное сочетание; (3) объясните несовместимость значений; (4) дайте минимальную отличающуюся замену с тем же смыслом; (5) проверьте, что замена меняет выбранное слово или идиому, а не только окончание, падеж либо предлог; (6) если дефект относится к буквам, грамматике, управлению или структуре, верните score=1.

ЖЁСТКИЙ СТОП: если объяснение снижения содержит слова «падеж», «предлог», «окончание», «род», «число», «согласование», «подлежащее», «сказуемое», «буква» или «орфография», это не лексическая сочетаемость — верните score=1 и evidence=[]. Если предлагаемая правка лишь изменяет окончание того же слова или предлог, это GOVERNMENT/AGREEMENT, а не COLLOCATION.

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
$collocation_prompt_v696$
);

CREATE TEMP TABLE russian_language_boundary_bases_v696 ON COMMIT DROP AS
SELECT
    seed.evaluator_code,
    seed.compiled_prompt,
    version.id AS base_version_id,
    version.version_number,
    version.content_version,
    version.content_json,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM russian_language_boundary_prompts_v696 seed
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = seed.evaluator_code
 AND definition.lifecycle_state = 'ACTIVE'
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id;

DO $guard_v696$
BEGIN
    IF (SELECT count(*) FROM russian_language_boundary_bases_v696) <> 2
       OR EXISTS (
            SELECT 1
            FROM russian_language_boundary_bases_v696
            WHERE version_number <> 3
               OR jsonb_array_length(
                    content_json #> '{sourceTrace,sourceDigests}'
                  ) <> 3
               OR char_length(compiled_prompt) > 3000
       ) THEN
        RAISE EXCEPTION 'Unexpected language boundary base before V696'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v696$;

CREATE TEMP TABLE russian_language_boundary_successors_v696
ON COMMIT DROP AS
SELECT
    source.*,
    gen_random_uuid() AS successor_version_id,
    jsonb_set(
        jsonb_set(
            jsonb_set(
                source.content_json,
                '{rendererConfiguration,promptTemplate}',
                to_jsonb(source.compiled_prompt),
                true
            ),
            '{sourceTrace,sourceClauseIds}',
            (source.content_json #> '{sourceTrace,sourceClauseIds}')
                || jsonb_build_array(
                    'SAMOKAT-20260827-RUSSIAN-OWNER-BOUNDARY-CALIBRATION-V2'
                ),
            true
        ),
        '{sourceTrace,scopeStatement}',
        to_jsonb(
            'Управление и лексическая сочетаемость являются независимыми '
            || 'владельцами: падежная или предложная правка не может снижать '
            || 'сочетаемость, а совпадающая с источником правка не является '
            || 'доказательством ошибки управления.'::text
        ),
        true
    ) AS successor_content_json
FROM russian_language_boundary_bases_v696 source;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT
    successor_version_id,
    evaluator_code,
    4,
    base_version_id,
    content_version,
    successor_content_json,
    compiled_prompt,
    encode(
        digest(convert_to(successor_content_json::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    encode(
        digest(
            convert_to('PQEV1', 'UTF8')
            || int4send(octet_length(convert_to(compiled_prompt, 'UTF8')))
            || convert_to(compiled_prompt, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    model_configuration_json,
    runtime_configuration_json,
    lint_issues_json,
    encode(
        digest(convert_to('v696:' || successor_version_id::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    encode(
        digest(
            convert_to('v696-request:' || successor_version_id::text, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    'russian-language-boundary-calibration-v696',
    statement_timestamp()
FROM russian_language_boundary_successors_v696;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'russian-language-boundary-calibration-v696',
    updated_at = statement_timestamp()
FROM russian_language_boundary_successors_v696 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v696$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM russian_language_boundary_successors_v696 source
      JOIN push_evaluator_template_versions version
        ON version.id = source.successor_version_id
       AND version.base_version_id = source.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = source.evaluator_code
       AND definition.current_version_id = source.successor_version_id
       AND definition.production_version_id = source.successor_version_id
       AND definition.lifecycle_state = 'ACTIVE'
     WHERE version.version_number <> 4
        OR version.compiled_prompt <> source.compiled_prompt
        OR char_length(version.compiled_prompt) > 3000
        OR version.content_json #>> '{rendererConfiguration,promptTemplate}'
               <> version.compiled_prompt
        OR jsonb_array_length(
             version.content_json #> '{sourceTrace,sourceDigests}'
           ) <> 3
        OR NOT (version.content_json #> '{sourceTrace,sourceClauseIds}')
             ? 'SAMOKAT-20260827-RUSSIAN-OWNER-BOUNDARY-CALIBRATION-V2'
        OR version.compiled_prompt NOT LIKE '%score — последнее поле%'
        OR version.runtime_configuration_json #>>
               '{output,scoreScale,mode}' <> 'CONTINUOUS';

    IF invalid_count <> 0
       OR (SELECT count(*)
             FROM russian_language_boundary_successors_v696) <> 2 THEN
        RAISE EXCEPTION 'Language boundary calibration failed V696 checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v696$;
