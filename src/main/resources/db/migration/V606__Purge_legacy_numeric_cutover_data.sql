-- PCQG-E11 destructive hard-cutover cleanup explicitly approved for the
-- local RC environment. Numeric-v2 rows remain authoritative; categorical
-- profiles, their terminal historical runs, legacy prompt/template versions,
-- and unusable packaged evaluator definitions are physically removed.
--
-- Filesystem deletion is deliberately not attempted from PostgreSQL. Exact,
-- scope-bound locators are retained in an append-only purge ledger and are
-- consumed by scripts/push-quality/Remove-PcqgE11PurgedArtifacts.ps1.

CREATE TABLE push_numeric_cutover_purge_manifests
(
    id UUID PRIMARY KEY,
    migration_version VARCHAR(16) NOT NULL,
    legacy_profiles_deleted INTEGER NOT NULL,
    historical_runs_deleted INTEGER NOT NULL,
    legacy_evaluator_definitions_deleted INTEGER NOT NULL,
    legacy_prompt_definitions_deleted INTEGER NOT NULL,
    legacy_prompt_versions_deleted INTEGER NOT NULL,
    prompt_artifacts_deleted INTEGER NOT NULL,
    legacy_template_versions_deleted INTEGER NOT NULL,
    postconditions_json JSONB NOT NULL,
    executed_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_push_numeric_cutover_purge_manifest_version
        UNIQUE (migration_version),
    CONSTRAINT chk_push_numeric_cutover_purge_manifest_counts
        CHECK (
            legacy_profiles_deleted >= 0
            AND historical_runs_deleted >= 0
            AND legacy_evaluator_definitions_deleted >= 0
            AND legacy_prompt_definitions_deleted >= 0
            AND legacy_prompt_versions_deleted >= 0
            AND prompt_artifacts_deleted >= 0
            AND legacy_template_versions_deleted >= 0
        ),
    CONSTRAINT chk_push_numeric_cutover_purge_manifest_postconditions
        CHECK (jsonb_typeof(postconditions_json) = 'object')
);

CREATE TABLE push_numeric_cutover_purge_artifacts
(
    id UUID PRIMARY KEY,
    purge_id UUID NOT NULL
        REFERENCES push_numeric_cutover_purge_manifests(id)
        ON DELETE RESTRICT,
    artifact_kind VARCHAR(32) NOT NULL,
    project_id UUID NOT NULL,
    run_id UUID,
    evaluator_code VARCHAR(120),
    artifact_id UUID,
    artifact_locator TEXT NOT NULL,
    plaintext_sha256 CHAR(64),
    plaintext_bytes INTEGER,
    deletion_state VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    deleted_at TIMESTAMPTZ,
    error_text VARCHAR(1000),
    recorded_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_push_numeric_cutover_purge_artifact_locator
        UNIQUE (artifact_locator),
    CONSTRAINT chk_push_numeric_cutover_purge_artifact_kind
        CHECK (artifact_kind IN ('RUN_DIRECTORY', 'PROMPT_ARTIFACT')),
    CONSTRAINT chk_push_numeric_cutover_purge_artifact_state
        CHECK (deletion_state IN ('PENDING', 'DELETED', 'FAILED')),
    CONSTRAINT chk_push_numeric_cutover_purge_artifact_shape
        CHECK (
            (
                artifact_kind = 'RUN_DIRECTORY'
                AND run_id IS NOT NULL
                AND evaluator_code IS NULL
                AND artifact_id IS NULL
                AND plaintext_sha256 IS NULL
                AND plaintext_bytes IS NULL
                AND artifact_locator =
                    'pushquality://projects/' || project_id::TEXT
                    || '/runs/' || run_id::TEXT
            )
            OR
            (
                artifact_kind = 'PROMPT_ARTIFACT'
                AND run_id IS NULL
                AND evaluator_code ~ '^[A-Z][A-Z0-9_]{0,119}$'
                AND artifact_id IS NOT NULL
                AND plaintext_sha256 ~ '^[0-9a-f]{64}$'
                AND plaintext_bytes BETWEEN 1 AND 16384
                AND artifact_locator =
                    'pushquality://projects/' || project_id::TEXT
                    || '/evaluator-prompts/' || evaluator_code
                    || '/' || artifact_id::TEXT
            )
        ),
    CONSTRAINT chk_push_numeric_cutover_purge_artifact_completion
        CHECK (
            (deletion_state = 'PENDING'
                AND deleted_at IS NULL AND error_text IS NULL)
            OR (deletion_state = 'DELETED'
                AND deleted_at IS NOT NULL AND error_text IS NULL)
            OR (deletion_state = 'FAILED'
                AND deleted_at IS NULL
                AND error_text IS NOT NULL
                AND btrim(error_text) <> '')
        )
);

CREATE INDEX idx_push_numeric_cutover_purge_artifacts_pending
    ON push_numeric_cutover_purge_artifacts(deletion_state, id);

-- A retained numeric successor becomes the new physical lineage root once its
-- categorical predecessor is deleted. Version numbers remain immutable and
-- continue to show that it was not the first authored version.
ALTER TABLE push_evaluator_prompt_versions
    DROP CONSTRAINT chk_push_evaluator_prompt_version_lineage;
ALTER TABLE push_evaluator_prompt_versions
    ADD CONSTRAINT chk_push_evaluator_prompt_version_lineage
    CHECK (
        (version_number = 1 AND base_version_id IS NULL)
        OR (
            version_number >= 2
            AND (
                base_version_id IS NOT NULL
                OR push_numeric_v2_runtime_eligible(
                    runtime_configuration_json
                )
            )
        )
    ) NOT VALID;

ALTER TABLE push_evaluator_template_versions
    DROP CONSTRAINT chk_push_evaluator_template_version_lineage;
ALTER TABLE push_evaluator_template_versions
    ADD CONSTRAINT chk_push_evaluator_template_version_lineage
    CHECK (
        (version_number = 1 AND base_version_id IS NULL)
        OR (
            version_number >= 2
            AND (
                base_version_id IS NOT NULL
                OR push_numeric_v2_runtime_eligible(
                    runtime_configuration_json
                )
            )
        )
    ) NOT VALID;

DO $pcqg_e11_purge$
DECLARE
    purge_id UUID := gen_random_uuid();
    profile_count INTEGER;
    run_count INTEGER;
    evaluator_definition_count INTEGER;
    prompt_definition_count INTEGER;
    prompt_version_count INTEGER;
    prompt_artifact_count INTEGER;
    template_version_count INTEGER;
    affected_count INTEGER;
BEGIN
    CREATE TEMP TABLE pcqg_e11_legacy_profiles
    ON COMMIT DROP AS
    SELECT profile.project_id, profile.id AS profile_id
      FROM push_evaluation_profiles profile
      LEFT JOIN push_evaluator_profile_publications publication
        ON publication.project_id = profile.project_id
       AND publication.profile_id = profile.id
     GROUP BY profile.project_id, profile.id
    HAVING count(publication.id) = 0
        OR bool_and(NOT push_numeric_v2_publication_eligible(
            publication.evaluator_bindings_json
        ));

    CREATE TEMP TABLE pcqg_e11_legacy_runs
    ON COMMIT DROP AS
    WITH RECURSIVE run_tree AS (
        SELECT run.project_id, run.id AS run_id
          FROM push_evaluation_runs run
          JOIN pcqg_e11_legacy_profiles profile
            ON profile.project_id = run.project_id
           AND profile.profile_id = run.profile_id
        UNION
        SELECT child.project_id, child.id
          FROM push_evaluation_runs child
          JOIN run_tree parent
            ON child.parent_run_id = parent.run_id
            OR child.root_run_id = parent.run_id
    )
    SELECT DISTINCT project_id, run_id FROM run_tree;

    IF EXISTS (
        SELECT 1
          FROM push_evaluation_runs run
          JOIN pcqg_e11_legacy_runs target
            ON target.project_id = run.project_id
           AND target.run_id = run.id
         WHERE run.status NOT IN ('COMPLETED', 'FAILED', 'CANCELLED')
    ) THEN
        RAISE EXCEPTION 'legacy purge refuses non-terminal runs'
            USING ERRCODE = '23514';
    END IF;

    CREATE TEMP TABLE pcqg_e11_legacy_prompt_definitions
    ON COMMIT DROP AS
    SELECT definition.project_id, definition.evaluator_code
      FROM push_evaluator_prompt_definitions definition
      LEFT JOIN push_evaluator_prompt_versions current_version
        ON current_version.id = definition.current_version_id
      LEFT JOIN push_evaluator_prompt_versions production_version
        ON production_version.id = definition.production_version_id
     WHERE (
            current_version.id IS NULL
            OR NOT push_numeric_v2_runtime_eligible(
                current_version.runtime_configuration_json
            )
        )
       AND (
            production_version.id IS NULL
            OR NOT push_numeric_v2_runtime_eligible(
                production_version.runtime_configuration_json
            )
        );

    CREATE TEMP TABLE pcqg_e11_legacy_evaluator_definitions
    ON COMMIT DROP AS
    SELECT definition.project_id, definition.evaluator_code
      FROM push_evaluator_definitions definition
     JOIN pcqg_e11_legacy_prompt_definitions prompt_definition
        ON prompt_definition.project_id = definition.project_id
       AND prompt_definition.evaluator_code = definition.evaluator_code
     WHERE definition.ownership_kind = 'PACKAGED';

    CREATE TEMP TABLE pcqg_e11_legacy_prompt_versions
    ON COMMIT DROP AS
    SELECT version.id, version.project_id, version.evaluator_code,
           version.prompt_artifact_id
      FROM push_evaluator_prompt_versions version
     WHERE NOT push_numeric_v2_runtime_eligible(
         version.runtime_configuration_json
     );

    CREATE TEMP TABLE pcqg_e11_prompt_artifacts_to_delete
    ON COMMIT DROP AS
    SELECT artifact.id, artifact.project_id, artifact.evaluator_code,
           artifact.artifact_locator, artifact.plaintext_sha256,
           artifact.plaintext_bytes
      FROM push_evaluator_prompt_artifacts artifact
     WHERE NOT EXISTS (
         SELECT 1
           FROM push_evaluator_prompt_versions version
          WHERE version.prompt_artifact_id = artifact.id
            AND push_numeric_v2_runtime_eligible(
                version.runtime_configuration_json
            )
     );

    CREATE TEMP TABLE pcqg_e11_legacy_template_versions
    ON COMMIT DROP AS
    SELECT version.id
      FROM push_evaluator_template_versions version
     WHERE NOT push_numeric_v2_runtime_eligible(
         version.runtime_configuration_json
     );

    SELECT count(*) INTO profile_count
      FROM pcqg_e11_legacy_profiles;
    SELECT count(*) INTO run_count
      FROM pcqg_e11_legacy_runs;
    SELECT count(*) INTO evaluator_definition_count
      FROM pcqg_e11_legacy_evaluator_definitions;
    SELECT count(*) INTO prompt_definition_count
      FROM pcqg_e11_legacy_prompt_definitions;
    SELECT count(*) INTO prompt_version_count
      FROM pcqg_e11_legacy_prompt_versions;
    SELECT count(*) INTO prompt_artifact_count
      FROM pcqg_e11_prompt_artifacts_to_delete;
    SELECT count(*) INTO template_version_count
      FROM pcqg_e11_legacy_template_versions;

    INSERT INTO push_numeric_cutover_purge_manifests (
        id, migration_version,
        legacy_profiles_deleted, historical_runs_deleted,
        legacy_evaluator_definitions_deleted,
        legacy_prompt_definitions_deleted,
        legacy_prompt_versions_deleted, prompt_artifacts_deleted,
        legacy_template_versions_deleted,
        postconditions_json, executed_at
    ) VALUES (
        purge_id, 'V606', profile_count, run_count,
        evaluator_definition_count, prompt_definition_count,
        prompt_version_count, prompt_artifact_count,
        template_version_count,
        jsonb_build_object(
            'legacyProfilesRemaining', 0,
            'legacyPromptVersionsRemaining', 0,
            'legacyTemplateVersionsRemaining', 0,
            'selectableNonNumericProfilesRemaining', 0,
            'deterministicEvaluatorsPreserved', true,
            'filesystemCleanupRequired', true
        ),
        clock_timestamp()
    );

    INSERT INTO push_numeric_cutover_purge_artifacts (
        id, purge_id, artifact_kind, project_id, run_id,
        evaluator_code, artifact_id, artifact_locator,
        plaintext_sha256, plaintext_bytes, recorded_at
    )
    SELECT gen_random_uuid(), purge_id, 'RUN_DIRECTORY', project_id,
           run_id, NULL, NULL,
           'pushquality://projects/' || project_id::TEXT
               || '/runs/' || run_id::TEXT,
           NULL, NULL, clock_timestamp()
      FROM pcqg_e11_legacy_runs
    UNION ALL
    SELECT gen_random_uuid(), purge_id, 'PROMPT_ARTIFACT', project_id,
           NULL, evaluator_code, id, artifact_locator,
           plaintext_sha256, plaintext_bytes, clock_timestamp()
      FROM pcqg_e11_prompt_artifacts_to_delete
     WHERE artifact_locator =
           'pushquality://projects/' || project_id::TEXT
           || '/evaluator-prompts/' || evaluator_code
           || '/' || id::TEXT;

    -- Temporarily relax only the append-only/delete guards needed by this
    -- one forward migration. PostgreSQL restores them on transaction rollback.
    ALTER TABLE push_evaluation_profiles
        DISABLE TRIGGER trg_push_direct_delete_guard;
    ALTER TABLE push_evaluator_definitions
        DISABLE TRIGGER trg_push_direct_delete_guard;
    ALTER TABLE push_evaluator_definition_events
        DISABLE TRIGGER trg_push_direct_delete_guard;
    ALTER TABLE push_evaluator_prompt_definitions
        DISABLE TRIGGER trg_push_direct_delete_guard;
    ALTER TABLE push_evaluator_prompt_artifacts
        DISABLE TRIGGER trg_push_direct_delete_guard;
    ALTER TABLE push_evaluator_prompt_versions
        DISABLE TRIGGER trg_push_direct_delete_guard;
    ALTER TABLE push_evaluator_prompt_versions
        DISABLE TRIGGER trg_push_evaluator_prompt_versions_append_only;
    ALTER TABLE push_evaluator_template_versions
        DISABLE TRIGGER trg_push_evaluator_template_versions_append_only;

    DELETE FROM push_evaluation_profiles profile
     USING pcqg_e11_legacy_profiles target
     WHERE profile.project_id = target.project_id
       AND profile.id = target.profile_id;
    GET DIAGNOSTICS affected_count = ROW_COUNT;
    IF affected_count <> profile_count THEN
        RAISE EXCEPTION 'legacy profile purge count drift: expected %, got %',
            profile_count, affected_count USING ERRCODE = '23514';
    END IF;

    UPDATE push_evaluator_prompt_versions numeric_version
       SET base_version_id = NULL
     WHERE push_numeric_v2_runtime_eligible(
               numeric_version.runtime_configuration_json
           )
       AND EXISTS (
           SELECT 1
             FROM pcqg_e11_legacy_prompt_versions legacy
            WHERE legacy.id = numeric_version.base_version_id
       );

    DELETE FROM push_evaluator_prompt_definitions definition
     USING pcqg_e11_legacy_prompt_definitions target
     WHERE definition.project_id = target.project_id
       AND definition.evaluator_code = target.evaluator_code;
    GET DIAGNOSTICS affected_count = ROW_COUNT;
    IF affected_count <> prompt_definition_count THEN
        RAISE EXCEPTION
            'legacy prompt definition purge count drift: expected %, got %',
            prompt_definition_count, affected_count
            USING ERRCODE = '23514';
    END IF;

    DELETE FROM push_evaluator_prompt_versions version
     USING pcqg_e11_legacy_prompt_versions target
     WHERE version.id = target.id;

    DELETE FROM push_evaluator_prompt_artifacts artifact
     USING pcqg_e11_prompt_artifacts_to_delete target
     WHERE artifact.id = target.id;

    DELETE FROM push_evaluator_definition_events event
     USING pcqg_e11_legacy_evaluator_definitions target
     WHERE event.project_id = target.project_id
       AND event.evaluator_code = target.evaluator_code;

    DELETE FROM push_evaluator_definitions definition
     USING pcqg_e11_legacy_evaluator_definitions target
     WHERE definition.project_id = target.project_id
       AND definition.evaluator_code = target.evaluator_code;
    GET DIAGNOSTICS affected_count = ROW_COUNT;
    IF affected_count <> evaluator_definition_count THEN
        RAISE EXCEPTION
            'legacy evaluator definition purge count drift: expected %, got %',
            evaluator_definition_count, affected_count
            USING ERRCODE = '23514';
    END IF;

    UPDATE push_evaluator_template_versions numeric_version
       SET base_version_id = NULL
     WHERE push_numeric_v2_runtime_eligible(
               numeric_version.runtime_configuration_json
           )
       AND EXISTS (
           SELECT 1
             FROM pcqg_e11_legacy_template_versions legacy
            WHERE legacy.id = numeric_version.base_version_id
       );

    DELETE FROM push_evaluator_template_versions version
     USING pcqg_e11_legacy_template_versions target
     WHERE version.id = target.id;
    GET DIAGNOSTICS affected_count = ROW_COUNT;
    IF affected_count <> template_version_count THEN
        RAISE EXCEPTION
            'legacy template version purge count drift: expected %, got %',
            template_version_count, affected_count
            USING ERRCODE = '23514';
    END IF;

    ALTER TABLE push_evaluator_template_versions
        ENABLE TRIGGER trg_push_evaluator_template_versions_append_only;
    ALTER TABLE push_evaluator_prompt_versions
        ENABLE TRIGGER trg_push_evaluator_prompt_versions_append_only;
    ALTER TABLE push_evaluator_prompt_versions
        ENABLE TRIGGER trg_push_direct_delete_guard;
    ALTER TABLE push_evaluator_prompt_artifacts
        ENABLE TRIGGER trg_push_direct_delete_guard;
    ALTER TABLE push_evaluator_prompt_definitions
        ENABLE TRIGGER trg_push_direct_delete_guard;
    ALTER TABLE push_evaluator_definitions
        ENABLE TRIGGER trg_push_direct_delete_guard;
    ALTER TABLE push_evaluator_definition_events
        ENABLE TRIGGER trg_push_direct_delete_guard;
    ALTER TABLE push_evaluation_profiles
        ENABLE TRIGGER trg_push_direct_delete_guard;

    IF EXISTS (
        SELECT 1 FROM push_evaluation_profiles profile
        LEFT JOIN push_evaluator_profile_publications publication
          ON publication.project_id = profile.project_id
         AND publication.profile_id = profile.id
        GROUP BY profile.project_id, profile.id
        HAVING count(publication.id) = 0
            OR bool_and(NOT push_numeric_v2_publication_eligible(
                publication.evaluator_bindings_json
            ))
    ) THEN
        RAISE EXCEPTION 'legacy profile remains after physical purge'
            USING ERRCODE = '23514';
    END IF;
    IF EXISTS (
        SELECT 1 FROM push_evaluator_prompt_versions
         WHERE NOT push_numeric_v2_runtime_eligible(
             runtime_configuration_json
         )
    ) THEN
        RAISE EXCEPTION 'legacy prompt version remains after physical purge'
            USING ERRCODE = '23514';
    END IF;
    IF EXISTS (
        SELECT 1 FROM push_evaluator_template_versions
         WHERE NOT push_numeric_v2_runtime_eligible(
             runtime_configuration_json
         )
    ) THEN
        RAISE EXCEPTION 'legacy template version remains after physical purge'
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
        RAISE EXCEPTION 'selectable nonnumeric profile remains after purge'
            USING ERRCODE = '23514';
    END IF;
    IF EXISTS (
        SELECT 1
          FROM push_evaluator_template_definitions definition
          JOIN push_evaluator_template_versions current_version
            ON current_version.id = definition.current_version_id
          JOIN push_evaluator_template_versions production_version
            ON production_version.id = definition.production_version_id
         WHERE NOT push_numeric_v2_runtime_eligible(
                   current_version.runtime_configuration_json
               )
            OR NOT push_numeric_v2_runtime_eligible(
                   production_version.runtime_configuration_json
               )
    ) THEN
        RAISE EXCEPTION 'template labels are not fully numeric v2'
            USING ERRCODE = '23514';
    END IF;
END
$pcqg_e11_purge$;

ALTER TABLE push_evaluator_template_versions
    VALIDATE CONSTRAINT chk_push_evaluator_template_numeric_v2_cutover;
ALTER TABLE push_evaluator_template_versions
    VALIDATE CONSTRAINT chk_push_evaluator_template_version_lineage;
ALTER TABLE push_evaluator_prompt_versions
    VALIDATE CONSTRAINT chk_push_evaluator_prompt_numeric_v2_cutover;
ALTER TABLE push_evaluator_prompt_versions
    VALIDATE CONSTRAINT chk_push_evaluator_prompt_version_lineage;
ALTER TABLE push_evaluator_profile_publications
    VALIDATE CONSTRAINT chk_push_evaluator_publication_numeric_v2_cutover;

REVOKE ALL ON push_numeric_cutover_purge_manifests FROM PUBLIC;
REVOKE ALL ON push_numeric_cutover_purge_artifacts FROM PUBLIC;

DO $pcqg_e11_purge_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE ALL ON push_numeric_cutover_purge_manifests
            FROM qa_runtime;
        REVOKE ALL ON push_numeric_cutover_purge_artifacts
            FROM qa_runtime;
        GRANT SELECT ON push_numeric_cutover_purge_manifests
            TO qa_runtime;
        GRANT SELECT ON push_numeric_cutover_purge_artifacts
            TO qa_runtime;
        GRANT UPDATE (deletion_state, deleted_at, error_text)
            ON push_numeric_cutover_purge_artifacts TO qa_runtime;
    END IF;
END
$pcqg_e11_purge_acl$;

COMMENT ON TABLE push_numeric_cutover_purge_manifests IS
    'Immutable count manifest for the approved PCQG-E11 legacy purge.';
COMMENT ON TABLE push_numeric_cutover_purge_artifacts IS
    'Exact confined filesystem cleanup ledger for artifacts orphaned by V606.';
