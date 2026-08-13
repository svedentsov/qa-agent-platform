-- V606 recorded both the encrypted source tree and the semantic artifact tree
-- under one RUN_DIRECTORY coordinate. The first cleanup implementation removed
-- only <root>/<project>/<run>, so a successful ledger row could still leave
-- <root>/projects/<project>/runs/<run> behind. Requeue every bounded V606 run
-- coordinate; the corrected startup worker is idempotent when either tree is
-- already absent.

UPDATE push_numeric_cutover_purge_artifacts artifact
   SET deletion_state = 'PENDING',
       deleted_at = NULL,
       error_text = NULL
  FROM push_numeric_cutover_purge_manifests manifest
 WHERE manifest.id = artifact.purge_id
   AND manifest.migration_version = 'V606'
   AND artifact.artifact_kind = 'RUN_DIRECTORY'
   AND artifact.deletion_state = 'DELETED';

DO $pcqg_e11_requeue$
DECLARE
    expected_count INTEGER;
    pending_count INTEGER;
BEGIN
    SELECT historical_runs_deleted
      INTO expected_count
      FROM push_numeric_cutover_purge_manifests
     WHERE migration_version = 'V606';

    SELECT count(*)
      INTO pending_count
      FROM push_numeric_cutover_purge_artifacts artifact
      JOIN push_numeric_cutover_purge_manifests manifest
        ON manifest.id = artifact.purge_id
     WHERE manifest.migration_version = 'V606'
       AND artifact.artifact_kind = 'RUN_DIRECTORY'
       AND artifact.deletion_state = 'PENDING';

    IF expected_count IS NULL OR pending_count <> expected_count THEN
        RAISE EXCEPTION
            'numeric cutover run-directory requeue drift: expected %, got %',
            expected_count, pending_count
            USING ERRCODE = '23514';
    END IF;
END
$pcqg_e11_requeue$;
