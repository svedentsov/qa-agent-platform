-- PCQG-E12 hard cutover. Project evaluator descendants, their imported
-- prompt chains and profiles which still pin those descendants are removed.
-- Only profiles whose complete immutable publication points at exact global
-- evaluator versions remain selectable. Historical runs are intentionally
-- purged; backward replay is outside the approved E12 scope.

CREATE TABLE push_global_evaluator_cutover_manifests
(
    id UUID PRIMARY KEY,
    migration_version VARCHAR(16) NOT NULL UNIQUE,
    kept_global_profiles INTEGER NOT NULL,
    profiles_deleted INTEGER NOT NULL,
    profile_families_deleted INTEGER NOT NULL,
    historical_runs_deleted INTEGER NOT NULL,
    project_evaluator_definitions_deleted INTEGER NOT NULL,
    project_evaluator_events_deleted INTEGER NOT NULL,
    project_prompt_definitions_deleted INTEGER NOT NULL,
    project_prompt_versions_deleted INTEGER NOT NULL,
    project_prompt_artifacts_deleted INTEGER NOT NULL,
    postconditions_json JSONB NOT NULL,
    executed_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT chk_push_global_evaluator_cutover_counts CHECK (
        kept_global_profiles >= 0
        AND profiles_deleted >= 0
        AND profile_families_deleted >= 0
        AND historical_runs_deleted >= 0
        AND project_evaluator_definitions_deleted >= 0
        AND project_evaluator_events_deleted >= 0
        AND project_prompt_definitions_deleted >= 0
        AND project_prompt_versions_deleted >= 0
        AND project_prompt_artifacts_deleted >= 0
    ),
    CONSTRAINT chk_push_global_evaluator_cutover_postconditions
        CHECK (jsonb_typeof(postconditions_json) = 'object')
);

CREATE TABLE push_global_evaluator_cutover_objects
(
    id UUID PRIMARY KEY,
    cutover_id UUID NOT NULL
        REFERENCES push_global_evaluator_cutover_manifests(id)
        ON DELETE RESTRICT,
    object_kind VARCHAR(48) NOT NULL,
    project_id UUID,
    object_id UUID,
    evaluator_code VARCHAR(120),
    object_key TEXT NOT NULL,
    artifact_locator TEXT,
    recorded_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_push_global_evaluator_cutover_object
        UNIQUE (cutover_id, object_kind, object_key),
    CONSTRAINT chk_push_global_evaluator_cutover_object_kind CHECK (
        object_kind IN (
            'RUN',
            'PROFILE',
            'PROFILE_FAMILY',
            'PROJECT_EVALUATOR_DEFINITION',
            'PROJECT_EVALUATOR_EVENT',
            'PROJECT_PROMPT_DEFINITION',
            'PROJECT_PROMPT_VERSION',
            'PROJECT_PROMPT_ARTIFACT'
        )
    ),
    CONSTRAINT chk_push_global_evaluator_cutover_object_key
        CHECK (btrim(object_key) <> '')
);

DO $pcqg_e12_cutover$
DECLARE
    cutover_id UUID := gen_random_uuid();
    kept_profile_count INTEGER;
    profile_count INTEGER;
    family_count INTEGER;
    run_count INTEGER;
    evaluator_definition_count INTEGER;
    evaluator_event_count INTEGER;
    prompt_definition_count INTEGER;
    prompt_version_count INTEGER;
    prompt_artifact_count INTEGER;
    affected_count INTEGER;
BEGIN
    CREATE TEMP TABLE pcqg_e12_kept_profiles
    ON COMMIT DROP AS
    SELECT profile.project_id, profile.id AS profile_id
      FROM push_evaluation_profiles profile
      JOIN push_evaluator_profile_publications publication
        ON publication.project_id = profile.project_id
       AND publication.profile_id = profile.id
     WHERE jsonb_array_length(publication.evaluator_bindings_json) > 0
       AND NOT EXISTS (
           SELECT 1
             FROM jsonb_array_elements(
                 publication.evaluator_bindings_json
             ) binding
            WHERE binding ->> 'promptVersion'
                      NOT LIKE 'global-evaluator-version:%'
               OR NOT EXISTS (
                   SELECT 1
                     FROM push_evaluator_template_versions global_version
                    WHERE global_version.id =
                          (binding ->> 'evaluatorVersionId')::UUID
                      AND global_version.evaluator_code =
                          binding ->> 'evaluatorCode'
               )
       );

    CREATE TEMP TABLE pcqg_e12_profiles_to_delete
    ON COMMIT DROP AS
    SELECT profile.project_id, profile.id AS profile_id
      FROM push_evaluation_profiles profile
     WHERE NOT EXISTS (
         SELECT 1
           FROM pcqg_e12_kept_profiles kept
          WHERE kept.project_id = profile.project_id
            AND kept.profile_id = profile.id
     );

    CREATE TEMP TABLE pcqg_e12_families_to_delete
    ON COMMIT DROP AS
    SELECT family.project_id, family.id AS family_id
      FROM push_evaluation_profile_families family
     WHERE NOT EXISTS (
         SELECT 1
           FROM push_evaluation_profile_version_bindings binding
           JOIN pcqg_e12_kept_profiles kept
             ON kept.project_id = binding.project_id
            AND kept.profile_id = binding.profile_id
          WHERE binding.project_id = family.project_id
            AND binding.profile_family_id = family.id
     );

    IF EXISTS (
        SELECT 1 FROM push_evaluation_runs
         WHERE status NOT IN ('COMPLETED', 'FAILED', 'CANCELLED')
    ) THEN
        RAISE EXCEPTION 'E12 cutover refuses non-terminal runs'
            USING ERRCODE = '23514';
    END IF;

    SELECT count(*) INTO kept_profile_count
      FROM pcqg_e12_kept_profiles;
    SELECT count(*) INTO profile_count
      FROM pcqg_e12_profiles_to_delete;
    SELECT count(*) INTO family_count
      FROM pcqg_e12_families_to_delete;
    SELECT count(*) INTO run_count FROM push_evaluation_runs;
    SELECT count(*) INTO evaluator_definition_count
      FROM push_evaluator_definitions;
    SELECT count(*) INTO evaluator_event_count
      FROM push_evaluator_definition_events;
    SELECT count(*) INTO prompt_definition_count
      FROM push_evaluator_prompt_definitions;
    SELECT count(*) INTO prompt_version_count
      FROM push_evaluator_prompt_versions;
    SELECT count(*) INTO prompt_artifact_count
      FROM push_evaluator_prompt_artifacts;

    INSERT INTO push_global_evaluator_cutover_manifests (
        id, migration_version, kept_global_profiles,
        profiles_deleted, profile_families_deleted,
        historical_runs_deleted,
        project_evaluator_definitions_deleted,
        project_evaluator_events_deleted,
        project_prompt_definitions_deleted,
        project_prompt_versions_deleted,
        project_prompt_artifacts_deleted,
        postconditions_json, executed_at
    ) VALUES (
        cutover_id, 'V608', kept_profile_count,
        profile_count, family_count, run_count,
        evaluator_definition_count, evaluator_event_count,
        prompt_definition_count, prompt_version_count,
        prompt_artifact_count,
        jsonb_build_object(
            'projectEvaluatorDefinitionsRemaining', 0,
            'projectEvaluatorEventsRemaining', 0,
            'projectPromptDefinitionsRemaining', 0,
            'projectPromptVersionsRemaining', 0,
            'projectPromptArtifactsRemaining', 0,
            'nonGlobalProfilePublicationsRemaining', 0,
            'historicalRunsRemaining', 0,
            'filesystemCleanupRequired', true
        ),
        clock_timestamp()
    );

    INSERT INTO push_global_evaluator_cutover_objects (
        id, cutover_id, object_kind, project_id, object_id,
        evaluator_code, object_key, artifact_locator, recorded_at
    )
    SELECT gen_random_uuid(), cutover_id, 'RUN', run.project_id,
           run.id, NULL, run.id::TEXT,
           'pushquality://projects/' || run.project_id::TEXT
               || '/runs/' || run.id::TEXT,
           clock_timestamp()
      FROM push_evaluation_runs run
    UNION ALL
    SELECT gen_random_uuid(), cutover_id, 'PROFILE', target.project_id,
           target.profile_id, NULL, target.profile_id::TEXT,
           NULL, clock_timestamp()
      FROM pcqg_e12_profiles_to_delete target
    UNION ALL
    SELECT gen_random_uuid(), cutover_id, 'PROFILE_FAMILY', target.project_id,
           target.family_id, NULL, target.family_id::TEXT,
           NULL, clock_timestamp()
      FROM pcqg_e12_families_to_delete target
    UNION ALL
    SELECT gen_random_uuid(), cutover_id,
           'PROJECT_EVALUATOR_DEFINITION', definition.project_id,
           NULL, definition.evaluator_code,
           definition.project_id::TEXT || '/' || definition.evaluator_code,
           NULL, clock_timestamp()
      FROM push_evaluator_definitions definition
    UNION ALL
    SELECT gen_random_uuid(), cutover_id, 'PROJECT_EVALUATOR_EVENT',
           event.project_id, event.id, event.evaluator_code,
           event.id::TEXT, NULL, clock_timestamp()
      FROM push_evaluator_definition_events event
    UNION ALL
    SELECT gen_random_uuid(), cutover_id, 'PROJECT_PROMPT_DEFINITION',
           definition.project_id, NULL, definition.evaluator_code,
           definition.project_id::TEXT || '/' || definition.evaluator_code,
           NULL, clock_timestamp()
      FROM push_evaluator_prompt_definitions definition
    UNION ALL
    SELECT gen_random_uuid(), cutover_id, 'PROJECT_PROMPT_VERSION',
           version.project_id, version.id, version.evaluator_code,
           version.id::TEXT, NULL, clock_timestamp()
      FROM push_evaluator_prompt_versions version
    UNION ALL
    SELECT gen_random_uuid(), cutover_id, 'PROJECT_PROMPT_ARTIFACT',
           artifact.project_id, artifact.id, artifact.evaluator_code,
           artifact.id::TEXT, artifact.artifact_locator,
           clock_timestamp()
      FROM push_evaluator_prompt_artifacts artifact;

    ALTER TABLE push_evaluation_profiles DISABLE TRIGGER USER;
    ALTER TABLE push_evaluation_profile_drafts DISABLE TRIGGER USER;
    ALTER TABLE push_evaluation_profile_events DISABLE TRIGGER USER;
    ALTER TABLE push_evaluation_profile_commands DISABLE TRIGGER USER;
    ALTER TABLE push_evaluation_profile_version_bindings
        DISABLE TRIGGER USER;
    ALTER TABLE push_profile_publication_snapshots DISABLE TRIGGER USER;
    ALTER TABLE push_evaluator_profile_publications DISABLE TRIGGER USER;
    ALTER TABLE push_evaluator_definitions DISABLE TRIGGER USER;
    ALTER TABLE push_evaluator_definition_events DISABLE TRIGGER USER;
    ALTER TABLE push_evaluator_prompt_definitions DISABLE TRIGGER USER;
    ALTER TABLE push_evaluator_prompt_versions DISABLE TRIGGER USER;
    ALTER TABLE push_evaluator_prompt_artifacts DISABLE TRIGGER USER;

    DELETE FROM push_evaluation_runs;
    GET DIAGNOSTICS affected_count = ROW_COUNT;
    IF affected_count <> run_count THEN
        RAISE EXCEPTION 'E12 run purge count drift: expected %, got %',
            run_count, affected_count USING ERRCODE = '23514';
    END IF;

    DELETE FROM push_evaluation_profiles profile
     USING pcqg_e12_profiles_to_delete target
     WHERE profile.project_id = target.project_id
       AND profile.id = target.profile_id;
    GET DIAGNOSTICS affected_count = ROW_COUNT;
    IF affected_count <> profile_count THEN
        RAISE EXCEPTION 'E12 profile purge count drift: expected %, got %',
            profile_count, affected_count USING ERRCODE = '23514';
    END IF;

    DELETE FROM push_evaluation_profile_families family
     USING pcqg_e12_families_to_delete target
     WHERE family.project_id = target.project_id
       AND family.id = target.family_id;
    GET DIAGNOSTICS affected_count = ROW_COUNT;
    IF affected_count <> family_count THEN
        RAISE EXCEPTION 'E12 family purge count drift: expected %, got %',
            family_count, affected_count USING ERRCODE = '23514';
    END IF;

    DELETE FROM push_evaluator_prompt_definitions;
    DELETE FROM push_evaluator_prompt_versions;
    DELETE FROM push_evaluator_prompt_artifacts;
    DELETE FROM push_evaluator_definition_events;
    DELETE FROM push_evaluator_definitions;

    ALTER TABLE push_evaluator_prompt_artifacts ENABLE TRIGGER USER;
    ALTER TABLE push_evaluator_prompt_versions ENABLE TRIGGER USER;
    ALTER TABLE push_evaluator_prompt_definitions ENABLE TRIGGER USER;
    ALTER TABLE push_evaluator_definition_events ENABLE TRIGGER USER;
    ALTER TABLE push_evaluator_definitions ENABLE TRIGGER USER;
    ALTER TABLE push_evaluator_profile_publications ENABLE TRIGGER USER;
    ALTER TABLE push_profile_publication_snapshots ENABLE TRIGGER USER;
    ALTER TABLE push_evaluation_profile_version_bindings
        ENABLE TRIGGER USER;
    ALTER TABLE push_evaluation_profile_commands ENABLE TRIGGER USER;
    ALTER TABLE push_evaluation_profile_events ENABLE TRIGGER USER;
    ALTER TABLE push_evaluation_profile_drafts ENABLE TRIGGER USER;
    ALTER TABLE push_evaluation_profiles ENABLE TRIGGER USER;

    IF EXISTS (SELECT 1 FROM push_evaluation_runs)
        OR EXISTS (SELECT 1 FROM push_evaluator_definitions)
        OR EXISTS (SELECT 1 FROM push_evaluator_definition_events)
        OR EXISTS (SELECT 1 FROM push_evaluator_prompt_definitions)
        OR EXISTS (SELECT 1 FROM push_evaluator_prompt_versions)
        OR EXISTS (SELECT 1 FROM push_evaluator_prompt_artifacts) THEN
        RAISE EXCEPTION 'E12 project evaluator storage remains after cutover'
            USING ERRCODE = '23514';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM push_evaluator_profile_publications publication
         WHERE jsonb_array_length(publication.evaluator_bindings_json) = 0
            OR EXISTS (
                SELECT 1
                  FROM jsonb_array_elements(
                      publication.evaluator_bindings_json
                  ) binding
                 WHERE binding ->> 'promptVersion'
                           NOT LIKE 'global-evaluator-version:%'
                    OR NOT EXISTS (
                        SELECT 1
                          FROM push_evaluator_template_versions global_version
                         WHERE global_version.id =
                               (binding ->> 'evaluatorVersionId')::UUID
                           AND global_version.evaluator_code =
                               binding ->> 'evaluatorCode'
                    )
            )
    ) THEN
        RAISE EXCEPTION 'E12 non-global profile publication remains'
            USING ERRCODE = '23514';
    END IF;
END
$pcqg_e12_cutover$;

REVOKE ALL ON push_global_evaluator_cutover_manifests FROM PUBLIC;
REVOKE ALL ON push_global_evaluator_cutover_objects FROM PUBLIC;

DO $pcqg_e12_cutover_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE ALL ON push_global_evaluator_cutover_manifests
            FROM qa_runtime;
        REVOKE ALL ON push_global_evaluator_cutover_objects
            FROM qa_runtime;
        GRANT SELECT ON push_global_evaluator_cutover_manifests
            TO qa_runtime;
        GRANT SELECT ON push_global_evaluator_cutover_objects
            TO qa_runtime;
    END IF;
END
$pcqg_e12_cutover_acl$;

COMMENT ON TABLE push_global_evaluator_cutover_manifests IS
    'Immutable PCQG-E12 hard-cutover count and postcondition manifest.';
COMMENT ON TABLE push_global_evaluator_cutover_objects IS
    'Exact object ledger removed by the PCQG-E12 global-catalog cutover.';
