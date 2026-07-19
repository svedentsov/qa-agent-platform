-- Final fail-closed WAITING_APPROVAL guard after the J1/J2/J3/J4/J7
-- journey-specific migrations. A later migration must preserve every branch.
CREATE OR REPLACE FUNCTION guard_workspace_waiting_approval_task_transition()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    trusted_j1_task TEXT := current_setting('app.j1_approval_transition_task', TRUE);
    trusted_j2_task TEXT := current_setting('app.j2_approval_transition_task', TRUE);
    trusted_j3_task TEXT := current_setting('app.j3_approval_transition_task', TRUE);
    trusted_j4_task TEXT := current_setting('app.j4_approval_transition_task', TRUE);
    trusted_j7_task TEXT := current_setting('app.j7_approval_transition_task', TRUE);
    trusted BOOLEAN;
BEGIN
    IF NEW.status = OLD.status THEN
        RETURN NEW;
    END IF;
    trusted := trusted_j1_task IS NOT DISTINCT FROM NEW.id::TEXT
        OR trusted_j2_task IS NOT DISTINCT FROM NEW.id::TEXT
        OR trusted_j3_task IS NOT DISTINCT FROM NEW.id::TEXT
        OR trusted_j4_task IS NOT DISTINCT FROM NEW.id::TEXT
        OR trusted_j7_task IS NOT DISTINCT FROM NEW.id::TEXT;
    IF NEW.status = 'WAITING_APPROVAL' AND NOT trusted THEN
        RAISE EXCEPTION
            'WAITING_APPROVAL can only be entered by an exact approval pause transition'
            USING ERRCODE = '42501';
    END IF;
    IF OLD.status = 'WAITING_APPROVAL'
       AND NEW.status NOT IN ('WAITING_APPROVAL', 'BLOCKED', 'CANCELLED')
       AND NOT trusted THEN
        RAISE EXCEPTION
            'WAITING_APPROVAL can only resume through an exact approval'
            USING ERRCODE = '42501';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_agent_runtime_task_workspace_waiting_approval
    ON agent_runtime_tasks;
CREATE TRIGGER trg_agent_runtime_task_workspace_waiting_approval
    BEFORE UPDATE OF status ON agent_runtime_tasks
    FOR EACH ROW EXECUTE FUNCTION guard_workspace_waiting_approval_task_transition();
