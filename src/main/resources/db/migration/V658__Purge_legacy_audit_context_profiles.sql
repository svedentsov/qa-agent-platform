-- Hard cutover for the context-free audit launch contract introduced by V657.
--
-- Profile publications and their execution plans are immutable and signed by a
-- digest. Rewriting their JSON would create false lineage, so purge only the
-- profile families that still contain the removed launch context. Historical
-- audit and dataset-test runs bound to those publications are intentionally
-- removed with them. A clean profile must be published from the current global
-- evaluator versions after this migration.

CREATE TEMP TABLE push_legacy_context_families_v658 (
    project_id uuid NOT NULL,
    profile_family_id uuid NOT NULL,
    PRIMARY KEY (project_id, profile_family_id)
) ON COMMIT DROP;

INSERT INTO push_legacy_context_families_v658 (
    project_id,
    profile_family_id
)
SELECT DISTINCT binding.project_id, binding.profile_family_id
  FROM push_evaluation_profile_version_bindings binding
  JOIN push_evaluator_profile_publications publication
    ON publication.project_id = binding.project_id
   AND publication.profile_id = binding.profile_id
 WHERE EXISTS (
           SELECT 1
             FROM jsonb_array_elements(
                 publication.evaluator_bindings_json
             ) evaluator_binding
             CROSS JOIN LATERAL jsonb_array_elements(
                 COALESCE(
                     evaluator_binding->'executionConfiguration'->'inputs',
                     '[]'::jsonb
                 )
             ) input
            WHERE input->>'source' IN ('LOCALE', 'CAMPAIGN_TYPE')
       )
UNION
SELECT snapshot.project_id, snapshot.profile_family_id
  FROM push_profile_publication_snapshots snapshot
 WHERE snapshot.publication_snapshot_json->'form' ? 'scope'
UNION
SELECT draft.project_id, draft.profile_family_id
  FROM push_evaluation_profile_drafts draft
 WHERE draft.form_json ? 'scope';

CREATE TEMP TABLE push_legacy_context_profiles_v658 (
    project_id uuid NOT NULL,
    profile_id uuid NOT NULL,
    PRIMARY KEY (project_id, profile_id)
) ON COMMIT DROP;

INSERT INTO push_legacy_context_profiles_v658 (project_id, profile_id)
SELECT binding.project_id, binding.profile_id
  FROM push_evaluation_profile_version_bindings binding
  JOIN push_legacy_context_families_v658 family
    ON family.project_id = binding.project_id
   AND family.profile_family_id = binding.profile_family_id;

CREATE TEMP TABLE push_legacy_context_publications_v658 (
    publication_id uuid PRIMARY KEY
) ON COMMIT DROP;

INSERT INTO push_legacy_context_publications_v658 (publication_id)
SELECT publication.id
  FROM push_evaluator_profile_publications publication
  JOIN push_legacy_context_profiles_v658 profile
    ON profile.project_id = publication.project_id
   AND profile.profile_id = publication.profile_id;

CREATE TEMP TABLE push_legacy_context_dataset_runs_v658 (
    run_id uuid PRIMARY KEY
) ON COMMIT DROP;

INSERT INTO push_legacy_context_dataset_runs_v658 (run_id)
WITH RECURSIVE affected(run_id) AS (
    SELECT dataset_run.id
      FROM push_quality_dataset_test_runs dataset_run
      JOIN push_legacy_context_publications_v658 publication
        ON publication.publication_id = dataset_run.profile_publication_id
    UNION
    SELECT child.id
      FROM push_quality_dataset_test_runs child
      JOIN affected parent
        ON parent.run_id = child.parent_run_id
)
SELECT run_id FROM affected;

DO $purge_legacy_context_v658$
DECLARE
    family_count integer;
    profile_count integer;
    publication_count integer;
    audit_run_count integer;
    dataset_run_count integer;
BEGIN
    SELECT count(*) INTO family_count
      FROM push_legacy_context_families_v658;
    SELECT count(*) INTO profile_count
      FROM push_legacy_context_profiles_v658;
    SELECT count(*) INTO publication_count
      FROM push_legacy_context_publications_v658;
    SELECT count(*) INTO audit_run_count
      FROM push_evaluation_runs run
      JOIN push_legacy_context_profiles_v658 profile
        ON profile.project_id = run.project_id
       AND profile.profile_id = run.profile_id;
    SELECT count(*) INTO dataset_run_count
      FROM push_legacy_context_dataset_runs_v658;

    ALTER TABLE push_evaluation_profiles DISABLE TRIGGER USER;
    ALTER TABLE push_evaluation_profile_drafts DISABLE TRIGGER USER;
    ALTER TABLE push_evaluation_profile_events DISABLE TRIGGER USER;
    ALTER TABLE push_evaluation_profile_commands DISABLE TRIGGER USER;
    ALTER TABLE push_evaluation_profile_version_bindings
        DISABLE TRIGGER USER;
    ALTER TABLE push_profile_publication_snapshots DISABLE TRIGGER USER;
    ALTER TABLE push_evaluator_profile_publications DISABLE TRIGGER USER;

    DELETE FROM push_quality_dataset_test_run_items item
     USING push_legacy_context_dataset_runs_v658 affected
     WHERE item.run_id = affected.run_id;

    DELETE FROM push_quality_dataset_test_runs dataset_run
     USING push_legacy_context_dataset_runs_v658 affected
     WHERE dataset_run.id = affected.run_id;

    DELETE FROM push_evaluation_runs run
     USING push_legacy_context_profiles_v658 profile
     WHERE run.project_id = profile.project_id
       AND run.profile_id = profile.profile_id;

    DELETE FROM push_evaluation_profiles stored_profile
     USING push_legacy_context_profiles_v658 affected
     WHERE stored_profile.project_id = affected.project_id
       AND stored_profile.id = affected.profile_id;

    DELETE FROM push_evaluation_profile_families stored_family
     USING push_legacy_context_families_v658 affected
     WHERE stored_family.project_id = affected.project_id
       AND stored_family.id = affected.profile_family_id;

    ALTER TABLE push_evaluator_profile_publications ENABLE TRIGGER USER;
    ALTER TABLE push_profile_publication_snapshots ENABLE TRIGGER USER;
    ALTER TABLE push_evaluation_profile_version_bindings
        ENABLE TRIGGER USER;
    ALTER TABLE push_evaluation_profile_commands ENABLE TRIGGER USER;
    ALTER TABLE push_evaluation_profile_events ENABLE TRIGGER USER;
    ALTER TABLE push_evaluation_profile_drafts ENABLE TRIGGER USER;
    ALTER TABLE push_evaluation_profiles ENABLE TRIGGER USER;

    IF EXISTS (
        SELECT 1
          FROM push_evaluator_profile_publications publication
         WHERE EXISTS (
                   SELECT 1
                     FROM jsonb_array_elements(
                         publication.evaluator_bindings_json
                     ) evaluator_binding
                     CROSS JOIN LATERAL jsonb_array_elements(
                         COALESCE(
                             evaluator_binding->'executionConfiguration'->'inputs',
                             '[]'::jsonb
                         )
                     ) input
                    WHERE input->>'source' IN ('LOCALE', 'CAMPAIGN_TYPE')
               )
    ) OR EXISTS (
        SELECT 1
          FROM push_profile_publication_snapshots snapshot
         WHERE snapshot.publication_snapshot_json->'form' ? 'scope'
    ) OR EXISTS (
        SELECT 1
          FROM push_evaluation_profile_drafts draft
         WHERE draft.form_json ? 'scope'
    ) THEN
        RAISE EXCEPTION 'Legacy audit launch context survived V658 hard cutover'
            USING ERRCODE = '23514';
    END IF;

    RAISE NOTICE
        'V658 removed % profile families, % profiles, % publications, % audit runs and % dataset test runs',
        family_count,
        profile_count,
        publication_count,
        audit_run_count,
        dataset_run_count;
END
$purge_legacy_context_v658$;
