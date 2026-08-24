-- Make every project-reference dependency explicit in the visible instruction.
-- Legacy prompts have no authored markers: this migration deterministically
-- appends them in a dedicated visible section. The runtime no longer appends
-- hidden reference payloads, so an immutable
-- successor is required before the new renderer can be enabled safely.

CREATE EXTENSION IF NOT EXISTS pgcrypto;

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;
LOCK TABLE push_evaluation_profiles
    IN SHARE ROW EXCLUSIVE MODE;
LOCK TABLE push_evaluator_profile_publications
    IN SHARE ROW EXCLUSIVE MODE;
LOCK TABLE push_evaluator_profile_default_events
    IN SHARE ROW EXCLUSIVE MODE;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_canonical_json(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $canonical_json_v762$
DECLARE
    rendered text;
BEGIN
    CASE jsonb_typeof(value)
        WHEN 'object' THEN
            SELECT '{' || coalesce(string_agg(
                       pg_temp.push_v762_json_string(key) || ':' ||
                       pg_temp.push_v762_canonical_json(item),
                       ',' ORDER BY key
                   ), '') || '}'
              INTO rendered
              FROM jsonb_each(value) entry(key, item);
        WHEN 'array' THEN
            SELECT '[' || coalesce(string_agg(
                       pg_temp.push_v762_canonical_json(item),
                       ',' ORDER BY ordinal
                   ), '') || ']'
              INTO rendered
              FROM jsonb_array_elements(value)
                   WITH ORDINALITY entry(item, ordinal);
        ELSE
            rendered := value::text;
    END CASE;
    RETURN rendered;
END
$canonical_json_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_json_digest(value jsonb)
RETURNS text
LANGUAGE sql
IMMUTABLE
STRICT
AS $json_digest_v762$
    SELECT encode(digest(convert_to(
        pg_temp.push_v762_canonical_json(value), 'UTF8'
    ), 'sha256'), 'hex')
$json_digest_v762$;

-- PushGlobalEvaluatorService hashes the GlobalEvaluatorContent record in
-- declaration order (only map entries are key-sorted). jsonb::text sorts every
-- object and is therefore not the service contract. Keep this serializer
-- deliberately field-explicit so migrated versions remain writable/readable
-- through the same Java digest authority as API-created versions.
CREATE OR REPLACE FUNCTION pg_temp.push_v762_json_string(value text)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $json_string_v762$
DECLARE
    rendered text := '';
    character text;
    encoded text;
    codepoint integer;
    high_surrogate integer;
    low_surrogate integer;
    character_index integer;
BEGIN
    FOR character_index IN 1..char_length(value) LOOP
        character := substr(value, character_index, 1);
        codepoint := ascii(character);
        IF codepoint > 65535 THEN
            high_surrogate := 55296 + ((codepoint - 65536) / 1024);
            low_surrogate := 56320 + ((codepoint - 65536) % 1024);
            rendered := rendered || E'\\u' || upper(lpad(
                to_hex(high_surrogate), 4, '0'
            )) || E'\\u' || upper(lpad(to_hex(low_surrogate), 4, '0'));
        ELSE
            encoded := to_json(character)::text;
            rendered := rendered || substring(
                encoded FROM 2 FOR char_length(encoded) - 2
            );
        END IF;
    END LOOP;
    RETURN '"' || rendered || '"';
END
$json_string_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_json_scalar(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
AS $json_scalar_v762$
BEGIN
    IF value IS NULL OR jsonb_typeof(value) = 'null' THEN
        RETURN 'null';
    END IF;
    IF jsonb_typeof(value) = 'string' THEN
        RETURN pg_temp.push_v762_json_string(value #>> '{}');
    END IF;
    RETURN value::text;
END
$json_scalar_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_scalar_array(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
AS $scalar_array_v762$
DECLARE
    rendered text;
BEGIN
    IF value IS NULL OR jsonb_typeof(value) = 'null' THEN
        RETURN 'null';
    END IF;
    SELECT '[' || coalesce(string_agg(
               pg_temp.push_v762_json_scalar(item),
               ',' ORDER BY ordinal
           ), '') || ']'
      INTO rendered
      FROM jsonb_array_elements(value)
           WITH ORDINALITY entry(item, ordinal);
    RETURN rendered;
END
$scalar_array_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_string_map(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
AS $string_map_v762$
DECLARE
    rendered text;
BEGIN
    IF value IS NULL OR jsonb_typeof(value) = 'null' THEN
        RETURN 'null';
    END IF;
    SELECT '{' || coalesce(string_agg(
               pg_temp.push_v762_json_string(key) || ':' ||
                   pg_temp.push_v762_json_scalar(item),
               ',' ORDER BY key
           ), '') || '}'
      INTO rendered
      FROM jsonb_each(value) entry(key, item);
    RETURN rendered;
END
$string_map_v762$;

-- PushProfileDraftValidator alphabetizes record properties, but enum-keyed
-- maps retain the enum declaration order rather than their wire-name order.
-- A generic jsonb key sort therefore cannot reproduce the form fingerprint.
CREATE OR REPLACE FUNCTION pg_temp.push_v762_reference_map(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $reference_map_v762$
DECLARE
    rendered text;
BEGIN
    SELECT '{' || coalesce(string_agg(
               pg_temp.push_v762_json_string(key) || ':' ||
                   pg_temp.push_v762_canonical_json(item),
               ',' ORDER BY CASE key
                   WHEN 'COUNTRY_POLICY' THEN 1
                   WHEN 'HOLIDAY_POLICY' THEN 2
                   WHEN 'LEGAL_REFERENCE' THEN 3
                   WHEN 'EMOJI_COMPATIBILITY_POLICY' THEN 4
                   WHEN 'PRODUCT_CATALOG' THEN 5
                   WHEN 'EDITORIAL_LEXICON' THEN 6
                   WHEN 'PAIN_WORD_LIST' THEN 7
                   WHEN 'BRAND_DICTIONARY' THEN 8
                   WHEN 'WORD_REPLACEMENTS' THEN 9
                   WHEN 'EXCEPTIONS' THEN 10
                   WHEN 'EMOJI_ALLOWLIST' THEN 11
                   ELSE 100
               END, key
           ), '') || '}'
      INTO rendered
      FROM jsonb_each(value) entry(key, item);
    RETURN rendered;
END
$reference_map_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_evaluator_selections(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $evaluator_selections_v762$
DECLARE
    rendered text;
BEGIN
    SELECT '[' || coalesce(string_agg(
               '{"evaluatorCode":' ||
                   pg_temp.push_v762_json_scalar(item -> 'evaluatorCode') ||
               ',"evaluatorVersionId":' ||
                   pg_temp.push_v762_json_scalar(
                       item -> 'evaluatorVersionId'
                   ) ||
               ',"referenceBindings":' ||
                   pg_temp.push_v762_reference_map(
                       item -> 'referenceBindings'
                   ) ||
               ',"referenceEntryBindings":' ||
                   pg_temp.push_v762_reference_map(
                       item -> 'referenceEntryBindings'
                   ) || '}',
               ',' ORDER BY ordinal
           ), '') || ']'
      INTO rendered
      FROM jsonb_array_elements(value)
           WITH ORDINALITY entry(item, ordinal);
    RETURN rendered;
END
$evaluator_selections_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_score_formula(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $score_formula_v762$
DECLARE
    display_bands text;
    evaluator_weights text;
    groups text;
BEGIN
    SELECT '[' || coalesce(string_agg(
               '{"bandCode":' ||
                   pg_temp.push_v762_json_scalar(item -> 'bandCode') ||
               ',"colorToken":' ||
                   pg_temp.push_v762_json_scalar(item -> 'colorToken') ||
               ',"label":' ||
                   pg_temp.push_v762_json_scalar(item -> 'label') ||
               ',"lowerInclusive":' ||
                   pg_temp.push_v762_json_scalar(item -> 'lowerInclusive') ||
               ',"upperExclusive":' ||
                   pg_temp.push_v762_json_scalar(item -> 'upperExclusive') ||
               '}', ',' ORDER BY ordinal
           ), '') || ']'
      INTO display_bands
      FROM jsonb_array_elements(value -> 'displayBands')
           WITH ORDINALITY entry(item, ordinal);
    SELECT '[' || coalesce(string_agg(
               '{"evaluatorCode":' ||
                   pg_temp.push_v762_json_scalar(item -> 'evaluatorCode') ||
               ',"evaluatorVersionId":' ||
                   pg_temp.push_v762_json_scalar(
                       item -> 'evaluatorVersionId'
                   ) ||
               ',"groupId":' ||
                   pg_temp.push_v762_json_scalar(item -> 'groupId') ||
               ',"weight":' ||
                   pg_temp.push_v762_json_scalar(item -> 'weight') || '}',
               ',' ORDER BY ordinal
           ), '') || ']'
      INTO evaluator_weights
      FROM jsonb_array_elements(value -> 'evaluatorWeights')
           WITH ORDINALITY entry(item, ordinal);
    SELECT '[' || coalesce(string_agg(
               '{"groupId":' ||
                   pg_temp.push_v762_json_scalar(item -> 'groupId') ||
               ',"label":' ||
                   pg_temp.push_v762_json_scalar(item -> 'label') ||
               ',"order":' ||
                   pg_temp.push_v762_json_scalar(item -> 'order') ||
               ',"weight":' ||
                   pg_temp.push_v762_json_scalar(item -> 'weight') || '}',
               ',' ORDER BY ordinal
           ), '') || ']'
      INTO groups
      FROM jsonb_array_elements(value -> 'groups')
           WITH ORDINALITY entry(item, ordinal);
    RETURN '{"displayBands":' || display_bands ||
        ',"evaluatorWeights":' || evaluator_weights ||
        ',"groups":' || groups ||
        ',"minimumCoverage":' ||
            pg_temp.push_v762_json_scalar(value -> 'minimumCoverage') ||
        ',"missingResultPolicy":' ||
            pg_temp.push_v762_json_scalar(value -> 'missingResultPolicy') ||
        ',"reducer":' ||
            pg_temp.push_v762_json_scalar(value -> 'reducer') ||
        ',"roundingPolicy":{"displayScale":' ||
            pg_temp.push_v762_json_scalar(
                value #> '{roundingPolicy,displayScale}'
            ) || ',"mode":' ||
            pg_temp.push_v762_json_scalar(
                value #> '{roundingPolicy,mode}'
            ) || '},"schemaVersion":' ||
            pg_temp.push_v762_json_scalar(value -> 'schemaVersion') || '}';
END
$score_formula_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_profile_form_canonical(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $profile_form_canonical_v762$
BEGIN
    RETURN '{"allowances":{"discountsAllowed":' ||
        pg_temp.push_v762_json_scalar(
            value #> '{allowances,discountsAllowed}'
        ) || ',"emojiAllowed":' ||
        pg_temp.push_v762_json_scalar(
            value #> '{allowances,emojiAllowed}'
        ) || ',"freeDeliveryAllowed":' ||
        pg_temp.push_v762_json_scalar(
            value #> '{allowances,freeDeliveryAllowed}'
        ) || ',"limitedUrgencyAllowed":' ||
        pg_temp.push_v762_json_scalar(
            value #> '{allowances,limitedUrgencyAllowed}'
        ) || '},"description":' ||
        pg_temp.push_v762_json_scalar(value -> 'description') ||
        ',"evaluatorBindings":' ||
        pg_temp.push_v762_evaluator_selections(
            value -> 'evaluatorBindings'
        ) || ',"name":' ||
        pg_temp.push_v762_json_scalar(value -> 'name') ||
        ',"preset":' ||
        pg_temp.push_v762_json_scalar(value -> 'preset') ||
        ',"schemaVersion":' ||
        pg_temp.push_v762_json_scalar(value -> 'schemaVersion') ||
        CASE WHEN value -> 'scoreFormula' IS NULL THEN ''
             ELSE ',"scoreFormula":' ||
                  pg_temp.push_v762_score_formula(value -> 'scoreFormula')
        END || '}';
END
$profile_form_canonical_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_profile_form_digest(value jsonb)
RETURNS text
LANGUAGE sql
IMMUTABLE
STRICT
AS $profile_form_digest_v762$
    SELECT encode(digest(convert_to(
        pg_temp.push_v762_profile_form_canonical(value), 'UTF8'
    ), 'sha256'), 'hex')
$profile_form_digest_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_evidence_array(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
AS $evidence_array_v762$
DECLARE
    rendered text;
BEGIN
    IF value IS NULL OR jsonb_typeof(value) = 'null' THEN
        RETURN 'null';
    END IF;
    SELECT '[' || coalesce(string_agg(
               '{"field":' || pg_temp.push_v762_json_scalar(item -> 'field') ||
               ',"exactExcerpt":' ||
                   pg_temp.push_v762_json_scalar(item -> 'exactExcerpt') || '}',
               ',' ORDER BY ordinal
           ), '') || ']'
      INTO rendered
      FROM jsonb_array_elements(value)
           WITH ORDINALITY entry(item, ordinal);
    RETURN rendered;
END
$evidence_array_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_example_array(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
AS $example_array_v762$
DECLARE
    rendered text;
BEGIN
    IF value IS NULL OR jsonb_typeof(value) = 'null' THEN
        RETURN 'null';
    END IF;
    SELECT '[' || coalesce(string_agg(
               '{"kind":' || pg_temp.push_v762_json_scalar(item -> 'kind') ||
               ',"title":' || pg_temp.push_v762_json_scalar(item -> 'title') ||
               ',"description":' ||
                   pg_temp.push_v762_json_scalar(item -> 'description') ||
               ',"context":' || pg_temp.push_v762_string_map(item -> 'context') ||
               ',"expectedOutcome":' ||
                   pg_temp.push_v762_json_scalar(item -> 'expectedOutcome') ||
               ',"expectedReasonCodes":' ||
                   pg_temp.push_v762_scalar_array(item -> 'expectedReasonCodes') ||
               ',"expectedEvidence":' ||
                   pg_temp.push_v762_evidence_array(item -> 'expectedEvidence') ||
               ',"expectedScore":' ||
                   pg_temp.push_v762_json_scalar(item -> 'expectedScore') ||
               ',"expectedReason":' ||
                   pg_temp.push_v762_json_scalar(item -> 'expectedReason') || '}',
               ',' ORDER BY ordinal
           ), '') || ']'
      INTO rendered
      FROM jsonb_array_elements(value)
           WITH ORDINALITY entry(item, ordinal);
    RETURN rendered;
END
$example_array_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_renderer(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
AS $renderer_v762$
BEGIN
    IF value IS NULL OR jsonb_typeof(value) = 'null' THEN
        RETURN 'null';
    END IF;
    RETURN '{"configurationVersion":' ||
        pg_temp.push_v762_json_scalar(value -> 'configurationVersion') ||
        ',"promptTemplate":' ||
        pg_temp.push_v762_json_scalar(value -> 'promptTemplate') ||
        ',"listItemTemplate":' ||
        pg_temp.push_v762_json_scalar(value -> 'listItemTemplate') ||
        ',"emptyListText":' ||
        pg_temp.push_v762_json_scalar(value -> 'emptyListText') ||
        ',"exampleTemplate":' ||
        pg_temp.push_v762_json_scalar(value -> 'exampleTemplate') ||
        ',"contextEntryTemplate":' ||
        pg_temp.push_v762_json_scalar(value -> 'contextEntryTemplate') ||
        ',"evidenceTemplate":' ||
        pg_temp.push_v762_json_scalar(value -> 'evidenceTemplate') ||
        ',"missingContextDecisions":{' ||
        '"noContextRequired":' || pg_temp.push_v762_json_scalar(
            value #> '{missingContextDecisions,noContextRequired}'
        ) || ',"notApplicable":' || pg_temp.push_v762_json_scalar(
            value #> '{missingContextDecisions,notApplicable}'
        ) || ',"review":' || pg_temp.push_v762_json_scalar(
            value #> '{missingContextDecisions,review}'
        ) || ',"reviewFactCheck":' || pg_temp.push_v762_json_scalar(
            value #> '{missingContextDecisions,reviewFactCheck}'
        ) || ',"deferred":' || pg_temp.push_v762_json_scalar(
            value #> '{missingContextDecisions,deferred}'
        ) || '},"anchorTemplate":' ||
        pg_temp.push_v762_json_scalar(value -> 'anchorTemplate') ||
        ',"additionalInstructions":' ||
        pg_temp.push_v762_json_scalar(value -> 'additionalInstructions') || '}';
END
$renderer_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_numeric_rubric(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
AS $numeric_rubric_v762$
BEGIN
    IF value IS NULL OR jsonb_typeof(value) = 'null' THEN
        RETURN 'null';
    END IF;
    RETURN '{"rubricVersion":' ||
        pg_temp.push_v762_json_scalar(value -> 'rubricVersion') ||
        ',"judgeRole":' ||
        pg_temp.push_v762_json_scalar(value -> 'judgeRole') ||
        ',"metricDefinition":' ||
        pg_temp.push_v762_json_scalar(value -> 'metricDefinition') ||
        ',"allowedInputs":' ||
        pg_temp.push_v762_scalar_array(value -> 'allowedInputs') ||
        ',"procedure":' ||
        pg_temp.push_v762_scalar_array(value -> 'procedure') ||
        ',"highScoreCriteria":' ||
        pg_temp.push_v762_scalar_array(value -> 'highScoreCriteria') ||
        ',"lowScoreCriteria":' ||
        pg_temp.push_v762_scalar_array(value -> 'lowScoreCriteria') ||
        ',"reasonPolicy":' ||
        pg_temp.push_v762_json_scalar(value -> 'reasonPolicy') ||
        ',"evidencePolicy":' ||
        pg_temp.push_v762_json_scalar(value -> 'evidencePolicy') || '}';
END
$numeric_rubric_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_source_trace(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
AS $source_trace_v762$
BEGIN
    IF value IS NULL OR jsonb_typeof(value) = 'null' THEN
        RETURN 'null';
    END IF;
    RETURN '{"traceVersion":' ||
        pg_temp.push_v762_json_scalar(value -> 'traceVersion') ||
        ',"sourceClauseIds":' ||
        pg_temp.push_v762_scalar_array(value -> 'sourceClauseIds') ||
        ',"sourceDigests":' ||
        pg_temp.push_v762_scalar_array(value -> 'sourceDigests') ||
        ',"scopeStatement":' ||
        pg_temp.push_v762_json_scalar(value -> 'scopeStatement') ||
        ',"contributionOwner":' ||
        pg_temp.push_v762_json_scalar(value -> 'contributionOwner') ||
        ',"overlapExclusions":' ||
        pg_temp.push_v762_scalar_array(value -> 'overlapExclusions') || '}';
END
$source_trace_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_content_canonical(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $content_canonical_v762$
BEGIN
    RETURN '{"contentVersion":' ||
        pg_temp.push_v762_json_scalar(value -> 'contentVersion') ||
        ',"objective":' || pg_temp.push_v762_json_scalar(value -> 'objective') ||
        ',"applicability":' ||
        pg_temp.push_v762_scalar_array(value -> 'applicability') ||
        ',"violationCriteria":' ||
        pg_temp.push_v762_scalar_array(value -> 'violationCriteria') ||
        ',"compliantCriteria":' ||
        pg_temp.push_v762_scalar_array(value -> 'compliantCriteria') ||
        ',"exclusions":' ||
        pg_temp.push_v762_scalar_array(value -> 'exclusions') ||
        ',"exceptions":' ||
        pg_temp.push_v762_scalar_array(value -> 'exceptions') ||
        ',"requiredContext":' ||
        pg_temp.push_v762_scalar_array(value -> 'requiredContext') ||
        ',"requiredReferenceTypes":' ||
        pg_temp.push_v762_scalar_array(value -> 'requiredReferenceTypes') ||
        ',"missingContextOutcome":' ||
        pg_temp.push_v762_json_scalar(value -> 'missingContextOutcome') ||
        ',"examples":' || pg_temp.push_v762_example_array(value -> 'examples') ||
        ',"rendererConfiguration":' ||
        pg_temp.push_v762_renderer(value -> 'rendererConfiguration') ||
        ',"numericRubric":' ||
        pg_temp.push_v762_numeric_rubric(value -> 'numericRubric') ||
        ',"sourceTrace":' ||
        pg_temp.push_v762_source_trace(value -> 'sourceTrace') || '}';
END
$content_canonical_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_text_list(value jsonb)
RETURNS text
LANGUAGE sql
IMMUTABLE
AS $text_list_v762$
    SELECT '[' || coalesce(string_agg(item #>> '{}', ', ' ORDER BY ordinal), '') || ']'
      FROM jsonb_array_elements(coalesce(value, '[]'::jsonb))
           WITH ORDINALITY entry(item, ordinal)
$text_list_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_text_permutations(items text[])
RETURNS SETOF text[]
LANGUAGE sql
IMMUTABLE
STRICT
AS $text_permutations_v762$
    WITH RECURSIVE permutations(chosen, remaining) AS (
        SELECT ARRAY[]::text[], items
        UNION ALL
        SELECT chosen || candidate.item,
               array_remove(remaining, candidate.item)
          FROM permutations
          CROSS JOIN LATERAL unnest(remaining) candidate(item)
    )
    SELECT chosen
      FROM permutations
     WHERE cardinality(remaining) = 0
$text_permutations_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_integer_map_to_string(
    value jsonb,
    parameter_order text[]
)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
AS $integer_map_to_string_v762$
DECLARE
    keys text[];
    rendered text;
BEGIN
    IF value IS NULL OR jsonb_typeof(value) = 'null' THEN
        RETURN 'null';
    END IF;
    keys := coalesce(
        parameter_order,
        ARRAY(SELECT key FROM jsonb_object_keys(value) key ORDER BY key)
    );
    SELECT '{' || coalesce(string_agg(
               key || '=' || (value ->> key),
               ', ' ORDER BY ordinal
           ), '') || '}'
      INTO rendered
      FROM unnest(keys) WITH ORDINALITY entry(key, ordinal);
    RETURN rendered;
END
$integer_map_to_string_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_runtime_to_string(
    value jsonb,
    parameter_order text[] DEFAULT NULL
)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $runtime_to_string_v762$
DECLARE
    input_value jsonb;
    anchor_value jsonb;
    condition_value jsonb;
    projection_value jsonb;
    inputs_text text := '';
    anchors_text text := '';
    conditions_text text := '';
    score_scale_text text := 'null';
    applicability_text text := 'null';
    deterministic_text text := 'null';
    separator text;
BEGIN
    separator := '';
    FOR input_value IN
        SELECT entry.item
          FROM jsonb_array_elements(value -> 'inputs') AS entry(item)
    LOOP
        inputs_text := inputs_text || separator ||
            'InputVariable[name=' || (input_value ->> 'name') ||
            ', source=' || (input_value ->> 'source') ||
            ', required=' || lower(input_value ->> 'required') ||
            ', referenceType=' || coalesce((input_value ->> 'referenceType'), 'null') ||
            ', referenceVersionId=' || coalesce((input_value ->> 'referenceVersionId'), 'null') ||
            ', inputSchemaVersion=' || coalesce((input_value ->> 'inputSchemaVersion'), 'null') ||
            ', requiredJsonPointers=' || pg_temp.push_v762_text_list(
                input_value -> 'requiredJsonPointers'
            ) ||
            ', referenceEntryIds=' || pg_temp.push_v762_text_list(
                input_value -> 'referenceEntryIds'
            ) || ']';
        separator := ', ';
    END LOOP;

    IF value #> '{output,scoreScale}' IS NOT NULL THEN
        separator := '';
        FOR anchor_value IN
            SELECT entry.item
              FROM jsonb_array_elements(
                  value #> '{output,scoreScale,anchors}'
              ) AS entry(item)
        LOOP
            anchors_text := anchors_text || separator ||
                'ScoreAnchor[value=' || (anchor_value ->> 'value') ||
                ', label=' || (anchor_value ->> 'label') ||
                ', description=' || (anchor_value ->> 'description') || ']';
            separator := ', ';
        END LOOP;
        score_scale_text :=
            'ScoreScale[scaleVersion=' ||
                (value #>> '{output,scoreScale,scaleVersion}') ||
            ', direction=' || (value #>> '{output,scoreScale,direction}') ||
            ', mode=' || coalesce(
                value #>> '{output,scoreScale,mode}', 'null'
            ) ||
            ', allowedValues=' || pg_temp.push_v762_text_list(
                value #> '{output,scoreScale,allowedValues}'
            ) ||
            ', anchors=[' || anchors_text || ']]';
    END IF;

    IF value -> 'applicabilityPolicy' IS NOT NULL THEN
        separator := '';
        FOR condition_value IN
            SELECT entry.item
              FROM jsonb_array_elements(
                  value #> '{applicabilityPolicy,conditions}'
              ) AS entry(item)
        LOOP
            projection_value := condition_value -> 'referenceMatchProjection';
            conditions_text := conditions_text || separator ||
                'ApplicabilityCondition[inputName=' ||
                    (condition_value ->> 'inputName') ||
                ', operator=' || (condition_value ->> 'operator') ||
                ', values=' || pg_temp.push_v762_text_list(
                    condition_value -> 'values'
                ) || CASE WHEN projection_value IS NULL THEN ']'
                    ELSE ', referenceMatchProjection=' ||
                        'ReferenceMatchProjection[projectionVersion=' ||
                            (projection_value ->> 'projectionVersion') ||
                        ', entryScope=' || (projection_value ->> 'entryScope') ||
                        ', eligibleEntryTerms=' || pg_temp.push_v762_text_list(
                            projection_value -> 'eligibleEntryTerms'
                        ) ||
                        ', fields=' || pg_temp.push_v762_text_list(
                            projection_value -> 'fields'
                        ) || ']]'
                END;
            separator := ', ';
        END LOOP;
        applicability_text :=
            'ApplicabilityPolicy[policyVersion=' ||
                (value #>> '{applicabilityPolicy,policyVersion}') ||
            ', conditions=[' || conditions_text || ']]';
    END IF;

    IF value -> 'deterministicConfiguration' IS NOT NULL THEN
        deterministic_text :=
            'DeterministicConfiguration[configurationVersion=' ||
                (value #>> '{deterministicConfiguration,configurationVersion}') ||
            ', algorithm=' ||
                (value #>> '{deterministicConfiguration,algorithm}') ||
            ', parameters=' ||
                pg_temp.push_v762_integer_map_to_string(
                    coalesce(
                        value #> '{deterministicConfiguration,parameters}',
                        '{}'::jsonb
                    ),
                    parameter_order
                ) ||
            ']';
    END IF;

    RETURN 'RuntimeConfiguration[configurationVersion=' ||
        (value ->> 'configurationVersion') ||
        ', mechanism=' || (value ->> 'mechanism') ||
        ', inputs=[' || inputs_text || ']' ||
        ', output=OutputConfiguration[schemaVersion=' ||
            (value #>> '{output,schemaVersion}') ||
        ', allowedOutcomes=' || pg_temp.push_v762_text_list(
            value #> '{output,allowedOutcomes}'
        ) ||
        ', evidenceRequired=' || lower(value #>> '{output,evidenceRequired}') ||
        ', scoreScale=' || score_scale_text || ']' ||
        ', failureAction=' || (value ->> 'failureAction') ||
        ', applicabilityPolicy=' || applicability_text ||
        ', deterministicConfiguration=' || deterministic_text || ']';
END
$runtime_to_string_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_binding_definition_digest(
    evaluator_code text,
    family_code text,
    definition_revision bigint,
    evaluator_version_id uuid,
    evaluator_version integer,
    prompt_digest text,
    runtime_configuration jsonb,
    parameter_order text[] DEFAULT NULL
)
RETURNS text
LANGUAGE sql
IMMUTABLE
STRICT
AS $binding_definition_digest_v762$
    SELECT encode(digest(convert_to(
        'push-global-evaluator-profile-binding-v1' || E'\n' ||
        evaluator_code || E'\n' || family_code || E'\n' ||
        'CONFIGURABLE_EVALUATOR_EXECUTE' || E'\n' ||
        definition_revision::text || E'\n' ||
        evaluator_version_id::text || E'\n' ||
        evaluator_version::text || E'\n' || prompt_digest || E'\n' ||
        pg_temp.push_v762_runtime_to_string(
            runtime_configuration,
            parameter_order
        ),
        'UTF8'
    ), 'sha256'), 'hex')
$binding_definition_digest_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_binding_digest_matches(
    expected_digest text,
    evaluator_code text,
    family_code text,
    definition_revision bigint,
    evaluator_version_id uuid,
    evaluator_version integer,
    prompt_digest text,
    runtime_configuration jsonb
)
RETURNS boolean
LANGUAGE sql
IMMUTABLE
STRICT
AS $binding_digest_matches_v762$
    SELECT bool_or(expected_digest =
        pg_temp.push_v762_binding_definition_digest(
            evaluator_code,
            family_code,
            definition_revision,
            evaluator_version_id,
            evaluator_version,
            prompt_digest,
            runtime_configuration,
            permutation
        )
    )
      FROM pg_temp.push_v762_text_permutations(
          ARRAY(
              SELECT key
                FROM jsonb_object_keys(coalesce(
                    runtime_configuration #>
                        '{deterministicConfiguration,parameters}',
                    '{}'::jsonb
                )) key
          )
      ) permutation
$binding_digest_matches_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_successor_binding_digest(
    base_expected_digest text,
    evaluator_code text,
    family_code text,
    base_definition_revision bigint,
    base_evaluator_version_id uuid,
    base_evaluator_version integer,
    base_prompt_digest text,
    successor_definition_revision bigint,
    successor_evaluator_version_id uuid,
    successor_evaluator_version integer,
    successor_prompt_digest text,
    runtime_configuration jsonb
)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $successor_binding_digest_v762$
DECLARE
    matched_orders integer;
    result text;
BEGIN
    SELECT count(*), min(
               pg_temp.push_v762_binding_definition_digest(
                   evaluator_code,
                   family_code,
                   successor_definition_revision,
                   successor_evaluator_version_id,
                   successor_evaluator_version,
                   successor_prompt_digest,
                   runtime_configuration,
                   permutation
               )
           )
      INTO matched_orders, result
      FROM pg_temp.push_v762_text_permutations(
          ARRAY(
              SELECT key
                FROM jsonb_object_keys(coalesce(
                    runtime_configuration #>
                        '{deterministicConfiguration,parameters}',
                    '{}'::jsonb
                )) key
          )
      ) permutation
     WHERE base_expected_digest =
           pg_temp.push_v762_binding_definition_digest(
               evaluator_code,
               family_code,
               base_definition_revision,
               base_evaluator_version_id,
               base_evaluator_version,
               base_prompt_digest,
               runtime_configuration,
               permutation
           );
    IF matched_orders <> 1 OR result IS NULL THEN
        RAISE EXCEPTION
            'V762 binding digest order cannot be recovered for % (% matches)',
            evaluator_code, matched_orders USING ERRCODE = '23514';
    END IF;
    RETURN result;
END
$successor_binding_digest_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_append_canonical(
    field_name text,
    field_value text
)
RETURNS text
LANGUAGE sql
IMMUTABLE
AS $append_canonical_v762$
    SELECT field_name || '=' || CASE
        WHEN field_value IS NULL THEN 'null'
        ELSE char_length(field_value)::text || ':' || field_value
    END || E'\n'
$append_canonical_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_execution_digest_material(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $execution_digest_material_v762$
DECLARE
    result text := '';
    input_value jsonb;
    item text;
    anchor_value jsonb;
    condition_value jsonb;
    projection jsonb;
    input_index integer := 0;
    item_index integer;
    anchor_index integer := 0;
    condition_index integer := 0;
    prefix text;
BEGIN
    result := result || pg_temp.push_v762_append_canonical(
        'configurationVersion', value ->> 'configurationVersion'
    );
    result := result || pg_temp.push_v762_append_canonical(
        'mechanism', value ->> 'mechanism'
    );
    result := result || pg_temp.push_v762_append_canonical(
        'inputCount', jsonb_array_length(value -> 'inputs')::text
    );
    FOR input_value IN SELECT entry FROM jsonb_array_elements(value -> 'inputs') entry
    LOOP
        prefix := 'input[' || input_index || '].';
        result := result || pg_temp.push_v762_append_canonical(prefix || 'name', input_value ->> 'name');
        result := result || pg_temp.push_v762_append_canonical(prefix || 'source', input_value ->> 'source');
        result := result || pg_temp.push_v762_append_canonical(prefix || 'required', lower(input_value ->> 'required'));
        result := result || pg_temp.push_v762_append_canonical(prefix || 'referenceType', input_value ->> 'referenceType');
        result := result || pg_temp.push_v762_append_canonical(prefix || 'referenceVersionId', input_value ->> 'referenceVersionId');
        result := result || pg_temp.push_v762_append_canonical(prefix || 'inputSchemaVersion', input_value ->> 'inputSchemaVersion');
        result := result || pg_temp.push_v762_append_canonical(
            prefix || 'requiredJsonPointerCount',
            jsonb_array_length(coalesce(input_value -> 'requiredJsonPointers', '[]'::jsonb))::text
        );
        item_index := 0;
        FOR item IN SELECT entry #>> '{}' FROM jsonb_array_elements(
            coalesce(input_value -> 'requiredJsonPointers', '[]'::jsonb)
        ) entry LOOP
            result := result || pg_temp.push_v762_append_canonical(
                prefix || 'requiredJsonPointer[' || item_index || ']', item
            );
            item_index := item_index + 1;
        END LOOP;
        result := result || pg_temp.push_v762_append_canonical(
            prefix || 'referenceEntryIdCount',
            jsonb_array_length(coalesce(input_value -> 'referenceEntryIds', '[]'::jsonb))::text
        );
        item_index := 0;
        FOR item IN SELECT entry #>> '{}' FROM jsonb_array_elements(
            coalesce(input_value -> 'referenceEntryIds', '[]'::jsonb)
        ) entry LOOP
            result := result || pg_temp.push_v762_append_canonical(
                prefix || 'referenceEntryId[' || item_index || ']', item
            );
            item_index := item_index + 1;
        END LOOP;
        input_index := input_index + 1;
    END LOOP;

    result := result || pg_temp.push_v762_append_canonical(
        'output.schemaVersion', value #>> '{output,schemaVersion}'
    );
    result := result || pg_temp.push_v762_append_canonical(
        'output.allowedOutcomeCount',
        jsonb_array_length(coalesce(value #> '{output,allowedOutcomes}', '[]'::jsonb))::text
    );
    item_index := 0;
    FOR item IN SELECT entry #>> '{}' FROM jsonb_array_elements(
        coalesce(value #> '{output,allowedOutcomes}', '[]'::jsonb)
    ) entry ORDER BY entry #>> '{}' LOOP
        result := result || pg_temp.push_v762_append_canonical(
            'output.allowedOutcome[' || item_index || ']', item
        );
        item_index := item_index + 1;
    END LOOP;
    result := result || pg_temp.push_v762_append_canonical(
        'output.evidenceRequired', lower(value #>> '{output,evidenceRequired}')
    );
    IF value #> '{output,scoreScale}' IS NOT NULL THEN
        result := result || pg_temp.push_v762_append_canonical(
            'output.scoreScale.scaleVersion', value #>> '{output,scoreScale,scaleVersion}'
        );
        result := result || pg_temp.push_v762_append_canonical(
            'output.scoreScale.direction', value #>> '{output,scoreScale,direction}'
        );
        IF value #>> '{output,scoreScale,mode}' IS NOT NULL THEN
            result := result || pg_temp.push_v762_append_canonical(
                'output.scoreScale.mode', value #>> '{output,scoreScale,mode}'
            );
        END IF;
        result := result || pg_temp.push_v762_append_canonical(
            'output.scoreScale.allowedValueCount',
            jsonb_array_length(coalesce(value #> '{output,scoreScale,allowedValues}', '[]'::jsonb))::text
        );
        item_index := 0;
        FOR item IN SELECT entry #>> '{}' FROM jsonb_array_elements(
            coalesce(value #> '{output,scoreScale,allowedValues}', '[]'::jsonb)
        ) entry LOOP
            result := result || pg_temp.push_v762_append_canonical(
                'output.scoreScale.allowedValue[' || item_index || ']', item
            );
            item_index := item_index + 1;
        END LOOP;
        result := result || pg_temp.push_v762_append_canonical(
            'output.scoreScale.anchorCount',
            jsonb_array_length(value #> '{output,scoreScale,anchors}')::text
        );
        FOR anchor_value IN SELECT entry FROM jsonb_array_elements(
            value #> '{output,scoreScale,anchors}'
        ) entry LOOP
            prefix := 'output.scoreScale.anchor[' || anchor_index || '].';
            result := result || pg_temp.push_v762_append_canonical(prefix || 'value', anchor_value ->> 'value');
            result := result || pg_temp.push_v762_append_canonical(prefix || 'label', anchor_value ->> 'label');
            result := result || pg_temp.push_v762_append_canonical(prefix || 'description', anchor_value ->> 'description');
            anchor_index := anchor_index + 1;
        END LOOP;
    END IF;
    result := result || pg_temp.push_v762_append_canonical('failureAction', value ->> 'failureAction');

    IF value -> 'applicabilityPolicy' IS NOT NULL THEN
        result := result || pg_temp.push_v762_append_canonical(
            'applicability.policyVersion', value #>> '{applicabilityPolicy,policyVersion}'
        );
        result := result || pg_temp.push_v762_append_canonical(
            'applicability.conditionCount',
            jsonb_array_length(value #> '{applicabilityPolicy,conditions}')::text
        );
        FOR condition_value IN SELECT entry FROM jsonb_array_elements(
            value #> '{applicabilityPolicy,conditions}'
        ) entry LOOP
            prefix := 'applicability.condition[' || condition_index || '].';
            result := result || pg_temp.push_v762_append_canonical(prefix || 'inputName', condition_value ->> 'inputName');
            result := result || pg_temp.push_v762_append_canonical(prefix || 'operator', condition_value ->> 'operator');
            result := result || pg_temp.push_v762_append_canonical(
                prefix || 'valueCount',
                jsonb_array_length(coalesce(condition_value -> 'values', '[]'::jsonb))::text
            );
            item_index := 0;
            FOR item IN SELECT entry #>> '{}' FROM jsonb_array_elements(
                coalesce(condition_value -> 'values', '[]'::jsonb)
            ) entry LOOP
                result := result || pg_temp.push_v762_append_canonical(
                    prefix || 'value[' || item_index || ']', item
                );
                item_index := item_index + 1;
            END LOOP;
            projection := condition_value -> 'referenceMatchProjection';
            IF projection IS NOT NULL THEN
                result := result || pg_temp.push_v762_append_canonical(prefix || 'referenceMatch.projectionVersion', projection ->> 'projectionVersion');
                result := result || pg_temp.push_v762_append_canonical(prefix || 'referenceMatch.entryScope', projection ->> 'entryScope');
                result := result || pg_temp.push_v762_append_canonical(
                    prefix || 'referenceMatch.eligibleEntryTermCount',
                    jsonb_array_length(projection -> 'eligibleEntryTerms')::text
                );
                item_index := 0;
                FOR item IN SELECT entry #>> '{}' FROM jsonb_array_elements(projection -> 'eligibleEntryTerms') entry LOOP
                    result := result || pg_temp.push_v762_append_canonical(prefix || 'referenceMatch.eligibleEntryTerm[' || item_index || ']', item);
                    item_index := item_index + 1;
                END LOOP;
                result := result || pg_temp.push_v762_append_canonical(
                    prefix || 'referenceMatch.fieldCount',
                    jsonb_array_length(projection -> 'fields')::text
                );
                item_index := 0;
                FOR item IN SELECT entry #>> '{}' FROM jsonb_array_elements(projection -> 'fields') entry LOOP
                    result := result || pg_temp.push_v762_append_canonical(prefix || 'referenceMatch.field[' || item_index || ']', item);
                    item_index := item_index + 1;
                END LOOP;
            END IF;
            condition_index := condition_index + 1;
        END LOOP;
    END IF;
    RETURN result;
END
$execution_digest_material_v762$;

-- A label drift is not a safe migration target. Inspect both label pointers
-- before the target INNER JOIN below so a ref-bound ACTIVE definition cannot
-- be silently skipped when current and production point at different rows.
DO $reference_label_drift_guard_v762$
DECLARE
    drifted_codes text;
BEGIN
    SELECT string_agg(
               definition.evaluator_code,
               ', ' ORDER BY definition.evaluator_code
           )
      INTO drifted_codes
      FROM push_evaluator_template_definitions definition
     WHERE definition.lifecycle_state = 'ACTIVE'
       AND definition.current_version_id IS DISTINCT FROM
           definition.production_version_id
       AND EXISTS (
           SELECT 1
             FROM push_evaluator_template_versions pointed
            WHERE pointed.id IN (
                      definition.current_version_id,
                      definition.production_version_id
                  )
              AND jsonb_array_length(coalesce(
                      pointed.content_json -> 'requiredReferenceTypes',
                      '[]'::jsonb
                  )) > 0
       );
    IF drifted_codes IS NOT NULL THEN
        RAISE EXCEPTION
            'V762 ref-bound ACTIVE label drift: %', drifted_codes
            USING ERRCODE = '23514';
    END IF;
END
$reference_label_drift_guard_v762$;

CREATE TEMP TABLE explicit_reference_definition_snapshot_v762 ON COMMIT DROP AS
SELECT definition.evaluator_code, to_jsonb(definition) AS definition_json
  FROM push_evaluator_template_definitions definition;

CREATE TEMP TABLE explicit_reference_base_v762 ON COMMIT DROP AS
SELECT definition.evaluator_code,
       definition.family_code,
       definition.current_version_id AS base_version_id,
       definition.production_version_id AS base_production_version_id,
       definition.definition_revision AS base_definition_revision,
       version.version_number AS base_version_number,
       version.content_version,
       version.content_json AS base_content_json,
       version.compiled_prompt AS base_compiled_prompt,
       version.prompt_digest AS base_prompt_digest,
       version.model_configuration_json,
       version.runtime_configuration_json,
       version.lint_issues_json,
       array_agg(DISTINCT reference_type
                 ORDER BY reference_type) AS required_reference_types
  FROM push_evaluator_template_definitions definition
  JOIN push_evaluator_template_versions version
    ON version.id = definition.current_version_id
   AND version.id = definition.production_version_id
  CROSS JOIN LATERAL jsonb_array_elements_text(
      coalesce(
          version.content_json -> 'requiredReferenceTypes',
          '[]'::jsonb
      )
  ) reference_type
 WHERE definition.lifecycle_state = 'ACTIVE'
 GROUP BY definition.evaluator_code, definition.family_code,
          definition.current_version_id, definition.production_version_id,
          definition.definition_revision, version.version_number,
          version.content_version, version.content_json,
          version.compiled_prompt, version.prompt_digest,
          version.model_configuration_json,
          version.runtime_configuration_json, version.lint_issues_json
HAVING bool_or(
       position(
           '{{reference:' || reference_type || '}}'
           IN version.compiled_prompt
       ) = 0
   );

DO $base_guard_v762$
DECLARE
    invalid_rows text;
BEGIN
    SELECT string_agg(source.evaluator_code || ':' || concat_ws(',',
               CASE WHEN source.base_version_id IS DISTINCT FROM
                              source.base_production_version_id
                    THEN 'current-production-drift' END,
               CASE WHEN source.base_content_json #>>
                              '{rendererConfiguration,configurationVersion}' <>
                              'push-evaluator-template-renderer-configuration-v3'
                    THEN 'renderer-version' END,
               CASE WHEN source.base_content_json #>>
                              '{rendererConfiguration,additionalInstructions}' IS NULL
                    THEN 'missing-instruction' END,
               CASE WHEN source.base_content_json #>>
                              '{rendererConfiguration,promptTemplate}' IS NULL
                    THEN 'missing-template' END,
               CASE WHEN EXISTS (
                          SELECT 1
                            FROM push_evaluator_template_versions collision
                           WHERE collision.evaluator_code = source.evaluator_code
                             AND collision.version_number = source.base_version_number + 1
                    ) THEN 'version-collision' END
           ), ', ' ORDER BY source.evaluator_code)
      INTO invalid_rows
      FROM explicit_reference_base_v762 source
     WHERE source.base_version_id IS DISTINCT FROM source.base_production_version_id
        OR source.base_content_json #>>
             '{rendererConfiguration,configurationVersion}' <>
             'push-evaluator-template-renderer-configuration-v3'
        OR source.base_content_json #>>
             '{rendererConfiguration,additionalInstructions}' IS NULL
        OR source.base_content_json #>>
             '{rendererConfiguration,promptTemplate}' IS NULL
        OR EXISTS (
             SELECT 1
               FROM push_evaluator_template_versions collision
              WHERE collision.evaluator_code = source.evaluator_code
                AND collision.version_number = source.base_version_number + 1
        );
    IF NOT EXISTS (SELECT 1 FROM explicit_reference_base_v762)
       OR invalid_rows IS NOT NULL THEN
        RAISE EXCEPTION 'V762 explicit reference base drift: %',
            coalesce(invalid_rows, 'no-targets') USING ERRCODE = '23514';
    END IF;
END
$base_guard_v762$;

CREATE TEMP TABLE explicit_reference_successor_v762 ON COMMIT DROP AS
SELECT source.*,
       gen_random_uuid() AS successor_version_id,
       source.base_compiled_prompt || E'\n\n## Справочные данные\n\n' ||
           array_to_string(ARRAY(
               SELECT '{{reference:' || reference_type || '}}'
                 FROM unnest(source.required_reference_types) reference_type
                WHERE position(
                    '{{reference:' || reference_type || '}}'
                    IN source.base_compiled_prompt
                ) = 0
                ORDER BY reference_type
           ), E'\n\n') AS successor_compiled_prompt
  FROM explicit_reference_base_v762 source;

ALTER TABLE explicit_reference_successor_v762
    ADD COLUMN successor_content_json jsonb,
    ADD COLUMN successor_prompt_digest text,
    ADD COLUMN successor_lint_issues_json jsonb;

UPDATE explicit_reference_successor_v762 source
   SET successor_content_json = jsonb_set(
           jsonb_set(
               source.base_content_json,
               '{rendererConfiguration,promptTemplate}',
               to_jsonb('{{additionalInstructions}}'::text),
               true
           ),
           '{rendererConfiguration,additionalInstructions}',
           to_jsonb(source.successor_compiled_prompt),
           true
       ),
       successor_prompt_digest = encode(digest(
           convert_to('PQEV1', 'UTF8') ||
           int4send(octet_length(convert_to(
               source.successor_compiled_prompt, 'UTF8'
           ))) ||
           convert_to(source.successor_compiled_prompt, 'UTF8'),
           'sha256'
       ), 'hex'),
       successor_lint_issues_json = (
           SELECT coalesce(jsonb_agg(issue ORDER BY ordinal), '[]'::jsonb)
             FROM jsonb_array_elements(source.lint_issues_json)
                  WITH ORDINALITY base_issue(issue, ordinal)
            WHERE issue ->> 'code' NOT IN (
                      'PROMPT_REFERENCE_DECLARED_BUT_UNUSED',
                      'PROMPT_NEAR_LIMIT'
                  )
       ) || CASE
           WHEN octet_length(convert_to(
                    source.successor_compiled_prompt,
                    'UTF8'
                )) > 13100
           THEN jsonb_build_array(jsonb_build_object(
               'slot', 'SYSTEM_INSTRUCTION',
               'severity', 'WARNING',
               'code', 'PROMPT_NEAR_LIMIT',
               'line', array_length(regexp_split_to_array(
                   source.successor_compiled_prompt, E'\n'
               ), 1),
               'column', length(substring(
                   source.successor_compiled_prompt FROM E'[^\n]*$'
               )),
               'message', 'Инструкция близка к ограничению длины.',
               'correction', 'Уберите повторения, чтобы оставить запас.'
           ))
           ELSE '[]'::jsonb
       END;

DO $construction_guard_v762$
DECLARE
    invalid_rows text;
BEGIN
    SELECT string_agg(source.evaluator_code, ', ' ORDER BY source.evaluator_code)
      INTO invalid_rows
      FROM explicit_reference_successor_v762 source
     WHERE source.successor_compiled_prompt = source.base_compiled_prompt
        OR source.successor_content_json #>>
             '{rendererConfiguration,promptTemplate}' <>
             '{{additionalInstructions}}'
        OR source.successor_content_json #>>
             '{rendererConfiguration,additionalInstructions}' <>
             source.successor_compiled_prompt
        OR source.successor_content_json #- '{rendererConfiguration}' IS DISTINCT FROM
             source.base_content_json #- '{rendererConfiguration}'
        OR (
             source.successor_content_json #> '{rendererConfiguration}'
           ) - 'promptTemplate' - 'additionalInstructions'
             IS DISTINCT FROM (
                 source.base_content_json #> '{rendererConfiguration}'
             ) - 'promptTemplate' - 'additionalInstructions'
        OR octet_length(convert_to(source.successor_compiled_prompt, 'UTF8')) > 16375
        OR EXISTS (
             SELECT 1
               FROM unnest(source.required_reference_types) reference_type
              WHERE position(
                  '{{reference:' || reference_type || '}}'
                  IN source.successor_compiled_prompt
              ) = 0
        );
    IF invalid_rows IS NOT NULL THEN
        RAISE EXCEPTION 'V762 explicit reference construction failed: %',
            invalid_rows USING ERRCODE = '23514';
    END IF;
END
$construction_guard_v762$;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT source.successor_version_id,
       source.evaluator_code,
       source.base_version_number + 1,
       source.base_version_id,
       source.content_version,
       source.successor_content_json,
       source.successor_compiled_prompt,
       encode(digest(convert_to(
           pg_temp.push_v762_content_canonical(
               source.successor_content_json
           ), 'UTF8'
       ), 'sha256'), 'hex'),
       source.successor_prompt_digest,
       source.model_configuration_json,
       source.runtime_configuration_json,
       source.successor_lint_issues_json,
       encode(digest(convert_to(
           'v762:' || source.successor_version_id::text, 'UTF8'
       ), 'sha256'), 'hex'),
       encode(digest(convert_to(
           'v762-request:' || source.successor_version_id::text, 'UTF8'
       ), 'sha256'), 'hex'),
       'explicit-reference-markers-v762',
       statement_timestamp()
  FROM explicit_reference_successor_v762 source;

UPDATE push_evaluator_template_definitions definition
   SET current_version_id = source.successor_version_id,
       production_version_id = source.successor_version_id,
       definition_revision = definition.definition_revision + 1,
       updated_by = 'explicit-reference-markers-v762',
       updated_at = greatest(definition.updated_at, statement_timestamp())
  FROM explicit_reference_successor_v762 source
 WHERE definition.evaluator_code = source.evaluator_code
   AND definition.current_version_id = source.base_version_id
   AND definition.production_version_id = source.base_production_version_id
   AND definition.definition_revision = source.base_definition_revision;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_evaluator_binding_digest(
    bindings jsonb
)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $evaluator_binding_digest_v762$
DECLARE
    binding jsonb;
    canonical text := 'push-evaluator-composite-prompt-v1' || E'\n';
BEGIN
    FOR binding IN
        SELECT entry.value
          FROM jsonb_array_elements(bindings) AS entry(value)
         WHERE entry.value ->> 'taskType' =
               'CONFIGURABLE_EVALUATOR_EXECUTE'
         ORDER BY entry.value ->> 'evaluatorCode'
    LOOP
        canonical := canonical ||
            (binding ->> 'evaluatorCode') || E'\n' ||
            (binding ->> 'familyCode') || E'\n' ||
            (binding ->> 'taskType') || E'\n' ||
            (binding ->> 'evaluatorVersionId') || E'\n' ||
            (binding ->> 'evaluatorVersion') || E'\n' ||
            (binding ->> 'definitionDigest') || E'\n' ||
            pg_temp.push_v762_execution_digest_material(
                (binding -> 'executionConfiguration')
            ) || E'\n';
    END LOOP;
    RETURN encode(digest(convert_to(canonical, 'UTF8'), 'sha256'), 'hex');
END
$evaluator_binding_digest_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_profile_prompt_digest(
    bindings jsonb
)
RETURNS text
LANGUAGE plpgsql
STABLE
STRICT
AS $profile_prompt_digest_v762$
DECLARE
    prompt_count integer;
    canonical text;
    only_digest text;
BEGIN
    SELECT count(*),
           string_agg(
               (binding ->> 'evaluatorCode') || E'\n' ||
               (binding ->> 'evaluatorVersionId') || E'\n' ||
               (binding ->> 'evaluatorVersion') || E'\n' ||
               version.prompt_digest || E'\n' ||
               version.prompt_digest || E'\n' ||
               (version.model_configuration_json ->> 'temperature') || E'\n' ||
               (version.model_configuration_json ->> 'maxOutputTokens'),
               E'\n---\n' ORDER BY (binding ->> 'evaluatorCode')
           ),
           min(version.prompt_digest)
      INTO prompt_count, canonical, only_digest
      FROM jsonb_array_elements(bindings) AS entry(binding)
      JOIN push_evaluator_template_versions version
        ON version.id = ((binding ->> 'evaluatorVersionId')::uuid)
     WHERE (binding #>> '{executionConfiguration,mechanism}') = 'LLM';
    IF prompt_count = 0 THEN
        RETURN encode(digest(convert_to(
            'push-evaluator-no-semantic-material-v1' || E'\n' ||
            pg_temp.push_v762_evaluator_binding_digest(bindings),
            'UTF8'
        ), 'sha256'), 'hex');
    END IF;
    IF prompt_count = 1 THEN
        RETURN only_digest;
    END IF;
    RETURN encode(digest(convert_to(canonical, 'UTF8'), 'sha256'), 'hex');
END
$profile_prompt_digest_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_new_profile_form(value jsonb)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
STRICT
AS $new_profile_form_v762$
DECLARE
    result jsonb := value;
    replacements jsonb;
BEGIN
    SELECT jsonb_agg(
               CASE WHEN target.successor_version_id IS NULL THEN binding
                    ELSE jsonb_set(
                        binding,
                        '{evaluatorVersionId}',
                        to_jsonb(target.successor_version_id::text),
                        true
                    )
               END ORDER BY ordinal
           )
      INTO replacements
      FROM jsonb_array_elements(value -> 'evaluatorBindings')
           WITH ORDINALITY entry(binding, ordinal)
      LEFT JOIN explicit_reference_successor_v762 target
        ON target.evaluator_code = binding ->> 'evaluatorCode';
    result := jsonb_set(result, '{evaluatorBindings}', replacements, false);

    IF result #> '{scoreFormula,evaluatorWeights}' IS NOT NULL THEN
        SELECT jsonb_agg(
                   CASE WHEN target.successor_version_id IS NULL THEN weight
                        ELSE jsonb_set(
                            weight,
                            '{evaluatorVersionId}',
                            to_jsonb(target.successor_version_id::text),
                            true
                        )
                   END ORDER BY ordinal
               )
          INTO replacements
          FROM jsonb_array_elements(
              result #> '{scoreFormula,evaluatorWeights}'
          ) WITH ORDINALITY entry(weight, ordinal)
          LEFT JOIN explicit_reference_successor_v762 target
            ON target.evaluator_code = weight ->> 'evaluatorCode';
        result := jsonb_set(
            result,
            '{scoreFormula,evaluatorWeights}',
            replacements,
            false
        );
    END IF;
    RETURN result;
END
$new_profile_form_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_new_resolved_evaluators(
    value jsonb
)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
STRICT
AS $new_resolved_evaluators_v762$
DECLARE
    replacements jsonb;
BEGIN
    SELECT jsonb_agg(
               CASE WHEN target.successor_version_id IS NULL THEN resolved
                    ELSE jsonb_set(
                        jsonb_set(
                            jsonb_set(
                                jsonb_set(
                                    jsonb_set(
                                        resolved,
                                        '{versionBinding,evaluatorVersionId}',
                                        to_jsonb(target.successor_version_id::text),
                                        false
                                    ),
                                    '{versionBinding,evaluatorVersion}',
                                    to_jsonb(target.base_version_number + 1),
                                    false
                                ),
                                '{versionBinding,promptDigest}',
                                to_jsonb(target.successor_prompt_digest),
                                false
                            ),
                            '{versionBinding,definitionRevision}',
                            to_jsonb(target.base_definition_revision + 1),
                            false
                        ),
                        '{implementationVersion}',
                        to_jsonb(
                            'stored-evaluator-version-' ||
                            (target.base_version_number + 1)::text
                        ),
                        false
                    ) || jsonb_build_object(
                        'definitionDigest',
                        pg_temp.push_v762_json_digest(jsonb_build_object(
                            'evaluatorCode', target.evaluator_code,
                            'familyCode', target.family_code,
                            'definitionRevision',
                                target.base_definition_revision + 1,
                            'evaluatorVersionId',
                                target.successor_version_id::text,
                            'evaluatorVersion',
                                target.base_version_number + 1,
                            'promptDigest', target.successor_prompt_digest
                        ))
                    )
               END ORDER BY ordinal
           )
      INTO replacements
      FROM jsonb_array_elements(value)
           WITH ORDINALITY entry(resolved, ordinal)
      LEFT JOIN explicit_reference_successor_v762 target
        ON target.evaluator_code = resolved ->> 'evaluatorCode';
    RETURN replacements;
END
$new_resolved_evaluators_v762$;

CREATE OR REPLACE FUNCTION pg_temp.push_v762_new_publication_bindings(
    value jsonb,
    resolved_evaluators jsonb
)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
STRICT
AS $new_publication_bindings_v762$
DECLARE
    replacements jsonb;
BEGIN
    SELECT jsonb_agg(
               CASE WHEN target.successor_version_id IS NULL THEN binding
                    ELSE jsonb_set(
                        jsonb_set(
                            jsonb_set(
                                jsonb_set(
                                    jsonb_set(
                                        binding,
                                        '{evaluatorVersionId}',
                                        to_jsonb(target.successor_version_id::text),
                                        false
                                    ),
                                    '{evaluatorVersion}',
                                    to_jsonb(target.base_version_number + 1),
                                    false
                                ),
                                '{promptVersion}',
                                to_jsonb(
                                    'global-evaluator-version:' ||
                                    target.successor_version_id::text || ':' ||
                                    (target.base_version_number + 1)::text
                                ),
                                false
                            ),
                            '{promptDigest}',
                            to_jsonb(target.successor_prompt_digest),
                            false
                        ),
                        '{definitionDigest}',
                        to_jsonb(pg_temp.push_v762_successor_binding_digest(
                            binding ->> 'definitionDigest',
                            target.evaluator_code,
                            target.family_code,
                            target.base_definition_revision,
                            target.base_version_id,
                            target.base_version_number,
                            target.base_prompt_digest,
                            target.base_definition_revision + 1,
                            target.successor_version_id,
                            target.base_version_number + 1,
                            target.successor_prompt_digest,
                            binding -> 'executionConfiguration'
                        )),
                        false
                    )
               END ORDER BY ordinal
           )
      INTO replacements
      FROM jsonb_array_elements(value)
           WITH ORDINALITY entry(binding, ordinal)
      LEFT JOIN explicit_reference_successor_v762 target
        ON target.evaluator_code = binding ->> 'evaluatorCode';
    RETURN replacements;
END
$new_publication_bindings_v762$;

CREATE TEMP TABLE explicit_reference_profile_base_v762 ON COMMIT DROP AS
WITH ranked_default AS (
    SELECT event.*,
           row_number() OVER (
               PARTITION BY event.project_id
               ORDER BY event.selected_at DESC, event.id DESC
           ) AS rank
      FROM push_evaluator_profile_default_events event
)
SELECT publication.project_id,
       publication.id AS base_publication_id,
       publication.profile_id AS base_profile_id,
       publication.profile_version AS base_profile_version,
       publication.publication_version,
       publication.evaluator_bindings_json AS base_evaluator_bindings_json,
       publication.execution_plan_digest,
       publication.runtime_configuration_json AS base_runtime_configuration_json,
       profile.name AS profile_name,
       profile.version AS profile_version,
       profile.status AS profile_status,
       profile.profile_schema_version,
       profile.platform_profile,
       profile.brand_policy,
       profile.rules_json,
       profile.thresholds_json,
       profile.model_capability_profile,
       profile.config_fingerprint AS base_config_fingerprint,
       binding.profile_family_id,
       snapshot.form_fingerprint AS base_form_fingerprint,
       snapshot.snapshot_fingerprint AS base_snapshot_fingerprint,
       snapshot.publication_snapshot_json AS base_snapshot_json,
       gen_random_uuid() AS successor_profile_id,
       gen_random_uuid() AS successor_publication_id,
       default_event.selected_by AS base_selected_by
  FROM ranked_default default_event
  JOIN push_evaluator_profile_publications publication
    ON publication.id = default_event.publication_id
   AND publication.project_id = default_event.project_id
  JOIN push_evaluation_profiles profile
    ON profile.id = publication.profile_id
   AND profile.project_id = publication.project_id
  JOIN push_evaluation_profile_version_bindings binding
    ON binding.profile_id = publication.profile_id
   AND binding.project_id = publication.project_id
  JOIN push_profile_publication_snapshots snapshot
    ON snapshot.profile_id = publication.profile_id
   AND snapshot.project_id = publication.project_id
 WHERE default_event.rank = 1
   AND EXISTS (
       SELECT 1
         FROM jsonb_array_elements(publication.evaluator_bindings_json) item
         JOIN explicit_reference_successor_v762 target
           ON target.evaluator_code = item ->> 'evaluatorCode'
   );

DO $profile_coverage_guard_v762$
DECLARE
    has_default_authority boolean;
    uncovered_targets text;
BEGIN
    SELECT EXISTS (
               SELECT 1 FROM push_evaluator_profile_default_events
           ) OR EXISTS (
               SELECT 1 FROM push_evaluation_profile_defaults
           )
      INTO has_default_authority;

    SELECT string_agg(
               target.evaluator_code,
               ', ' ORDER BY target.evaluator_code
           )
      INTO uncovered_targets
      FROM explicit_reference_successor_v762 target
     WHERE NOT EXISTS (
         SELECT 1
           FROM explicit_reference_profile_base_v762 base
           CROSS JOIN LATERAL jsonb_array_elements(
               base.base_evaluator_bindings_json
           ) binding
          WHERE binding ->> 'evaluatorCode' = target.evaluator_code
     );

    -- A clean installation has no project profiles yet and is allowed to
    -- publish only the catalog successors. Once any default authority exists,
    -- every migrated evaluator must be pinned by an exact successor default.
    IF has_default_authority AND (
        NOT EXISTS (SELECT 1 FROM explicit_reference_profile_base_v762)
        OR uncovered_targets IS NOT NULL
    ) THEN
        RAISE EXCEPTION
            'V762 default profile coverage drift: %',
            coalesce(uncovered_targets, 'no-migrated-default')
            USING ERRCODE = '23514';
    END IF;
END
$profile_coverage_guard_v762$;

DO $profile_base_guard_v762$
DECLARE
    invalid_projects text;
BEGIN
    SELECT string_agg(
               base.project_id::text || '[' || diagnostic.reasons || ']',
               ', ' ORDER BY base.project_id
           )
      INTO invalid_projects
      FROM explicit_reference_profile_base_v762 base
      CROSS JOIN LATERAL (
          SELECT nullif(
                     concat_ws(
                         ',',
                         CASE WHEN base.base_profile_version <>
                                        base.profile_version
                              THEN 'profile-version' END,
                         CASE WHEN base.profile_status <> 'PUBLISHED'
                              THEN 'profile-status' END,
                         CASE WHEN base.base_runtime_configuration_json =
                                        'null'::jsonb
                              THEN 'runtime-null' END,
                         CASE WHEN base.base_runtime_configuration_json ->>
                                        'profileConfigFingerprint' <>
                                        base.base_snapshot_fingerprint
                              THEN 'runtime-fingerprint' END,
                         CASE WHEN base.base_config_fingerprint <>
                                        base.base_snapshot_fingerprint
                              THEN 'profile-fingerprint' END,
                         CASE WHEN pg_temp.push_v762_profile_form_digest(
                                        base.base_snapshot_json -> 'form'
                                   ) <> base.base_form_fingerprint
                              THEN 'form-fingerprint(' ||
                                   left(pg_temp.push_v762_profile_form_digest(
                                       base.base_snapshot_json -> 'form'
                                   ), 12) || '/' ||
                                   left(base.base_form_fingerprint, 12) || ')'
                              END,
                         CASE WHEN pg_temp.push_v762_json_digest(
                                        base.base_snapshot_json -
                                        'snapshotFingerprint'
                                   ) <> base.base_snapshot_fingerprint
                              THEN 'snapshot-fingerprint' END,
                         CASE WHEN pg_temp.push_v762_evaluator_binding_digest(
                                        base.base_evaluator_bindings_json
                                   ) <> base.base_runtime_configuration_json #>>
                                        '{evaluatorPromptLineage,evaluatorBindingDigest}'
                              THEN 'binding-digest' END,
                         CASE WHEN pg_temp.push_v762_profile_prompt_digest(
                                        base.base_evaluator_bindings_json
                                   ) <> base.base_runtime_configuration_json #>>
                                        '{evaluatorPromptLineage,promptDigest}'
                              THEN 'prompt-digest' END,
                         CASE WHEN jsonb_array_length(
                                        base.base_evaluator_bindings_json
                                   ) < 1
                              THEN 'empty-bindings' END,
                         CASE WHEN jsonb_array_length(
                                        base.base_evaluator_bindings_json
                                   ) <> jsonb_array_length(
                                        base.base_snapshot_json ->
                                        'resolvedEvaluators'
                                   )
                              THEN 'resolved-cardinality' END,
                         CASE WHEN EXISTS (
                              SELECT 1
                                FROM jsonb_array_elements(
                                    base.base_evaluator_bindings_json
                                ) binding
                               WHERE NOT EXISTS (
                                   SELECT 1
                                     FROM jsonb_array_elements(
                                         base.base_snapshot_json ->
                                         'resolvedEvaluators'
                                     ) resolved
                                    WHERE resolved ->> 'evaluatorCode' =
                                          binding ->> 'evaluatorCode'
                                      AND resolved #>>
                                          '{versionBinding,evaluatorVersionId}' =
                                          binding ->> 'evaluatorVersionId'
                                      AND (resolved #>>
                                          '{versionBinding,evaluatorVersion}')::integer =
                                          (binding ->> 'evaluatorVersion')::integer
                                      AND resolved #>>
                                          '{versionBinding,promptDigest}' =
                                          binding ->> 'promptDigest'
                               )
                         ) THEN 'resolved-binding' END,
                         CASE WHEN EXISTS (
                              SELECT 1
                                FROM jsonb_array_elements(
                                    base.base_evaluator_bindings_json
                                ) binding
                                JOIN jsonb_array_elements(
                                    base.base_snapshot_json ->
                                    'resolvedEvaluators'
                                ) resolved
                                  ON resolved ->> 'evaluatorCode' =
                                     binding ->> 'evaluatorCode'
                                JOIN push_evaluator_template_versions version
                                  ON version.id =
                                     (binding ->> 'evaluatorVersionId')::uuid
                               WHERE NOT pg_temp.push_v762_binding_digest_matches(
                                         binding ->> 'definitionDigest',
                                         binding ->> 'evaluatorCode',
                                         binding ->> 'familyCode',
                                         (resolved #>>
                                           '{versionBinding,definitionRevision}')::bigint,
                                         (binding ->> 'evaluatorVersionId')::uuid,
                                         (binding ->> 'evaluatorVersion')::integer,
                                         binding ->> 'promptDigest',
                                         binding -> 'executionConfiguration'
                                     )
                                  OR version.prompt_digest <>
                                     binding ->> 'promptDigest'
                                  OR version.version_number <>
                                     (binding ->> 'evaluatorVersion')::integer
                         ) THEN 'binding-definition(' || coalesce((
                              SELECT string_agg(
                                         binding ->> 'evaluatorCode',
                                         '+' ORDER BY
                                         binding ->> 'evaluatorCode'
                                     )
                                FROM jsonb_array_elements(
                                    base.base_evaluator_bindings_json
                                ) AS entry(binding)
                                JOIN jsonb_array_elements(
                                    base.base_snapshot_json ->
                                    'resolvedEvaluators'
                                ) AS resolved_entry(resolved)
                                  ON resolved ->> 'evaluatorCode' =
                                     binding ->> 'evaluatorCode'
                                JOIN push_evaluator_template_versions version
                                  ON version.id =
                                     (binding ->> 'evaluatorVersionId')::uuid
                               WHERE NOT pg_temp.push_v762_binding_digest_matches(
                                         binding ->> 'definitionDigest',
                                         binding ->> 'evaluatorCode',
                                         binding ->> 'familyCode',
                                         (resolved #>>
                                           '{versionBinding,definitionRevision}')::bigint,
                                         (binding ->> 'evaluatorVersionId')::uuid,
                                         (binding ->> 'evaluatorVersion')::integer,
                                         binding ->> 'promptDigest',
                                         binding -> 'executionConfiguration'
                                     )
                                  OR version.prompt_digest <>
                                     binding ->> 'promptDigest'
                                  OR version.version_number <>
                                     (binding ->> 'evaluatorVersion')::integer
                         ), 'unknown') || ')' END,
                         CASE WHEN EXISTS (
                              SELECT 1
                                FROM push_evaluation_profiles collision
                               WHERE collision.project_id = base.project_id
                                 AND collision.name = base.profile_name
                                 AND collision.version =
                                     base.profile_version + 1
                         ) THEN 'successor-collision' END
                     ),
                     ''
                 ) AS reasons
      ) diagnostic
     WHERE diagnostic.reasons IS NOT NULL;
    IF invalid_projects IS NOT NULL THEN
        RAISE EXCEPTION 'V762 default profile base drift: %',
            invalid_projects USING ERRCODE = '23514';
    END IF;
END
$profile_base_guard_v762$;

ALTER TABLE explicit_reference_profile_base_v762
    ADD COLUMN successor_evaluator_bindings_json jsonb,
    ADD COLUMN successor_form jsonb,
    ADD COLUMN successor_resolved_evaluators jsonb,
    ADD COLUMN successor_policy jsonb,
    ADD COLUMN successor_score jsonb,
    ADD COLUMN successor_snapshot_json jsonb,
    ADD COLUMN successor_form_fingerprint text,
    ADD COLUMN successor_snapshot_fingerprint text,
    ADD COLUMN successor_rule_catalog_digest text,
    ADD COLUMN successor_policy_digest text,
    ADD COLUMN successor_prompt_binding_digest text,
    ADD COLUMN successor_prompt_digest text,
    ADD COLUMN successor_runtime_configuration_json jsonb;

UPDATE explicit_reference_profile_base_v762 base
   SET successor_form = pg_temp.push_v762_new_profile_form(
           base.base_snapshot_json -> 'form'
       ),
       successor_resolved_evaluators =
           pg_temp.push_v762_new_resolved_evaluators(
               base.base_snapshot_json -> 'resolvedEvaluators'
           );

UPDATE explicit_reference_profile_base_v762 base
   SET successor_evaluator_bindings_json =
           pg_temp.push_v762_new_publication_bindings(
               base.base_evaluator_bindings_json,
               base.successor_resolved_evaluators
           ),
       successor_form_fingerprint = pg_temp.push_v762_profile_form_digest(
           base.successor_form
       );

UPDATE explicit_reference_profile_base_v762 base
   SET successor_rule_catalog_digest = pg_temp.push_v762_json_digest(
           (
               SELECT jsonb_object_agg(
                          resolved ->> 'evaluatorCode',
                          resolved -> 'versionBinding'
                          ORDER BY resolved ->> 'evaluatorCode'
                      )
                 FROM jsonb_array_elements(
                     base.successor_resolved_evaluators
                 ) resolved
           )
       );

UPDATE explicit_reference_profile_base_v762 base
   SET successor_policy_digest = pg_temp.push_v762_json_digest(
           jsonb_build_object(
               'version', 'stored-evaluator-profile-v1',
               'evaluators', (
                   SELECT jsonb_object_agg(
                              resolved ->> 'evaluatorCode',
                              resolved -> 'versionBinding'
                              ORDER BY resolved ->> 'evaluatorCode'
                          )
                     FROM jsonb_array_elements(
                         base.successor_resolved_evaluators
                     ) resolved
               )
           )
       );

UPDATE explicit_reference_profile_base_v762 base
   SET successor_policy = jsonb_set(
           jsonb_set(
               jsonb_set(
                   jsonb_set(
                       base.base_snapshot_json -> 'policy',
                       '{sourceDigest}',
                       to_jsonb(base.successor_rule_catalog_digest),
                       false
                   ),
                   '{sourceCoverageDigest}',
                   to_jsonb(base.successor_rule_catalog_digest),
                   false
               ),
               '{ruleCatalogDigest}',
               to_jsonb(base.successor_rule_catalog_digest),
               false
           ),
           '{policyDigest}',
           to_jsonb(base.successor_policy_digest),
           false
       ),
       successor_score = CASE
           WHEN base.base_snapshot_json #> '{score,scoreFormula}' IS NULL
               THEN base.base_snapshot_json -> 'score'
           ELSE jsonb_set(
               jsonb_set(
                   jsonb_set(
                       jsonb_set(
                           base.base_snapshot_json -> 'score',
                           '{scoreFormula,definition}',
                           base.successor_form -> 'scoreFormula',
                           false
                       ),
                       '{scoreFormula,formulaDigest}',
                       to_jsonb(pg_temp.push_v762_json_digest(
                           base.successor_form -> 'scoreFormula'
                       )),
                       false
                   ),
                   '{definitionDigest}',
                   to_jsonb(pg_temp.push_v762_json_digest(
                       base.successor_form -> 'scoreFormula'
                   )),
                   false
               ),
               '{scorePolicyDigest}',
               to_jsonb(pg_temp.push_v762_json_digest(
                   base.successor_form -> 'scoreFormula'
               )),
               false
           )
       END,
       successor_prompt_binding_digest =
           pg_temp.push_v762_evaluator_binding_digest(
               base.successor_evaluator_bindings_json
           ),
       successor_prompt_digest = pg_temp.push_v762_profile_prompt_digest(
           base.successor_evaluator_bindings_json
       );

UPDATE explicit_reference_profile_base_v762 base
   SET successor_snapshot_json = jsonb_set(
           jsonb_set(
               jsonb_set(
                   jsonb_set(
                       jsonb_set(
                           base.base_snapshot_json - 'snapshotFingerprint',
                           '{form}', base.successor_form, false
                       ),
                       '{formFingerprint}',
                       to_jsonb(base.successor_form_fingerprint),
                       false
                   ),
                   '{policy}', base.successor_policy, false
               ),
               '{score}', base.successor_score, false
           ),
           '{resolvedEvaluators}',
           base.successor_resolved_evaluators,
           false
       );

UPDATE explicit_reference_profile_base_v762 base
   SET successor_snapshot_fingerprint = pg_temp.push_v762_json_digest(
           base.successor_snapshot_json
       );

UPDATE explicit_reference_profile_base_v762 base
   SET successor_snapshot_json = base.successor_snapshot_json ||
           jsonb_build_object(
               'snapshotFingerprint', base.successor_snapshot_fingerprint
           ),
       successor_runtime_configuration_json = jsonb_set(
           jsonb_set(
               jsonb_set(
                   jsonb_set(
                       base.base_runtime_configuration_json,
                       '{profileConfigFingerprint}',
                       to_jsonb(base.successor_snapshot_fingerprint),
                       false
                   ),
                   '{scorePolicy,scoreFormula}',
                   coalesce(
                       base.successor_score -> 'scoreFormula',
                       'null'::jsonb
                   ),
                   true
               ),
               '{evaluatorPromptLineage,evaluatorBindingDigest}',
               to_jsonb(base.successor_prompt_binding_digest),
               false
           ),
           '{evaluatorPromptLineage,promptVersion}',
           to_jsonb(
               'evaluator-set:' || base.successor_prompt_binding_digest
           ),
           false
       );

UPDATE explicit_reference_profile_base_v762 base
   SET successor_runtime_configuration_json = jsonb_set(
       base.successor_runtime_configuration_json,
       '{evaluatorPromptLineage,promptDigest}',
       to_jsonb(base.successor_prompt_digest),
       false
   );

DO $profile_construction_guard_v762$
DECLARE
    invalid_projects text;
BEGIN
    SELECT string_agg(base.project_id::text, ', ' ORDER BY base.project_id)
      INTO invalid_projects
      FROM explicit_reference_profile_base_v762 base
     WHERE jsonb_array_length(base.successor_evaluator_bindings_json) <>
             jsonb_array_length(base.base_evaluator_bindings_json)
        OR jsonb_array_length(base.successor_resolved_evaluators) <>
             jsonb_array_length(
                 base.base_snapshot_json -> 'resolvedEvaluators'
             )
        OR base.successor_form_fingerprint <>
             pg_temp.push_v762_profile_form_digest(base.successor_form)
        OR base.successor_snapshot_fingerprint <>
             pg_temp.push_v762_json_digest(
                 base.successor_snapshot_json - 'snapshotFingerprint'
             )
        OR base.successor_snapshot_json ->> 'snapshotFingerprint' <>
             base.successor_snapshot_fingerprint
        OR base.successor_runtime_configuration_json ->>
             'profileConfigFingerprint' <>
             base.successor_snapshot_fingerprint
        OR base.successor_runtime_configuration_json #>>
             '{evaluatorPromptLineage,evaluatorBindingDigest}' <>
             pg_temp.push_v762_evaluator_binding_digest(
                 base.successor_evaluator_bindings_json
             )
        OR base.successor_runtime_configuration_json #>>
             '{evaluatorPromptLineage,promptDigest}' <>
             pg_temp.push_v762_profile_prompt_digest(
                 base.successor_evaluator_bindings_json
             )
        OR EXISTS (
             SELECT 1
               FROM jsonb_array_elements(
                   base.successor_evaluator_bindings_json
               ) binding
               JOIN explicit_reference_successor_v762 target
                 ON target.evaluator_code = binding ->> 'evaluatorCode'
              WHERE binding ->> 'evaluatorVersionId' <>
                        target.successor_version_id::text
                 OR (binding ->> 'evaluatorVersion')::integer <>
                        target.base_version_number + 1
                 OR binding ->> 'promptDigest' <>
                        target.successor_prompt_digest
        )
        OR EXISTS (
             SELECT 1
               FROM jsonb_array_elements(
                   base.base_evaluator_bindings_json
               ) old_binding
               JOIN jsonb_array_elements(
                   base.successor_evaluator_bindings_json
               ) new_binding
                 ON new_binding ->> 'evaluatorCode' =
                    old_binding ->> 'evaluatorCode'
              WHERE NOT EXISTS (
                  SELECT 1
                    FROM explicit_reference_successor_v762 target
                   WHERE target.evaluator_code =
                         old_binding ->> 'evaluatorCode'
              )
                AND new_binding IS DISTINCT FROM old_binding
        );
    IF invalid_projects IS NOT NULL THEN
        RAISE EXCEPTION 'V762 successor profile construction failed: %',
            invalid_projects USING ERRCODE = '23514';
    END IF;
END
$profile_construction_guard_v762$;

INSERT INTO push_evaluation_profiles (
    id, project_id, name, version, status, profile_schema_version,
    platform_profile, brand_policy, rules_json, thresholds_json,
    model_capability_profile, config_fingerprint,
    created_by, created_at, updated_at
)
SELECT base.successor_profile_id,
       base.project_id,
       base.profile_name,
       base.profile_version + 1,
       'PUBLISHED',
       base.profile_schema_version,
       base.platform_profile,
       jsonb_build_object('policy', base.successor_policy),
       jsonb_set(
           jsonb_set(
               base.rules_json,
               '{policyDigest}',
               to_jsonb(base.successor_policy_digest),
               true
           ),
           '{ruleCatalogDigest}',
           to_jsonb(base.successor_rule_catalog_digest),
           true
       ),
       CASE WHEN base.successor_score -> 'scoreFormula' IS NULL THEN
           base.thresholds_json
       ELSE jsonb_set(
           jsonb_set(
               base.thresholds_json,
               '{scoreDefinitionDigest}',
               to_jsonb(base.successor_score ->> 'definitionDigest'),
               true
           ),
           '{scoreFormula}',
           base.successor_score -> 'scoreFormula',
           true
       ) END,
       jsonb_set(
           jsonb_set(
               base.model_capability_profile,
               '{evaluators}',
               base.successor_resolved_evaluators,
               false
           ),
           '{policyDigest}',
           to_jsonb(base.successor_policy_digest),
           true
       ),
       base.successor_snapshot_fingerprint,
       'explicit-reference-markers-v762',
       statement_timestamp(),
       statement_timestamp()
  FROM explicit_reference_profile_base_v762 base;

INSERT INTO push_evaluation_profile_version_bindings (
    profile_id, project_id, profile_family_id, availability_status,
    profile_schema_version, published_at,
    retired_by, retired_at, retirement_reason_code
)
SELECT base.successor_profile_id,
       base.project_id,
       base.profile_family_id,
       'PUBLISHED',
       base.profile_schema_version,
       statement_timestamp(),
       NULL, NULL, NULL
  FROM explicit_reference_profile_base_v762 base;

INSERT INTO push_profile_publication_snapshots (
    project_id, profile_id, profile_family_id,
    snapshot_version, form_schema_version, profile_schema_version,
    form_fingerprint, snapshot_fingerprint,
    policy_version, policy_digest, rule_catalog_digest,
    score_definition_version, score_definition_digest,
    publication_snapshot_json, created_by, created_at
)
SELECT base.project_id,
       base.successor_profile_id,
       base.profile_family_id,
       base.successor_snapshot_json ->> 'snapshotVersion',
       base.successor_snapshot_json ->> 'formSchemaVersion',
       base.successor_snapshot_json ->> 'profileSchemaVersion',
       base.successor_form_fingerprint,
       base.successor_snapshot_fingerprint,
       base.successor_policy ->> 'policyVersion',
       base.successor_policy_digest,
       base.successor_rule_catalog_digest,
       base.successor_score ->> 'definitionVersion',
       base.successor_score ->> 'definitionDigest',
       base.successor_snapshot_json,
       'explicit-reference-markers-v762',
       statement_timestamp()
  FROM explicit_reference_profile_base_v762 base;

INSERT INTO push_evaluator_profile_publications (
    id, project_id, profile_id, profile_version, publication_version,
    evaluator_bindings_json, execution_plan_digest,
    runtime_configuration_json, published_by, published_at
)
SELECT base.successor_publication_id,
       base.project_id,
       base.successor_profile_id,
       base.profile_version + 1,
       base.publication_version,
       base.successor_evaluator_bindings_json,
       base.execution_plan_digest,
       base.successor_runtime_configuration_json,
       'explicit-reference-markers-v762',
       statement_timestamp()
  FROM explicit_reference_profile_base_v762 base;

INSERT INTO push_evaluation_profile_events (
    id, project_id, profile_family_id, draft_id, profile_id,
    event_type, reason_code, actor_id,
    old_config_fingerprint, new_config_fingerprint,
    old_prompt_digest, new_prompt_digest, request_fingerprint,
    metadata_json, occurred_at
)
SELECT gen_random_uuid(),
       base.project_id,
       base.profile_family_id,
       NULL,
       base.successor_profile_id,
       'PROFILE_PUBLISHED',
       'EXPLICIT_REFERENCE_MARKERS_V762',
       'explicit-reference-markers-v762',
       base.base_snapshot_fingerprint,
       base.successor_snapshot_fingerprint,
       base.base_runtime_configuration_json #>>
           '{evaluatorPromptLineage,promptDigest}',
       base.successor_prompt_digest,
       encode(digest(convert_to(
           'v762-profile:' || base.successor_profile_id::text,
           'UTF8'
       ), 'sha256'), 'hex'),
       jsonb_build_object(
           'baseProfileId', base.base_profile_id,
           'basePublicationId', base.base_publication_id,
           'successorPublicationId', base.successor_publication_id,
           'migratedEvaluatorCount', (
               SELECT count(*)
                 FROM jsonb_array_elements(
                     base.successor_evaluator_bindings_json
                 ) binding
                 JOIN explicit_reference_successor_v762 target
                   ON target.evaluator_code = binding ->> 'evaluatorCode'
           )
       ),
       statement_timestamp()
  FROM explicit_reference_profile_base_v762 base;

INSERT INTO push_evaluation_profile_events (
    id, project_id, profile_family_id, draft_id, profile_id,
    event_type, reason_code, actor_id,
    old_config_fingerprint, new_config_fingerprint,
    old_prompt_digest, new_prompt_digest, request_fingerprint,
    metadata_json, occurred_at
)
SELECT gen_random_uuid(),
       base.project_id,
       base.profile_family_id,
       NULL,
       base.successor_profile_id,
       'DEFAULT_CHANGED',
       'EXPLICIT_REFERENCE_MARKERS_V762',
       'explicit-reference-markers-v762',
       base.base_snapshot_fingerprint,
       base.successor_snapshot_fingerprint,
       base.base_runtime_configuration_json #>>
           '{evaluatorPromptLineage,promptDigest}',
       base.successor_prompt_digest,
       encode(digest(convert_to(
           'v762-default:' || base.successor_profile_id::text,
           'UTF8'
       ), 'sha256'), 'hex'),
       jsonb_build_object(
           'previousProfileId', base.base_profile_id,
           'publicationId', base.successor_publication_id
       ),
       statement_timestamp()
  FROM explicit_reference_profile_base_v762 base;

INSERT INTO push_evaluation_profile_defaults (
    project_id, profile_family_id, profile_id, set_by, set_at
)
SELECT base.project_id,
       base.profile_family_id,
       base.successor_profile_id,
       'explicit-reference-markers-v762',
       statement_timestamp()
  FROM explicit_reference_profile_base_v762 base
ON CONFLICT (project_id) DO UPDATE
   SET profile_family_id = EXCLUDED.profile_family_id,
       profile_id = EXCLUDED.profile_id,
       set_by = EXCLUDED.set_by,
       set_at = EXCLUDED.set_at;

INSERT INTO push_evaluator_profile_default_events (
    id, project_id, publication_id, selected_by, selected_at
)
SELECT gen_random_uuid(),
       base.project_id,
       base.successor_publication_id,
       'explicit-reference-markers-v762',
       statement_timestamp()
  FROM explicit_reference_profile_base_v762 base;

DO $verify_v762$
DECLARE
    invalid_rows text;
    invalid_projects text;
BEGIN
    SELECT string_agg(source.evaluator_code, ', ' ORDER BY source.evaluator_code)
      INTO invalid_rows
      FROM explicit_reference_successor_v762 source
      JOIN push_evaluator_template_versions successor
        ON successor.id = source.successor_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = source.evaluator_code
     WHERE successor.version_number <> source.base_version_number + 1
        OR successor.base_version_id <> source.base_version_id
        OR successor.content_json IS DISTINCT FROM
             source.successor_content_json
        OR successor.compiled_prompt <> source.successor_compiled_prompt
        OR successor.content_digest <> encode(digest(convert_to(
             pg_temp.push_v762_content_canonical(
                 source.successor_content_json
             ), 'UTF8'
           ), 'sha256'), 'hex')
        OR successor.prompt_digest <> source.successor_prompt_digest
        OR successor.model_configuration_json IS DISTINCT FROM
             source.model_configuration_json
        OR successor.runtime_configuration_json IS DISTINCT FROM
             source.runtime_configuration_json
        OR successor.lint_issues_json IS DISTINCT FROM
             source.successor_lint_issues_json
        OR definition.current_version_id <> source.successor_version_id
        OR definition.production_version_id <> source.successor_version_id
        OR definition.definition_revision <>
             source.base_definition_revision + 1
        OR EXISTS (
             SELECT 1
               FROM unnest(source.required_reference_types) reference_type
              WHERE position(
                  '{{reference:' || reference_type || '}}'
                  IN successor.compiled_prompt
              ) = 0
        );

    SELECT string_agg(base.project_id::text, ', ' ORDER BY base.project_id)
      INTO invalid_projects
      FROM explicit_reference_profile_base_v762 base
      JOIN push_evaluation_profiles profile
        ON profile.id = base.successor_profile_id
       AND profile.project_id = base.project_id
      JOIN push_profile_publication_snapshots snapshot
        ON snapshot.profile_id = base.successor_profile_id
       AND snapshot.project_id = base.project_id
      JOIN push_evaluator_profile_publications publication
        ON publication.id = base.successor_publication_id
       AND publication.project_id = base.project_id
     WHERE profile.version <> base.profile_version + 1
        OR profile.config_fingerprint <>
             base.successor_snapshot_fingerprint
        OR snapshot.snapshot_fingerprint <>
             base.successor_snapshot_fingerprint
        OR snapshot.publication_snapshot_json IS DISTINCT FROM
             base.successor_snapshot_json
        OR publication.profile_id <> base.successor_profile_id
        OR publication.profile_version <> base.profile_version + 1
        OR publication.evaluator_bindings_json IS DISTINCT FROM
             base.successor_evaluator_bindings_json
        OR publication.execution_plan_digest <> base.execution_plan_digest
        OR publication.runtime_configuration_json IS DISTINCT FROM
             base.successor_runtime_configuration_json
        OR jsonb_array_length(publication.evaluator_bindings_json) <>
             jsonb_array_length(base.base_evaluator_bindings_json)
        OR NOT EXISTS (
             SELECT 1
               FROM push_evaluator_profile_default_events event
              WHERE event.project_id = base.project_id
                AND event.publication_id = base.successor_publication_id
        )
        OR NOT EXISTS (
             SELECT 1
               FROM push_evaluation_profile_defaults defaults
              WHERE defaults.project_id = base.project_id
                AND defaults.profile_id = base.successor_profile_id
        );

    IF invalid_rows IS NOT NULL
       OR invalid_projects IS NOT NULL
       OR (SELECT count(*)
             FROM push_evaluator_template_versions
            WHERE created_by = 'explicit-reference-markers-v762') <>
            (SELECT count(*) FROM explicit_reference_successor_v762)
       OR EXISTS (
            SELECT 1
              FROM push_evaluator_template_definitions definition
              JOIN push_evaluator_template_versions version
                ON version.id = definition.current_version_id
               AND version.id = definition.production_version_id
              CROSS JOIN LATERAL jsonb_array_elements_text(
                  coalesce(
                      version.content_json -> 'requiredReferenceTypes',
                      '[]'::jsonb
                  )
              ) reference_type
             WHERE definition.lifecycle_state = 'ACTIVE'
               AND position(
                   '{{reference:' || reference_type || '}}'
                   IN version.compiled_prompt
               ) = 0
       )
       OR EXISTS (
            SELECT 1
              FROM explicit_reference_definition_snapshot_v762 snapshot
              JOIN push_evaluator_template_definitions definition
                USING (evaluator_code)
             WHERE NOT EXISTS (
                 SELECT 1
                   FROM explicit_reference_successor_v762 target
                  WHERE target.evaluator_code = snapshot.evaluator_code
             )
               AND to_jsonb(definition) IS DISTINCT FROM snapshot.definition_json
       ) THEN
        RAISE EXCEPTION 'V762 verification failed: evaluators=%, profiles=%',
            coalesce(invalid_rows, '<clean>'),
            coalesce(invalid_projects, '<clean>')
            USING ERRCODE = '23514';
    END IF;
END
$verify_v762$;

COMMENT ON TABLE push_evaluator_template_versions IS
    'Immutable global evaluator versions; legacy missing project-reference markers are deterministically appended as {{reference:TYPE}} in a visible instruction section.';
