-- PCQG-E11 hard cutover. Historical rows are temporarily retained until the
-- verified successor cleanup migration, but none can remain selectable or be
-- reintroduced through a write path.

CREATE OR REPLACE FUNCTION push_numeric_v2_runtime_eligible(runtime JSONB)
RETURNS BOOLEAN
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $$
DECLARE
    scale JSONB;
    mode TEXT;
BEGIN
    IF jsonb_typeof(runtime) <> 'object' THEN
        RETURN FALSE;
    END IF;
    IF runtime ->> 'mechanism' <> 'LLM' THEN
        RETURN TRUE;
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
       ] = '1'::jsonb;
END
$$;

CREATE OR REPLACE FUNCTION push_numeric_v2_publication_eligible(
    bindings JSONB
)
RETURNS BOOLEAN
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $$
DECLARE
    binding JSONB;
BEGIN
    IF jsonb_typeof(bindings) <> 'array'
       OR jsonb_array_length(bindings) = 0
    THEN
        RETURN FALSE;
    END IF;
    FOR binding IN SELECT value FROM jsonb_array_elements(bindings)
    LOOP
        IF NOT push_numeric_v2_runtime_eligible(
            binding -> 'executionConfiguration'
        ) THEN
            RETURN FALSE;
        END IF;
    END LOOP;
    RETURN TRUE;
END
$$;

ALTER TABLE push_evaluator_template_versions
    ADD CONSTRAINT chk_push_evaluator_template_numeric_v2_cutover
    CHECK (push_numeric_v2_runtime_eligible(runtime_configuration_json))
    NOT VALID;

ALTER TABLE push_evaluator_prompt_versions
    ADD CONSTRAINT chk_push_evaluator_prompt_numeric_v2_cutover
    CHECK (push_numeric_v2_runtime_eligible(runtime_configuration_json))
    NOT VALID;

ALTER TABLE push_evaluator_profile_publications
    ADD CONSTRAINT chk_push_evaluator_publication_numeric_v2_cutover
    CHECK (push_numeric_v2_publication_eligible(evaluator_bindings_json))
    NOT VALID;

CREATE OR REPLACE FUNCTION guard_push_numeric_v2_template_labels()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.current_version_id IS NOT NULL
       AND (TG_OP = 'INSERT'
            OR NEW.current_version_id IS DISTINCT FROM OLD.current_version_id)
       AND NOT EXISTS (
           SELECT 1
             FROM push_evaluator_template_versions version
            WHERE version.id = NEW.current_version_id
              AND version.evaluator_code = NEW.evaluator_code
              AND push_numeric_v2_runtime_eligible(
                  version.runtime_configuration_json
              )
       )
    THEN
        RAISE EXCEPTION 'template CURRENT label requires numeric v2'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.production_version_id IS NOT NULL
       AND (TG_OP = 'INSERT'
            OR NEW.production_version_id IS DISTINCT FROM OLD.production_version_id)
       AND NOT EXISTS (
           SELECT 1
             FROM push_evaluator_template_versions version
            WHERE version.id = NEW.production_version_id
              AND version.evaluator_code = NEW.evaluator_code
              AND push_numeric_v2_runtime_eligible(
                  version.runtime_configuration_json
              )
       )
    THEN
        RAISE EXCEPTION 'template PRODUCTION label requires numeric v2'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_numeric_v2_template_labels
    BEFORE INSERT OR UPDATE OF current_version_id, production_version_id
    ON push_evaluator_template_definitions
    FOR EACH ROW EXECUTE FUNCTION guard_push_numeric_v2_template_labels();

CREATE OR REPLACE FUNCTION guard_push_numeric_v2_prompt_labels()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.current_version_id IS NOT NULL
       AND (TG_OP = 'INSERT'
            OR NEW.current_version_id IS DISTINCT FROM OLD.current_version_id)
       AND NOT EXISTS (
           SELECT 1
             FROM push_evaluator_prompt_versions version
            WHERE version.id = NEW.current_version_id
              AND version.project_id = NEW.project_id
              AND version.evaluator_code = NEW.evaluator_code
              AND push_numeric_v2_runtime_eligible(
                  version.runtime_configuration_json
              )
       )
    THEN
        RAISE EXCEPTION 'evaluator CURRENT label requires numeric v2'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.production_version_id IS NOT NULL
       AND (TG_OP = 'INSERT'
            OR NEW.production_version_id IS DISTINCT FROM OLD.production_version_id)
       AND NOT EXISTS (
           SELECT 1
             FROM push_evaluator_prompt_versions version
            WHERE version.id = NEW.production_version_id
              AND version.project_id = NEW.project_id
              AND version.evaluator_code = NEW.evaluator_code
              AND push_numeric_v2_runtime_eligible(
                  version.runtime_configuration_json
              )
       )
    THEN
        RAISE EXCEPTION 'evaluator PRODUCTION label requires numeric v2'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_numeric_v2_prompt_labels
    BEFORE INSERT OR UPDATE OF current_version_id, production_version_id
    ON push_evaluator_prompt_definitions
    FOR EACH ROW EXECUTE FUNCTION guard_push_numeric_v2_prompt_labels();

DO $pcqg_e11_hard_cutover$
DECLARE
    retirement_count INTEGER;
    event_count INTEGER;
    update_count INTEGER;
BEGIN
    INSERT INTO push_evaluation_profile_events (
        id, project_id, profile_family_id, draft_id,
        profile_id, event_type, reason_code, actor_id,
        old_config_fingerprint, new_config_fingerprint,
        old_prompt_digest, new_prompt_digest,
        request_fingerprint, metadata_json, occurred_at
    )
    SELECT gen_random_uuid(), defaults.project_id,
           defaults.profile_family_id, NULL,
           defaults.profile_id, 'DEFAULT_CHANGED',
           'PCQG_E11_NUMERIC_V2_CUTOVER',
           'pcqg-e11-hard-cutover-v604',
           snapshot.form_fingerprint, snapshot.form_fingerprint,
           NULL, NULL,
           encode(digest(convert_to(
               'pcqg-e11-hard-cutover-v604|default|'
               || defaults.project_id::TEXT,
               'UTF8'
           ), 'sha256'), 'hex'),
           jsonb_build_object(
               'migration', 'V604',
               'previousProfileId', defaults.profile_id,
               'newProfileId', NULL,
               'hardCutover', true
           ),
           clock_timestamp()
      FROM push_evaluation_profile_defaults defaults
      JOIN push_evaluator_profile_publications publication
        ON publication.project_id = defaults.project_id
       AND publication.profile_id = defaults.profile_id
      JOIN push_profile_publication_snapshots snapshot
        ON snapshot.project_id = defaults.project_id
       AND snapshot.profile_id = defaults.profile_id
     WHERE NOT push_numeric_v2_publication_eligible(
         publication.evaluator_bindings_json
     );

    DELETE FROM push_evaluation_profile_defaults defaults
     USING push_evaluator_profile_publications publication
     WHERE publication.project_id = defaults.project_id
       AND publication.profile_id = defaults.profile_id
       AND NOT push_numeric_v2_publication_eligible(
           publication.evaluator_bindings_json
       );

    SELECT count(*)
      INTO retirement_count
      FROM push_evaluation_profile_version_bindings binding
      JOIN push_evaluator_profile_publications publication
        ON publication.project_id = binding.project_id
       AND publication.profile_id = binding.profile_id
     WHERE binding.availability_status = 'PUBLISHED'
       AND NOT push_numeric_v2_publication_eligible(
           publication.evaluator_bindings_json
       );

    INSERT INTO push_evaluation_profile_events (
        id, project_id, profile_family_id, draft_id,
        profile_id, event_type, reason_code, actor_id,
        old_config_fingerprint, new_config_fingerprint,
        old_prompt_digest, new_prompt_digest,
        request_fingerprint, metadata_json, occurred_at
    )
    SELECT gen_random_uuid(), binding.project_id,
           binding.profile_family_id, NULL,
           binding.profile_id, 'PROFILE_RETIRED',
           'PCQG_E11_NUMERIC_V2_CUTOVER',
           'pcqg-e11-hard-cutover-v604',
           snapshot.form_fingerprint, snapshot.form_fingerprint,
           NULL, NULL,
           encode(digest(convert_to(
               'pcqg-e11-hard-cutover-v604|profile|'
               || binding.project_id::TEXT || '|'
               || binding.profile_id::TEXT,
               'UTF8'
           ), 'sha256'), 'hex'),
           jsonb_build_object(
               'migration', 'V604',
               'profileVersion', profile.version,
               'hardCutover', true
           ),
           clock_timestamp()
      FROM push_evaluation_profile_version_bindings binding
      JOIN push_evaluator_profile_publications publication
        ON publication.project_id = binding.project_id
       AND publication.profile_id = binding.profile_id
      JOIN push_profile_publication_snapshots snapshot
        ON snapshot.project_id = binding.project_id
       AND snapshot.profile_id = binding.profile_id
      JOIN push_evaluation_profiles profile
        ON profile.project_id = binding.project_id
       AND profile.id = binding.profile_id
     WHERE binding.availability_status = 'PUBLISHED'
       AND NOT push_numeric_v2_publication_eligible(
           publication.evaluator_bindings_json
       );

    GET DIAGNOSTICS event_count = ROW_COUNT;
    IF event_count <> retirement_count THEN
        RAISE EXCEPTION
            'profile retirement event count drift: expected %, got %',
            retirement_count, event_count
            USING ERRCODE = '23514';
    END IF;

    UPDATE push_evaluation_profile_version_bindings binding
       SET availability_status = 'RETIRED',
           retired_by = 'pcqg-e11-hard-cutover-v604',
           retired_at = clock_timestamp(),
           retirement_reason_code = 'PCQG_E11_NUMERIC_V2_CUTOVER'
      FROM push_evaluator_profile_publications publication
     WHERE publication.project_id = binding.project_id
       AND publication.profile_id = binding.profile_id
       AND binding.availability_status = 'PUBLISHED'
       AND NOT push_numeric_v2_publication_eligible(
           publication.evaluator_bindings_json
       );

    GET DIAGNOSTICS update_count = ROW_COUNT;
    IF update_count <> retirement_count THEN
        RAISE EXCEPTION
            'profile retirement count drift: expected %, got %',
            retirement_count, update_count
            USING ERRCODE = '23514';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM push_evaluation_profile_version_bindings binding
          JOIN push_evaluator_profile_publications publication
            ON publication.project_id = binding.project_id
           AND publication.profile_id = binding.profile_id
         WHERE binding.availability_status = 'PUBLISHED'
           AND NOT push_numeric_v2_publication_eligible(
               publication.evaluator_bindings_json
           )
    ) THEN
        RAISE EXCEPTION 'ineligible profile remains selectable after cutover'
            USING ERRCODE = '23514';
    END IF;
END
$pcqg_e11_hard_cutover$;
