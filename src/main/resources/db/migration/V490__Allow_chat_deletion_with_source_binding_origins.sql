-- Source-binding origins are immutable while their chat exists, but they are still chat-owned
-- compatibility data. Deleting the complete chat must remove them together with their binding.

CREATE OR REPLACE FUNCTION reject_agent_session_binding_identity_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        -- A direct binding delete is forbidden. During an ON DELETE CASCADE from chat_sessions,
        -- the owning chat row has already been removed by the outer statement.
        IF EXISTS (
            SELECT 1
              FROM chat_sessions session
             WHERE session.session_id = OLD.session_id
        ) THEN
            RAISE EXCEPTION 'agent session artifact bindings are append-only while their chat exists'
                USING ERRCODE = '23514';
        END IF;
        RETURN OLD;
    END IF;

    IF NEW.binding_id IS DISTINCT FROM OLD.binding_id
        OR NEW.session_id IS DISTINCT FROM OLD.session_id
        OR NEW.branch_id IS DISTINCT FROM OLD.branch_id
        OR NEW.turn_id IS DISTINCT FROM OLD.turn_id
        OR NEW.source_id IS DISTINCT FROM OLD.source_id
        OR NEW.version_id IS DISTINCT FROM OLD.version_id
        OR NEW.owner_id IS DISTINCT FROM OLD.owner_id
        OR NEW.tenant_id IS DISTINCT FROM OLD.tenant_id
        OR NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.space_id IS DISTINCT FROM OLD.space_id
        OR NEW.access_scope IS DISTINCT FROM OLD.access_scope
        OR NEW.binding_type IS DISTINCT FROM OLD.binding_type
        OR NEW.alias_at_bind_time IS DISTINCT FROM OLD.alias_at_bind_time
        OR NEW.bound_by IS DISTINCT FROM OLD.bound_by
        OR NEW.bound_by_actor_id IS DISTINCT FROM OLD.bound_by_actor_id
        OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'agent session binding identity, coordinates, ACL snapshot and provenance are immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_agent_session_binding_identity_immutable
    ON agent_session_artifact_bindings;
CREATE TRIGGER trg_agent_session_binding_identity_immutable
    BEFORE UPDATE OR DELETE ON agent_session_artifact_bindings
    FOR EACH ROW
    EXECUTE FUNCTION reject_agent_session_binding_identity_mutation();

CREATE OR REPLACE FUNCTION reject_agent_session_binding_origin_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE'
        AND NOT EXISTS (
            SELECT 1
              FROM agent_session_artifact_bindings binding
             WHERE binding.binding_id = OLD.binding_id
        ) THEN
        -- The parent binding was removed by its FK cascade. This is the only permitted delete.
        RETURN OLD;
    END IF;

    RAISE EXCEPTION 'agent session binding origins are append-only'
        USING ERRCODE = '23514';
END $$;

ALTER TABLE agent_session_artifact_binding_origins
    DROP CONSTRAINT IF EXISTS agent_session_artifact_binding_origins_binding_id_fkey;

ALTER TABLE agent_session_artifact_binding_origins
    ADD CONSTRAINT agent_session_artifact_binding_origins_binding_id_fkey
        FOREIGN KEY (binding_id)
        REFERENCES agent_session_artifact_bindings(binding_id)
        ON DELETE CASCADE;
