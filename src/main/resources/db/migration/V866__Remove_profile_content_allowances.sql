-- Remove the retired "allowed content" block from the active profile
-- contract. Historical migrations remain immutable replay history; active
-- PostgreSQL state is normalized once and all profile-derived fingerprints are
-- remapped so published runs and their evidence remain addressable.

SET LOCAL lock_timeout = '30s';
SET LOCAL statement_timeout = '10min';

CREATE EXTENSION IF NOT EXISTS pgcrypto;

LOCK TABLE push_evaluation_profile_drafts,
           push_profile_publication_snapshots,
           push_evaluation_profiles,
           push_evaluation_profile_events,
           push_evaluator_profile_publications
    IN SHARE ROW EXCLUSIVE MODE;

CREATE OR REPLACE FUNCTION pg_temp.push_v866_json_string(value text)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $json_string_v866$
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
$json_string_v866$;

CREATE OR REPLACE FUNCTION pg_temp.push_v866_canonical_json(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $canonical_json_v866$
DECLARE
    rendered text;
BEGIN
    CASE jsonb_typeof(value)
        WHEN 'object' THEN
            SELECT '{' || coalesce(string_agg(
                       pg_temp.push_v866_json_string(key) || ':' ||
                       pg_temp.push_v866_canonical_json(item),
                       ',' ORDER BY key
                   ), '') || '}'
              INTO rendered
              FROM jsonb_each(value) entry(key, item);
        WHEN 'array' THEN
            SELECT '[' || coalesce(string_agg(
                       pg_temp.push_v866_canonical_json(item),
                       ',' ORDER BY ordinal
                   ), '') || ']'
              INTO rendered
              FROM jsonb_array_elements(value)
                   WITH ORDINALITY entry(item, ordinal);
        WHEN 'string' THEN
            rendered := pg_temp.push_v866_json_string(value #>> '{}');
        ELSE
            rendered := value::text;
    END CASE;
    RETURN rendered;
END
$canonical_json_v866$;

CREATE OR REPLACE FUNCTION pg_temp.push_v866_json_digest(value jsonb)
RETURNS text
LANGUAGE sql
IMMUTABLE
STRICT
AS $json_digest_v866$
    SELECT encode(digest(convert_to(
        pg_temp.push_v866_canonical_json(value), 'UTF8'
    ), 'sha256'), 'hex')
$json_digest_v866$;

CREATE OR REPLACE FUNCTION pg_temp.push_v866_json_scalar(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
AS $json_scalar_v866$
BEGIN
    IF value IS NULL OR jsonb_typeof(value) = 'null' THEN
        RETURN 'null';
    END IF;
    IF jsonb_typeof(value) = 'string' THEN
        RETURN pg_temp.push_v866_json_string(value #>> '{}');
    END IF;
    RETURN value::text;
END
$json_scalar_v866$;

-- Reference maps are Java enum-keyed maps. Jackson orders those keys by enum
-- declaration order when ORDER_MAP_ENTRIES_BY_KEYS is enabled.
CREATE OR REPLACE FUNCTION pg_temp.push_v866_reference_map(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
AS $reference_map_v866$
DECLARE
    rendered text;
BEGIN
    IF value IS NULL OR jsonb_typeof(value) = 'null' THEN
        RETURN '{}';
    END IF;
    SELECT '{' || coalesce(string_agg(
               pg_temp.push_v866_json_string(key) || ':' ||
                   pg_temp.push_v866_canonical_json(item),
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
$reference_map_v866$;

CREATE OR REPLACE FUNCTION pg_temp.push_v866_evaluator_selections(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $evaluator_selections_v866$
DECLARE
    rendered text;
BEGIN
    SELECT '[' || coalesce(string_agg(
               '{"evaluatorCode":' ||
                   pg_temp.push_v866_json_scalar(item -> 'evaluatorCode') ||
               ',"evaluatorVersionId":' ||
                   pg_temp.push_v866_json_scalar(
                       item -> 'evaluatorVersionId'
                   ) ||
               ',"referenceBindings":' ||
                   pg_temp.push_v866_reference_map(
                       item -> 'referenceBindings'
                   ) ||
               ',"referenceEntryBindings":' ||
                   pg_temp.push_v866_reference_map(
                       item -> 'referenceEntryBindings'
                   ) ||
               CASE WHEN item -> 'releasePolicyVersionId' IS NULL
                          OR jsonb_typeof(item -> 'releasePolicyVersionId') =
                             'null'
                    THEN ''
                    ELSE ',"releasePolicyVersionId":' ||
                         pg_temp.push_v866_json_scalar(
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
$evaluator_selections_v866$;

-- This is the post-removal equivalent of the Java
-- PushProfileDraftValidator fingerprint. The retired field is deliberately
-- ignored while it is still present in the source row, then removed below.
CREATE OR REPLACE FUNCTION pg_temp.push_v866_profile_form_canonical(value jsonb)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $profile_form_canonical_v866$
DECLARE
    rendered text := '{';
    decision_policy jsonb := value -> 'decisionPolicy';
    score_formula jsonb := value -> 'scoreFormula';
BEGIN
    IF decision_policy IS NOT NULL
       AND jsonb_typeof(decision_policy) <> 'null' THEN
        rendered := rendered || '"decisionPolicy":' ||
            pg_temp.push_v866_canonical_json(decision_policy) || ',';
    END IF;
    rendered := rendered || '"description":' ||
        pg_temp.push_v866_json_scalar(value -> 'description') ||
        ',"evaluatorBindings":' ||
        pg_temp.push_v866_evaluator_selections(
            value -> 'evaluatorBindings'
        ) || ',"name":' ||
        pg_temp.push_v866_json_scalar(value -> 'name') ||
        ',"preset":' ||
        pg_temp.push_v866_json_scalar(value -> 'preset') ||
        ',"schemaVersion":' ||
        pg_temp.push_v866_json_scalar(value -> 'schemaVersion');
    IF score_formula IS NOT NULL
       AND jsonb_typeof(score_formula) <> 'null' THEN
        rendered := rendered || ',"scoreFormula":' ||
            pg_temp.push_v866_canonical_json(score_formula);
    END IF;
    RETURN rendered || '}';
END
$profile_form_canonical_v866$;

CREATE OR REPLACE FUNCTION pg_temp.push_v866_profile_form_digest(value jsonb)
RETURNS text
LANGUAGE sql
IMMUTABLE
STRICT
AS $profile_form_digest_v866$
    SELECT encode(digest(convert_to(
        pg_temp.push_v866_profile_form_canonical(value), 'UTF8'
    ), 'sha256'), 'hex')
$profile_form_digest_v866$;

CREATE TEMP TABLE push_v866_form_fingerprint_candidates ON COMMIT DROP AS
SELECT draft.config_fingerprint AS old_fingerprint,
       pg_temp.push_v866_profile_form_digest(draft.form_json)
           AS new_fingerprint
  FROM push_evaluation_profile_drafts draft
 WHERE draft.form_json ? 'allowances'
   AND draft.config_fingerprint IS NOT NULL
UNION ALL
SELECT snapshot.form_fingerprint AS old_fingerprint,
       pg_temp.push_v866_profile_form_digest(
           snapshot.publication_snapshot_json -> 'form'
       ) AS new_fingerprint
  FROM push_profile_publication_snapshots snapshot
 WHERE (snapshot.publication_snapshot_json -> 'form') ? 'allowances';

DO $form_fingerprint_conflict_guard_v866$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_v866_form_fingerprint_candidates
         GROUP BY old_fingerprint
        HAVING count(DISTINCT new_fingerprint) > 1
    ) THEN
        RAISE EXCEPTION
            'V866 cannot remap conflicting profile form fingerprints'
            USING ERRCODE = '23514';
    END IF;
END
$form_fingerprint_conflict_guard_v866$;

CREATE TEMP TABLE push_v866_form_fingerprint_map ON COMMIT DROP AS
SELECT old_fingerprint,
       min(new_fingerprint) AS new_fingerprint
  FROM push_v866_form_fingerprint_candidates
 GROUP BY old_fingerprint;

ALTER TABLE push_v866_form_fingerprint_map
    ADD PRIMARY KEY (old_fingerprint);

DO $form_fingerprint_presence_guard_v866$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_profile_publication_snapshots snapshot
         WHERE (snapshot.publication_snapshot_json -> 'form') ? 'allowances'
           AND NOT EXISTS (
               SELECT 1
                 FROM push_v866_form_fingerprint_map mapped
                WHERE mapped.old_fingerprint = snapshot.form_fingerprint
           )
    ) THEN
        RAISE EXCEPTION
            'V866 is missing a form fingerprint mapping for a snapshot'
            USING ERRCODE = '23514';
    END IF;
END
$form_fingerprint_presence_guard_v866$;

CREATE TEMP TABLE push_v866_snapshot_fingerprint_candidates ON COMMIT DROP AS
WITH normalized AS (
    SELECT snapshot.snapshot_fingerprint AS old_snapshot_fingerprint,
           snapshot.form_fingerprint AS old_form_fingerprint,
           pg_temp.push_v866_form_fingerprint_map.new_fingerprint
               AS new_form_fingerprint,
           jsonb_set(
               jsonb_set(
                   snapshot.publication_snapshot_json -
                       'snapshotFingerprint',
                   '{form}',
                   (snapshot.publication_snapshot_json -> 'form') -
                       'allowances',
                   false
               ),
               '{formFingerprint}',
               to_jsonb(pg_temp.push_v866_form_fingerprint_map
                   .new_fingerprint),
               false
           ) AS unsigned_snapshot
      FROM push_profile_publication_snapshots snapshot
      JOIN push_v866_form_fingerprint_map
        ON push_v866_form_fingerprint_map.old_fingerprint =
           snapshot.form_fingerprint
     WHERE (snapshot.publication_snapshot_json -> 'form') ? 'allowances'
), fingerprinted AS (
    SELECT normalized.*,
           pg_temp.push_v866_json_digest(normalized.unsigned_snapshot)
               AS new_snapshot_fingerprint
      FROM normalized
)
SELECT fingerprinted.old_snapshot_fingerprint,
       fingerprinted.old_form_fingerprint,
       fingerprinted.new_form_fingerprint,
       fingerprinted.new_snapshot_fingerprint,
       fingerprinted.unsigned_snapshot || jsonb_build_object(
           'snapshotFingerprint', fingerprinted.new_snapshot_fingerprint
       ) AS new_snapshot_json
  FROM fingerprinted;

DO $snapshot_fingerprint_conflict_guard_v866$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_v866_snapshot_fingerprint_candidates
         GROUP BY old_snapshot_fingerprint
        HAVING count(DISTINCT new_snapshot_fingerprint) > 1
            OR count(DISTINCT new_snapshot_json) > 1
    ) THEN
        RAISE EXCEPTION
            'V866 cannot remap conflicting profile snapshot fingerprints'
            USING ERRCODE = '23514';
    END IF;
END
$snapshot_fingerprint_conflict_guard_v866$;

CREATE TEMP TABLE push_v866_snapshot_fingerprint_map ON COMMIT DROP AS
SELECT DISTINCT ON (old_snapshot_fingerprint)
       old_snapshot_fingerprint,
       old_form_fingerprint,
       new_form_fingerprint,
       new_snapshot_fingerprint,
       new_snapshot_json
  FROM push_v866_snapshot_fingerprint_candidates
 ORDER BY old_snapshot_fingerprint;

ALTER TABLE push_v866_snapshot_fingerprint_map
    ADD PRIMARY KEY (old_snapshot_fingerprint);

DO $draft_fingerprint_presence_guard_v866$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_evaluation_profile_drafts draft
         WHERE draft.form_json ? 'allowances'
           AND draft.config_fingerprint IS NOT NULL
           AND NOT EXISTS (
               SELECT 1
                 FROM push_v866_form_fingerprint_map mapped
                WHERE mapped.old_fingerprint = draft.config_fingerprint
           )
    ) THEN
        RAISE EXCEPTION
            'V866 is missing a form fingerprint mapping for a draft'
            USING ERRCODE = '23514';
    END IF;
END
$draft_fingerprint_presence_guard_v866$;

ALTER TABLE push_evaluation_profile_drafts DISABLE TRIGGER USER;
ALTER TABLE push_profile_publication_snapshots DISABLE TRIGGER USER;
ALTER TABLE push_evaluation_profiles DISABLE TRIGGER USER;
ALTER TABLE push_evaluation_profile_events DISABLE TRIGGER USER;
ALTER TABLE push_evaluation_state_events DISABLE TRIGGER USER;
ALTER TABLE push_evaluator_profile_publications DISABLE TRIGGER USER;

UPDATE push_evaluation_profile_drafts draft
   SET form_json = draft.form_json - 'allowances'
 WHERE draft.form_json ? 'allowances';

UPDATE push_evaluation_profile_drafts draft
   SET config_fingerprint = mapped.new_fingerprint
  FROM push_v866_form_fingerprint_map mapped
 WHERE draft.config_fingerprint = mapped.old_fingerprint;

UPDATE push_profile_publication_snapshots snapshot
   SET publication_snapshot_json = mapped.new_snapshot_json,
       form_fingerprint = mapped.new_form_fingerprint,
       snapshot_fingerprint = mapped.new_snapshot_fingerprint
  FROM push_v866_snapshot_fingerprint_map mapped
 WHERE snapshot.snapshot_fingerprint = mapped.old_snapshot_fingerprint;

UPDATE push_evaluation_profiles profile
   SET platform_profile = profile.platform_profile - 'allowances'
 WHERE profile.platform_profile ? 'allowances';

UPDATE push_evaluation_profiles profile
   SET config_fingerprint = mapped.new_snapshot_fingerprint
  FROM push_v866_snapshot_fingerprint_map mapped
 WHERE profile.config_fingerprint = mapped.old_snapshot_fingerprint;

UPDATE push_evaluator_profile_publications publication
   SET runtime_configuration_json = jsonb_set(
           publication.runtime_configuration_json,
           '{profileConfigFingerprint}',
           to_jsonb(mapped.new_snapshot_fingerprint),
           false
       )
  FROM push_v866_snapshot_fingerprint_map mapped
 WHERE publication.runtime_configuration_json ->>
           'profileConfigFingerprint' = mapped.old_snapshot_fingerprint;

UPDATE push_evaluation_profile_events profile_event
   SET old_config_fingerprint = coalesce(
           (SELECT mapped.new_snapshot_fingerprint
              FROM push_v866_snapshot_fingerprint_map mapped
             WHERE mapped.old_snapshot_fingerprint =
                   profile_event.old_config_fingerprint),
           (SELECT mapped.new_fingerprint
              FROM push_v866_form_fingerprint_map mapped
             WHERE mapped.old_fingerprint = profile_event.old_config_fingerprint),
           profile_event.old_config_fingerprint
       ),
       new_config_fingerprint = coalesce(
           (SELECT mapped.new_snapshot_fingerprint
              FROM push_v866_snapshot_fingerprint_map mapped
             WHERE mapped.old_snapshot_fingerprint =
                   profile_event.new_config_fingerprint),
           (SELECT mapped.new_fingerprint
              FROM push_v866_form_fingerprint_map mapped
             WHERE mapped.old_fingerprint = profile_event.new_config_fingerprint),
           profile_event.new_config_fingerprint
       ),
       metadata_json = metadata_json - 'allowances';

UPDATE push_evaluation_profile_events profile_event
   SET metadata_json = jsonb_set(
           profile_event.metadata_json,
           '{snapshotFingerprint}',
           to_jsonb(mapped.new_snapshot_fingerprint),
           false
       )
  FROM push_v866_snapshot_fingerprint_map mapped
 WHERE profile_event.metadata_json ->> 'snapshotFingerprint' =
       mapped.old_snapshot_fingerprint;

UPDATE push_evaluation_profile_events profile_event
   SET metadata_json = jsonb_set(
           profile_event.metadata_json,
           '{formFingerprint}',
           to_jsonb(mapped.new_fingerprint),
           false
       )
  FROM push_v866_form_fingerprint_map mapped
 WHERE profile_event.metadata_json ->> 'formFingerprint' =
       mapped.old_fingerprint;

-- Runs, results, semantic artifacts and dashboards keep the immutable profile
-- configuration identity in config_fingerprint. Remap only values proven to
-- be old profile snapshot fingerprints.
DO $config_fingerprint_references_v866$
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
               FROM pg_temp.push_v866_snapshot_fingerprint_map mapped
              WHERE target.config_fingerprint =
                    mapped.old_snapshot_fingerprint',
            relation_name
        );
        EXECUTE format(
            'ALTER TABLE public.%I ENABLE TRIGGER USER', relation_name
        );
    END LOOP;
END
$config_fingerprint_references_v866$;

UPDATE push_evaluation_state_events state_event
   SET metadata_json = jsonb_set(
           state_event.metadata_json,
           '{configFingerprint}',
           to_jsonb(mapped.new_snapshot_fingerprint),
           false
       )
  FROM push_v866_snapshot_fingerprint_map mapped
 WHERE state_event.metadata_json ->> 'configFingerprint' =
       mapped.old_snapshot_fingerprint;

UPDATE push_evaluation_state_events state_event
   SET metadata_json = jsonb_set(
           state_event.metadata_json,
           '{configFingerprint}',
           to_jsonb(mapped.new_fingerprint),
           false
       )
  FROM push_v866_form_fingerprint_map mapped
 WHERE state_event.metadata_json ->> 'configFingerprint' =
       mapped.old_fingerprint;

ALTER TABLE push_evaluation_profile_drafts ENABLE TRIGGER USER;
ALTER TABLE push_profile_publication_snapshots ENABLE TRIGGER USER;
ALTER TABLE push_evaluation_profiles ENABLE TRIGGER USER;
ALTER TABLE push_evaluation_profile_events ENABLE TRIGGER USER;
ALTER TABLE push_evaluation_state_events ENABLE TRIGGER USER;
ALTER TABLE push_evaluator_profile_publications ENABLE TRIGGER USER;

ALTER TABLE push_evaluation_profile_drafts
    ADD CONSTRAINT chk_push_profile_drafts_no_removed_content
        CHECK (NOT coalesce(form_json ? 'allowances', false));

ALTER TABLE push_profile_publication_snapshots
    ADD CONSTRAINT chk_push_profile_snapshots_no_removed_content
        CHECK (
            NOT coalesce(
                (publication_snapshot_json -> 'form') ? 'allowances',
                false
            )
        );

ALTER TABLE push_evaluation_profiles
    ADD CONSTRAINT chk_push_evaluation_profiles_no_removed_content
        CHECK (NOT coalesce(platform_profile ? 'allowances', false));

ALTER TABLE push_evaluator_profile_publications
    ADD CONSTRAINT chk_push_profile_publications_no_removed_content
        CHECK (
            NOT coalesce(runtime_configuration_json ? 'allowances', false)
        );

DO $verify_profile_content_removal_v866$
DECLARE
    invalid_count bigint;
    relation_name text;
    has_old_reference boolean;
BEGIN
    IF EXISTS (
        SELECT 1 FROM push_evaluation_profile_drafts
         WHERE form_json ? 'allowances'
    ) OR EXISTS (
        SELECT 1 FROM push_profile_publication_snapshots
         WHERE (publication_snapshot_json -> 'form') ? 'allowances'
    ) OR EXISTS (
        SELECT 1 FROM push_evaluation_profiles
         WHERE platform_profile ? 'allowances'
    ) OR EXISTS (
        SELECT 1 FROM push_evaluator_profile_publications
         WHERE runtime_configuration_json ? 'allowances'
    ) THEN
        RAISE EXCEPTION
            'V866 active profile stores still contain removed content'
            USING ERRCODE = '23514';
    END IF;

    SELECT count(*)
      INTO invalid_count
      FROM push_profile_publication_snapshots snapshot
     WHERE snapshot.form_fingerprint IS DISTINCT FROM
               pg_temp.push_v866_profile_form_digest(
                   snapshot.publication_snapshot_json -> 'form'
               )
        OR snapshot.snapshot_fingerprint IS DISTINCT FROM
               pg_temp.push_v866_json_digest(
                   snapshot.publication_snapshot_json -
                       'snapshotFingerprint'
               )
        OR snapshot.publication_snapshot_json ->> 'formFingerprint'
               IS DISTINCT FROM snapshot.form_fingerprint
        OR snapshot.publication_snapshot_json ->> 'snapshotFingerprint'
               IS DISTINCT FROM snapshot.snapshot_fingerprint;
    IF invalid_count <> 0 THEN
        RAISE EXCEPTION
            'V866 profile snapshot fingerprints are inconsistent'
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
           snapshot.snapshot_fingerprint;
    IF invalid_count <> 0 THEN
        RAISE EXCEPTION
            'V866 profile configuration references are inconsistent'
            USING ERRCODE = '23514';
    END IF;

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
         ORDER BY columns.table_name
    LOOP
        EXECUTE format(
            'SELECT EXISTS (
                 SELECT 1
                   FROM public.%I target
                   JOIN pg_temp.push_v866_snapshot_fingerprint_map mapped
                     ON mapped.old_snapshot_fingerprint =
                        target.config_fingerprint
             )',
            relation_name
        ) INTO has_old_reference;
        IF has_old_reference THEN
            RAISE EXCEPTION
                'V866 left an old profile configuration reference'
                USING ERRCODE = '23514';
        END IF;
    END LOOP;
END
$verify_profile_content_removal_v866$;

COMMENT ON CONSTRAINT chk_push_profile_drafts_no_removed_content
    ON push_evaluation_profile_drafts IS
    'The retired allowed-content profile block is not part of the active form contract.';
COMMENT ON CONSTRAINT chk_push_profile_snapshots_no_removed_content
    ON push_profile_publication_snapshots IS
    'Published profile snapshots cannot restore the retired allowed-content block.';
COMMENT ON CONSTRAINT chk_push_evaluation_profiles_no_removed_content
    ON push_evaluation_profiles IS
    'Active profile metadata cannot contain the retired allowed-content block.';
COMMENT ON CONSTRAINT chk_push_profile_publications_no_removed_content
    ON push_evaluator_profile_publications IS
    'Runtime profile publications cannot contain the retired allowed-content block.';
