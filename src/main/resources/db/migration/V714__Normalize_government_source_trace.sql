-- V713 published the correct evaluator prompt but used a source clause id
-- outside the catalog's documented identifier grammar. Preserve the immutable
-- v8 record and publish a metadata-only v9 successor with a valid trace id.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE government_base_v714 ON COMMIT DROP AS
SELECT
    definition.evaluator_code,
    version.id AS base_version_id,
    version.version_number,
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
WHERE definition.evaluator_code = 'TOV_RUSSIAN_GOVERNMENT'
  AND definition.lifecycle_state = 'ACTIVE';

DO $guard_v714$
DECLARE
    actual_count integer;
    invalid_rows text;
BEGIN
    SELECT count(*) INTO actual_count FROM government_base_v714;

    SELECT string_agg(
               evaluator_code || ':version=' || version_number,
               '; '
           )
      INTO invalid_rows
      FROM government_base_v714
     WHERE version_number <> 8
        OR NOT (content_json #> '{sourceTrace,sourceClauseIds}')
            ? 'E2E-20260828-GOVERNMENT-GROUNDING-RETRY-V1'
        OR compiled_prompt NOT LIKE '%«от 15 мин»%обязательно score=1%'
        OR compiled_prompt NOT LIKE '%«Для СберПрайм»%'
        OR compiled_prompt NOT LIKE '%occurrence обязан быть 1%'
        OR compiled_prompt NOT LIKE '%score — последнее поле%';

    IF actual_count <> 1 OR invalid_rows IS NOT NULL THEN
        RAISE EXCEPTION
            'Unexpected government evaluator base before V714: count=%, invalid=%',
            actual_count,
            coalesce(invalid_rows, '<none>')
            USING ERRCODE = '23514';
    END IF;
END
$guard_v714$;

CREATE TEMP TABLE government_successor_v714 ON COMMIT DROP AS
SELECT
    source.*,
    gen_random_uuid() AS successor_version_id,
    jsonb_set(
        source.content_json,
        '{sourceTrace,sourceClauseIds}',
        (
            (source.content_json #> '{sourceTrace,sourceClauseIds}')
            - 'E2E-20260828-GOVERNMENT-GROUNDING-RETRY-V1'::text
        ) || jsonb_build_array(
            'SAMOKAT-20260828-GOVERNMENT-GROUNDING-RETRY'
        ),
        true
    ) AS successor_content_json
FROM government_base_v714 source;

DO $content_guard_v714$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM government_successor_v714
         WHERE NOT (successor_content_json #>
                     '{sourceTrace,sourceClauseIds}')
                  ? 'SAMOKAT-20260828-GOVERNMENT-GROUNDING-RETRY'
            OR (successor_content_json #>
                '{sourceTrace,sourceClauseIds}')
                  ? 'E2E-20260828-GOVERNMENT-GROUNDING-RETRY-V1'
            OR successor_content_json #>>
               '{rendererConfiguration,promptTemplate}'
                  <> compiled_prompt
            OR char_length(compiled_prompt) > 4000
    ) THEN
        RAISE EXCEPTION 'V714 government source trace normalization failed'
            USING ERRCODE = '23514';
    END IF;
END
$content_guard_v714$;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT
    successor_version_id,
    evaluator_code,
    version_number + 1,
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
        digest(
            convert_to('v714:' || successor_version_id::text, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    encode(
        digest(
            convert_to(
                'v714-request:' || successor_version_id::text,
                'UTF8'
            ),
            'sha256'
        ),
        'hex'
    ),
    'government-source-trace-v714',
    statement_timestamp()
FROM government_successor_v714;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'government-source-trace-v714',
    updated_at = statement_timestamp()
FROM government_successor_v714 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v714$
BEGIN
    IF (SELECT count(*) FROM government_successor_v714) <> 1
       OR EXISTS (
            SELECT 1
              FROM government_successor_v714 source
              JOIN push_evaluator_template_versions version
                ON version.id = source.successor_version_id
               AND version.base_version_id = source.base_version_id
              JOIN push_evaluator_template_definitions definition
                ON definition.evaluator_code = source.evaluator_code
               AND definition.current_version_id = source.successor_version_id
               AND definition.production_version_id = source.successor_version_id
               AND definition.lifecycle_state = 'ACTIVE'
             WHERE version.version_number <> 9
                OR version.compiled_prompt <> source.compiled_prompt
                OR NOT (version.content_json #>
                        '{sourceTrace,sourceClauseIds}')
                     ? 'SAMOKAT-20260828-GOVERNMENT-GROUNDING-RETRY'
                OR (version.content_json #>
                    '{sourceTrace,sourceClauseIds}')
                     ? 'E2E-20260828-GOVERNMENT-GROUNDING-RETRY-V1'
                OR version.content_digest <> encode(
                    digest(
                        convert_to(version.content_json::text, 'UTF8'),
                        'sha256'
                    ),
                    'hex'
                )
       ) THEN
        RAISE EXCEPTION 'Government source trace V714 verification failed'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v714$;
