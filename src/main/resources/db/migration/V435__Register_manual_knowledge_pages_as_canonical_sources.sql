-- Manual knowledge pages are first-class chat sources.  File-backed pages already inherit
-- immutable provenance from FILE_METADATA; standalone pages need their own canonical origin and
-- version lineage so accepted-turn binding cannot be bypassed or fabricated.

ALTER TABLE agent_source_legacy_origins
    DROP CONSTRAINT IF EXISTS chk_agent_source_legacy_origins_shape;

ALTER TABLE agent_source_legacy_origins
    ADD CONSTRAINT chk_agent_source_legacy_origins_shape CHECK (
        (
            origin_type = 'FILE_METADATA'
            AND relation_type = 'CANONICAL'
            AND canonical_origin_type = origin_type
            AND canonical_origin_id = origin_id
            AND state <> 'RECONCILED'
        )
        OR (
            origin_type = 'KNOWLEDGE_PAGE'
            AND relation_type = 'DERIVED'
            AND canonical_origin_type = 'FILE_METADATA'
            AND state = 'RECONCILED'
        )
        OR (
            origin_type = 'KNOWLEDGE_PAGE'
            AND relation_type = 'CANONICAL'
            AND canonical_origin_type = origin_type
            AND canonical_origin_id = origin_id
            AND state = 'RECONCILED'
        )
    );

ALTER TABLE agent_source_legacy_version_lineage
    ADD COLUMN registered_by_user_id UUID REFERENCES iam_users (id) ON DELETE RESTRICT;

ALTER TABLE agent_source_legacy_version_lineage
    ALTER COLUMN backfill_run_id DROP NOT NULL;

ALTER TABLE agent_source_legacy_version_lineage
    DROP CONSTRAINT IF EXISTS chk_agent_source_legacy_lineage_origin_type;

ALTER TABLE agent_source_legacy_version_lineage
    ADD CONSTRAINT chk_agent_source_legacy_lineage_origin_type
        CHECK (origin_type IN ('FILE_METADATA', 'KNOWLEDGE_PAGE'));

ALTER TABLE agent_source_legacy_version_lineage
    ADD CONSTRAINT chk_agent_source_legacy_lineage_registration_provenance CHECK (
        (
            origin_type = 'FILE_METADATA'
            AND backfill_run_id IS NOT NULL
            AND registered_by_user_id IS NULL
        )
        OR (
            origin_type = 'KNOWLEDGE_PAGE'
            AND backfill_run_id IS NULL
            AND registered_by_user_id IS NOT NULL
        )
    );

-- V327 correctly requires indexed content before a file-backed lineage may be READY. A manual
-- page is already stored authoritatively in knowledge_pages and is read through the page ACL,
-- so its owner-authenticated canonical lineage is the only safe exception to that file invariant.
CREATE OR REPLACE FUNCTION enforce_agent_source_ready_when_file_lineage_added()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    lineage_json JSONB := to_jsonb(NEW);
BEGIN
    IF TG_TABLE_NAME = 'agent_source_legacy_version_lineage'
        AND lineage_json ->> 'origin_type' = 'KNOWLEDGE_PAGE'
        AND lineage_json ->> 'backfill_run_id' IS NULL
        AND lineage_json ->> 'registered_by_user_id' IS NOT NULL
        AND EXISTS (
            SELECT 1
              FROM agent_source_legacy_origins origin
              JOIN knowledge_pages page
                ON page.id = origin.origin_id
               AND page.owner_user_id = (lineage_json ->> 'registered_by_user_id')::UUID
              JOIN iam_users owner_user
                ON owner_user.id = page.owner_user_id
              JOIN agent_sources source
                ON source.source_id = origin.source_id
               AND source.owner_id = owner_user.username
              JOIN agent_source_versions version
                ON version.source_id = origin.source_id
               AND version.version_id = (lineage_json ->> 'version_id')::UUID
               AND version.content_hash = encode(
                    digest(convert_to(page.content, 'UTF8'), 'sha256'),
                    'hex'
               )
             WHERE origin.origin_type = 'KNOWLEDGE_PAGE'
               AND origin.origin_id = (lineage_json ->> 'origin_id')::UUID
               AND origin.source_id = (lineage_json ->> 'source_id')::UUID
               AND origin.canonical_origin_type = 'KNOWLEDGE_PAGE'
               AND origin.canonical_origin_id = origin.origin_id
               AND origin.relation_type = 'CANONICAL'
               AND origin.state = 'RECONCILED'
        ) THEN
        RETURN NEW;
    END IF;

    IF EXISTS (
        SELECT 1
          FROM agent_source_versions version
         WHERE version.source_id = NEW.source_id
           AND version.version_id = NEW.version_id
           AND version.status = 'READY'
    ) AND NOT EXISTS (
        SELECT 1
          FROM agent_source_indexing_receipts receipt
         WHERE receipt.source_id = NEW.source_id
           AND receipt.version_id = NEW.version_id
    ) THEN
        RAISE EXCEPTION 'file-backed READY source lineage cannot be committed without an indexing receipt'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END $$;

CREATE OR REPLACE FUNCTION register_manual_knowledge_page_source(
    p_page_id UUID,
    p_actor_user_id UUID,
    p_actor_username VARCHAR
)
RETURNS TABLE (
    registered_source_id UUID,
    registered_version_id UUID,
    created_new_version BOOLEAN
)
LANGUAGE plpgsql
AS $$
DECLARE
    page_record knowledge_pages%ROWTYPE;
    actor_record iam_users%ROWTYPE;
    origin_record agent_source_legacy_origins%ROWTYPE;
    current_version_record agent_source_versions%ROWTYPE;
    v_source_id UUID;
    v_version_id UUID;
    v_previous_version_id UUID;
    v_version_number BIGINT;
    v_content_hash VARCHAR(64);
    v_storage_uri TEXT;
    v_now TIMESTAMPTZ := now();
BEGIN
    IF p_page_id IS NULL OR p_actor_user_id IS NULL
        OR p_actor_username IS NULL OR btrim(p_actor_username) = '' THEN
        RAISE EXCEPTION 'manual page source registration requires page and actor coordinates'
            USING ERRCODE = '22023';
    END IF;

    SELECT page.*
      INTO page_record
      FROM knowledge_pages page
     WHERE page.id = p_page_id
     FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'knowledge page does not exist'
            USING ERRCODE = 'P0002';
    END IF;

    SELECT iam_user.*
      INTO actor_record
      FROM iam_users iam_user
     WHERE iam_user.id = p_actor_user_id
       AND iam_user.normalized_username = lower(btrim(p_actor_username))
       AND iam_user.status = 'ACTIVE'
     FOR SHARE;

    IF NOT FOUND OR page_record.owner_user_id IS DISTINCT FROM actor_record.id THEN
        RAISE EXCEPTION 'only the current page owner may register a manual page source'
            USING ERRCODE = '42501';
    END IF;

    IF page_record.source_file_id IS NOT NULL
        OR (page_record.source_owner_id IS NOT NULL AND btrim(page_record.source_owner_id) <> '') THEN
        RAISE EXCEPTION 'file-backed knowledge pages must use their canonical file source'
            USING ERRCODE = '23514';
    END IF;

    v_content_hash := encode(digest(convert_to(page_record.content, 'UTF8'), 'sha256'), 'hex');
    v_storage_uri := 'knowledge-page://' || page_record.id::TEXT || '/' || v_content_hash;

    SELECT origin.*
      INTO origin_record
      FROM agent_source_legacy_origins origin
     WHERE origin.origin_type = 'KNOWLEDGE_PAGE'
       AND origin.origin_id = page_record.id
     FOR UPDATE;

    IF FOUND THEN
        IF origin_record.relation_type <> 'CANONICAL'
            OR origin_record.canonical_origin_type <> 'KNOWLEDGE_PAGE'
            OR origin_record.canonical_origin_id <> page_record.id
            OR origin_record.state <> 'RECONCILED' THEN
            RAISE EXCEPTION 'manual page origin conflicts with existing source lineage'
                USING ERRCODE = '23514';
        END IF;

        v_source_id := origin_record.source_id;
        v_previous_version_id := origin_record.last_version_id;

        SELECT version.*
          INTO current_version_record
          FROM agent_source_versions version
         WHERE version.source_id = v_source_id
           AND version.version_id = v_previous_version_id
         FOR SHARE;

        IF NOT FOUND THEN
            RAISE EXCEPTION 'manual page source has incomplete current-version lineage'
                USING ERRCODE = '23514';
        END IF;

        UPDATE agent_sources source
           SET owner_id = actor_record.username,
               space_id = page_record.space_id,
               display_name = page_record.title,
               normalized_name = lower(btrim(page_record.title)),
               aliases = jsonb_build_array(page_record.title),
               updated_at = v_now
         WHERE source.source_id = v_source_id
           AND source.deleted_at IS NULL;

        IF NOT FOUND THEN
            RAISE EXCEPTION 'manual page source is unavailable'
                USING ERRCODE = '23514';
        END IF;

        IF current_version_record.content_hash = v_content_hash THEN
            RETURN QUERY SELECT v_source_id, v_previous_version_id, FALSE;
            RETURN;
        END IF;

        SELECT COALESCE(max(version.version_number), 0) + 1
          INTO v_version_number
          FROM agent_source_versions version
         WHERE version.source_id = v_source_id;
    ELSE
        v_source_id := gen_random_uuid();
        v_previous_version_id := NULL;
        v_version_number := 1;

        INSERT INTO agent_sources (
            source_id, owner_id, space_id, access_scope, display_name, normalized_name,
            aliases, created_at, updated_at
        ) VALUES (
            v_source_id, actor_record.username, page_record.space_id, 'OWNER', page_record.title,
            lower(btrim(page_record.title)), jsonb_build_array(page_record.title), v_now, v_now
        );
    END IF;

    v_version_id := gen_random_uuid();

    INSERT INTO agent_source_versions (
        version_id, source_id, version_number, content_hash, content_hash_algorithm,
        storage_uri, mime_type, content_size_bytes, status, created_at, updated_at, ready_at
    ) VALUES (
        v_version_id, v_source_id, v_version_number, v_content_hash, 'SHA-256',
        v_storage_uri, 'text/markdown; charset=UTF-8',
        octet_length(convert_to(page_record.content, 'UTF8')), 'READY', v_now, v_now, v_now
    );

    UPDATE agent_sources source
       SET current_version_id = v_version_id,
           updated_at = v_now
     WHERE source.source_id = v_source_id;

    IF origin_record.origin_id IS NULL THEN
        INSERT INTO agent_source_legacy_origins (
            origin_type, origin_id, source_id, canonical_origin_type, canonical_origin_id,
            relation_type, state, last_observed_content_hash, last_version_id,
            legacy_updated_at, created_at, updated_at
        ) VALUES (
            'KNOWLEDGE_PAGE', page_record.id, v_source_id, 'KNOWLEDGE_PAGE', page_record.id,
            'CANONICAL', 'RECONCILED', v_content_hash, v_version_id,
            COALESCE(page_record.updated_at, v_now), v_now, v_now
        );
    ELSE
        UPDATE agent_source_legacy_origins origin
           SET last_observed_content_hash = v_content_hash,
               last_version_id = v_version_id,
               legacy_updated_at = COALESCE(page_record.updated_at, v_now),
               updated_at = v_now
         WHERE origin.origin_type = 'KNOWLEDGE_PAGE'
           AND origin.origin_id = page_record.id;
    END IF;

    INSERT INTO agent_source_legacy_version_lineage (
        origin_type, origin_id, source_id, version_id, previous_version_id,
        version_number, content_hash, storage_uri, raw_size_bytes, legacy_updated_at,
        backfill_run_id, registered_by_user_id, observed_at
    ) VALUES (
        'KNOWLEDGE_PAGE', page_record.id, v_source_id, v_version_id, v_previous_version_id,
        v_version_number, v_content_hash, v_storage_uri,
        octet_length(convert_to(page_record.content, 'UTF8')),
        COALESCE(page_record.updated_at, v_now), NULL, actor_record.id, v_now
    );

    RETURN QUERY SELECT v_source_id, v_version_id, TRUE;
END $$;

COMMENT ON FUNCTION register_manual_knowledge_page_source(UUID, UUID, VARCHAR) IS
    'Atomically registers or versions an owner-authenticated standalone knowledge page as a canonical chat source.';

-- Upgrade existing private manual pages. Legacy ownerless global pages intentionally remain outside
-- the private source registry because no immutable IAM owner can be proven for them.
DO $$
DECLARE
    candidate RECORD;
BEGIN
    FOR candidate IN
        SELECT page.id AS page_id, iam_user.id AS actor_user_id, iam_user.username
          FROM knowledge_pages page
          JOIN iam_users iam_user ON iam_user.id = page.owner_user_id
         WHERE page.source_file_id IS NULL
           AND (page.source_owner_id IS NULL OR btrim(page.source_owner_id) = '')
           AND iam_user.status = 'ACTIVE'
           AND NOT EXISTS (
                SELECT 1
                  FROM agent_source_legacy_origins origin
                 WHERE origin.origin_type = 'KNOWLEDGE_PAGE'
                   AND origin.origin_id = page.id
           )
         ORDER BY page.id
    LOOP
        PERFORM register_manual_knowledge_page_source(
            candidate.page_id,
            candidate.actor_user_id,
            candidate.username
        );
    END LOOP;
END $$;
