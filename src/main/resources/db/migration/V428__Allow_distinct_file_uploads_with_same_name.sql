-- A filename is display metadata, not an upload identity. Each upload receives its own
-- file_metadata.id and immutable source lineage even when the owner reuses a filename.
DO $file_upload_identity_index$
BEGIN
    -- Bounded audit/IAM migration tests intentionally omit the web file schema.
    IF to_regclass('public.file_metadata') IS NOT NULL THEN
        EXECUTE 'DROP INDEX IF EXISTS idx_file_metadata_user_name_file_name';

        EXECUTE 'CREATE INDEX IF NOT EXISTS idx_file_metadata_user_name_file_name '
                'ON file_metadata (user_name, file_name)';
    END IF;
END;
$file_upload_identity_index$;
