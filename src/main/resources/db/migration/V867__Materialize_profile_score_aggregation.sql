-- Materialize the default aggregation introduced for profile score groups and
-- evaluator weights. The old JSON shape deserializes to AVERAGE in Java, but
-- its persisted form fingerprint does not include that materialized field.
-- Normalize active PostgreSQL state once and remap every profile-derived
-- fingerprint so published versions remain readable by the current contract.

SET LOCAL lock_timeout = '30s';
SET LOCAL statement_timeout = '10min';

CREATE EXTENSION IF NOT EXISTS pgcrypto;

LOCK TABLE push_evaluation_profile_drafts,
           push_profile_publication_snapshots,
           push_evaluation_profiles,
           push_evaluation_profile_events,
           push_evaluation_state_events,
           push_evaluator_profile_publications
    IN SHARE ROW EXCLUSIVE MODE;

CREATE OR REPLACE FUNCTION pg_temp.push_v867_json_string(value text)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $json_string_v867$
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
$json_string_v867$;

CREATE OR REPLACE FUNCTION pg_temp.push_v867_canonical_json(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $canonical_json_v867$
DECLARE
    rendered text;
BEGIN
    CASE jsonb_typeof(value)
        WHEN 'object' THEN
            SELECT '{' || coalesce(string_agg(
                       pg_temp.push_v867_json_string(key) || ':' ||
                       pg_temp.push_v867_canonical_json(item),
                       ',' ORDER BY key
                   ), '') || '}'
              INTO rendered
              FROM jsonb_each(value) entry(key, item);
        WHEN 'array' THEN
            SELECT '[' || coalesce(string_agg(
                       pg_temp.push_v867_canonical_json(item),
                       ',' ORDER BY ordinal
                   ), '') || ']'
              INTO rendered
              FROM jsonb_array_elements(value)
                   WITH ORDINALITY entry(item, ordinal);
        WHEN 'string' THEN
            rendered := pg_temp.push_v867_json_string(value #>> '{}');
        ELSE
            rendered := value::text;
    END CASE;
    RETURN rendered;
END
$canonical_json_v867$;

CREATE OR REPLACE FUNCTION pg_temp.push_v867_json_digest(value jsonb)
RETURNS text
LANGUAGE sql
IMMUTABLE
STRICT
AS $json_digest_v867$
    SELECT encode(digest(convert_to(
        pg_temp.push_v867_canonical_json(value), 'UTF8'
    ), 'sha256'), 'hex')
$json_digest_v867$;

CREATE OR REPLACE FUNCTION pg_temp.push_v867_json_scalar(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
AS $json_scalar_v867$
BEGIN
    IF value IS NULL OR jsonb_typeof(value) = 'null' THEN
        RETURN 'null';
    END IF;
    IF jsonb_typeof(value) = 'string' THEN
        RETURN pg_temp.push_v867_json_string(value #>> '{}');
    END IF;
    RETURN value::text;
END
$json_scalar_v867$;

-- Reference maps are Java enum-keyed maps. Jackson orders those keys by enum
-- declaration order when ORDER_MAP_ENTRIES_BY_KEYS is enabled.
CREATE OR REPLACE FUNCTION pg_temp.push_v867_reference_map(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
AS $reference_map_v867$
DECLARE
    rendered text;
BEGIN
    IF value IS NULL OR jsonb_typeof(value) = 'null' THEN
        RETURN '{}';
    END IF;
    SELECT '{' || coalesce(string_agg(
               pg_temp.push_v867_json_string(key) || ':' ||
                   pg_temp.push_v867_canonical_json(item),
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
$reference_map_v867$;

CREATE OR REPLACE FUNCTION pg_temp.push_v867_evaluator_selections(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $evaluator_selections_v867$
DECLARE
    rendered text;
BEGIN
    SELECT '[' || coalesce(string_agg(
               '{"evaluatorCode":' ||
                   pg_temp.push_v867_json_scalar(item -> 'evaluatorCode') ||
               ',"evaluatorVersionId":' ||
                   pg_temp.push_v867_json_scalar(
                       item -> 'evaluatorVersionId'
                   ) ||
               ',"referenceBindings":' ||
                   pg_temp.push_v867_reference_map(
                       item -> 'referenceBindings'
                   ) ||
               ',"referenceEntryBindings":' ||
                   pg_temp.push_v867_reference_map(
                       item -> 'referenceEntryBindings'
                   ) ||
               CASE WHEN item -> 'releasePolicyVersionId' IS NULL
                          OR jsonb_typeof(item -> 'releasePolicyVersionId') =
                             'null'
                    THEN ''
                    ELSE ',"releasePolicyVersionId":' ||
                         pg_temp.push_v867_json_scalar(
                             item -> 'releasePolicyVersionId'
                         )
               END || '}',
               ',' ORDER BY ordinal
           ), '') || ']'
      INTO rendered
      FROM jsonb_array_elements(value)
           WITH ORDINALITY entry(item, ordinal);
    RETURN rendered;
END
$evaluator_selections_v867$;

-- This is the current PushProfileDraftValidator fingerprint expressed in SQL.
-- Score formula arrays are canonical JSON, while evaluator reference maps
-- retain the Java enum declaration order.
CREATE OR REPLACE FUNCTION pg_temp.push_v867_profile_form_canonical(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $profile_form_canonical_v867$
DECLARE
    rendered text := '{';
    decision_policy jsonb := value -> 'decisionPolicy';
    score_formula jsonb := value -> 'scoreFormula';
BEGIN
    IF decision_policy IS NOT NULL
       AND jsonb_typeof(decision_policy) <> 'null' THEN
        rendered := rendered || '"decisionPolicy":' ||
            pg_temp.push_v867_canonical_json(decision_policy) || ',';
    END IF;
    rendered := rendered || '"description":' ||
        pg_temp.push_v867_json_scalar(value -> 'description') ||
        ',"evaluatorBindings":' ||
        pg_temp.push_v867_evaluator_selections(
            value -> 'evaluatorBindings'
        ) || ',"name":' ||
        pg_temp.push_v867_json_scalar(value -> 'name') ||
        ',"preset":' ||
        pg_temp.push_v867_json_scalar(value -> 'preset') ||
        ',"schemaVersion":' ||
        pg_temp.push_v867_json_scalar(value -> 'schemaVersion');
    IF score_formula IS NOT NULL
       AND jsonb_typeof(score_formula) <> 'null' THEN
        rendered := rendered || ',"scoreFormula":' ||
            pg_temp.push_v867_canonical_json(score_formula);
    END IF;
    RETURN rendered || '}';
END
$profile_form_canonical_v867$;

CREATE OR REPLACE FUNCTION pg_temp.push_v867_profile_form_digest(value jsonb)
RETURNS text
LANGUAGE sql
IMMUTABLE
STRICT
AS $profile_form_digest_v867$
    SELECT encode(digest(convert_to(
        pg_temp.push_v867_profile_form_canonical(value), 'UTF8'
    ), 'sha256'), 'hex')
$profile_form_digest_v867$;

CREATE OR REPLACE FUNCTION pg_temp.push_v867_score_formula_definition(
    value jsonb
)
RETURNS jsonb
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $score_formula_definition_v867$
DECLARE
    normalized jsonb := value;
    groups jsonb;
    evaluator_weights jsonb;
BEGIN
    IF jsonb_typeof(value) IS DISTINCT FROM 'object' THEN
        RETURN value;
    END IF;

    IF jsonb_typeof(value -> 'groups') = 'array' THEN
        SELECT coalesce(jsonb_agg(
                   CASE WHEN item ? 'aggregation' THEN item
                        ELSE item || '{"aggregation":"AVERAGE"}'::jsonb
                   END
                   ORDER BY ordinal
               ), '[]'::jsonb)
          INTO groups
          FROM jsonb_array_elements(value -> 'groups')
               WITH ORDINALITY entry(item, ordinal);
        normalized := jsonb_set(
            normalized,
            '{groups}',
            groups,
            false
        );
    END IF;

    IF jsonb_typeof(value -> 'evaluatorWeights') = 'array' THEN
        SELECT coalesce(jsonb_agg(
                   CASE WHEN item ? 'aggregation' THEN item
                        ELSE item || '{"aggregation":"AVERAGE"}'::jsonb
                   END
                   ORDER BY ordinal
               ), '[]'::jsonb)
          INTO evaluator_weights
          FROM jsonb_array_elements(value -> 'evaluatorWeights')
               WITH ORDINALITY entry(item, ordinal);
        normalized := jsonb_set(
            normalized,
            '{evaluatorWeights}',
            evaluator_weights,
            false
        );
    END IF;
    RETURN normalized;
END
$score_formula_definition_v867$;

CREATE OR REPLACE FUNCTION pg_temp.push_v867_score_formula_snapshot(
    value jsonb
)
RETURNS jsonb
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $score_formula_snapshot_v867$
DECLARE
    normalized jsonb := value;
    definition jsonb;
BEGIN
    IF jsonb_typeof(value) IS DISTINCT FROM 'object'
       OR jsonb_typeof(value -> 'definition') IS DISTINCT FROM 'object' THEN
        RETURN value;
    END IF;
    definition := pg_temp.push_v867_score_formula_definition(
        value -> 'definition'
    );
    normalized := jsonb_set(
        normalized,
        '{definition}',
        definition,
        false
    );
    normalized := jsonb_set(
        normalized,
        '{formulaDigest}',
        to_jsonb(pg_temp.push_v867_json_digest(definition)),
        false
    );
    RETURN normalized;
END
$score_formula_snapshot_v867$;

CREATE OR REPLACE FUNCTION pg_temp.push_v867_normalize_form(value jsonb)
RETURNS jsonb
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $normalize_form_v867$
BEGIN
    IF jsonb_typeof(value) IS DISTINCT FROM 'object'
       OR jsonb_typeof(value -> 'scoreFormula') IS DISTINCT FROM 'object' THEN
        RETURN value;
    END IF;
    RETURN jsonb_set(
        value,
        '{scoreFormula}',
        pg_temp.push_v867_score_formula_definition(
            value -> 'scoreFormula'
        ),
        false
    );
END
$normalize_form_v867$;

CREATE OR REPLACE FUNCTION pg_temp.push_v867_normalize_snapshot(value jsonb)
RETURNS jsonb
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $normalize_snapshot_v867$
DECLARE
    normalized jsonb := value;
BEGIN
    IF jsonb_typeof(value -> 'form') = 'object' THEN
        normalized := jsonb_set(
            normalized,
            '{form}',
            pg_temp.push_v867_normalize_form(value -> 'form'),
            false
        );
    END IF;
    IF jsonb_typeof(value -> 'score') = 'object'
       AND jsonb_typeof(value #> '{score,scoreFormula}') = 'object' THEN
        normalized := jsonb_set(
            normalized,
            '{score,scoreFormula}',
            pg_temp.push_v867_score_formula_snapshot(
                value #> '{score,scoreFormula}'
            ),
            false
        );
        normalized := jsonb_set(
            normalized,
            '{score,definitionDigest}',
            normalized #> '{score,scoreFormula,formulaDigest}',
            false
        );
    END IF;
    RETURN normalized;
END
$normalize_snapshot_v867$;

CREATE TEMP TABLE push_v867_form_fingerprint_candidates ON COMMIT DROP AS
SELECT draft.config_fingerprint AS old_fingerprint,
       pg_temp.push_v867_profile_form_digest(
           pg_temp.push_v867_normalize_form(draft.form_json)
       ) AS new_fingerprint
  FROM push_evaluation_profile_drafts draft
 WHERE draft.config_fingerprint IS NOT NULL
UNION ALL
SELECT snapshot.form_fingerprint AS old_fingerprint,
       pg_temp.push_v867_profile_form_digest(
           pg_temp.push_v867_normalize_form(
               snapshot.publication_snapshot_json -> 'form'
           )
       ) AS new_fingerprint
  FROM push_profile_publication_snapshots snapshot
 WHERE snapshot.form_fingerprint IS NOT NULL;

DO $form_fingerprint_conflict_guard_v867$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_v867_form_fingerprint_candidates
         GROUP BY old_fingerprint
        HAVING count(DISTINCT new_fingerprint) > 1
    ) THEN
        RAISE EXCEPTION
            'V867 cannot remap conflicting profile form fingerprints'
            USING ERRCODE = '23514';
    END IF;
END
$form_fingerprint_conflict_guard_v867$;

CREATE TEMP TABLE push_v867_form_fingerprint_map ON COMMIT DROP AS
SELECT old_fingerprint,
       min(new_fingerprint) AS new_fingerprint
  FROM push_v867_form_fingerprint_candidates
 GROUP BY old_fingerprint;

ALTER TABLE push_v867_form_fingerprint_map
    ADD PRIMARY KEY (old_fingerprint);

CREATE TEMP TABLE push_v867_snapshot_fingerprint_candidates ON COMMIT DROP AS
WITH normalized AS (
    SELECT snapshot.project_id,
           snapshot.profile_id,
           snapshot.snapshot_fingerprint AS old_snapshot_fingerprint,
           snapshot.form_fingerprint AS old_form_fingerprint,
           pg_temp.push_v867_normalize_snapshot(
               snapshot.publication_snapshot_json
           ) AS normalized_snapshot
      FROM push_profile_publication_snapshots snapshot
), form_fingerprinted AS (
    SELECT normalized.*,
           pg_temp.push_v867_profile_form_digest(
               normalized.normalized_snapshot -> 'form'
           ) AS new_form_fingerprint
      FROM normalized
), snapshot_fingerprinted AS (
    SELECT form_fingerprinted.*,
           jsonb_set(
               form_fingerprinted.normalized_snapshot,
               '{formFingerprint}',
               to_jsonb(form_fingerprinted.new_form_fingerprint),
               false
           ) AS form_fingerprinted_snapshot
      FROM form_fingerprinted
), complete AS (
    SELECT snapshot_fingerprinted.*,
           pg_temp.push_v867_json_digest(
               snapshot_fingerprinted.form_fingerprinted_snapshot -
                   'snapshotFingerprint'
           ) AS new_snapshot_fingerprint
      FROM snapshot_fingerprinted
)
SELECT complete.project_id,
       complete.profile_id,
       complete.old_snapshot_fingerprint,
       complete.old_form_fingerprint,
       complete.new_form_fingerprint,
       complete.new_snapshot_fingerprint,
       complete.form_fingerprinted_snapshot || jsonb_build_object(
           'snapshotFingerprint', complete.new_snapshot_fingerprint
       ) AS new_snapshot_json
  FROM complete
 WHERE complete.old_snapshot_fingerprint IS NOT NULL;

DO $snapshot_fingerprint_conflict_guard_v867$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_v867_snapshot_fingerprint_candidates
         GROUP BY old_snapshot_fingerprint
        HAVING count(DISTINCT new_snapshot_fingerprint) > 1
            OR count(DISTINCT new_snapshot_json) > 1
    ) THEN
        RAISE EXCEPTION
            'V867 cannot remap conflicting profile snapshot fingerprints'
            USING ERRCODE = '23514';
    END IF;
END
$snapshot_fingerprint_conflict_guard_v867$;

CREATE TEMP TABLE push_v867_snapshot_fingerprint_map ON COMMIT DROP AS
SELECT DISTINCT ON (old_snapshot_fingerprint)
       old_snapshot_fingerprint,
       new_snapshot_fingerprint
  FROM push_v867_snapshot_fingerprint_candidates
 ORDER BY old_snapshot_fingerprint, project_id, profile_id;

ALTER TABLE push_v867_snapshot_fingerprint_map
    ADD PRIMARY KEY (old_snapshot_fingerprint);

DO $draft_fingerprint_presence_guard_v867$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_evaluation_profile_drafts draft
         WHERE draft.config_fingerprint IS NOT NULL
           AND NOT EXISTS (
               SELECT 1
                 FROM push_v867_form_fingerprint_map mapped
                WHERE mapped.old_fingerprint = draft.config_fingerprint
           )
    ) THEN
        RAISE EXCEPTION
            'V867 is missing a form fingerprint mapping for a draft'
            USING ERRCODE = '23514';
    END IF;
END
$draft_fingerprint_presence_guard_v867$;

ALTER TABLE push_evaluation_profile_drafts DISABLE TRIGGER USER;
ALTER TABLE push_profile_publication_snapshots DISABLE TRIGGER USER;
ALTER TABLE push_evaluation_profiles DISABLE TRIGGER USER;
ALTER TABLE push_evaluation_profile_events DISABLE TRIGGER USER;
ALTER TABLE push_evaluation_state_events DISABLE TRIGGER USER;
ALTER TABLE push_evaluator_profile_publications DISABLE TRIGGER USER;

UPDATE push_evaluation_profile_drafts draft
   SET form_json = pg_temp.push_v867_normalize_form(draft.form_json);

UPDATE push_evaluation_profile_drafts draft
   SET config_fingerprint = mapped.new_fingerprint
  FROM push_v867_form_fingerprint_map mapped
 WHERE draft.config_fingerprint = mapped.old_fingerprint;

UPDATE push_profile_publication_snapshots snapshot
   SET publication_snapshot_json = mapped.new_snapshot_json,
       form_fingerprint = mapped.new_form_fingerprint,
       snapshot_fingerprint = mapped.new_snapshot_fingerprint,
       score_definition_digest = mapped.new_snapshot_json #>>
           '{score,definitionDigest}'
  FROM push_v867_snapshot_fingerprint_candidates mapped
 WHERE snapshot.project_id = mapped.project_id
   AND snapshot.profile_id = mapped.profile_id;

UPDATE push_evaluation_profiles profile
   SET thresholds_json = CASE
           WHEN mapped.new_snapshot_json #> '{score,scoreFormula}' IS NOT NULL
           THEN jsonb_set(
               jsonb_set(
                   profile.thresholds_json,
                   '{scoreFormula}',
                   mapped.new_snapshot_json #> '{score,scoreFormula}',
                   false
               ),
               '{scoreDefinitionDigest}',
               mapped.new_snapshot_json #> '{score,definitionDigest}',
               false
           )
           ELSE profile.thresholds_json
       END,
       config_fingerprint = mapped.new_snapshot_fingerprint
  FROM push_v867_snapshot_fingerprint_candidates mapped
 WHERE profile.project_id = mapped.project_id
   AND profile.id = mapped.profile_id;

UPDATE push_evaluator_profile_publications publication
   SET runtime_configuration_json = jsonb_set(
           CASE
               WHEN mapped.new_snapshot_json #> '{score,scoreFormula}'
                    IS NOT NULL
               THEN jsonb_set(
                   publication.runtime_configuration_json,
                   '{scorePolicy,scoreFormula}',
                   mapped.new_snapshot_json #> '{score,scoreFormula}',
                   false
               )
               ELSE publication.runtime_configuration_json
           END,
           '{profileConfigFingerprint}',
           to_jsonb(mapped.new_snapshot_fingerprint),
           false
       )
  FROM push_v867_snapshot_fingerprint_candidates mapped
 WHERE publication.project_id = mapped.project_id
   AND publication.profile_id = mapped.profile_id
   AND jsonb_typeof(publication.runtime_configuration_json) = 'object';

-- Runs and other profile-derived stores keep the immutable snapshot identity
-- in config_fingerprint. Update only values proven to be old snapshot hashes.
DO $config_fingerprint_references_v867$
DECLARE
    relation_name text;
BEGIN
    FOR relation_name IN
        SELECT DISTINCT columns.table_name
          FROM information_schema.columns columns
          JOIN information_schema.tables tables
            ON tables.table_schema = columns.table_schema
           AND tables.table_name = columns.table_name
         WHERE columns.table_schema = 'public'
           AND columns.table_name LIKE 'push_%'
           AND columns.column_name = 'config_fingerprint'
           AND tables.table_type = 'BASE TABLE'
           AND columns.table_name NOT IN (
               'push_evaluation_profile_drafts',
               'push_evaluation_profiles'
           )
         ORDER BY columns.table_name
    LOOP
        EXECUTE format(
            'ALTER TABLE public.%I DISABLE TRIGGER USER', relation_name
        );
        EXECUTE format(
            'UPDATE public.%I target
                SET config_fingerprint = mapped.new_snapshot_fingerprint
               FROM pg_temp.push_v867_snapshot_fingerprint_map mapped
              WHERE target.config_fingerprint =
                    mapped.old_snapshot_fingerprint',
            relation_name
        );
        EXECUTE format(
            'ALTER TABLE public.%I ENABLE TRIGGER USER', relation_name
        );
    END LOOP;
END
$config_fingerprint_references_v867$;

UPDATE push_evaluation_profile_events profile_event
   SET old_config_fingerprint = coalesce(
           (SELECT mapped.new_snapshot_fingerprint
              FROM push_v867_snapshot_fingerprint_map mapped
             WHERE mapped.old_snapshot_fingerprint =
                   profile_event.old_config_fingerprint),
           (SELECT mapped.new_fingerprint
              FROM push_v867_form_fingerprint_map mapped
             WHERE mapped.old_fingerprint =
                   profile_event.old_config_fingerprint),
           profile_event.old_config_fingerprint
       ),
       new_config_fingerprint = coalesce(
           (SELECT mapped.new_snapshot_fingerprint
              FROM push_v867_snapshot_fingerprint_map mapped
             WHERE mapped.old_snapshot_fingerprint =
                   profile_event.new_config_fingerprint),
           (SELECT mapped.new_fingerprint
              FROM push_v867_form_fingerprint_map mapped
             WHERE mapped.old_fingerprint =
                   profile_event.new_config_fingerprint),
           profile_event.new_config_fingerprint
       );

UPDATE push_evaluation_profile_events profile_event
   SET metadata_json = jsonb_set(
           profile_event.metadata_json,
           '{snapshotFingerprint}',
           to_jsonb(mapped.new_snapshot_fingerprint),
           false
       )
  FROM push_v867_snapshot_fingerprint_map mapped
 WHERE profile_event.metadata_json ->> 'snapshotFingerprint' =
       mapped.old_snapshot_fingerprint;

UPDATE push_evaluation_profile_events profile_event
   SET metadata_json = jsonb_set(
           profile_event.metadata_json,
           '{formFingerprint}',
           to_jsonb(mapped.new_fingerprint),
           false
       )
  FROM push_v867_form_fingerprint_map mapped
 WHERE profile_event.metadata_json ->> 'formFingerprint' =
       mapped.old_fingerprint;

UPDATE push_evaluation_state_events state_event
   SET metadata_json = jsonb_set(
           state_event.metadata_json,
           '{configFingerprint}',
           to_jsonb(mapped.new_snapshot_fingerprint),
           false
       )
  FROM push_v867_snapshot_fingerprint_map mapped
 WHERE state_event.metadata_json ->> 'configFingerprint' =
       mapped.old_snapshot_fingerprint;

UPDATE push_evaluation_state_events state_event
   SET metadata_json = jsonb_set(
           state_event.metadata_json,
           '{configFingerprint}',
           to_jsonb(mapped.new_fingerprint),
           false
       )
  FROM push_v867_form_fingerprint_map mapped
 WHERE state_event.metadata_json ->> 'configFingerprint' =
       mapped.old_fingerprint;

ALTER TABLE push_evaluation_profile_drafts ENABLE TRIGGER USER;
ALTER TABLE push_profile_publication_snapshots ENABLE TRIGGER USER;
ALTER TABLE push_evaluation_profiles ENABLE TRIGGER USER;
ALTER TABLE push_evaluation_profile_events ENABLE TRIGGER USER;
ALTER TABLE push_evaluation_state_events ENABLE TRIGGER USER;
ALTER TABLE push_evaluator_profile_publications ENABLE TRIGGER USER;

DO $verify_profile_score_aggregation_v867$
DECLARE
    invalid_count bigint;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM push_profile_publication_snapshots snapshot
     WHERE snapshot.form_fingerprint IS DISTINCT FROM
               pg_temp.push_v867_profile_form_digest(
                   snapshot.publication_snapshot_json -> 'form'
               )
        OR snapshot.snapshot_fingerprint IS DISTINCT FROM
               pg_temp.push_v867_json_digest(
                   snapshot.publication_snapshot_json -
                       'snapshotFingerprint'
               )
        OR snapshot.publication_snapshot_json ->> 'formFingerprint'
               IS DISTINCT FROM snapshot.form_fingerprint
        OR snapshot.publication_snapshot_json ->> 'snapshotFingerprint'
               IS DISTINCT FROM snapshot.snapshot_fingerprint
        OR jsonb_path_exists(
               snapshot.publication_snapshot_json,
               '$.form.scoreFormula.groups[*] ? (!exists(@.aggregation))'
           )
        OR jsonb_path_exists(
               snapshot.publication_snapshot_json,
               '$.form.scoreFormula.evaluatorWeights[*] ? (!exists(@.aggregation))'
           )
        OR jsonb_path_exists(
               snapshot.publication_snapshot_json,
               '$.score.scoreFormula.definition.groups[*] ? (!exists(@.aggregation))'
           )
        OR jsonb_path_exists(
               snapshot.publication_snapshot_json,
               '$.score.scoreFormula.definition.evaluatorWeights[*] ? (!exists(@.aggregation))'
           )
        OR (
            snapshot.publication_snapshot_json #> '{score,scoreFormula}'
                IS NOT NULL
            AND snapshot.publication_snapshot_json #>>
                    '{score,scoreFormula,formulaDigest}'
                IS DISTINCT FROM pg_temp.push_v867_json_digest(
                    snapshot.publication_snapshot_json #>
                        '{score,scoreFormula,definition}'
                )
        );
    IF invalid_count <> 0 THEN
        RAISE EXCEPTION
            'V867 profile score aggregation normalization is inconsistent'
            USING ERRCODE = '23514';
    END IF;

    SELECT count(*)
      INTO invalid_count
      FROM push_evaluation_profiles profile
      LEFT JOIN push_profile_publication_snapshots snapshot
        ON snapshot.project_id = profile.project_id
       AND snapshot.profile_id = profile.id
     WHERE snapshot.profile_id IS NULL
        OR profile.config_fingerprint IS DISTINCT FROM
           snapshot.snapshot_fingerprint
        OR jsonb_path_exists(
               profile.thresholds_json,
               '$.scoreFormula.definition.groups[*] ? (!exists(@.aggregation))'
           )
        OR jsonb_path_exists(
               profile.thresholds_json,
               '$.scoreFormula.definition.evaluatorWeights[*] ? (!exists(@.aggregation))'
           );
    IF invalid_count <> 0 THEN
        RAISE EXCEPTION
            'V867 profile configuration references are inconsistent'
            USING ERRCODE = '23514';
    END IF;

    SELECT count(*)
      INTO invalid_count
      FROM push_evaluation_profile_drafts draft
     WHERE draft.config_fingerprint IS NOT NULL
       AND draft.config_fingerprint IS DISTINCT FROM
               pg_temp.push_v867_profile_form_digest(draft.form_json)
        OR jsonb_path_exists(
               draft.form_json,
               '$.scoreFormula.groups[*] ? (!exists(@.aggregation))'
           )
        OR jsonb_path_exists(
               draft.form_json,
               '$.scoreFormula.evaluatorWeights[*] ? (!exists(@.aggregation))'
           );
    IF invalid_count <> 0 THEN
        RAISE EXCEPTION
            'V867 profile drafts are inconsistent'
            USING ERRCODE = '23514';
    END IF;

    SELECT count(*)
      INTO invalid_count
      FROM push_evaluator_profile_publications publication
     WHERE jsonb_typeof(publication.runtime_configuration_json) = 'object'
       AND (
           jsonb_path_exists(
               publication.runtime_configuration_json,
               '$.scorePolicy.scoreFormula.definition.groups[*] ? (!exists(@.aggregation))'
           )
           OR jsonb_path_exists(
               publication.runtime_configuration_json,
               '$.scorePolicy.scoreFormula.definition.evaluatorWeights[*] ? (!exists(@.aggregation))'
           )
       );
    IF invalid_count <> 0 THEN
        RAISE EXCEPTION
            'V867 evaluator publications are inconsistent'
            USING ERRCODE = '23514';
    END IF;
END
$verify_profile_score_aggregation_v867$;
