-- Publish an immutable successor for every current numeric default whose
-- frozen legacy batch threshold is exactly zero. Non-zero or inconsistent
-- legacy thresholds remain on their historical engine because comparing the
-- rounded legacy display score to a percent threshold is not equivalent to
-- comparing the raw fraction in decision-policy-v1. Historical profile rows
-- and publication snapshots remain byte-for-byte untouched.

CREATE EXTENSION IF NOT EXISTS pgcrypto;

LOCK TABLE push_evaluation_profiles IN SHARE ROW EXCLUSIVE MODE;
LOCK TABLE push_profile_publication_snapshots IN SHARE ROW EXCLUSIVE MODE;
LOCK TABLE push_evaluator_profile_publications IN SHARE ROW EXCLUSIVE MODE;
LOCK TABLE push_evaluation_profile_defaults IN SHARE ROW EXCLUSIVE MODE;
LOCK TABLE push_evaluator_profile_default_events IN SHARE ROW EXCLUSIVE MODE;

ALTER TABLE push_profile_publication_snapshots
    ADD COLUMN score_decision_policy_schema_version VARCHAR(80)
        GENERATED ALWAYS AS (
            publication_snapshot_json #>>
                '{score,decisionPolicy,definition,schemaVersion}'
        ) STORED,
    ADD COLUMN score_decision_policy_digest VARCHAR(64)
        GENERATED ALWAYS AS (
            publication_snapshot_json #>>
                '{score,decisionPolicy,policyDigest}'
        ) STORED;

ALTER TABLE push_profile_publication_snapshots
    ADD CONSTRAINT chk_push_profile_score_decision_policy
        CHECK (
            (
                score_decision_policy_schema_version IS NULL
                AND score_decision_policy_digest IS NULL
            )
            OR (
                score_decision_policy_schema_version IS NOT DISTINCT FROM
                    'push-score-decision-policy-v1'
                AND score_decision_policy_digest ~ '^[0-9a-f]{64}$'
                AND publication_snapshot_json #>>
                    '{score,decisionPolicy,snapshotVersion}'
                    IS NOT DISTINCT FROM
                    'push-score-decision-policy-snapshot-v1'
                AND publication_snapshot_json #>>
                    '{score,scorePolicyVersion}' IS NOT DISTINCT FROM
                    'push-score-decision-policy-v1'
                AND publication_snapshot_json #>>
                    '{score,scorePolicyDigest}' IS NOT DISTINCT FROM
                    score_decision_policy_digest
                AND publication_snapshot_json #>
                    '{score,decisionPolicy,definition}' IS NOT DISTINCT FROM
                    publication_snapshot_json #> '{form,decisionPolicy}'
                AND publication_snapshot_json #>>
                    '{score,decisionPolicy,definition,platformHardGatePolicyVersion}'
                    IS NOT DISTINCT FROM
                    'push-hard-gates-v1'
                AND NOT jsonb_path_exists(
                    publication_snapshot_json #>
                        '{score,decisionPolicy,definition}',
                    '$.** ? (@ == "BLOCK")'
                )
            )
        );

CREATE INDEX idx_push_profile_score_decision_policy_digest
    ON push_profile_publication_snapshots(
        project_id, score_decision_policy_digest, profile_id
    )
    WHERE score_decision_policy_digest IS NOT NULL;

COMMENT ON COLUMN push_profile_publication_snapshots
    .score_decision_policy_schema_version IS
    'Nullable generated lineage for legacy-readable profile-owned decision policies.';
COMMENT ON COLUMN push_profile_publication_snapshots
    .score_decision_policy_digest IS
    'Canonical SHA-256 of the immutable profile-owned decision policy definition.';

CREATE OR REPLACE FUNCTION pg_temp.push_v768_json_string(value text)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $json_string_v768$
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
$json_string_v768$;

CREATE OR REPLACE FUNCTION pg_temp.push_v768_canonical_json(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $canonical_json_v768$
DECLARE
    rendered text;
BEGIN
    CASE jsonb_typeof(value)
        WHEN 'object' THEN
            SELECT '{' || coalesce(string_agg(
                       pg_temp.push_v768_json_string(key) || ':' ||
                       pg_temp.push_v768_canonical_json(item),
                       ',' ORDER BY key
                   ), '') || '}'
              INTO rendered
              FROM jsonb_each(value) entry(key, item);
        WHEN 'array' THEN
            SELECT '[' || coalesce(string_agg(
                       pg_temp.push_v768_canonical_json(item),
                       ',' ORDER BY ordinal
                   ), '') || ']'
              INTO rendered
              FROM jsonb_array_elements(value)
                   WITH ORDINALITY entry(item, ordinal);
        WHEN 'string' THEN
            rendered := pg_temp.push_v768_json_string(value #>> '{}');
        ELSE
            rendered := value::text;
    END CASE;
    RETURN rendered;
END
$canonical_json_v768$;

CREATE OR REPLACE FUNCTION pg_temp.push_v768_json_digest(value jsonb)
RETURNS text
LANGUAGE sql
IMMUTABLE
STRICT
AS $json_digest_v768$
    SELECT encode(digest(convert_to(
        pg_temp.push_v768_canonical_json(value), 'UTF8'
    ), 'sha256'), 'hex')
$json_digest_v768$;

CREATE OR REPLACE FUNCTION pg_temp.push_v768_json_scalar(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
AS $json_scalar_v768$
BEGIN
    IF value IS NULL OR jsonb_typeof(value) = 'null' THEN
        RETURN 'null';
    END IF;
    IF jsonb_typeof(value) = 'string' THEN
        RETURN pg_temp.push_v768_json_string(value #>> '{}');
    END IF;
    RETURN value::text;
END
$json_scalar_v768$;

-- Enum-keyed reference maps use the Java enum declaration order, not JSON
-- key order. This is the only non-generic part of the form fingerprint.
CREATE OR REPLACE FUNCTION pg_temp.push_v768_reference_map(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
AS $reference_map_v768$
DECLARE
    rendered text;
BEGIN
    IF value IS NULL OR jsonb_typeof(value) = 'null' THEN
        RETURN '{}';
    END IF;
    SELECT '{' || coalesce(string_agg(
               pg_temp.push_v768_json_string(key) || ':' ||
                   pg_temp.push_v768_canonical_json(item),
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
$reference_map_v768$;

CREATE OR REPLACE FUNCTION pg_temp.push_v768_evaluator_selections(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $evaluator_selections_v768$
DECLARE
    rendered text;
BEGIN
    SELECT '[' || coalesce(string_agg(
               '{"evaluatorCode":' ||
                   pg_temp.push_v768_json_scalar(item -> 'evaluatorCode') ||
               ',"evaluatorVersionId":' ||
                   pg_temp.push_v768_json_scalar(
                       item -> 'evaluatorVersionId'
                   ) ||
               ',"referenceBindings":' ||
                   pg_temp.push_v768_reference_map(
                       item -> 'referenceBindings'
                   ) ||
               ',"referenceEntryBindings":' ||
                   pg_temp.push_v768_reference_map(
                       item -> 'referenceEntryBindings'
                   ) || '}',
               ',' ORDER BY ordinal
           ), '') || ']'
      INTO rendered
      FROM jsonb_array_elements(value)
           WITH ORDINALITY entry(item, ordinal);
    RETURN rendered;
END
$evaluator_selections_v768$;

CREATE OR REPLACE FUNCTION pg_temp.push_v768_profile_form_canonical(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $profile_form_canonical_v768$
BEGIN
    RETURN '{"allowances":' ||
        pg_temp.push_v768_canonical_json(value -> 'allowances') ||
        CASE WHEN value -> 'decisionPolicy' IS NULL THEN ''
             ELSE ',"decisionPolicy":' ||
                  pg_temp.push_v768_canonical_json(
                      value -> 'decisionPolicy'
                  )
        END || ',"description":' ||
        pg_temp.push_v768_json_scalar(value -> 'description') ||
        ',"evaluatorBindings":' ||
        pg_temp.push_v768_evaluator_selections(
            value -> 'evaluatorBindings'
        ) || ',"name":' ||
        pg_temp.push_v768_json_scalar(value -> 'name') ||
        ',"preset":' ||
        pg_temp.push_v768_json_scalar(value -> 'preset') ||
        ',"schemaVersion":' ||
        pg_temp.push_v768_json_scalar(value -> 'schemaVersion') ||
        CASE WHEN value -> 'scoreFormula' IS NULL THEN ''
             ELSE ',"scoreFormula":' ||
                  pg_temp.push_v768_canonical_json(
                      value -> 'scoreFormula'
                  )
        END || '}';
END
$profile_form_canonical_v768$;

CREATE OR REPLACE FUNCTION pg_temp.push_v768_profile_form_digest(value jsonb)
RETURNS text
LANGUAGE sql
IMMUTABLE
STRICT
AS $profile_form_digest_v768$
    SELECT encode(digest(convert_to(
        pg_temp.push_v768_profile_form_canonical(value), 'UTF8'
    ), 'sha256'), 'hex')
$profile_form_digest_v768$;

CREATE OR REPLACE FUNCTION pg_temp.push_v768_decision_policy(value jsonb)
RETURNS jsonb
LANGUAGE sql
STABLE
STRICT
AS $decision_policy_v768$
WITH core_target(ordinal, evaluator_code) AS (
    VALUES
        (1, 'TOV_MESSAGE_SPECIFICITY'),
        (2, 'TOV_PART_COHERENCE'),
        (3, 'TOV_PART_INDEPENDENCE'),
        (4, 'TOV_METAPHOR_NATURALNESS'),
        (5, 'TOV_SEMANTIC_REDUNDANCY'),
        (6, 'TOV_PRAGMATIC_APPROPRIATENESS'),
        (7, 'TOV_RUSSIAN_ORTHOGRAPHY'),
        (8, 'TOV_RUSSIAN_SYNTAX'),
        (9, 'TOV_RUSSIAN_GOVERNMENT'),
        (10, 'TOV_RUSSIAN_AGREEMENT'),
        (11, 'TOV_RUSSIAN_COLLOCATION')
), selected AS (
    SELECT target.ordinal,
           target.evaluator_code,
           EXISTS (
               SELECT 1
                 FROM jsonb_array_elements(
                     value #> '{scoreFormula,evaluatorWeights}'
                 ) weight
                WHERE weight ->> 'evaluatorCode' = target.evaluator_code
           ) AS scoring
      FROM core_target target
     WHERE EXISTS (
         SELECT 1
           FROM jsonb_array_elements(value -> 'evaluatorBindings') binding
          WHERE binding ->> 'evaluatorCode' = target.evaluator_code
     )
), floor_definition AS (
    SELECT coalesce(
               jsonb_agg(to_jsonb(evaluator_code) ORDER BY ordinal),
               '[]'::jsonb
           ) AS targets,
           coalesce(bool_or(NOT scoring), false) AS allow_advisory,
           count(*) AS target_count
      FROM selected
)
SELECT jsonb_build_object(
    'schemaVersion', 'push-score-decision-policy-v1',
    'rowVerdictBands', jsonb_build_array(
        jsonb_build_object(
            'verdict', 'REVIEW',
            'minInclusive', 0::numeric,
            'maxExclusive', 0.65::numeric
        ),
        jsonb_build_object(
            'verdict', 'WARN',
            'minInclusive', 0.65::numeric,
            'maxExclusive', 0.8::numeric
        ),
        jsonb_build_object(
            'verdict', 'PASS',
            'minInclusive', 0.8::numeric,
            'maxInclusive', 1::numeric
        )
    ),
    'floorRules', CASE WHEN floor_definition.target_count = 0
        THEN '[]'::jsonb
        ELSE jsonb_build_array(jsonb_build_object(
            'scope', 'EVALUATOR',
            'targets', floor_definition.targets,
            'minimumScore', 0.75::numeric,
            'onBreach', 'REVIEW',
            'allowAdvisory', floor_definition.allow_advisory
        ))
    END,
    'incompleteResultAction', 'REVIEW',
    'batchPolicy', jsonb_build_object(
        'inheritWorstRowVerdict', true,
        'partialFailureAction', 'REVIEW',
        'incompleteAuditAction', 'REVIEW',
        'minimumScore', 0::numeric,
        'belowMinimumAction', 'REVIEW'
    ),
    'platformHardGatePolicyVersion', 'push-hard-gates-v1'
)
  FROM floor_definition
$decision_policy_v768$;

CREATE TEMP TABLE push_score_decision_policy_base_v768 ON COMMIT DROP AS
SELECT defaults.project_id,
       defaults.profile_family_id,
       profile.id AS base_profile_id,
       profile.name AS profile_name,
       profile.version AS base_profile_version,
       profile.profile_schema_version,
       profile.platform_profile,
       profile.brand_policy,
       profile.rules_json,
       profile.thresholds_json,
       profile.model_capability_profile,
       profile.config_fingerprint AS base_config_fingerprint,
       snapshot.form_fingerprint AS base_form_fingerprint,
       snapshot.snapshot_fingerprint AS base_snapshot_fingerprint,
       snapshot.publication_snapshot_json AS base_snapshot_json,
       publication.id AS base_publication_id,
       publication.publication_version,
       publication.evaluator_bindings_json,
       publication.execution_plan_digest,
       publication.runtime_configuration_json AS base_runtime_json,
       gen_random_uuid() AS successor_profile_id,
       gen_random_uuid() AS successor_publication_id
  FROM push_evaluation_profile_defaults defaults
  JOIN push_evaluation_profiles profile
    ON profile.project_id = defaults.project_id
   AND profile.id = defaults.profile_id
  JOIN push_profile_publication_snapshots snapshot
    ON snapshot.project_id = profile.project_id
   AND snapshot.profile_id = profile.id
  JOIN push_evaluator_profile_publications publication
    ON publication.project_id = profile.project_id
   AND publication.profile_id = profile.id
   AND publication.profile_version = profile.version
 WHERE profile.status = 'PUBLISHED'
   AND snapshot.publication_snapshot_json #>
       '{form,scoreFormula}' IS NOT NULL
   AND snapshot.publication_snapshot_json #>
       '{form,decisionPolicy}' IS NULL
   AND snapshot.publication_snapshot_json #>
       '{score,decisionPolicy}' IS NULL
   AND profile.thresholds_json -> 'decisionPolicy' IS NULL
   AND publication.runtime_configuration_json #>
       '{scorePolicy,decisionPolicy}' IS NULL
   AND jsonb_typeof(profile.thresholds_json -> 'batchThreshold') = 'number'
   AND (profile.thresholds_json ->> 'batchThreshold')::numeric = 0
   AND jsonb_typeof(snapshot.publication_snapshot_json #>
       '{score,batchThreshold}') = 'number'
   AND (snapshot.publication_snapshot_json #>>
       '{score,batchThreshold}')::numeric = 0
   AND jsonb_typeof(publication.runtime_configuration_json #>
       '{scorePolicy,batchThreshold}') = 'number'
   AND (publication.runtime_configuration_json #>>
       '{scorePolicy,batchThreshold}')::numeric = 0;

DO $base_guard_v768$
DECLARE
    invalid_projects text;
BEGIN
    SELECT string_agg(
               base.project_id::text || '[' || diagnostic.reasons || ']',
               ', ' ORDER BY base.project_id
           )
      INTO invalid_projects
      FROM push_score_decision_policy_base_v768 base
      CROSS JOIN LATERAL (
          SELECT nullif(concat_ws(
              ',',
              CASE WHEN base.profile_schema_version IS DISTINCT FROM
                         'push-evaluation-profile-v1'
                   THEN 'profile-schema' END,
              CASE WHEN base.base_config_fingerprint IS DISTINCT FROM
                         base.base_snapshot_fingerprint
                   THEN 'profile-fingerprint' END,
              CASE WHEN base.base_form_fingerprint IS DISTINCT FROM
                         pg_temp.push_v768_profile_form_digest(
                             base.base_snapshot_json -> 'form'
                         )
                   THEN 'form-fingerprint' END,
              CASE WHEN base.base_snapshot_fingerprint IS DISTINCT FROM
                         pg_temp.push_v768_json_digest(
                             base.base_snapshot_json - 'snapshotFingerprint'
                         )
                   THEN 'snapshot-fingerprint' END,
              CASE WHEN base.base_snapshot_json ->> 'snapshotFingerprint'
                         IS DISTINCT FROM
                         base.base_snapshot_fingerprint
                   THEN 'snapshot-payload-fingerprint' END,
              CASE WHEN base.base_runtime_json ->>
                         'profileConfigFingerprint' IS DISTINCT FROM
                         base.base_snapshot_fingerprint
                   THEN 'runtime-fingerprint' END,
              CASE WHEN base.base_runtime_json #>
                         '{scorePolicy,scoreFormula}' IS DISTINCT FROM
                         base.base_snapshot_json #> '{score,scoreFormula}'
                   THEN 'runtime-formula' END,
              CASE WHEN base.thresholds_json -> 'scoreFormula'
                         IS DISTINCT FROM
                         base.base_snapshot_json #> '{score,scoreFormula}'
                   THEN 'profile-formula' END,
              CASE WHEN base.base_snapshot_json #>>
                         '{score,scoreFormula,formulaDigest}'
                         IS DISTINCT FROM
                         pg_temp.push_v768_json_digest(
                             base.base_snapshot_json #>
                                 '{form,scoreFormula}'
                         )
                   THEN 'formula-digest' END,
              CASE WHEN EXISTS (
                   SELECT 1
                     FROM push_evaluation_profiles collision
                    WHERE collision.project_id = base.project_id
                      AND collision.name = base.profile_name
                      AND collision.version =
                          base.base_profile_version + 1
              ) THEN 'successor-collision' END
          ), '') AS reasons
      ) diagnostic
     WHERE diagnostic.reasons IS NOT NULL;

    IF invalid_projects IS NOT NULL THEN
        RAISE EXCEPTION 'V768 numeric default drift: %', invalid_projects
            USING ERRCODE = '23514';
    END IF;
END
$base_guard_v768$;

ALTER TABLE push_score_decision_policy_base_v768
    ADD COLUMN policy_definition jsonb,
    ADD COLUMN policy_digest text,
    ADD COLUMN policy_snapshot jsonb,
    ADD COLUMN successor_form jsonb,
    ADD COLUMN successor_form_fingerprint text,
    ADD COLUMN successor_score jsonb,
    ADD COLUMN successor_snapshot_unsigned jsonb,
    ADD COLUMN successor_snapshot_fingerprint text,
    ADD COLUMN successor_snapshot_json jsonb,
    ADD COLUMN successor_runtime_json jsonb,
    ADD COLUMN successor_thresholds_json jsonb;

UPDATE push_score_decision_policy_base_v768 base
   SET policy_definition = pg_temp.push_v768_decision_policy(
           base.base_snapshot_json -> 'form'
       );

UPDATE push_score_decision_policy_base_v768 base
   SET policy_digest = pg_temp.push_v768_json_digest(
           base.policy_definition
       );

UPDATE push_score_decision_policy_base_v768 base
   SET policy_snapshot = jsonb_build_object(
           'snapshotVersion',
               'push-score-decision-policy-snapshot-v1',
           'definition', base.policy_definition,
           'policyDigest', base.policy_digest
       ),
       successor_form = (base.base_snapshot_json -> 'form') ||
           jsonb_build_object('decisionPolicy', base.policy_definition);

UPDATE push_score_decision_policy_base_v768 base
   SET successor_form_fingerprint =
           pg_temp.push_v768_profile_form_digest(base.successor_form),
       successor_score = (base.base_snapshot_json -> 'score') ||
           jsonb_build_object(
               'scorePolicyVersion',
                   'push-score-decision-policy-v1',
               'scorePolicyDigest', base.policy_digest,
               'decisionPolicy', base.policy_snapshot
           );

UPDATE push_score_decision_policy_base_v768 base
   SET successor_snapshot_unsigned =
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
           '{score}', base.successor_score, false
       );

UPDATE push_score_decision_policy_base_v768 base
   SET successor_snapshot_fingerprint =
           pg_temp.push_v768_json_digest(
               base.successor_snapshot_unsigned
           );

UPDATE push_score_decision_policy_base_v768 base
   SET successor_snapshot_json = base.successor_snapshot_unsigned ||
           jsonb_build_object(
               'snapshotFingerprint',
               base.successor_snapshot_fingerprint
           ),
       successor_runtime_json = jsonb_set(
           jsonb_set(
               base.base_runtime_json,
               '{profileConfigFingerprint}',
               to_jsonb(base.successor_snapshot_fingerprint),
               false
           ),
           '{scorePolicy,decisionPolicy}',
           base.policy_snapshot,
           true
       ),
       successor_thresholds_json = base.thresholds_json ||
           jsonb_build_object('decisionPolicy', base.policy_snapshot);

DO $construction_guard_v768$
DECLARE
    invalid_projects text;
BEGIN
    SELECT string_agg(base.project_id::text, ', ' ORDER BY base.project_id)
      INTO invalid_projects
      FROM push_score_decision_policy_base_v768 base
     WHERE base.policy_digest IS DISTINCT FROM
               pg_temp.push_v768_json_digest(base.policy_definition)
        OR base.policy_definition ->> 'schemaVersion' IS DISTINCT FROM
               'push-score-decision-policy-v1'
        OR base.policy_definition #>>
               '{rowVerdictBands,0,verdict}' IS DISTINCT FROM 'REVIEW'
        OR (base.policy_definition #>>
               '{rowVerdictBands,0,maxExclusive}')::numeric
               IS DISTINCT FROM 0.65
        OR base.policy_definition #>>
               '{rowVerdictBands,1,verdict}' IS DISTINCT FROM 'WARN'
        OR (base.policy_definition #>>
               '{rowVerdictBands,1,maxExclusive}')::numeric
               IS DISTINCT FROM 0.80
        OR base.policy_definition #>>
               '{rowVerdictBands,2,verdict}' IS DISTINCT FROM 'PASS'
        OR jsonb_path_exists(base.policy_definition, '$.** ? (@ == "BLOCK")')
        OR EXISTS (
             SELECT 1
               FROM jsonb_array_elements(
                   base.policy_definition -> 'floorRules'
               ) floor_rule
              WHERE jsonb_typeof(floor_rule) IS DISTINCT FROM 'object'
                 OR jsonb_typeof(floor_rule -> 'minimumScore')
                    IS DISTINCT FROM 'number'
                 OR (floor_rule ->> 'minimumScore')::numeric
                    IS DISTINCT FROM 0.75
                 OR floor_rule ->> 'onBreach'
                    IS DISTINCT FROM 'REVIEW'
        )
        OR base.policy_definition #>>
               '{batchPolicy,partialFailureAction}'
               IS DISTINCT FROM 'REVIEW'
        OR base.policy_definition #>>
               '{batchPolicy,incompleteAuditAction}'
               IS DISTINCT FROM 'REVIEW'
        OR base.policy_definition #>>
               '{batchPolicy,belowMinimumAction}'
               IS DISTINCT FROM 'REVIEW'
        OR (base.policy_definition #>>
               '{batchPolicy,minimumScore}')::numeric IS DISTINCT FROM 0
        OR base.policy_definition ->> 'platformHardGatePolicyVersion'
               IS DISTINCT FROM
               'push-hard-gates-v1'
        OR base.successor_form_fingerprint IS DISTINCT FROM
               pg_temp.push_v768_profile_form_digest(base.successor_form)
        OR base.successor_snapshot_fingerprint IS DISTINCT FROM
               pg_temp.push_v768_json_digest(
                   base.successor_snapshot_json - 'snapshotFingerprint'
               )
        OR base.successor_snapshot_json ->> 'snapshotFingerprint'
               IS DISTINCT FROM
               base.successor_snapshot_fingerprint
        OR base.successor_snapshot_json #>
               '{score,decisionPolicy}' IS DISTINCT FROM
               base.policy_snapshot
        OR base.successor_snapshot_json #>
               '{form,decisionPolicy}' IS DISTINCT FROM
               base.policy_definition
        OR base.successor_snapshot_json #>
               '{score,scoreFormula}' IS DISTINCT FROM
               base.base_snapshot_json #> '{score,scoreFormula}'
        OR base.successor_runtime_json #>
               '{scorePolicy,decisionPolicy}' IS DISTINCT FROM
               base.policy_snapshot
        OR base.successor_runtime_json ->>
               'profileConfigFingerprint' IS DISTINCT FROM
               base.successor_snapshot_fingerprint
        OR base.successor_thresholds_json ->
               'decisionPolicy' IS DISTINCT FROM base.policy_snapshot;

    IF invalid_projects IS NOT NULL THEN
        RAISE EXCEPTION 'V768 successor construction failed: %',
            invalid_projects USING ERRCODE = '23514';
    END IF;
END
$construction_guard_v768$;

INSERT INTO push_evaluation_profiles (
    id, project_id, name, version, status, profile_schema_version,
    platform_profile, brand_policy, rules_json, thresholds_json,
    model_capability_profile, config_fingerprint,
    created_by, created_at, updated_at
)
SELECT base.successor_profile_id,
       base.project_id,
       base.profile_name,
       base.base_profile_version + 1,
       'PUBLISHED',
       base.profile_schema_version,
       base.platform_profile,
       base.brand_policy,
       base.rules_json,
       base.successor_thresholds_json,
       base.model_capability_profile,
       base.successor_snapshot_fingerprint,
       'profile-score-decision-policy-v768',
       statement_timestamp(),
       statement_timestamp()
  FROM push_score_decision_policy_base_v768 base;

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
  FROM push_score_decision_policy_base_v768 base;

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
       base.successor_snapshot_json #>> '{policy,policyVersion}',
       base.successor_snapshot_json #>> '{policy,policyDigest}',
       base.successor_snapshot_json #>> '{policy,ruleCatalogDigest}',
       base.successor_score ->> 'definitionVersion',
       base.successor_score ->> 'definitionDigest',
       base.successor_snapshot_json,
       'profile-score-decision-policy-v768',
       statement_timestamp()
  FROM push_score_decision_policy_base_v768 base;

INSERT INTO push_evaluator_profile_publications (
    id, project_id, profile_id, profile_version, publication_version,
    evaluator_bindings_json, execution_plan_digest,
    runtime_configuration_json, published_by, published_at
)
SELECT base.successor_publication_id,
       base.project_id,
       base.successor_profile_id,
       base.base_profile_version + 1,
       base.publication_version,
       base.evaluator_bindings_json,
       base.execution_plan_digest,
       base.successor_runtime_json,
       'profile-score-decision-policy-v768',
       statement_timestamp()
  FROM push_score_decision_policy_base_v768 base;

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
       'PROFILE_SCORE_DECISION_POLICY_V768',
       'profile-score-decision-policy-v768',
       base.base_snapshot_fingerprint,
       base.successor_snapshot_fingerprint,
       base.base_runtime_json #>>
           '{evaluatorPromptLineage,promptDigest}',
       base.successor_runtime_json #>>
           '{evaluatorPromptLineage,promptDigest}',
       encode(digest(convert_to(
           'v768-profile:' || base.successor_profile_id::text,
           'UTF8'
       ), 'sha256'), 'hex'),
       jsonb_build_object(
           'baseProfileId', base.base_profile_id,
           'basePublicationId', base.base_publication_id,
           'successorPublicationId', base.successor_publication_id,
           'decisionPolicyVersion',
               'push-score-decision-policy-v1',
           'decisionPolicyDigest', base.policy_digest
       ),
       statement_timestamp()
  FROM push_score_decision_policy_base_v768 base;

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
       'PROFILE_SCORE_DECISION_POLICY_V768',
       'profile-score-decision-policy-v768',
       base.base_snapshot_fingerprint,
       base.successor_snapshot_fingerprint,
       base.base_runtime_json #>>
           '{evaluatorPromptLineage,promptDigest}',
       base.successor_runtime_json #>>
           '{evaluatorPromptLineage,promptDigest}',
       encode(digest(convert_to(
           'v768-default:' || base.successor_profile_id::text,
           'UTF8'
       ), 'sha256'), 'hex'),
       jsonb_build_object(
           'previousProfileId', base.base_profile_id,
           'publicationId', base.successor_publication_id,
           'decisionPolicyDigest', base.policy_digest
       ),
       statement_timestamp()
  FROM push_score_decision_policy_base_v768 base;

INSERT INTO push_evaluation_profile_defaults (
    project_id, profile_family_id, profile_id, set_by, set_at
)
SELECT base.project_id,
       base.profile_family_id,
       base.successor_profile_id,
       'profile-score-decision-policy-v768',
       statement_timestamp()
  FROM push_score_decision_policy_base_v768 base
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
       'profile-score-decision-policy-v768',
       statement_timestamp()
  FROM push_score_decision_policy_base_v768 base;

DO $verify_v768$
DECLARE
    invalid_projects text;
BEGIN
    SELECT string_agg(base.project_id::text, ', ' ORDER BY base.project_id)
      INTO invalid_projects
      FROM push_score_decision_policy_base_v768 base
      JOIN push_evaluation_profiles successor_profile
        ON successor_profile.project_id = base.project_id
       AND successor_profile.id = base.successor_profile_id
      JOIN push_profile_publication_snapshots successor_snapshot
        ON successor_snapshot.project_id = base.project_id
       AND successor_snapshot.profile_id = base.successor_profile_id
      JOIN push_evaluator_profile_publications successor_publication
        ON successor_publication.project_id = base.project_id
       AND successor_publication.id = base.successor_publication_id
     WHERE successor_profile.version IS DISTINCT FROM
               base.base_profile_version + 1
        OR successor_profile.config_fingerprint IS DISTINCT FROM
               base.successor_snapshot_fingerprint
        OR successor_snapshot.snapshot_fingerprint IS DISTINCT FROM
               base.successor_snapshot_fingerprint
        OR successor_snapshot.score_decision_policy_schema_version
               IS DISTINCT FROM
               'push-score-decision-policy-v1'
        OR successor_snapshot.score_decision_policy_digest IS DISTINCT FROM
               base.policy_digest
        OR successor_snapshot.publication_snapshot_json IS DISTINCT FROM
               base.successor_snapshot_json
        OR successor_publication.evaluator_bindings_json IS DISTINCT FROM
               base.evaluator_bindings_json
        OR successor_publication.execution_plan_digest IS DISTINCT FROM
               base.execution_plan_digest
        OR successor_publication.runtime_configuration_json IS DISTINCT FROM
               base.successor_runtime_json
        OR NOT EXISTS (
             SELECT 1
               FROM push_evaluation_profile_defaults defaults
              WHERE defaults.project_id = base.project_id
                AND defaults.profile_id = base.successor_profile_id
        )
        OR NOT EXISTS (
             SELECT 1
               FROM push_evaluator_profile_default_events event
              WHERE event.project_id = base.project_id
                AND event.publication_id = base.successor_publication_id
        )
        OR NOT EXISTS (
             SELECT 1
               FROM push_profile_publication_snapshots historical
              WHERE historical.project_id = base.project_id
                AND historical.profile_id = base.base_profile_id
                AND historical.snapshot_fingerprint =
                    base.base_snapshot_fingerprint
                AND historical.publication_snapshot_json IS NOT DISTINCT FROM
                    base.base_snapshot_json
                AND historical.score_decision_policy_digest IS NULL
        );

    IF invalid_projects IS NOT NULL THEN
        RAISE EXCEPTION 'V768 verification failed: %', invalid_projects
            USING ERRCODE = '23514';
    END IF;
END
$verify_v768$;

COMMENT ON TABLE push_profile_publication_snapshots IS
    'Append-only exact profile publications. Legacy rows may omit decisionPolicy; new numeric publications persist its typed definition and canonical digest.';
