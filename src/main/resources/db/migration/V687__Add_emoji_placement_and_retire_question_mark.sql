-- Samokat feedback from 2026-07-22 through 2026-08-25 proves two changes:
-- emoji position/punctuation needs an independent deterministic owner, while
-- a question mark by itself is not a quality defect. Historical versions and
-- audit results remain immutable.

CREATE OR REPLACE FUNCTION push_numeric_v2_runtime_eligible(runtime JSONB)
RETURNS BOOLEAN
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $$
DECLARE
    mechanism TEXT;
    scale JSONB;
    mode TEXT;
    deterministic JSONB;
    algorithm TEXT;
    full_score_max INTEGER;
    zero_score_min INTEGER;
BEGIN
    IF jsonb_typeof(runtime) <> 'object' THEN
        RETURN FALSE;
    END IF;
    mechanism := runtime ->> 'mechanism';
    IF mechanism NOT IN ('LLM', 'DETERMINISTIC') THEN
        RETURN FALSE;
    END IF;
    scale := runtime #> '{output,scoreScale}';
    mode := scale ->> 'mode';
    IF runtime ->> 'configurationVersion'
            <> 'push-configurable-evaluator-runtime-v2'
       OR runtime #>> '{output,schemaVersion}'
            <> 'configurable-evaluator-score-v2'
       OR scale ->> 'scaleVersion' <> 'push-evaluator-score-scale-v2'
       OR scale ->> 'direction' <> 'HIGHER_IS_BETTER'
       OR jsonb_typeof(scale -> 'anchors') <> 'array'
       OR jsonb_typeof(scale -> 'allowedValues') <> 'array'
       OR mode NOT IN ('BINARY', 'CONTINUOUS')
    THEN
        RETURN FALSE;
    END IF;

    deterministic := runtime -> 'deterministicConfiguration';
    IF mechanism = 'LLM' THEN
        IF deterministic IS NOT NULL AND deterministic <> 'null'::jsonb THEN
            RETURN FALSE;
        END IF;
    ELSE
        IF jsonb_typeof(deterministic) <> 'object'
           OR deterministic ->> 'configurationVersion'
                <> 'push-deterministic-evaluator-v1'
           OR deterministic ->> 'algorithm' NOT IN (
                'AGE_MARKER_ABSENT',
                'MAX_EMOJI_COUNT',
                'EMOJI_SPACING',
                'EMOJI_PLACEMENT',
                'FLAG_EMOJI_ABSENT',
                'KEYCAP_DIGIT_ABSENT',
                'QUESTION_MARK_ABSENT',
                'RAW_EXTERNAL_LINK_ABSENT',
                'DESCRIPTION_NOT_SHORTER_THAN_TITLE',
                'TITLE_CODE_POINT_LIMIT',
                'DESCRIPTION_CODE_POINT_LINEAR_LIMIT',
                'REFERENCE_CANONICAL_VALUE_FRACTION',
                'REFERENCE_UNQUOTED_MENTION_FRACTION',
                'DISCOUNT_CTA_FRACTION',
                'DISCOUNT_DIGIT_FRACTION',
                'DISCOUNT_TITLE_FRACTION',
                'REFERENCE_REPLACEMENT_FRACTION',
                'EMOJI_REFERENCE_COMPATIBILITY_FRACTION',
                'EMOJI_REFERENCE_PROHIBITION_FRACTION',
                'EXCLAMATION_CONTEXT_FRACTION',
                'HOLIDAY_DIRECT_MENTION_FRACTION',
                'SMALL_NUMBER_WORD_FRACTION',
                'LARGE_NUMBER_DIGIT_FRACTION',
                'OWN_BRAND_NAMING_FRACTION',
                'TITLE_PREFIX_STOP_WORD_FRACTION',
                'POLITE_SECOND_PERSON_FRACTION',
                'REFERENCE_PROHIBITION_FRACTION',
                'SUPERLATIVE_SUPPORT_FRACTION',
                'WORD_REPETITION_FRACTION',
                'POSITIONING_DELIVERY_FRACTION',
                'COURIER_NAMING_FRACTION',
                'DARKSTORE_TERMINOLOGY_FRACTION',
                'TYPOGRAPHIC_QUOTES_FRACTION',
                'PUNCTUATION_SPACING_FRACTION',
                'DASH_HYPHEN_FRACTION',
                'ORDINAL_NUMBER_FORMAT_FRACTION',
                'MONEY_FORMAT_FRACTION'
           )
           OR jsonb_typeof(deterministic -> 'parameters') <> 'object'
        THEN
            RETURN FALSE;
        END IF;
        algorithm := deterministic ->> 'algorithm';
        IF algorithm = 'DESCRIPTION_CODE_POINT_LINEAR_LIMIT' THEN
            IF mode <> 'CONTINUOUS'
               OR deterministic #>> '{parameters,fullScoreMax}'
                    !~ '^[0-9]+$'
               OR deterministic #>> '{parameters,zeroScoreMin}'
                    !~ '^[0-9]+$'
            THEN
                RETURN FALSE;
            END IF;
            full_score_max := (
                deterministic #>> '{parameters,fullScoreMax}'
            )::INTEGER;
            zero_score_min := (
                deterministic #>> '{parameters,zeroScoreMin}'
            )::INTEGER;
            IF zero_score_min <= full_score_max
               OR zero_score_min > 10000 THEN
                RETURN FALSE;
            END IF;
        ELSIF algorithm IN (
            'AGE_MARKER_ABSENT',
            'MAX_EMOJI_COUNT',
            'EMOJI_SPACING',
            'EMOJI_PLACEMENT',
            'FLAG_EMOJI_ABSENT',
            'KEYCAP_DIGIT_ABSENT',
            'QUESTION_MARK_ABSENT',
            'RAW_EXTERNAL_LINK_ABSENT',
            'DESCRIPTION_NOT_SHORTER_THAN_TITLE',
            'TITLE_CODE_POINT_LIMIT'
        ) THEN
            IF mode <> 'BINARY' THEN
                RETURN FALSE;
            END IF;
        ELSIF mode <> 'CONTINUOUS' THEN
            RETURN FALSE;
        END IF;
    END IF;

    IF mode = 'BINARY' THEN
        RETURN scale -> 'allowedValues' = '[0,1]'::jsonb
           AND jsonb_array_length(scale -> 'anchors') = 2
           AND scale #> '{anchors,0,value}' = '0'::jsonb
           AND scale #> '{anchors,1,value}' = '1'::jsonb;
    END IF;
    RETURN scale -> 'allowedValues' = '[]'::jsonb
       AND jsonb_array_length(scale -> 'anchors') >= 2
       AND scale #> '{anchors,0,value}' = '0'::jsonb
       AND scale #> ARRAY[
           'anchors',
           (jsonb_array_length(scale -> 'anchors') - 1)::TEXT,
           'value'
       ] = '1'::jsonb;
END
$$;

DO $eligibility_v687$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_evaluator_template_versions
         WHERE NOT push_numeric_v2_runtime_eligible(
             runtime_configuration_json
         )
    ) THEN
        RAISE EXCEPTION 'ineligible evaluator runtime survived V687';
    END IF;
END
$eligibility_v687$;

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

DO $precondition_v687$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_evaluator_template_definitions
         WHERE evaluator_code = 'TOV_EMOJI_PLACEMENT'
    ) THEN
        RAISE EXCEPTION 'TOV_EMOJI_PLACEMENT already exists before V687';
    END IF;
    IF NOT EXISTS (
        SELECT 1
          FROM push_evaluator_template_definitions
         WHERE evaluator_code = 'TOV_QUESTION_MARK'
    ) THEN
        RAISE EXCEPTION 'TOV_QUESTION_MARK is missing before V687';
    END IF;
END
$precondition_v687$;

CREATE TEMP TABLE emoji_placement_payload_v687 ON COMMIT DROP AS
SELECT
    gen_random_uuid() AS version_id,
    $prompt_v687$
TOV_EMOJI_PLACEMENT · Позиция эмодзи

Механизм: детерминированная бинарная проверка title и description.

Соответствие:
• эмодзи отсутствует; или
• все эмодзи образуют завершающую видимую последовательность поля;
• непосредственно перед завершающей последовательностью нет ?, !, точки, запятой, двоеточия или точки с запятой.

Нарушение:
• после эмодзи есть обычный текст; или
• эмодзи стоит в начале/середине поля, за ним следует текст; или
• перед завершающим эмодзи стоит один из запрещённых знаков препинания.

Не учитывать: количество и класс эмодзи, смысловую уместность и наличие пробела. Эти признаки принадлежат другим проверкам.

Результат: score=1 при соответствии, score=0 при нарушении; reason только на русском, evidence содержит точный фрагмент title или description.
$prompt_v687$::text AS compiled_prompt;

ALTER TABLE emoji_placement_payload_v687
    ADD COLUMN content_json jsonb,
    ADD COLUMN model_configuration_json jsonb,
    ADD COLUMN runtime_configuration_json jsonb;

UPDATE emoji_placement_payload_v687
SET content_json = jsonb_build_object(
        'contentVersion', 'push-evaluator-template-content-v4',
        'objective',
            'Проверяет, что эмодзи находится в конце поля и перед ним '
            || 'нет запрещённого знака препинания.',
        'applicability', jsonb_build_array(
            'Для любого сообщения с непустым title или description.'
        ),
        'violationCriteria', jsonb_build_array(
            'После эмодзи присутствует обычный текст.',
            'Перед завершающим эмодзи стоит ?, !, точка, запятая, '
                || 'двоеточие или точка с запятой.'
        ),
        'compliantCriteria', jsonb_build_array(
            'Эмодзи отсутствует или образует завершающую последовательность '
                || 'поля без запрещённого знака перед ней.'
        ),
        'exclusions', jsonb_build_array(
            'Количество принадлежит TOV_EMOJI_COUNT.',
            'Пробел принадлежит TOV_EMOJI_SPACING.',
            'Смысловая уместность принадлежит TOV_EMOJI_SEMANTIC_FIT.',
            'Запрещённый класс принадлежит reference-based emoji checks.'
        ),
        'exceptions', jsonb_build_array(
            'Поле, состоящее только из эмодзи, соответствует позиции; '
                || 'качество содержания оценивают другие владельцы.'
        ),
        'requiredContext', jsonb_build_array(
            'Дополнительный контекст не требуется.'
        ),
        'requiredReferenceTypes', '[]'::jsonb,
        'missingContextOutcome', 'NO_CONTEXT_REQUIRED',
        'examples', jsonb_build_array(
            jsonb_build_object(
                'kind', 'GOOD',
                'title', 'Свежий кофе ☕',
                'description', 'Уже в приложении.',
                'context', '{}'::jsonb,
                'expectedOutcome', NULL,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', '[]'::jsonb,
                'expectedScore', 1,
                'expectedReason', 'Эмодзи расположен в конце поля.'
            ),
            jsonb_build_object(
                'kind', 'BAD',
                'title', '☕ Свежий кофе',
                'description', 'Уже в приложении.',
                'context', '{}'::jsonb,
                'expectedOutcome', NULL,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', jsonb_build_array(
                    jsonb_build_object(
                        'field', 'title',
                        'exactExcerpt', '☕ '
                    )
                ),
                'expectedScore', 0,
                'expectedReason', 'После эмодзи присутствует текст.'
            ),
            jsonb_build_object(
                'kind', 'BAD',
                'title', 'Свежий кофе? ☕',
                'description', 'Уже в приложении.',
                'context', '{}'::jsonb,
                'expectedOutcome', NULL,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', jsonb_build_array(
                    jsonb_build_object(
                        'field', 'title',
                        'exactExcerpt', '? ☕'
                    )
                ),
                'expectedScore', 0,
                'expectedReason',
                    'Перед завершающим эмодзи стоит вопросительный знак.'
            ),
            jsonb_build_object(
                'kind', 'BOUNDARY',
                'title', 'Свежий кофе☕',
                'description', 'Уже в приложении.',
                'context', '{}'::jsonb,
                'expectedOutcome', NULL,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', '[]'::jsonb,
                'expectedScore', 1,
                'expectedReason',
                    'Позиция корректна; отсутствие пробела оценивает другая проверка.'
            )
        ),
        'rendererConfiguration', jsonb_build_object(
            'configurationVersion',
                'push-evaluator-template-renderer-configuration-v2',
            'promptTemplate', compiled_prompt,
            'listItemTemplate', '•{{item}}',
            'emptyListText', '—',
            'exampleTemplate',
                '{{kind}}|t="{{title}}"|d="{{description}}"{{context}}'
                || '|r="{{expectedReason}}"{{evidence}}|s={{expectedScore}}',
            'contextEntryTemplate', '|c.{{key}}="{{value}}"',
            'evidenceTemplate', '|e.{{field}}="{{exactExcerpt}}"',
            'missingContextDecisions', jsonb_build_object(
                'noContextRequired', 'Оценить по разрешённым входам.',
                'notApplicable',
                    'Не вызывать модель: NOT_APPLICABLE определяет платформа.',
                'review', 'Не подменять отсутствие данных оценкой.',
                'reviewFactCheck',
                    'Не подменять отсутствие подтверждённого факта оценкой.',
                'deferred',
                    'Не вызывать модель до появления авторитетного правила.'
            ),
            'anchorTemplate', '{{value}}={{label}}:{{description}}'
        ),
        'numericRubric', jsonb_build_object(
            'rubricVersion', 'push-evaluator-numeric-rubric-v1',
            'judgeRole',
                'Детерминированная проверка позиции эмодзи.',
            'metricDefinition',
                'Эмодзи расположен в конце поля без запрещённого знака '
                || 'препинания непосредственно перед ним.',
            'allowedInputs', jsonb_build_array('title', 'description'),
            'procedure', jsonb_build_array(
                'Найти эмодзи в каждом поле.',
                'Проверить отсутствие обычного текста после эмодзи.',
                'Проверить знак перед завершающей последовательностью.'
            ),
            'highScoreCriteria', jsonb_build_array(
                'Все эмодзи находятся в завершающей последовательности.'
            ),
            'lowScoreCriteria', jsonb_build_array(
                'После эмодзи есть текст или перед ним запрещённый знак.'
            ),
            'reasonPolicy', 'Только русский язык.',
            'evidencePolicy',
                'При нарушении точная цитата только из title/description.'
        ),
        'sourceTrace', jsonb_build_object(
            'traceVersion', 'push-evaluator-source-trace-v1',
            'sourceClauseIds', jsonb_build_array(
                'SAMOKAT-20260722-EMOJI-PLACEMENT',
                'SAMOKAT-20260807-EMOJI-PLACEMENT',
                'SAMOKAT-20260825-EMOJI-PLACEMENT'
            ),
            'sourceDigests', jsonb_build_array(
                '97d8717c90022ef483e67b6a987a508b065ffda1f02c400a5db8f3c4878f2144',
                '9ef853f136b040283cf14d3a08dc0184a7d7ce71726a56180d7cb4ce35988b8c',
                'cd11895c44ed0e79382e313a8ff1d956b98c0440a172a3994572894d9766d7a2'
            ),
            'scopeStatement',
                'Только позиция эмодзи и соседство с пунктуацией.',
            'contributionOwner', 'TOV_EMOJI_PLACEMENT',
            'overlapExclusions', jsonb_build_array(
                'Количество, пробел, семантика и класс эмодзи.'
            )
        )
    ),
    model_configuration_json = jsonb_build_object(
        'temperature', 0,
        'maxOutputTokens', 4096
    ),
    runtime_configuration_json = jsonb_build_object(
        'configurationVersion', 'push-configurable-evaluator-runtime-v2',
        'mechanism', 'DETERMINISTIC',
        'inputs', jsonb_build_array(
            jsonb_build_object(
                'name', 'title',
                'source', 'TITLE',
                'required', true
            ),
            jsonb_build_object(
                'name', 'description',
                'source', 'DESCRIPTION',
                'required', true
            )
        ),
        'output', jsonb_build_object(
            'schemaVersion', 'configurable-evaluator-score-v2',
            'allowedOutcomes', '[]'::jsonb,
            'evidenceRequired', true,
            'scoreScale', jsonb_build_object(
                'scaleVersion', 'push-evaluator-score-scale-v2',
                'direction', 'HIGHER_IS_BETTER',
                'mode', 'BINARY',
                'allowedValues', jsonb_build_array(0, 1),
                'anchors', jsonb_build_array(
                    jsonb_build_object(
                        'value', 0,
                        'label', 'Не соответствует',
                        'description', 'Нарушена позиция или соседство.'
                    ),
                    jsonb_build_object(
                        'value', 1,
                        'label', 'Соответствует',
                        'description', 'Позиция и соседство соответствуют.'
                    )
                )
            )
        ),
        'failureAction', 'MARK_FAILED',
        'deterministicConfiguration', jsonb_build_object(
            'configurationVersion', 'push-deterministic-evaluator-v1',
            'algorithm', 'EMOJI_PLACEMENT',
            'parameters', '{}'::jsonb
        )
    );

INSERT INTO push_evaluator_template_definitions (
    evaluator_code,
    family_code,
    label,
    description,
    lifecycle_state,
    definition_revision,
    current_version_id,
    production_version_id,
    idempotency_key_hash,
    request_fingerprint,
    created_by,
    created_at,
    updated_by,
    updated_at
)
VALUES (
    'TOV_EMOJI_PLACEMENT',
    'EMOJI',
    'Позиция эмодзи',
    'Проверяет позицию эмодзи и запрещённый знак препинания перед ним.',
    'ACTIVE',
    1,
    NULL,
    NULL,
    encode(digest(convert_to('v687-definition:TOV_EMOJI_PLACEMENT',
                             'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v687-definition-request:TOV_EMOJI_PLACEMENT',
                             'UTF8'), 'sha256'), 'hex'),
    'samokat-emoji-placement-v687',
    statement_timestamp(),
    'samokat-emoji-placement-v687',
    statement_timestamp()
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
    version_id,
    'TOV_EMOJI_PLACEMENT',
    1,
    NULL,
    content_json ->> 'contentVersion',
    content_json,
    compiled_prompt,
    encode(digest(convert_to(content_json::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('PQEV1', 'UTF8')
        || int4send(octet_length(convert_to(compiled_prompt, 'UTF8')))
        || convert_to(compiled_prompt, 'UTF8'), 'sha256'), 'hex'),
    model_configuration_json,
    runtime_configuration_json,
    '[]'::jsonb,
    encode(digest(convert_to('v687-version:TOV_EMOJI_PLACEMENT',
                             'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v687-version-request:TOV_EMOJI_PLACEMENT',
                             'UTF8'), 'sha256'), 'hex'),
    'samokat-emoji-placement-v687',
    statement_timestamp()
FROM emoji_placement_payload_v687;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.version_id,
    production_version_id = payload.version_id,
    definition_revision = 2,
    updated_by = 'samokat-emoji-placement-v687',
    updated_at = statement_timestamp()
FROM emoji_placement_payload_v687 payload
WHERE definition.evaluator_code = 'TOV_EMOJI_PLACEMENT'
  AND definition.current_version_id IS NULL
  AND definition.production_version_id IS NULL;

ALTER TABLE push_evaluator_template_definitions
    DISABLE TRIGGER trg_push_evaluator_template_definitions_guarded;

UPDATE push_evaluator_template_definitions
   SET lifecycle_state = 'ARCHIVED',
       definition_revision = definition_revision + 1,
       updated_by = 'samokat-question-mark-retirement-v687',
       updated_at = statement_timestamp()
 WHERE evaluator_code = 'TOV_QUESTION_MARK'
   AND lifecycle_state <> 'ARCHIVED';

ALTER TABLE push_evaluator_template_definitions
    ENABLE TRIGGER trg_push_evaluator_template_definitions_guarded;

ALTER TABLE push_evaluator_template_definitions
    ADD CONSTRAINT chk_push_evaluator_question_mark_not_active_v687
    CHECK (
        evaluator_code <> 'TOV_QUESTION_MARK'
        OR lifecycle_state = 'ARCHIVED'
    );

DO $verify_v687$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM emoji_placement_payload_v687 payload
          JOIN push_evaluator_template_definitions definition
            ON definition.evaluator_code = 'TOV_EMOJI_PLACEMENT'
           AND definition.lifecycle_state = 'ACTIVE'
           AND definition.current_version_id = payload.version_id
           AND definition.production_version_id = payload.version_id
          JOIN push_evaluator_template_versions version
            ON version.id = payload.version_id
         WHERE version.compiled_prompt = payload.compiled_prompt
           AND version.content_json #>>
                 '{rendererConfiguration,promptTemplate}'
                 = version.compiled_prompt
           AND version.content_json #>>
                 '{sourceTrace,contributionOwner}'
                 = 'TOV_EMOJI_PLACEMENT'
           AND version.runtime_configuration_json ->> 'mechanism'
                 = 'DETERMINISTIC'
           AND version.runtime_configuration_json #>>
                 '{deterministicConfiguration,algorithm}'
                 = 'EMOJI_PLACEMENT'
           AND version.runtime_configuration_json #>>
                 '{output,scoreScale,mode}' = 'BINARY'
           AND push_numeric_v2_runtime_eligible(
                 version.runtime_configuration_json
               )
    ) THEN
        RAISE EXCEPTION 'TOV_EMOJI_PLACEMENT publication failed V687';
    END IF;

    IF NOT EXISTS (
        SELECT 1
          FROM push_evaluator_template_definitions
         WHERE evaluator_code = 'TOV_QUESTION_MARK'
           AND lifecycle_state = 'ARCHIVED'
           AND current_version_id IS NOT NULL
           AND production_version_id IS NOT NULL
    ) THEN
        RAISE EXCEPTION 'TOV_QUESTION_MARK retirement failed V687';
    END IF;
END
$verify_v687$;

COMMENT ON FUNCTION push_numeric_v2_runtime_eligible(JSONB) IS
    'Accepts strict numeric-v2 runtimes, including reviewed binary emoji '
    'placement; continuous anchors remain guidance.';
