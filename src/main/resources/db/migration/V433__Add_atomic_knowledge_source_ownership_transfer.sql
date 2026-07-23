-- Ownership transfer is a single database operation because a file-backed knowledge source is
-- represented by several live ACL projections. Historical bindings are deliberately excluded:
-- they are immutable evidence snapshots and must never become capabilities for their old owner.

CREATE OR REPLACE FUNCTION enforce_knowledge_page_source_owner_snapshot()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    resolved_owner VARCHAR(255);
    transfer_target_user_id UUID;
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.source_file_id IS NULL THEN
            NEW.source_owner_id := NULL;
            RETURN NEW;
        END IF;

        SELECT file.user_name
          INTO resolved_owner
          FROM file_metadata AS file
         WHERE file.id = NEW.source_file_id;

        IF resolved_owner IS NULL THEN
            RAISE EXCEPTION 'Cannot resolve source owner for knowledge page file %', NEW.source_file_id;
        END IF;

        NEW.source_owner_id := resolved_owner;
        RETURN NEW;
    END IF;

    IF OLD.source_owner_id IS NOT NULL THEN
        IF NEW.source_file_id IS NULL THEN
            NEW.source_owner_id := OLD.source_owner_id;
            RETURN NEW;
        END IF;

        SELECT file.user_name
          INTO resolved_owner
          FROM file_metadata AS file
         WHERE file.id = NEW.source_file_id;

        IF resolved_owner = OLD.source_owner_id THEN
            NEW.source_owner_id := OLD.source_owner_id;
            RETURN NEW;
        END IF;

        transfer_target_user_id := NULLIF(
                current_setting('qa.knowledge_ownership_transfer_target_user_id', true),
                ''
        )::UUID;

        IF transfer_target_user_id IS NOT NULL
            AND NEW.owner_user_id = transfer_target_user_id
            AND NEW.source_owner_id = resolved_owner
            AND EXISTS (
                SELECT 1
                  FROM iam_users target_user
                 WHERE target_user.id = transfer_target_user_id
                   AND target_user.status = 'ACTIVE'
                   AND target_user.username = resolved_owner
            ) THEN
            RETURN NEW;
        END IF;

        RAISE EXCEPTION 'Knowledge page source ownership cannot be transferred outside the guarded operation';
    END IF;

    IF NEW.source_file_id IS NULL THEN
        NEW.source_owner_id := NULL;
        RETURN NEW;
    END IF;

    SELECT file.user_name
      INTO resolved_owner
      FROM file_metadata AS file
     WHERE file.id = NEW.source_file_id;

    IF resolved_owner IS NULL THEN
        RAISE EXCEPTION 'Cannot resolve source owner for knowledge page file %', NEW.source_file_id;
    END IF;

    NEW.source_owner_id := resolved_owner;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION transfer_knowledge_page_source_ownership(
    requested_page_id UUID,
    actor_user_id UUID,
    target_user_id UUID
)
RETURNS TABLE (
    result_status VARCHAR(32),
    new_owner_user_id UUID,
    new_owner_username VARCHAR(100),
    new_owner_display_name VARCHAR(200),
    result_transferred_at TIMESTAMPTZ
)
LANGUAGE plpgsql
AS $$
DECLARE
    actor_username VARCHAR(100);
    target_username VARCHAR(100);
    target_display_name VARCHAR(200);
    current_source_owner VARCHAR(255);
    current_page_owner_user_id UUID;
    source_id_to_transfer UUID;
    source_file_id_to_transfer UUID;
    current_file_owner VARCHAR(255);
    current_file_name VARCHAR(255);
    transferred_at TIMESTAMPTZ := clock_timestamp();
BEGIN
    IF requested_page_id IS NULL OR actor_user_id IS NULL OR target_user_id IS NULL THEN
        result_status := 'INVALID_REQUEST';
        RETURN NEXT;
        RETURN;
    END IF;

    -- Stable ordering prevents two reverse transfers from deadlocking on IAM rows.
    PERFORM 1
      FROM iam_users locked_user
     WHERE locked_user.id IN (actor_user_id, target_user_id)
     ORDER BY locked_user.id
       FOR KEY SHARE;

    SELECT actor.username
      INTO actor_username
      FROM iam_users actor
     WHERE actor.id = actor_user_id
       AND actor.status = 'ACTIVE';

    IF actor_username IS NULL THEN
        result_status := 'NOT_FOUND';
        RETURN NEXT;
        RETURN;
    END IF;

    SELECT target.username, target.display_name
      INTO target_username, target_display_name
      FROM iam_users target
     WHERE target.id = target_user_id
       AND target.status = 'ACTIVE';

    IF target_username IS NULL THEN
        result_status := 'TARGET_NOT_FOUND';
        RETURN NEXT;
        RETURN;
    END IF;

    IF actor_user_id = target_user_id THEN
        result_status := 'SELF_TRANSFER';
        RETURN NEXT;
        RETURN;
    END IF;

    SELECT page.source_file_id,
           page.owner_user_id,
           source.source_id,
           source.owner_id
      INTO source_file_id_to_transfer,
           current_page_owner_user_id,
           source_id_to_transfer,
           current_source_owner
      FROM knowledge_pages page
      JOIN agent_source_legacy_origins origin
        ON origin.origin_type = 'KNOWLEDGE_PAGE'
       AND origin.origin_id = page.id
       AND origin.state IN ('MIGRATED', 'RECONCILED')
      JOIN agent_sources source
        ON source.source_id = origin.source_id
       AND source.deleted_at IS NULL
     WHERE page.id = requested_page_id
       FOR UPDATE OF page, source;

    IF source_id_to_transfer IS NULL
        OR source_file_id_to_transfer IS NULL
        OR current_page_owner_user_id IS DISTINCT FROM actor_user_id
        OR lower(btrim(current_source_owner)) <> lower(btrim(actor_username)) THEN
        result_status := 'NOT_FOUND';
        RETURN NEXT;
        RETURN;
    END IF;

    SELECT file.user_name, file.file_name
      INTO current_file_owner, current_file_name
      FROM file_metadata file
     WHERE file.id = source_file_id_to_transfer
       FOR UPDATE;

    IF current_file_owner IS NULL
        OR lower(btrim(current_file_owner)) <> lower(btrim(actor_username)) THEN
        result_status := 'NOT_FOUND';
        RETURN NEXT;
        RETURN;
    END IF;

    IF EXISTS (
        SELECT 1
          FROM file_metadata target_file
         WHERE target_file.user_name = target_username
           AND target_file.file_name = current_file_name
           AND target_file.id <> source_file_id_to_transfer
    ) THEN
        result_status := 'TARGET_FILE_CONFLICT';
        RETURN NEXT;
        RETURN;
    END IF;

    PERFORM set_config(
            'qa.knowledge_ownership_transfer_target_user_id',
            target_user_id::TEXT,
            true
    );

    UPDATE file_metadata
       SET user_name = target_username,
           updated_at = transferred_at
     WHERE id = source_file_id_to_transfer;

    UPDATE agent_sources
       SET owner_id = target_username,
           updated_at = transferred_at
     WHERE source_id = source_id_to_transfer;

    UPDATE knowledge_pages page
       SET owner_user_id = target_user_id,
           source_owner_id = target_username,
           updated_at = transferred_at
      FROM agent_source_legacy_origins origin
     WHERE origin.origin_type = 'KNOWLEDGE_PAGE'
       AND origin.origin_id = page.id
       AND origin.source_id = source_id_to_transfer
       AND origin.state IN ('MIGRATED', 'RECONCILED');

    -- Current retrieval metadata follows the live owner. Historical evidence/binding rows do not.
    UPDATE vector_store vector
       SET metadata = jsonb_set(
               COALESCE(vector.metadata, '{}'::JSONB),
               '{source_owner_id}',
               to_jsonb(target_username::TEXT),
               true
       )
     WHERE vector.metadata ->> 'source_file_id' = source_file_id_to_transfer::TEXT
        OR vector.metadata ->> 'file_id' = source_file_id_to_transfer::TEXT
        OR vector.metadata ->> 'page_id' IN (
            SELECT origin.origin_id::TEXT
              FROM agent_source_legacy_origins origin
             WHERE origin.origin_type = 'KNOWLEDGE_PAGE'
               AND origin.source_id = source_id_to_transfer
        );

    -- Neither the new nor the previous owner may retain an obsolete explicit-read grant.
    UPDATE agent_source_grants
       SET revoked_at = transferred_at,
           revoked_by = actor_user_id
     WHERE source_id = source_id_to_transfer
       AND grantee_user_id IN (actor_user_id, target_user_id)
       AND permission = 'READ'
       AND revoked_at IS NULL;

    PERFORM set_config('qa.knowledge_ownership_transfer_target_user_id', '', true);

    result_status := 'TRANSFERRED';
    new_owner_user_id := target_user_id;
    new_owner_username := target_username;
    new_owner_display_name := target_display_name;
    result_transferred_at := transferred_at;
    RETURN NEXT;
END;
$$;

COMMENT ON FUNCTION transfer_knowledge_page_source_ownership(UUID, UUID, UUID) IS
    'Atomically transfers a canonical file-backed knowledge source and all of its live ACL projections.';
