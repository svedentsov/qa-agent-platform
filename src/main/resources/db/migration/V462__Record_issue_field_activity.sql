ALTER TABLE issue_versions
    ADD COLUMN IF NOT EXISTS comment TEXT,
    ADD COLUMN IF NOT EXISTS snapshot JSONB;

CREATE OR REPLACE FUNCTION record_issue_field_activity()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    base_version INTEGER;
    actor_id UUID;
BEGIN
    SELECT COALESCE(MAX(version), 0)
      INTO base_version
      FROM issue_versions
     WHERE issue_id = NEW.id;

    IF NEW.updated_by ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$' THEN
        actor_id := NEW.updated_by::UUID;
    END IF;

    INSERT INTO issue_versions (
        id,
        issue_id,
        version,
        field_name,
        old_value,
        new_value,
        change_type,
        changed_by,
        changed_at
    )
    SELECT
        gen_random_uuid(),
        NEW.id,
        base_version + ROW_NUMBER() OVER (ORDER BY ordinal)::INTEGER,
        field_name,
        old_value,
        new_value,
        change_type,
        actor_id,
        COALESCE(NEW.updated_at, NOW())
    FROM (
        VALUES
            (1,  'title',           OLD.title,                         NEW.title,                         'UPDATED'),
            (2,  'description',     OLD.description,                   NEW.description,                   'UPDATED'),
            (3,  'type',            OLD.type::TEXT,                    NEW.type::TEXT,                    'UPDATED'),
            (4,  'priority',        OLD.priority::TEXT,                NEW.priority::TEXT,                'PRIORITY_CHANGED'),
            (5,  'severity',        OLD.severity::TEXT,                NEW.severity::TEXT,                'UPDATED'),
            (6,  'status',          OLD.status::TEXT,                  NEW.status::TEXT,
                 CASE
                     WHEN NEW.status = 'CLOSED' THEN 'CLOSED'
                     WHEN OLD.status = 'CLOSED' THEN 'REOPENED'
                     ELSE 'STATUS_CHANGED'
                 END),
            (7,  'resolution',      OLD.resolution::TEXT,              NEW.resolution::TEXT,              'UPDATED'),
            (8,  'assigneeId',      OLD.assignee_id::TEXT,             NEW.assignee_id::TEXT,
                 CASE WHEN NEW.assignee_id IS NULL THEN 'UNASSIGNED' ELSE 'ASSIGNED' END),
            (9,  'assigneeType',    OLD.assignee_type::TEXT,           NEW.assignee_type::TEXT,           'UPDATED'),
            (10, 'dueDate',         OLD.due_date::TEXT,                NEW.due_date::TEXT,                'UPDATED'),
            (11, 'estimatedHours',  OLD.estimated_hours::TEXT,         NEW.estimated_hours::TEXT,         'UPDATED'),
            (12, 'actualHours',     OLD.actual_hours::TEXT,            NEW.actual_hours::TEXT,            'UPDATED')
    ) AS changes(ordinal, field_name, old_value, new_value, change_type)
    WHERE old_value IS DISTINCT FROM new_value;

    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_issues_record_field_activity ON issues;

CREATE TRIGGER trg_issues_record_field_activity
AFTER UPDATE OF
    title,
    description,
    type,
    priority,
    severity,
    status,
    resolution,
    assignee_id,
    assignee_type,
    due_date,
    estimated_hours,
    actual_hours
ON issues
FOR EACH ROW
EXECUTE FUNCTION record_issue_field_activity();
