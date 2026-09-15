-- Locator values already address PostgreSQL payloads. Rename metadata only:
-- no payload rewrite, regeneration, compatibility column or dual-read.
ALTER TABLE public.push_content_revisions RENAME COLUMN encrypted_artifact_locator TO artifact_locator;
ALTER TABLE public.push_quality_annotation_frame_units RENAME COLUMN encrypted_artifact_locator TO artifact_locator;
ALTER TABLE public.push_quality_golden_source_items RENAME COLUMN encrypted_artifact_locator TO artifact_locator;
ALTER TABLE public.push_quality_golden_dataset_imports RENAME COLUMN encrypted_artifact_locator TO artifact_locator;
ALTER TABLE public.push_quality_golden_dataset_source_items RENAME COLUMN encrypted_artifact_locator TO artifact_locator;
ALTER TABLE public.push_quality_golden_execution_candidates RENAME COLUMN encrypted_artifact_locator TO artifact_locator;

-- PostgreSQL updates parsed constraints, but not textual PL/pgSQL bodies.
-- Preserve each function's signature, privileges and security/search_path
-- settings through CREATE OR REPLACE of its own catalog definition.
DO $migration$
DECLARE
    function_signature text;
    definition text;
BEGIN
    FOREACH function_signature IN ARRAY ARRAY[
        'public.guard_push_content_revision_mutation()',
        'public.guard_push_quality_golden_source_update()',
        'public.push_quality_golden_source_snapshot_v761(uuid,uuid)',
        'public.guard_push_quality_golden_ds_source_v769()'
    ] LOOP
        SELECT pg_get_functiondef(function_signature::regprocedure) INTO STRICT definition;
        IF position('encrypted_artifact_locator' IN definition) = 0 THEN
            RAISE EXCEPTION 'Expected locator dependency missing: %', function_signature;
        END IF;
        EXECUTE replace(definition, 'encrypted_artifact_locator', 'artifact_locator');
    END LOOP;

    -- New materializations serialize the canonical PushInput property. This
    -- validator must require that property (including its explicit null), not
    -- the retired Java record name. Existing immutable revisions are untouched.
    SELECT pg_get_functiondef('public.validate_push_quality_golden_ds_release_v769()'::regprocedure)
      INTO STRICT definition;
    IF position('encryptedArtifactLocator' IN definition) = 0 THEN
        RAISE EXCEPTION 'Expected release input contract dependency missing';
    END IF;
    EXECUTE replace(definition, 'encryptedArtifactLocator', 'artifactLocator');

    IF EXISTS (
        SELECT 1 FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace
        WHERE n.nspname = 'public' AND p.prosrc LIKE '%encrypted_artifact_locator%'
    ) THEN
        RAISE EXCEPTION 'Unmigrated plaintext locator function dependency';
    END IF;
END;
$migration$;

-- The camelCase key inside the v761 canonical hash preimage is immutable.
-- It is not an API alias or storage column. Renaming it would invalidate
-- existing source snapshot fingerprints without any change to their data.
