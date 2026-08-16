-- False-zero remediation: exact description length is calculated in trusted
-- code. A continuous linear score is allowed only for the versioned,
-- allowlisted code-point algorithm; arbitrary deterministic code remains
-- ineligible.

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
        IF deterministic IS NOT NULL
           AND deterministic <> 'null'::jsonb
        THEN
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
                'FLAG_EMOJI_ABSENT',
                'KEYCAP_DIGIT_ABSENT',
                'QUESTION_MARK_ABSENT',
                'RAW_EXTERNAL_LINK_ABSENT',
                'DESCRIPTION_NOT_SHORTER_THAN_TITLE',
                'TITLE_CODE_POINT_LIMIT',
                'DESCRIPTION_CODE_POINT_LINEAR_LIMIT'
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
               OR zero_score_min > 10000
            THEN
                RETURN FALSE;
            END IF;
        ELSIF mode <> 'BINARY' THEN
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
       AND jsonb_array_length(scale -> 'anchors') >= 3
       AND scale #> '{anchors,0,value}' = '0'::jsonb
       AND scale #> ARRAY[
           'anchors',
           (jsonb_array_length(scale -> 'anchors') - 1)::TEXT,
           'value'
       ] = '1'::jsonb
       AND (
            mechanism = 'LLM'
            OR algorithm = 'DESCRIPTION_CODE_POINT_LINEAR_LIMIT'
       );
END
$$;

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_evaluator_template_versions
         WHERE NOT push_numeric_v2_runtime_eligible(
             runtime_configuration_json
         )
    ) THEN
        RAISE EXCEPTION
            'ineligible global evaluator runtime survived V612';
    END IF;
END
$$;

COMMENT ON FUNCTION push_numeric_v2_runtime_eligible(JSONB) IS
    'Accepts strict numeric-v2 LLM runtimes, allowlisted binary trusted '
    'algorithms, and the single allowlisted continuous code-point algorithm.';
