ALTER TABLE agent_task_workspaces
    ADD COLUMN IF NOT EXISTS route_journey VARCHAR(80),
    ADD COLUMN IF NOT EXISTS route_schema_version INTEGER,
    ADD COLUMN IF NOT EXISTS route_definition_id VARCHAR(160),
    ADD COLUMN IF NOT EXISTS route_definition_version INTEGER,
    ADD COLUMN IF NOT EXISTS route_definition_hash VARCHAR(64),
    ADD COLUMN IF NOT EXISTS route_integrity_status VARCHAR(40) NOT NULL DEFAULT 'LEGACY_UNVERIFIED';

UPDATE agent_task_workspaces
SET route_integrity_status = 'LEGACY_UNVERIFIED',
    route_journey = NULL,
    route_schema_version = NULL,
    route_definition_id = NULL,
    route_definition_version = NULL,
    route_definition_hash = NULL
WHERE agent_route_json IS NOT NULL;

-- Старый снимок нельзя оставить в состоянии, которое выглядит как подтверждённое исполнение.
UPDATE agent_task_workspaces
SET route_status = 'BLOCKED'
WHERE route_integrity_status = 'LEGACY_UNVERIFIED'
  AND route_status IN ('RUNNING', 'COMPLETED');

CREATE OR REPLACE FUNCTION sync_agent_workspace_route_definition_metadata()
RETURNS TRIGGER AS $$
DECLARE
    route_document JSONB;
    snapshot JSONB;
    requested_integrity TEXT;
BEGIN
    NEW.route_journey := NULL;
    NEW.route_schema_version := NULL;
    NEW.route_definition_id := NULL;
    NEW.route_definition_version := NULL;
    NEW.route_definition_hash := NULL;
    NEW.route_integrity_status := 'LEGACY_UNVERIFIED';

    IF NEW.agent_route_json IS NOT NULL AND btrim(NEW.agent_route_json) <> '' THEN
        BEGIN
            route_document := NEW.agent_route_json::JSONB;
            snapshot := route_document -> 'definition';
            requested_integrity := upper(coalesce(snapshot ->> 'integrity', 'LEGACY_UNVERIFIED'));

            IF requested_integrity = 'NOT_APPLICABLE' THEN
                NEW.route_integrity_status := 'NOT_APPLICABLE';
                NEW.route_definition_id := coalesce(snapshot ->> 'definitionId', 'direct-answer');
            ELSIF requested_integrity = 'VERIFIED'
                AND coalesce(snapshot ->> 'journey', '') <> ''
                AND coalesce((snapshot ->> 'schemaVersion')::INTEGER, 0) > 0
                AND coalesce(snapshot ->> 'definitionId', '') <> ''
                AND coalesce((snapshot ->> 'definitionVersion')::INTEGER, 0) > 0
                AND coalesce(snapshot ->> 'definitionHash', '') ~ '^[0-9a-f]{64}$' THEN
                NEW.route_journey := snapshot ->> 'journey';
                NEW.route_schema_version := (snapshot ->> 'schemaVersion')::INTEGER;
                NEW.route_definition_id := snapshot ->> 'definitionId';
                NEW.route_definition_version := (snapshot ->> 'definitionVersion')::INTEGER;
                NEW.route_definition_hash := snapshot ->> 'definitionHash';
                NEW.route_integrity_status := 'VERIFIED';
            END IF;
        EXCEPTION
            WHEN invalid_text_representation OR numeric_value_out_of_range THEN
                NEW.route_integrity_status := 'LEGACY_UNVERIFIED';
        END;
    END IF;

    IF NEW.route_status IN ('RUNNING', 'COMPLETED')
       AND NEW.route_integrity_status <> 'VERIFIED' THEN
        RAISE EXCEPTION 'Непроверенный снимок маршрута запрещено исполнять'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_sync_agent_workspace_route_definition_metadata ON agent_task_workspaces;
CREATE TRIGGER trg_sync_agent_workspace_route_definition_metadata
    BEFORE INSERT OR UPDATE OF agent_route_json, route_status
    ON agent_task_workspaces
    FOR EACH ROW
    EXECUTE FUNCTION sync_agent_workspace_route_definition_metadata();

ALTER TABLE agent_task_workspaces
    DROP CONSTRAINT IF EXISTS chk_agent_workspace_route_integrity_status;
ALTER TABLE agent_task_workspaces
    ADD CONSTRAINT chk_agent_workspace_route_integrity_status
        CHECK (route_integrity_status IN ('VERIFIED', 'LEGACY_UNVERIFIED', 'INVALID', 'NOT_APPLICABLE'));

ALTER TABLE agent_task_workspaces
    DROP CONSTRAINT IF EXISTS chk_agent_workspace_verified_route_metadata;
ALTER TABLE agent_task_workspaces
    ADD CONSTRAINT chk_agent_workspace_verified_route_metadata
        CHECK (
            route_integrity_status <> 'VERIFIED'
            OR (
                route_journey IN (
                    'J1_REQUIREMENTS_TO_TESTS',
                    'J2_IMPACT_REGRESSION',
                    'J3_FAILURE_TRIAGE',
                    'J4_EXPLORATORY_UI',
                    'J5_SECURITY_REVIEW',
                    'J6_TEST_DATA',
                    'J7_RELEASE_GATE'
                )
                AND route_schema_version > 0
                AND route_definition_id IS NOT NULL
                AND route_definition_version > 0
                AND route_definition_hash ~ '^[0-9a-f]{64}$'
            )
        );

ALTER TABLE agent_task_workspaces
    DROP CONSTRAINT IF EXISTS chk_agent_workspace_unverified_route_not_executed;
ALTER TABLE agent_task_workspaces
    ADD CONSTRAINT chk_agent_workspace_unverified_route_not_executed
        CHECK (route_status NOT IN ('RUNNING', 'COMPLETED') OR route_integrity_status = 'VERIFIED');

CREATE INDEX IF NOT EXISTS idx_agent_task_workspaces_route_definition
    ON agent_task_workspaces(route_journey, route_definition_id, route_definition_version);

COMMENT ON COLUMN agent_task_workspaces.route_journey IS
    'Сквозной сценарий J1-J7 замороженного определения маршрута.';
COMMENT ON COLUMN agent_task_workspaces.route_schema_version IS
    'Версия схемы типизированного определения маршрута.';
COMMENT ON COLUMN agent_task_workspaces.route_definition_id IS
    'Стабильный идентификатор определения маршрута.';
COMMENT ON COLUMN agent_task_workspaces.route_definition_version IS
    'Версия определения маршрута; меняется при изменении его смысла или структуры.';
COMMENT ON COLUMN agent_task_workspaces.route_definition_hash IS
    'SHA-256 канонического определения маршрута.';
COMMENT ON COLUMN agent_task_workspaces.route_integrity_status IS
    'VERIFIED только для полного снимка; старые записи получают LEGACY_UNVERIFIED и не исполняются.';
