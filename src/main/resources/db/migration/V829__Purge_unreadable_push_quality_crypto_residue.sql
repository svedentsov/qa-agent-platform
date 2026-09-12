-- The historical decryption window is closed by an explicit product decision.
-- Only superseded PQDA v1 rows are removable; current plaintext PQDA v2 rows
-- and their lifecycle history remain authoritative.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

LOCK TABLE push_project_dictionary_drafts,
           push_project_dictionary_versions,
           push_project_dictionary_commands,
           push_project_dictionary_events
    IN SHARE ROW EXCLUSIVE MODE;

DO $purge_unreadable_dictionary_residue$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_project_dictionary_versions legacy
         WHERE substring(legacy.entries_payload FROM 1 FOR 5)
                   = decode('5051444101', 'hex')
           AND NOT EXISTS (
               SELECT 1
                 FROM push_project_dictionary_versions successor
                WHERE successor.project_id = legacy.project_id
                  AND successor.dictionary_type = legacy.dictionary_type
                  AND successor.version > legacy.version
                  AND substring(successor.entries_payload FROM 1 FOR 5)
                          = decode('5051444102', 'hex')
           )
    ) THEN
        RAISE EXCEPTION
            'Cannot remove a legacy dictionary version without a newer plaintext version';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM push_project_dictionary_drafts child
          JOIN push_project_dictionary_versions legacy
            ON legacy.id = child.base_version_id
           AND legacy.project_id = child.project_id
         WHERE substring(legacy.entries_payload FROM 1 FOR 5)
                   = decode('5051444101', 'hex')
           AND substring(child.entries_payload FROM 1 FOR 5)
                   <> decode('5051444101', 'hex')
    ) THEN
        RAISE EXCEPTION
            'Cannot remove a legacy version referenced by a plaintext draft';
    END IF;
END
$purge_unreadable_dictionary_residue$;

DELETE FROM push_project_dictionary_drafts
 WHERE substring(entries_payload FROM 1 FOR 5)
           = decode('5051444101', 'hex');

ALTER TABLE push_project_dictionary_versions
    DISABLE TRIGGER trg_push_direct_delete_guard;

DELETE FROM push_project_dictionary_versions
 WHERE substring(entries_payload FROM 1 FOR 5)
           = decode('5051444101', 'hex');

ALTER TABLE push_project_dictionary_versions
    ENABLE TRIGGER trg_push_direct_delete_guard;

CREATE OR REPLACE FUNCTION guard_push_project_dictionary_version_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $guard_push_project_dictionary_version_mutation$
BEGIN
    RAISE EXCEPTION 'Published project dictionary versions are immutable'
        USING ERRCODE = '55000';
END
$guard_push_project_dictionary_version_mutation$;

DROP FUNCTION IF EXISTS verified_push_dictionary_plaintext_conversion_v824(
    BYTEA, BYTEA, UUID, TEXT, TEXT, UUID, BIGINT, TEXT, TEXT, INTEGER
);

DO $assert_crypto_residue_removed$
BEGIN
    IF EXISTS (
        SELECT 1 FROM push_project_dictionary_drafts
         WHERE substring(entries_payload FROM 1 FOR 5)
                   = decode('5051444101', 'hex')
    ) OR EXISTS (
        SELECT 1 FROM push_project_dictionary_versions
         WHERE substring(entries_payload FROM 1 FOR 5)
                   = decode('5051444101', 'hex')
    ) THEN
        RAISE EXCEPTION 'Unreadable project dictionary residue remains';
    END IF;
END
$assert_crypto_residue_removed$;

COMMENT ON TABLE push_project_dictionary_versions IS
    'Immutable plaintext project dictionary versions; legacy encrypted rows were purged.';
COMMENT ON TABLE push_project_dictionary_drafts IS
    'Mutable plaintext project dictionary drafts; legacy encrypted rows were purged.';
