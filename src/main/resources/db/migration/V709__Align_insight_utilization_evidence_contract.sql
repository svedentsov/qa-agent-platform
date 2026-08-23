-- TOV_INSIGHT_UTILIZATION compares push text with insight context, but its v5
-- prompt incorrectly required evidence from insight_title/insight_description.
-- This evaluator must show the observable push fragment that did or did not
-- use the insight; the insight fields remain comparison context. Preserve
-- immutable history and publish a successor whose reason may discuss the
-- missing insight signal while every evidence quote remains a push substring.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE insight_evidence_base_v709 ON COMMIT DROP AS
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
WHERE definition.lifecycle_state = 'ACTIVE'
  AND definition.evaluator_code = 'TOV_INSIGHT_UTILIZATION';

DO $guard_v709$
BEGIN
    IF (SELECT count(*) FROM insight_evidence_base_v709) <> 1
       OR EXISTS (
            SELECT 1
              FROM insight_evidence_base_v709 source
             WHERE source.version_number <> 5
                OR source.compiled_prompt NOT LIKE
                   '%evidence содержит ровно одну точную цитату из полей инсайта%'
                OR source.compiled_prompt NOT LIKE
                   '%"field":"insight_description"%'
                OR source.content_json #>>
                   '{examples,1,expectedEvidence,0,field}'
                   <> 'insight_description'
                OR source.content_json #>>
                   '{examples,2,expectedEvidence,0,field}'
                   <> 'insight_description'
       ) THEN
        RAISE EXCEPTION 'Unexpected insight evidence contract before V709'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v709$;

CREATE TEMP TABLE insight_evidence_prompt_v709 ON COMMIT DROP AS
SELECT
    source.*,
    gen_random_uuid() AS successor_version_id,
    replace(
        replace(
            source.compiled_prompt,
            'evidence=[{"field":"insight_description","quote":"корм для кошки","occurrence":1},{"field":"description","quote":"Загляните в приложение","occurrence":1}]',
            'evidence=[{"field":"description","quote":"Загляните в приложение","occurrence":1}]'
        ),
        'При score<1 evidence содержит ровно одну точную цитату из полей инсайта и одну точную цитату из title либо description.',
        'При score<1 evidence содержит одну или две точные цитаты только из title либо description. Поля insight_title и insight_description являются только контекстом сравнения и запрещены в evidence.'
    ) AS successor_prompt
FROM insight_evidence_base_v709 source;

CREATE TEMP TABLE insight_evidence_successor_v709 ON COMMIT DROP AS
SELECT
    source.*,
    jsonb_set(
        jsonb_set(
            jsonb_set(
                jsonb_set(
                    source.content_json,
                    '{rendererConfiguration,promptTemplate}',
                    to_jsonb(source.successor_prompt),
                    true
                ),
                '{examples,1,expectedEvidence}',
                '[{"field":"description","exactExcerpt":"Загляните в приложение"}]'::jsonb,
                false
            ),
            '{examples,2,expectedEvidence}',
            '[{"field":"title","exactExcerpt":"Роллы к ужину"}]'::jsonb,
            false
        ),
        '{sourceTrace,sourceClauseIds}',
        coalesce(source.content_json #> '{sourceTrace,sourceClauseIds}', '[]'::jsonb)
            || jsonb_build_array(
                'SAMOKAT-20260828-INSIGHT-EVIDENCE-CONTRACT-V709'
            ),
        true
    ) AS successor_content_json
FROM insight_evidence_prompt_v709 source;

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
    successor_prompt,
    encode(
        digest(convert_to(successor_content_json::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    encode(
        digest(
            convert_to('PQEV1', 'UTF8')
            || int4send(octet_length(convert_to(successor_prompt, 'UTF8')))
            || convert_to(successor_prompt, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    model_configuration_json,
    runtime_configuration_json,
    lint_issues_json,
    encode(
        digest(convert_to('v709:' || successor_version_id::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    encode(
        digest(
            convert_to('v709-request:' || successor_version_id::text, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    'insight-evidence-contract-v709',
    statement_timestamp()
FROM insight_evidence_successor_v709;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'insight-evidence-contract-v709',
    updated_at = statement_timestamp()
FROM insight_evidence_successor_v709 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v709$
BEGIN
    IF (SELECT count(*) FROM insight_evidence_successor_v709) <> 1
       OR EXISTS (
            SELECT 1
              FROM insight_evidence_successor_v709 source
              JOIN push_evaluator_template_versions version
                ON version.id = source.successor_version_id
               AND version.base_version_id = source.base_version_id
              JOIN push_evaluator_template_definitions definition
                ON definition.evaluator_code = source.evaluator_code
               AND definition.current_version_id = source.successor_version_id
               AND definition.production_version_id = source.successor_version_id
               AND definition.lifecycle_state = 'ACTIVE'
             WHERE version.version_number <> 6
                OR version.compiled_prompt <> source.successor_prompt
                OR version.content_json #>>
                   '{rendererConfiguration,promptTemplate}'
                   <> version.compiled_prompt
                OR char_length(version.compiled_prompt) > 4000
                OR version.compiled_prompt LIKE
                   '%evidence содержит ровно одну точную цитату из полей инсайта%'
                OR version.compiled_prompt LIKE
                   '%"field":"insight_description"%'
                OR version.compiled_prompt NOT LIKE
                   '%insight_title и insight_description являются только контекстом сравнения и запрещены в evidence%'
                OR version.content_json #>>
                   '{examples,1,expectedEvidence,0,field}' <> 'description'
                OR version.content_json #>>
                   '{examples,2,expectedEvidence,0,field}' <> 'title'
                OR NOT (version.content_json #> '{sourceTrace,sourceClauseIds}')
                   ? 'SAMOKAT-20260828-INSIGHT-EVIDENCE-CONTRACT-V709'
                OR version.content_digest <> encode(
                    digest(convert_to(version.content_json::text, 'UTF8'), 'sha256'),
                    'hex'
                )
       ) THEN
        RAISE EXCEPTION 'Insight utilization evidence alignment failed V709 checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v709$;
