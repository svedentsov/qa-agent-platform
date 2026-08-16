-- Publish immutable deterministic successors for the nine binary checks that
-- are completely defined by title/description. Prompt content is retained as
-- human-readable lineage, but these exact versions never call an LLM.

CREATE TEMP TABLE push_deterministic_successor_v611
(
    evaluator_code VARCHAR(120) PRIMARY KEY,
    algorithm VARCHAR(80) NOT NULL,
    parameters JSONB NOT NULL,
    base_version_id UUID,
    successor_version_id UUID NOT NULL DEFAULT gen_random_uuid()
)
ON COMMIT DROP;

INSERT INTO push_deterministic_successor_v611 (
    evaluator_code,
    algorithm,
    parameters
)
VALUES
    ('TOV_AGE_RATING', 'AGE_MARKER_ABSENT', '{}'::jsonb),
    ('TOV_EMOJI_COUNT', 'MAX_EMOJI_COUNT', '{"maximum":1}'::jsonb),
    ('TOV_EMOJI_SPACING', 'EMOJI_SPACING', '{}'::jsonb),
    ('TOV_FLAG_EMOJI', 'FLAG_EMOJI_ABSENT', '{}'::jsonb),
    ('TOV_KEYCAP_DIGIT', 'KEYCAP_DIGIT_ABSENT', '{}'::jsonb),
    ('TOV_QUESTION_MARK', 'QUESTION_MARK_ABSENT', '{}'::jsonb),
    ('TOV_RAW_EXTERNAL_LINK', 'RAW_EXTERNAL_LINK_ABSENT', '{}'::jsonb),
    ('TOV_RELATIVE_LENGTH', 'DESCRIPTION_NOT_SHORTER_THAN_TITLE', '{}'::jsonb),
    ('TOV_TITLE_LENGTH', 'TITLE_CODE_POINT_LIMIT',
        '{"plainLimit":21,"emojiLimit":23}'::jsonb);

UPDATE push_deterministic_successor_v611 target
   SET base_version_id = definition.production_version_id
  FROM push_evaluator_template_definitions definition
 WHERE definition.evaluator_code = target.evaluator_code
   AND definition.current_version_id = definition.production_version_id;

DO $$
BEGIN
    IF (SELECT count(*) FROM push_deterministic_successor_v611) <> 9
       OR EXISTS (
           SELECT 1
             FROM push_deterministic_successor_v611
            WHERE base_version_id IS NULL
       )
    THEN
        RAISE EXCEPTION
            'all nine deterministic predecessors must be exact CURRENT=PRODUCTION';
    END IF;
END
$$;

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
SELECT target.successor_version_id,
       target.evaluator_code,
       next_version.version_number,
       base.id,
       base.content_version,
       base.content_json,
       base.compiled_prompt,
       base.content_digest,
       base.prompt_digest,
       base.model_configuration_json,
       jsonb_set(
           jsonb_set(
               base.runtime_configuration_json,
               '{mechanism}',
               '"DETERMINISTIC"'::jsonb,
               true
           ),
           '{deterministicConfiguration}',
           jsonb_build_object(
               'configurationVersion', 'push-deterministic-evaluator-v1',
               'algorithm', target.algorithm,
               'parameters', target.parameters
           ),
           true
       ),
       base.lint_issues_json,
       encode(digest(convert_to(
           'v611:' || target.evaluator_code || ':' || base.id::text,
           'UTF8'
       ), 'sha256'), 'hex'),
       encode(digest(convert_to(
           'v611-request:' || target.evaluator_code || ':'
               || base.id::text || ':' || target.algorithm || ':'
               || target.parameters::text,
           'UTF8'
       ), 'sha256'), 'hex'),
       'pcqg-false-zero-v611',
       statement_timestamp()
  FROM push_deterministic_successor_v611 target
  JOIN push_evaluator_template_versions base
    ON base.id = target.base_version_id
   AND base.evaluator_code = target.evaluator_code
  CROSS JOIN LATERAL (
      SELECT max(version_number) + 1 AS version_number
        FROM push_evaluator_template_versions version
       WHERE version.evaluator_code = target.evaluator_code
  ) next_version;

UPDATE push_evaluator_template_definitions definition
   SET current_version_id = target.successor_version_id,
       production_version_id = target.successor_version_id,
       definition_revision = definition.definition_revision + 1,
       updated_by = 'pcqg-false-zero-v611',
       updated_at = statement_timestamp()
  FROM push_deterministic_successor_v611 target
 WHERE definition.evaluator_code = target.evaluator_code
   AND definition.current_version_id = target.base_version_id
   AND definition.production_version_id = target.base_version_id;

DO $$
BEGIN
    IF (
        SELECT count(*)
          FROM push_deterministic_successor_v611 target
          JOIN push_evaluator_template_definitions definition
            ON definition.evaluator_code = target.evaluator_code
           AND definition.current_version_id = target.successor_version_id
           AND definition.production_version_id = target.successor_version_id
          JOIN push_evaluator_template_versions version
            ON version.id = target.successor_version_id
           AND version.evaluator_code = target.evaluator_code
         WHERE version.runtime_configuration_json ->> 'mechanism'
                   = 'DETERMINISTIC'
           AND version.runtime_configuration_json
                   #>> '{deterministicConfiguration,algorithm}'
                   = target.algorithm
           AND push_numeric_v2_runtime_eligible(
                   version.runtime_configuration_json
               )
    ) <> 9 THEN
        RAISE EXCEPTION
            'deterministic false-zero successors were not fully published';
    END IF;
END
$$;
